// CarrilPT — envia um aviso novo da IP por notificação push (Firebase Cloud Messaging, API v1).
// Chamada pelo próprio Supabase (gatilho em ip_alerts, 15_avisos.sql), nunca pela app.
// Envia por TÓPICO: o servidor não guarda nenhum identificador de telemóvel.
//   avisos-ip-ferrovia  → quem escolheu "Só ferroviários"
//   avisos-ip-todos     → quem escolheu "Todos"
// Segredos da função (supabase secrets set …):
//   FIREBASE_SERVICE_ACCOUNT  o JSON da conta de serviço do Firebase (inteiro)
//   CARRIL_PUSH_SECRET        o mesmo texto guardado no Vault como 'carril_push_secret'

type ServiceAccount = { project_id: string; client_email: string; private_key: string };

const b64url = (data: ArrayBuffer | string) => {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : new Uint8Array(data);
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};

let cached: { token: string; until: number } | null = null;

// Token OAuth2 da conta de serviço (JWT assinado com RS256), guardado até perto de expirar.
async function accessToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (cached && cached.until > now + 60) return cached.token;
  const header = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64url(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const pem = sa.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${claims}`));
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${header}.${claims}.${b64url(sig)}`,
    }),
  });
  if (!r.ok) throw new Error(`token ${r.status}: ${await r.text()}`);
  const j = await r.json();
  cached = { token: j.access_token, until: now + (j.expires_in ?? 3600) };
  return cached.token;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return new Response("só POST", { status: 405 });
  const secret = Deno.env.get("CARRIL_PUSH_SECRET");
  if (!secret || req.headers.get("x-carril-secret") !== secret) return new Response("não autorizado", { status: 401 });

  let a: { id?: string; title?: string; text?: string; link?: string; rail?: boolean };
  try { a = await req.json(); } catch { return new Response("JSON inválido", { status: 400 }); }
  if (!a.title || !a.link || !/^https:\/\/([a-z0-9-]+\.)*infraestruturasdeportugal\.pt\//.test(a.link)) {
    return new Response("aviso inválido", { status: 400 });
  }

  const sa: ServiceAccount = JSON.parse(Deno.env.get("FIREBASE_SERVICE_ACCOUNT") ?? "{}");
  if (!sa.project_id) return new Response("falta FIREBASE_SERVICE_ACCOUNT", { status: 500 });

  // Mensagem só de dados: a app monta a notificação, respeita as Definições e guarda no sininho.
  const message = {
    ...(a.rail
      ? { condition: "'avisos-ip-ferrovia' in topics || 'avisos-ip-todos' in topics" }
      : { topic: "avisos-ip-todos" }),
    data: {
      type: "ip_alert",
      id: String(a.id ?? ""),
      title: String(a.title).slice(0, 200),
      text: String(a.text ?? "").slice(0, 280),
      link: String(a.link),
      rail: a.rail ? "1" : "0",
    },
    android: { priority: "HIGH", ttl: "21600s" },
  };

  const r = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${await accessToken(sa)}` },
    body: JSON.stringify({ message }),
  });
  const out = await r.text();
  return new Response(out, { status: r.ok ? 200 : 502, headers: { "Content-Type": "application/json" } });
});
