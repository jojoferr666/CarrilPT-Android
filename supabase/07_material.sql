-- CarrilPT 1.13 — material circulante: modelo por unidade, arquivo do trainstatus e registos ocultos.
-- Corre este ficheiro no SQL Editor do Supabase depois do 01 ao 06. Pode ser corrido de novo.
--
-- O que muda:
--   • carril_units ganha "models": o modelo de cada unidade (ex.: LOC 5600 a rebocar uma UTE 2240);
--   • o arquivo do trainstatus passa a ter uma linha por serviço (ts_services) com as unidades
--     separadas ("2241+2245" → 2241 e 2245), a hora de partida e a origem/destino;
--   • uma leitura com unidade substitui a anterior (a anterior vai para ts_history);
--     uma leitura vazia não apaga nada;
--   • um contribuidor pode ocultar um registo mal formatado do trainstatus (ts_hide): fica em
--     ts_hidden e a importação não o volta a criar;
--   • arquivo automático de TODOS os comboios do dia (15 min após a partida, 30 min após a chegada
--     e de madrugada, entre as 02:00 e as 05:00). Fica DESLIGADO: liga-o só com autorização do
--     trainstatus (ver o fim do ficheiro);
--   • nada de HTML guardado: cada resposta é lida e apagada logo a seguir (limites do plano gratuito).

-- ---------- 1. Modelo por unidade nas contribuições ----------

alter table carril_units add column if not exists models text[];
create or replace function carril_models_ok(m text[]) returns boolean
language sql immutable as $$ select m is null or (cardinality(m) <= 6 and coalesce((select bool_and(x is null or length(x) <= 40) from unnest(m) x), true)) $$;
alter table carril_units drop constraint if exists carril_units_models_ok;
alter table carril_units add constraint carril_units_models_ok check (carril_models_ok(models)) not valid;

-- ---------- 2. Arquivo do trainstatus por serviço ----------

create table if not exists ts_services (
    train        int  not null,
    service_date date not null,
    units        text[] not null,
    dep          text,
    origin       text,
    destination  text,
    checked      timestamptz not null default now(),
    primary key (train, service_date)
);
create index if not exists ts_services_units on ts_services using gin (units);

-- Valores substituídos (ex.: planeado 2245, fez 2263). Interno: a app não lê.
create table if not exists ts_history (
    train        int  not null,
    service_date date not null,
    units        text[] not null,
    replaced     timestamptz not null default now()
);
create index if not exists ts_history_key on ts_history (train, service_date);

-- Registos ocultados por um contribuidor: a importação ignora o mesmo valor.
create table if not exists ts_hidden (
    train        int  not null,
    service_date date not null,
    units        text[] not null,
    hidden_by    uuid default auth.uid(),
    hidden       timestamptz not null default now(),
    primary key (train, service_date)
);

-- Fila do arquivo automático (uma linha por verificação).
create table if not exists ts_queue (
    train        int  not null,
    service_date date not null,
    due          timestamptz not null,
    primary key (train, service_date, due)
);
create index if not exists ts_queue_due on ts_queue (due);

alter table ts_services enable row level security;
alter table ts_history enable row level security;
alter table ts_hidden enable row level security;
alter table ts_queue enable row level security;
drop policy if exists "leitura publica" on ts_services;
create policy "leitura publica" on ts_services for select using (true);
grant select on ts_services to anon, authenticated;
revoke all on ts_history, ts_hidden, ts_queue from anon, authenticated;

-- "2282 (MUX-LSA) / 5605 (GUA-MUX)" → {2282,5605}; "2241+2245" → {2241,2245}; "592.203" fica.
create or replace function ts_split_units(raw text) returns text[]
language sql immutable as $$
  select coalesce(array_agg(u order by ord), '{}')
    from (select btrim(x) as u, ord
            from regexp_split_to_table(regexp_replace(coalesce(raw, ''), '\([^)]*\)', ' ', 'g'), '[+/,;&]') with ordinality t(x, ord)) s
   where u ~ '^[0-9][0-9 .\-]*$' and length(regexp_replace(u, '\D', '', 'g')) >= 3
$$;

-- Hora de partida "HH:MM", origem e destino de um comboio numa data (GTFS).
create or replace function ts_trip_info(p_train int, d date, out dep text, out origin text, out destination text)
language sql stable set search_path = public as $$
  select lpad(((t.dep / 3600) % 24)::text, 2, '0') || ':' || lpad(((t.dep / 60) % 60)::text, 2, '0'), o.name, de.name
    from gtfs_trips t
    join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
    left join gtfs_stations o  on o.station_id  = t.origin
    left join gtfs_stations de on de.station_id = t.destination
   where t.train = p_train
   order by t.dep
   limit 1
$$;

-- Passa o que já estava em ts_units (1.12) para ts_services, com as unidades separadas.
do $$ begin
  if to_regclass('public.ts_units') is not null then
    insert into ts_services (train, service_date, units, checked)
    select train, service_date, array_agg(distinct x), max(first_seen)
      from ts_units, unnest(ts_split_units(unit)) x
     group by train, service_date
    on conflict (train, service_date) do nothing;
    update ts_services s set (dep, origin, destination) =
           (select i.dep, i.origin, i.destination from ts_trip_info(s.train, s.service_date) i)
     where s.dep is null;
    drop table ts_units cascade;
  end if;
end $$;

-- Lê a unidade da página de um comboio e grava-a (a última leitura com unidade é a que vale).
drop function if exists ts_parse_unit(text, int, date);
create or replace function ts_parse_unit(html text, p_train int, d date) returns int
language plpgsql security definer set search_path = public as $$
declare raw text; u text[]; old text[]; i record;
begin
  raw := btrim(ts_unescape(substring(html from '>\s*tram\s*</span>\s*([^<]{1,80})<')));
  u := ts_split_units(raw);
  if cardinality(u) = 0 then return 0; end if;               -- vazia: não apaga nada
  if exists (select 1 from ts_hidden h where h.train = p_train and h.service_date = d and h.units = u) then
    return 0;                                                  -- ocultado por um contribuidor
  end if;
  select s.units into old from ts_services s where s.train = p_train and s.service_date = d;
  if old is not null and old <> u then
    insert into ts_history (train, service_date, units) values (p_train, d, old);
  end if;
  select * into i from ts_trip_info(p_train, d);
  insert into ts_services (train, service_date, units, dep, origin, destination, checked)
  values (p_train, d, u, i.dep, i.origin, i.destination, now())
  on conflict (train, service_date) do update
     set units = excluded.units, checked = now(),
         dep = coalesce(ts_services.dep, excluded.dep),
         origin = coalesce(ts_services.origin, excluded.origin),
         destination = coalesce(ts_services.destination, excluded.destination);
  return 1;
end $$;

-- Pedido de uma página ao trainstatus (no máximo 20 por minuto, contando os automáticos).
create or replace function ts_fetch(p_train int, p_date date) returns boolean
language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from ts_fetches where requested > now() - interval '1 minute') >= 20 then return false; end if;
  insert into ts_fetches (request_id, train, service_date)
  -- sem cabeçalhos próprios: com eles o servidor do trainstatus responde 400 ("request is badly formed")
  select net.http_get(
    url := format('https://trainstatus.pt/train/%s?date=%s', p_train, p_date),
    timeout_milliseconds := 20000), p_train, p_date;
  return true;
end $$;

-- Pedido da app ao abrir um comboio, quando o Supabase ainda não tem a unidade desse dia.
-- Não confia em nada do que a app envia além do número e do dia; a app nunca grava unidades.
create or replace function ts_check_unit(p_train int, p_date date) returns void
language plpgsql security definer set search_path = public as $$
declare today date := (now() at time zone 'Europe/Lisbon')::date;
begin
  if p_train is null or p_train not between 1 and 99999 or p_date not between today - 3 and today then return; end if;
  if exists (select 1 from carril_units where train = p_train and service_date = p_date)
     or exists (select 1 from ts_services where train = p_train and service_date = p_date)
     or exists (select 1 from ts_fetches where train = p_train and service_date = p_date and requested > now() - interval '30 minutes') then
    return;
  end if;
  perform ts_fetch(p_train, p_date);
end $$;

-- Lê as respostas que já chegaram (corre a cada minuto) e apaga o HTML logo a seguir.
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
    begin
      delete from net._http_response where id = f.request_id;  -- não guardar HTML
    exception when others then null;                          -- se não houver permissão, o pg_net apaga sozinho (6 h)
    end;
  end loop;
  delete from ts_fetches where requested < now() - interval '1 day';
  return n;
end $$;

-- Planeia as verificações de um dia: 15 min após a partida, 30 min após a chegada e de madrugada
-- (02:00–05:00 do dia seguinte, espalhadas), esta só para os que já chegaram a essa hora.
create or replace function ts_plan_day(d date default lisbon_today()) returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  with t as (
    select distinct on (tr.train) tr.train, tr.dep, tr.arr
      from gtfs_trips tr join gtfs_services_on(d) s(service_id) on s.service_id = tr.service_id
     where tr.dep is not null and tr.arr is not null
     order by tr.train, tr.dep
  ), slots as (
    select train, dep, arr, row_number() over (order by train) - 1 as rn from t
  ), due as (
    select train, (d::timestamp + make_interval(secs => dep + 900)) at time zone 'Europe/Lisbon' as due from slots
    union all
    select train, (d::timestamp + make_interval(secs => arr + 1800)) at time zone 'Europe/Lisbon' from slots
    union all
    select train, ((d + 1)::timestamp + time '02:00' + make_interval(mins => (rn % 180)::int)) at time zone 'Europe/Lisbon'
      from slots
     where d::timestamp + make_interval(secs => arr + 1800) < (d + 1)::timestamp + time '02:00' + make_interval(mins => (rn % 180)::int)
  )
  insert into ts_queue (train, service_date, due)
  select train, d, due from due
  on conflict do nothing;
  get diagnostics n = row_count;
  return n;
end $$;

-- Envia as verificações em atraso: no máximo 10 por minuto (e nunca mais de 20 com as da app).
create or replace function ts_dispatch() returns int
language plpgsql security definer set search_path = public as $$
declare q record; n int := 0;
begin
  for q in select train, service_date, due from ts_queue where due <= now() order by due limit 10 loop
    exit when not ts_fetch(q.train, q.service_date);
    delete from ts_queue where train = q.train and service_date = q.service_date and due = q.due;
    n := n + 1;
  end loop;
  delete from ts_queue where due < now() - interval '1 day';  -- não acumular se o cron parar
  return n;
end $$;

-- Ocultar um registo do trainstatus mal formatado (só contribuidores).
create or replace function ts_hide(p_train int, p_date date) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not is_contributor() then raise exception 'Só contribuidores podem ocultar registos.'; end if;
  insert into ts_hidden (train, service_date, units, hidden_by)
  select train, service_date, units, auth.uid() from ts_services where train = p_train and service_date = p_date
  on conflict (train, service_date) do update set units = excluded.units, hidden_by = excluded.hidden_by, hidden = now();
  delete from ts_services where train = p_train and service_date = p_date;
end $$;

revoke execute on function ts_parse_unit(text, int, date), ts_ingest(), ts_fetch(int, date), ts_plan_day(date),
  ts_dispatch(), ts_trip_info(int, date) from public, anon, authenticated;
revoke execute on function ts_check_unit(int, date), ts_hide(int, date) from public;
grant execute on function ts_check_unit(int, date) to anon, authenticated;
grant execute on function ts_hide(int, date) to authenticated;
grant execute on function ts_split_units(text) to anon, authenticated;

-- ---------- 3. O que a app lê ----------

drop view if exists public_units;
create view public_units with (security_invoker = true) as
    select train, service_date, units, models, model, author, dep, updated as reported,
           'carril'::text as source, null::text as origin, null::text as destination
      from carril_units
    union all
    select train, service_date, units, null::text[], null::text, null::text, dep, checked,
           'trainstatus', origin, destination
      from ts_services;
grant select on public_units to anon, authenticated;

-- Resumo por unidade para "Material circulante → Por modelo": última viagem e n.º de viagens.
create or replace function unit_summary(p_days int default 3650)
returns table (unit text, model text, last_train int, last_date date, last_dep text, trips int)
language sql stable set search_path = public as $$
  with u as (
    select x.unit, p.models[x.i] as model, p.train, p.service_date, p.dep, p.reported
      from public_units p, unnest(p.units) with ordinality x(unit, i)
     where p.service_date >= lisbon_today() - p_days
  )
  select distinct on (unit) unit, model, train, service_date, dep,
         (count(*) over (partition by unit))::int
    from u
   order by unit, service_date desc, dep desc nulls last, reported desc
$$;
grant execute on function unit_summary(int) to anon, authenticated;

-- ---------- 4. Agendamentos ----------

select cron.unschedule(jobname) from cron.job where jobname in ('carril-ts-guardar', 'carril-ts-planear', 'carril-ts-enviar');
-- Lê as respostas (das verificações automáticas e das pedidas pela app) a cada minuto.
select cron.schedule('carril-ts-guardar', '* * * * *', $$ select public.ts_ingest() $$);

-- Arquivo automático de todos os comboios: DESLIGADO até haver autorização do trainstatus.
-- Para ligar, corre estas duas linhas no SQL Editor:
--   select cron.schedule('carril-ts-planear', '5 0 * * *', $$ select public.ts_plan_day() $$);
--   select cron.schedule('carril-ts-enviar', '* * * * *', $$ select public.ts_dispatch() $$);
-- (e, no próprio dia, uma vez: select public.ts_plan_day();)
-- Para desligar: select cron.unschedule('carril-ts-planear'); select cron.unschedule('carril-ts-enviar');

-- Verificação:
--   select * from ts_services order by checked desc limit 10;
--   select count(*) from ts_queue;
--   select pg_size_pretty(pg_database_size(current_database()));   -- tamanho da base de dados (limite gratuito: 500 MB)
