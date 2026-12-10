-- CarrilPT 1.14 — Partilhar a viagem em direto
-- O telemóvel de quem partilha envia o estado da viagem (comboio, próxima paragem, atraso, chegada
-- prevista) a cada minuto. Quem tem o link lê-o pela página web (docs/v/) ou pela app.
--   - Sem login: cada partilha tem um código público (id) e um segredo que só o telemóvel conhece.
--   - A tabela não se lê diretamente: só pelas funções abaixo (por id, nunca em lista).
--   - Não guarda nome nem GPS do telemóvel: a posição é a do comboio.
-- Pode ser corrido mais do que uma vez.

create table if not exists trip_shares (
  id          text primary key check (id ~ '^[A-Za-z0-9]{8,32}$'),
  secret_hash text not null,
  payload     jsonb not null,
  updated     timestamptz not null default now(),
  expires     timestamptz not null
);
alter table trip_shares enable row level security;   -- sem políticas: só as funções acedem
revoke all on trip_shares from anon, authenticated;

-- Criar ou atualizar (no máximo 1 vez a cada 20 s, até 8 KB, expira no máximo daqui a 2 dias).
create or replace function share_upsert(p_id text, p_secret text, p_payload jsonb, p_expires timestamptz)
returns boolean
language plpgsql security definer set search_path = public as $$
declare
  h text := encode(sha256(convert_to(coalesce(p_secret, ''), 'UTF8')), 'hex');
  cur trip_shares%rowtype;
begin
  if length(coalesce(p_secret, '')) < 16 then raise exception 'segredo inválido'; end if;
  if pg_column_size(p_payload) > 8192 then raise exception 'estado demasiado grande'; end if;
  p_expires := least(p_expires, now() + interval '2 days');
  select * into cur from trip_shares where id = p_id;
  if not found then
    insert into trip_shares (id, secret_hash, payload, expires) values (p_id, h, p_payload, p_expires);
    return true;
  end if;
  if cur.secret_hash <> h then raise exception 'sem permissão'; end if;
  if cur.updated > now() - interval '20 seconds' then return false; end if;
  update trip_shares set payload = p_payload, updated = now(), expires = p_expires where id = p_id;
  return true;
end $$;

-- Parar a partilha (passa a "terminada" para quem tem o link).
create or replace function share_stop(p_id text, p_secret text) returns void
language plpgsql security definer set search_path = public as $$
begin
  update trip_shares set expires = now(), updated = now()
   where id = p_id and secret_hash = encode(sha256(convert_to(coalesce(p_secret, ''), 'UTF8')), 'hex');
end $$;

-- Ler uma partilha pelo código (expired = já terminou).
create or replace function share_get(p_id text)
returns table (payload jsonb, updated timestamptz, expires timestamptz, expired boolean)
language sql stable security definer set search_path = public as $$
  select payload, updated, expires, expires <= now() from trip_shares where id = p_id
$$;

grant execute on function share_upsert(text, text, jsonb, timestamptz), share_stop(text, text), share_get(text)
  to anon, authenticated;

-- Limpeza diária: partilhas terminadas há mais de 1 dia.
select cron.unschedule(jobname) from cron.job where jobname = 'carril-partilhas';
select cron.schedule('carril-partilhas', '25 4 * * *',
  $$ delete from public.trip_shares where expires < now() - interval '1 day' $$);
