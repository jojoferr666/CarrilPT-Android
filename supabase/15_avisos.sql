-- CarrilPT 1.15 — Avisos no topo da app, ocorrências no topo e avisos da IP com notificações push
--   1. app_notices: avisos escritos pelo João (ex.: novos horários, greves), com início e fim.
--   2. carril_occurrences.pinned_until: o colaborador pode pôr uma ocorrência no topo da app (até 48 h).
--   3. ip_alerts: o Supabase lê os alertas ferroviários da IP a cada 5 min e guarda os novos. Cada alerta
--      novo dispara a Edge Function "push-avisos", que envia a notificação pelo Firebase (por tópico:
--      o servidor não guarda nada sobre os telemóveis).
--   4. app_banners(): o que a faixa do topo da app mostra (uma só chamada).
-- Correr depois do 14_fertagus_ip.sql. Pode ser corrido mais do que uma vez.
-- O push só funciona depois de seguir os passos do README ("Notificações push com o Firebase"):
-- sem eles, os avisos entram na mesma e aparecem na faixa e no ecrã de avisos.

-- ---------- 1. Avisos escritos à mão ----------

create table if not exists app_notices (
  id          text primary key,                 -- ex.: 'horarios-2026-12-13'
  kind        text not null default 'info' check (kind in ('horarios', 'greve', 'info')),
  title       text not null check (length(title) between 1 and 120),
  body        text check (length(body) <= 400),
  url         text check (url is null or url ~ '^https://'),
  start_date  date not null,
  end_date    date not null,
  created     timestamptz not null default now(),
  check (end_date >= start_date)
);
alter table app_notices enable row level security;
drop policy if exists "leitura publica" on app_notices;
create policy "leitura publica" on app_notices for select using (true);
grant select on app_notices to anon, authenticated;

-- Exemplo (correr à mão DEPOIS de confirmar que o GTFS novo já entrou):
--   insert into app_notices (id, kind, title, body, url, start_date, end_date) values
--   ('horarios-2026-12-13', 'horarios', 'Novos horários da CP desde 13 de dezembro',
--    'A CarrilPT já usa os horários novos.', 'https://www.cp.pt', '2026-12-13', '2026-12-27');

-- ---------- 2. Ocorrências no topo ----------

alter table carril_occurrences add column if not exists pinned_until timestamptz;
alter table carril_occurrences drop constraint if exists carril_occurrences_pin_max;
alter table carril_occurrences add constraint carril_occurrences_pin_max
  check (pinned_until is null or pinned_until <= created + interval '48 hours') not valid;

-- A app precisa de saber que ocorrências estão no topo (para o autor as poder tirar).
create or replace view public_occurrences with (security_invoker = true) as
    select id, created, train, station, text, author, 'carril'::text as source, pinned_until
      from carril_occurrences
    union all
    select -id, first_seen, train, null::text, text, author, 'trainstatus', null::timestamptz
      from ts_occurrences;
grant select on public_occurrences to anon, authenticated;

-- ---------- 3. Avisos da IP ----------

create table if not exists ip_alerts (
  link        text primary key,
  title       text not null,
  summary     text,
  published   timestamptz,
  rail        boolean not null default false,
  first_seen  timestamptz not null default now(),
  notified    boolean not null default false
);
alter table ip_alerts enable row level security;
drop policy if exists "leitura publica" on ip_alerts;
create policy "leitura publica" on ip_alerts for select using (true);
grant select on ip_alerts to anon, authenticated;

-- Alertas ferroviários da IP (a página servicos.infraestruturasdeportugal.pt/pt-pt/alertas, a mesma
-- que a app mostra em "Alertas"). Antes lia-se o feed RSS de avisos (ferrovia e rodovia): essas linhas saem.
delete from ip_alerts where link !~ '/alertas/ferrovia/';
update rt_requests set done = true where kind = 'ipa' and not done;

-- Processa a última resposta da página de alertas e pede a seguinte (cron a cada 5 min).
create or replace function carril_ip_alerts_tick() returns int
language plpgsql security definer set search_path = public as $$
declare
  body text;
  last_id bigint;
  first_run boolean := not exists (select 1 from ip_alerts);
  n int := 0;
  r record;
begin
  select q.id, h.content into last_id, body
    from rt_requests q join net._http_response h on h.id = q.id
   where not q.done and q.kind = 'ipr' and h.status_code = 200
   order by q.id desc limit 1;
  if last_id is not null then
    begin
      -- Cada alerta é um link para /pt-pt/alertas/ferrovia/<slug>; o texto do link é o título.
      -- (Sem ".*?": no PostgreSQL a expressão toda seria gulosa e apanhava até ao último </a>.)
      for r in
        select distinct on (l) l, t from (
          select case when m[1] ~ '^https?://' then m[1]
                      else 'https://servicos.infraestruturasdeportugal.pt' || m[1] end as l,
                 btrim(regexp_replace(regexp_replace(m[2], '<[^>]+>', '', 'g'), '\s+', ' ', 'g')) as t,
                 ord
            from regexp_matches(body, '<a[^>]*href="([^"#]*/alertas/ferrovia/[^"#]+)[^"]*"[^>]*>((?:[^<]|<(?!/a>))*)</a>', 'gi')
                 with ordinality as x(m, ord)
        ) s
        where t <> '' and t !~* '^saiba mais'
        order by l, ord
      loop
        insert into ip_alerts (link, title, rail, notified)
        values (r.l,
                left(replace(replace(replace(replace(r.t, '&amp;', '&'), '&quot;', '"'), '&#039;', ''''), '&nbsp;', ' '), 200),
                true,
                -- Na primeira leitura (alertas que já existiam) não se envia notificação.
                first_run)
        on conflict (link) do nothing;
        if found then n := n + 1; end if;
      end loop;
    exception when others then
      raise warning 'carril_ip_alerts_tick: %', sqlerrm;
    end;
    update rt_requests set done = true where kind = 'ipr' and id <= last_id and not done;
  end if;
  update rt_requests q set done = true from net._http_response h
   where h.id = q.id and q.kind = 'ipr' and not q.done and h.status_code <> 200;

  insert into rt_requests (id, kind)
  select net.http_get(
    url := 'https://servicos.infraestruturasdeportugal.pt/pt-pt/alertas',
    headers := jsonb_build_object('Accept', 'text/html', 'Accept-Language', 'pt-PT,pt;q=0.9',
                                  'User-Agent', 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 CarrilPT'),
    timeout_milliseconds := 20000), 'ipr';

  delete from ip_alerts where first_seen < now() - interval '30 days';
  return n;
end $$;

-- Aviso novo → Edge Function push-avisos (se o push estiver configurado no Vault).
create or replace function carril_ip_alert_push() returns trigger
language plpgsql security definer set search_path = public as $$
declare base text; secret text;
begin
  if to_regclass('vault.decrypted_secrets') is null then return new; end if;
  execute $q$select max(decrypted_secret) filter (where name = 'carril_project_url'),
                    max(decrypted_secret) filter (where name = 'carril_push_secret')
               from vault.decrypted_secrets$q$ into base, secret;
  if base is null or secret is null then return new; end if;
  perform net.http_post(
    url := rtrim(base, '/') || '/functions/v1/push-avisos',
    body := jsonb_build_object('type', 'ip_alert', 'id', md5(new.link), 'title', new.title,
                               'text', coalesce(new.summary, ''), 'link', new.link, 'rail', new.rail),
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-carril-secret', secret),
    timeout_milliseconds := 20000);
  update ip_alerts set notified = true where link = new.link;
  return new;
end $$;

drop trigger if exists ip_alerts_push on ip_alerts;
create trigger ip_alerts_push after insert on ip_alerts
  for each row when (not new.notified) execute function carril_ip_alert_push();

revoke execute on function carril_ip_alerts_tick(), carril_ip_alert_push() from public, anon, authenticated;

select cron.unschedule(jobname) from cron.job where jobname = 'carril-avisos-ip';
select cron.schedule('carril-avisos-ip', '*/5 * * * *', $$ select public.carril_ip_alerts_tick() $$);

-- ---------- 4. Faixa do topo da app ----------

-- Tudo o que pode aparecer no topo do Início, numa chamada. A app decide a ordem
-- (greve > aviso > ocorrência > IP) e esconde o que o utilizador já fechou.
create or replace function app_banners()
returns table (id text, kind text, title text, body text, url text, train int, station text, created timestamptz, until timestamptz)
language sql stable security definer set search_path = public as $$
  (select 'n:' || n.id, n.kind, n.title, n.body, n.url, null::int, null::text, n.created,
          ((n.end_date + 1)::timestamp at time zone 'Europe/Lisbon')
     from app_notices n
    where lisbon_today() between n.start_date and n.end_date)
  union all
  (select 'o:' || o.id, 'ocorrencia', 'Ocorrência', o.text, null, o.train, o.station, o.created, o.pinned_until
     from carril_occurrences o
    where o.pinned_until > now()
    order by o.created desc limit 3)
  union all
  (select 'ip:' || md5(a.link), 'ip', a.title, a.summary, a.link, null, null, coalesce(a.published, a.first_seen), null
     from ip_alerts a
    where a.rail and a.first_seen > now() - interval '24 hours'
    order by coalesce(a.published, a.first_seen) desc limit 1)
$$;
grant execute on function app_banners() to anon, authenticated;

-- Verificação (uns 10 minutos depois de correr):
--   select count(*), max(first_seen) from ip_alerts;            -- avisos lidos da IP
--   select h.status_code, count(*) from rt_requests q left join net._http_response h on h.id = q.id
--    where q.kind = 'ipr' group by 1;                            -- devia dar 200
--   select * from app_banners();
