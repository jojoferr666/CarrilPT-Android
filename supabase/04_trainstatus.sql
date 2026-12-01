-- CarrilPT — arquivo público do que o trainstatus.pt mostra SEM login
-- Corre este ficheiro no SQL Editor do Supabase depois do 01, 02 e 03. Pode ser corrido de novo.
--
-- Como funciona (tudo dentro do Supabase, com o pg_net e o pg_cron do 02_realtime.sql):
--   • ocorrências: de 10 em 10 minutos o Supabase lê a página inicial do trainstatus e guarda a
--     ocorrência em destaque, com o dia (o site não mostra a hora);
--   • unidades: quando alguém abre um comboio e a CarrilPT ainda não tem a unidade desse dia, a app
--     pede ao Supabase (ts_check_unit) que vá ver a página pública desse comboio no trainstatus.
--     É o Supabase que lê o site, por isso a app não consegue gravar dados inventados.
-- A app só lê da base de dados; não usa nenhuma conta do trainstatus.

-- 1.7.1 tinha outra forma (listas com login, que afinal não funcionam): sai, estava vazia.
do $$ begin
  if exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = 'ts_units' and column_name = 'author') then
    drop table ts_units cascade;
  end if;
  if exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = 'ts_occurrences' and column_name = 'published') then
    drop table ts_occurrences cascade;
  end if;
end $$;

create table if not exists ts_occurrences (
    id           bigint generated always as identity primary key,
    train        int,
    service_date date not null,
    text         text not null,
    author       text,
    first_seen   timestamptz not null default now()
);
create unique index if not exists ts_occurrences_key on ts_occurrences (coalesce(train, 0), service_date, md5(text));
create index if not exists ts_occurrences_train on ts_occurrences (train, service_date desc);

create table if not exists ts_units (
    train        int  not null,
    service_date date not null,
    unit         text not null,
    first_seen   timestamptz not null default now(),
    primary key (train, service_date, unit)
);
create index if not exists ts_units_unit on ts_units (unit, service_date desc);

-- Pedidos ao trainstatus feitos pelo pg_net (train 0 = página inicial).
create table if not exists ts_fetches (
    request_id   bigint primary key,
    train        int  not null,
    service_date date not null,
    requested    timestamptz not null default now(),
    done         boolean not null default false
);
create index if not exists ts_fetches_key on ts_fetches (train, service_date, requested desc);

alter table ts_occurrences enable row level security;
alter table ts_units enable row level security;
alter table ts_fetches enable row level security;
drop policy if exists "leitura publica" on ts_occurrences;
create policy "leitura publica" on ts_occurrences for select using (true);
drop policy if exists "leitura publica" on ts_units;
create policy "leitura publica" on ts_units for select using (true);
grant select on ts_occurrences, ts_units to anon, authenticated;
revoke all on ts_fetches from anon, authenticated;

-- "Contribui&#231;&#245;es" → "Contribuições"
create or replace function ts_unescape(t text) returns text
language plpgsql immutable as $$
declare m text[];
begin
  if t is null then return null; end if;
  for m in select regexp_matches(t, '&#(x?[0-9a-fA-F]+);', 'gi') loop
    t := replace(t, '&#' || m[1] || ';', chr(case when lower(left(m[1], 1)) = 'x'
      then ('x' || lpad(substr(m[1], 2), 8, '0'))::bit(32)::int else m[1]::int end));
  end loop;
  t := replace(replace(replace(replace(replace(t, '&nbsp;', ' '), '&quot;', '"'), '&lt;', '<'), '&gt;', '>'), '&#39;', '''');
  return btrim(regexp_replace(replace(t, '&amp;', '&'), '\s+', ' ', 'g'));
end $$;

-- Ocorrências em destaque na página inicial: "585 | texto (Autor)".
create or replace function ts_parse_home(html text, d date) returns int
language plpgsql security definer set search_path = public as $$
declare m text[]; body text; tr int; au text; n int := 0;
begin
  for m in select regexp_matches(html, '<div class="alert[^"]*"[^>]*>(.*?)</div>', 'gs') loop
    body := ts_unescape(regexp_replace(regexp_replace(m[1], '<button.*?</button>', '', 'gs'), '<[^>]+>', ' ', 'g'));
    tr := substring(body from '^(\d{2,6})\s*\|')::int;
    if tr is null then continue; end if;
    body := btrim(regexp_replace(body, '^\d{2,6}\s*\|\s*', ''));
    au := substring(body from '\(([^()]{2,60})\)\s*$');
    if au is not null then body := btrim(regexp_replace(body, '\([^()]{2,60}\)\s*$', '')); end if;
    if body = '' or length(body) > 1000 then continue; end if;
    insert into ts_occurrences (train, service_date, text, author) values (tr, d, body, au)
      on conflict do nothing;
    n := n + 1;
  end loop;
  return n;
end $$;

-- Unidade indicada na página de um comboio: ícone "tram" seguido de "0457" (só números, como na app).
create or replace function ts_parse_unit(html text, p_train int, d date) returns int
language plpgsql security definer set search_path = public as $$
declare raw text;
begin
  raw := btrim(ts_unescape(substring(html from '>\s*tram\s*</span>\s*([^<]{1,30})<')));
  if raw is null or raw ~ '[[:alpha:]]' or length(regexp_replace(raw, '\D', '', 'g')) < 3 then return 0; end if;
  insert into ts_units (train, service_date, unit) values (p_train, d, raw) on conflict do nothing;
  return 1;
end $$;

-- Pedido da app ao abrir um comboio. Não confia em nada do que a app envia além do número e do dia.
create or replace function ts_check_unit(p_train int, p_date date) returns void
language plpgsql security definer set search_path = public as $$
declare today date := (now() at time zone 'Europe/Lisbon')::date;
begin
  if p_train is null or p_train not between 1 and 99999 or p_date not between today - 3 and today then return; end if;
  if exists (select 1 from carril_units where train = p_train and service_date = p_date)
     or exists (select 1 from ts_units where train = p_train and service_date = p_date)
     or exists (select 1 from ts_fetches where train = p_train and service_date = p_date and requested > now() - interval '30 minutes')
     or (select count(*) from ts_fetches where requested > now() - interval '1 minute') >= 20 then
    return;
  end if;
  insert into ts_fetches (request_id, train, service_date)
  select net.http_get(
    url := format('https://trainstatus.pt/train/%s?date=%s', p_train, p_date),
    headers := '{"Accept": "text/html", "User-Agent": "CarrilPT-collector"}'::jsonb,
    timeout_milliseconds := 20000), p_train, p_date;
end $$;

create or replace function ts_request_home() returns void
language sql security definer set search_path = public as $$
  insert into ts_fetches (request_id, train, service_date)
  select net.http_get(
    url := 'https://trainstatus.pt/',
    headers := '{"Accept": "text/html", "Accept-Language": "pt-PT", "User-Agent": "CarrilPT-collector"}'::jsonb,
    timeout_milliseconds := 20000), 0, (now() at time zone 'Europe/Lisbon')::date;
$$;

-- Lê as respostas que já chegaram (corre a cada minuto).
create or replace function ts_ingest() returns int
language plpgsql security definer set search_path = public as $$
declare f record; n int := 0;
begin
  for f in
    select q.request_id, q.train, q.service_date, h.content
      from ts_fetches q join net._http_response h on h.id = q.request_id
     where not q.done
  loop
    begin
      if f.content is not null then
        n := n + case when f.train = 0 then ts_parse_home(f.content, f.service_date)
                      else ts_parse_unit(f.content, f.train, f.service_date) end;
      end if;
    exception when others then
      raise warning 'ts_ingest %: %', f.request_id, sqlerrm;
    end;
    update ts_fetches set done = true where request_id = f.request_id;
  end loop;
  delete from ts_fetches where requested < now() - interval '2 days';
  return n;
end $$;

revoke execute on function ts_unescape(text), ts_parse_home(text, date), ts_parse_unit(text, int, date),
  ts_request_home(), ts_ingest() from public, anon, authenticated;
revoke execute on function ts_check_unit(int, date) from public;
grant execute on function ts_check_unit(int, date) to anon, authenticated;

-- O que a app lê: CarrilPT e trainstatus juntos.
create or replace view public_occurrences with (security_invoker = true) as
    select id, created, train, station, text, author, 'carril'::text as source
      from carril_occurrences
    union all
    select -id, first_seen, train, null::text, text, author, 'trainstatus'
      from ts_occurrences;

create or replace view public_units with (security_invoker = true) as
    select train, service_date, units, model, author, dep, updated as reported, 'carril'::text as source
      from carril_units
    union all
    select train, service_date, array_agg(unit order by unit), null::text, null::text, null::text,
           max(first_seen), 'trainstatus'
      from ts_units
     group by train, service_date;

grant select on public_occurrences, public_units to anon, authenticated;

-- Agendamentos (precisa do pg_cron e do pg_net, ligados no 02_realtime.sql).
select cron.unschedule(jobname) from cron.job where jobname in ('carril-ts-inicio', 'carril-ts-guardar');
select cron.schedule('carril-ts-inicio', '*/10 * * * *', $$ select public.ts_request_home() $$);
select cron.schedule('carril-ts-guardar', '* * * * *', $$ select public.ts_ingest() $$);

-- Verificação (passados uns minutos):
--   select * from ts_occurrences order by first_seen desc limit 5;
--   select status_code, left(content, 80) from net._http_response order by id desc limit 5;
