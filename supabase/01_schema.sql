-- =====================================================================
-- CarrilPT · Supabase · 1/2: tabelas, permissões e funções
-- Corre isto UMA vez no SQL Editor do Supabase (pode voltar a ser corrido:
-- usa "if not exists" / "or replace").
-- =====================================================================

-- ---------- Horários (GTFS "enhanced" da CP, recarregado todos os dias) ----------

create table if not exists gtfs_stations (
  station_id text primary key,          -- "94_39008"
  code       text not null,             -- "94-39008" (formato CP / comboios.live)
  name       text not null,
  lat        double precision,
  lon        double precision
);

create table if not exists gtfs_trips (
  trip_id       text primary key,       -- "529_20261213"
  train         int  not null,          -- 529
  service_id    text not null,
  route_id      text not null,
  category      text not null,          -- AP, IC, IR, R, U
  line          text,                   -- "Linha de Sintra" (urbanos) ou nulo
  headsign      text,
  shape_id      text,
  origin        text,                   -- station_id
  destination   text,
  dep           int,                    -- segundos desde a meia-noite do dia de serviço
  arr           int,                    -- pode passar de 86400 (chega no dia seguinte)
  n_stops       int
);
create index if not exists gtfs_trips_train on gtfs_trips (train);
-- Operador: 'CP' ou 'FT' (Fertagus)
alter table gtfs_trips add column if not exists agency text not null default 'CP';
create index if not exists gtfs_trips_service on gtfs_trips (service_id);

create table if not exists gtfs_stop_times (
  trip_id   text not null,
  seq       int  not null,
  station   text not null,              -- station_id
  platform  text,                       -- linha prevista ("2"); nulo se desconhecida
  arr       int,
  dep       int,
  primary key (trip_id, seq)
);
create index if not exists gtfs_stop_times_station on gtfs_stop_times (station);

create table if not exists gtfs_calendar (
  service_id text primary key,
  days       smallint not null,          -- bit 0 = segunda … bit 6 = domingo
  start_date date not null,
  end_date   date not null
);

create table if not exists gtfs_calendar_dates (
  service_id text not null,
  date       date not null,
  exception  smallint not null,          -- 1 = acrescenta, 2 = retira
  primary key (service_id, date)
);

create table if not exists gtfs_shapes (
  shape_id text primary key,
  polyline text not null                 -- "encoded polyline" (precisão 5)
);

create table if not exists gtfs_meta (
  key   text primary key,
  value text
);

-- ---------- Tempo real recolhido (para métricas de fiabilidade) ----------

-- Uma linha por comboio, por dia e por paragem já feita (hora real de chegada/partida).
create table if not exists rt_stop_events (
  service_date date not null,
  train        int  not null,
  seq          int  not null,
  station      text not null,
  platform     text,
  arr_delay    int,                      -- segundos
  dep_delay    int,
  arr_time     timestamptz,
  dep_time     timestamptz,
  updated_at   timestamptz not null default now(),
  primary key (service_date, train, seq)
);
create index if not exists rt_stop_events_train on rt_stop_events (train, service_date);

-- Comboios suprimidos (acumulado ao longo do dia).
create table if not exists rt_cancellations (
  service_date date not null,
  train        int  not null,
  first_seen   timestamptz not null default now(),
  primary key (service_date, train)
);

-- Resumo diário por comboio (guardado para sempre; é pequeno).
create table if not exists rt_train_days (
  service_date    date not null,
  train           int  not null,
  category        text,
  stops_observed  int,
  stops_planned   int,
  final_delay     int,                   -- atraso (s) na última paragem observada
  max_delay       int,
  avg_delay       int,
  completed       boolean,               -- chegou ao destino
  cancelled       boolean not null default false,
  primary key (service_date, train)
);
create index if not exists rt_train_days_train on rt_train_days (train);

-- Pedidos HTTP feitos pelo pg_net (para saber que respostas são nossas).
create table if not exists rt_requests (
  id      bigint primary key,
  created timestamptz not null default now(),
  done    boolean not null default false
);
-- 'tu' = feed GTFS-RT (worker), 'cl' = veículos do comboios.live
alter table rt_requests add column if not exists kind text not null default 'tu';

-- ---------- Permissões: a app (chave "anon") só pode LER ----------

do $$
declare t text;
begin
  foreach t in array array['gtfs_stations','gtfs_trips','gtfs_stop_times','gtfs_calendar',
                           'gtfs_calendar_dates','gtfs_shapes','gtfs_meta','rt_stop_events',
                           'rt_cancellations','rt_train_days','rt_requests'] loop
    execute format('alter table %I enable row level security', t);
  end loop;
  foreach t in array array['gtfs_stations','gtfs_trips','gtfs_stop_times','gtfs_calendar',
                           'gtfs_calendar_dates','gtfs_shapes','gtfs_meta','rt_cancellations',
                           'rt_train_days','rt_stop_events'] loop
    execute format('drop policy if exists "leitura publica" on %I', t);
    execute format('create policy "leitura publica" on %I for select to anon, authenticated using (true)', t);
    execute format('grant select on %I to anon, authenticated', t);
  end loop;
  revoke all on rt_requests from anon, authenticated;
end $$;

-- ---------- Funções auxiliares ----------

create or replace function lisbon_today() returns date
language sql stable as $$ select (now() at time zone 'Europe/Lisbon')::date $$;

-- Serviços (service_id) que circulam numa data.
create or replace function gtfs_services_on(d date) returns setof text
language sql stable as $$
  select c.service_id from gtfs_calendar c
   where d between c.start_date and c.end_date
     and (c.days >> (extract(isodow from d)::int - 1)) & 1 = 1
     and not exists (select 1 from gtfs_calendar_dates x
                      where x.service_id = c.service_id and x.date = d and x.exception = 2)
  union
  select x.service_id from gtfs_calendar_dates x where x.date = d and x.exception = 1
$$;

-- Todos os comboios de uma data (lista "Todos os comboios", origem/destino, categoria).
drop function if exists trips_on(date);
create or replace function trips_on(d date default lisbon_today())
returns table (train int, trip_id text, category text, line text, headsign text,
               origin text, origin_name text, destination text, destination_name text,
               dep int, arr int, n_stops int, shape_id text, agency text)
language sql stable as $$
  select t.train, t.trip_id, t.category, t.line, t.headsign,
         o.code, o.name, de.code, de.name, t.dep, t.arr, t.n_stops, t.shape_id, t.agency
    from gtfs_trips t
    join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
    left join gtfs_stations o  on o.station_id  = t.origin
    left join gtfs_stations de on de.station_id = t.destination
   order by t.dep, t.train
$$;

-- Paragens de um comboio numa data, com a linha (plataforma) prevista.
create or replace function trip_stops(p_train int, d date default lisbon_today())
returns table (trip_id text, seq int, code text, name text, platform text, arr int, dep int,
               lat double precision, lon double precision, shape_id text, category text)
language sql stable as $$
  with t as (
    select t.* from gtfs_trips t
      join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
     where t.train = p_train
     limit 1
  )
  select t.trip_id, st.seq, s.code, s.name, st.platform, st.arr, st.dep, s.lat, s.lon, t.shape_id, t.category
    from t join gtfs_stop_times st on st.trip_id = t.trip_id
    join gtfs_stations s on s.station_id = st.station
   order by st.seq
$$;

-- Comboios que passam numa estação num dia, incluindo os que partiram na véspera e só lá
-- chegam depois da meia-noite. As horas são em segundos desde a meia-noite do DIA DE SERVIÇO
-- (service_date): a hora real é service_date + segundos (pode passar de 24h).
drop function if exists station_services(text, date);
create or replace function station_services(p_code text, d date default lisbon_today())
returns table (train int, category text, line text, headsign text,
               origin text, origin_name text, destination text, destination_name text,
               arr int, dep int, platform text, service_date date, is_origin boolean, is_destination boolean)
language sql stable as $$
  with st_ids as (select station_id from gtfs_stations where code = p_code),
  rows as (
    select t.*, st.arr sarr, st.dep sdep, st.platform splat, st.station sstation, d sd
      from gtfs_stop_times st
      join gtfs_trips t on t.trip_id = st.trip_id
      join gtfs_services_on(d) sv(service_id) on sv.service_id = t.service_id
     where st.station in (select station_id from st_ids)
    union all
    select t.*, st.arr, st.dep, st.platform, st.station, d - 1
      from gtfs_stop_times st
      join gtfs_trips t on t.trip_id = st.trip_id
      join gtfs_services_on(d - 1) sv(service_id) on sv.service_id = t.service_id
     where st.station in (select station_id from st_ids)
       and coalesce(st.arr, st.dep) >= 86400
  )
  select r.train, r.category, r.line, r.headsign, o.code, o.name, de.code, de.name,
         r.sarr, r.sdep, r.splat, r.sd, r.origin = r.sstation, r.destination = r.sstation
    from rows r
    left join gtfs_stations o  on o.station_id  = r.origin
    left join gtfs_stations de on de.station_id = r.destination
   order by r.sd, coalesce(r.sdep, r.sarr)
$$;

-- Horários dos outros comboios que partilham pelo menos 2 estações com p_train
-- (base para prever cruzamentos e ultrapassagens).
create or replace function crossing_candidates(p_train int, d date default lisbon_today())
returns table (train int, category text, headsign text, seq int, code text, arr int, dep int)
language sql stable as $$
  with active as (
    select t.* from gtfs_trips t join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
  ),
  mine as (select trip_id, dep, arr from active where train = p_train limit 1),
  my_st as (select station from gtfs_stop_times where trip_id = (select trip_id from mine)),
  others as (
    select a.trip_id from active a
      join gtfs_stop_times st on st.trip_id = a.trip_id
     where a.train <> p_train
       and a.arr >= (select dep from mine) - 1800
       and a.dep <= (select arr from mine) + 1800
       and st.station in (select station from my_st)
     group by a.trip_id
    having count(*) >= 2
  )
  select a.train, a.category, a.headsign, st.seq, s.code, st.arr, st.dep
    from others x
    join active a on a.trip_id = x.trip_id
    join gtfs_stop_times st on st.trip_id = x.trip_id
    join gtfs_stations s on s.station_id = st.station
   where st.station in (select station from my_st)
   order by a.train, st.seq
$$;

-- ---------- Recolha do tempo real (chamada pelo pg_cron, ver 02_realtime.sql) ----------

create or replace function carril_ingest_feed(feed jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  -- Paragens já feitas (o feed traz a hora real das paragens passadas).
  insert into rt_stop_events as e (service_date, train, seq, station, platform,
                                   arr_delay, dep_delay, arr_time, dep_time, updated_at)
  select to_date(ent->'tripUpdate'->'trip'->>'startDate', 'YYYYMMDD'),
         split_part(ent->'tripUpdate'->'trip'->>'tripId', '_', 1)::int,
         (u->>'stopSequence')::int,
         split_part(u->>'stopId', '_', 1) || '_' || split_part(u->>'stopId', '_', 2),
         nullif(nullif(split_part(u->>'stopId', '_', 3), ''), '0'),
         (u->'arrival'->>'delay')::int,
         (u->'departure'->>'delay')::int,
         to_timestamp((u->'arrival'->>'time')::bigint),
         to_timestamp((u->'departure'->>'time')::bigint),
         now()
    from jsonb_array_elements(coalesce(feed->'entity', '[]'::jsonb)) ent,
         jsonb_array_elements(coalesce(ent->'tripUpdate'->'stopTimeUpdate', '[]'::jsonb)) u
   where coalesce(ent->'tripUpdate'->'trip'->>'scheduleRelationship', 'SCHEDULED') <> 'CANCELED'
     and split_part(ent->'tripUpdate'->'trip'->>'tripId', '_', 1) ~ '^[0-9]+$'
     and (ent->'tripUpdate'->'trip'->>'startDate') ~ '^[0-9]{8}$'
     and (u->>'stopSequence') is not null
     and coalesce(u->'departure'->>'time', u->'arrival'->>'time') is not null
     and to_timestamp(coalesce(u->'departure'->>'time', u->'arrival'->>'time')::bigint) <= now() + interval '2 minutes'
  on conflict (service_date, train, seq) do update
     set station = excluded.station, platform = excluded.platform,
         arr_delay = excluded.arr_delay, dep_delay = excluded.dep_delay,
         arr_time = excluded.arr_time, dep_time = excluded.dep_time, updated_at = now()
   where (e.arr_delay, e.dep_delay, e.platform) is distinct from (excluded.arr_delay, excluded.dep_delay, excluded.platform);

  -- Supressões.
  insert into rt_cancellations (service_date, train)
  select to_date(ent->'tripUpdate'->'trip'->>'startDate', 'YYYYMMDD'),
         split_part(ent->'tripUpdate'->'trip'->>'tripId', '_', 1)::int
    from jsonb_array_elements(coalesce(feed->'entity', '[]'::jsonb)) ent
   where ent->'tripUpdate'->'trip'->>'scheduleRelationship' = 'CANCELED'
     and split_part(ent->'tripUpdate'->'trip'->>'tripId', '_', 1) ~ '^[0-9]+$'
     and (ent->'tripUpdate'->'trip'->>'startDate') ~ '^[0-9]{8}$'
  on conflict do nothing;
end $$;

-- Suprimidos vistos no comboios.live (lista de veículos com estado CANCELLED).
create or replace function carril_ingest_live(feed jsonb) returns void
language plpgsql security definer set search_path = public as $$
declare arr jsonb;
begin
  arr := case when jsonb_typeof(feed) = 'array' then feed else coalesce(feed->'vehicles', '[]'::jsonb) end;
  insert into rt_cancellations (service_date, train)
  select coalesce((v->>'runDate')::date, lisbon_today()), (v->>'trainNumber')::int
    from jsonb_array_elements(arr) v
   where upper(v->>'status') in ('CANCELLED', 'CANCELED')
     and coalesce(upper(v->>'agencyId'), 'CP') = 'CP' 
     and (v->>'trainNumber') ~ '^[0-9]+$'
     and coalesce(v->>'runDate', '') ~ '^([0-9]{4}-[0-9]{2}-[0-9]{2})?$'
  on conflict do nothing;
end $$;

-- Processa a resposta mais recente de cada fonte (as anteriores ficam marcadas como feitas).
create or replace function carril_ingest() returns int
language plpgsql security definer set search_path = public as $$
declare
  k text;
  last_id bigint;
  body text;
  n int := 0;
begin
  foreach k in array array['tu', 'cl'] loop
    last_id := null;
    select q.id, h.content into last_id, body
      from rt_requests q join net._http_response h on h.id = q.id
     where not q.done and q.kind = k and h.status_code = 200
     order by q.id desc limit 1;
    if last_id is not null then
      begin
        if k = 'tu' then perform carril_ingest_feed(body::jsonb);
        else perform carril_ingest_live(body::jsonb);
        end if;
        n := n + 1;
      exception when others then
        raise warning 'carril_ingest %: %', k, sqlerrm;
      end;
      update rt_requests set done = true where id <= last_id and kind = k and not done;
    end if;
  end loop;
  delete from rt_requests where created < now() - interval '1 day';
  return n;
end $$;

-- Resumo diário + limpeza (chamado de madrugada).
create or replace function carril_summarize(d date) returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  delete from rt_train_days where service_date = d;
  insert into rt_train_days (service_date, train, category, stops_observed, stops_planned,
                             final_delay, max_delay, avg_delay, completed, cancelled)
  select d, ev.train,
         (select t.category from gtfs_trips t where t.train = ev.train and t.agency = 'CP' limit 1),
         ev.n,
         (select t.n_stops from gtfs_trips t join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
           where t.train = ev.train and t.agency = 'CP' limit 1),
         ev.final_delay, ev.max_delay, ev.avg_delay,
         ev.max_seq + 1 >= coalesce((select t.n_stops from gtfs_trips t where t.train = ev.train and t.agency = 'CP' limit 1), 999),
         false
    from (
      select e.train, count(*)::int n, max(e.seq) max_seq,
             (array_agg(coalesce(e.arr_delay, e.dep_delay) order by e.seq desc))[1] final_delay,
             max(greatest(coalesce(e.arr_delay, 0), coalesce(e.dep_delay, 0)))::int max_delay,
             avg(coalesce(e.arr_delay, e.dep_delay))::int avg_delay
        from rt_stop_events e where e.service_date = d group by e.train
    ) ev;
  insert into rt_train_days (service_date, train, category, cancelled)
  select c.service_date, c.train, (select t.category from gtfs_trips t where t.train = c.train limit 1), true
    from rt_cancellations c where c.service_date = d
  on conflict (service_date, train) do update set cancelled = true;
  get diagnostics n = row_count;
  -- Os eventos em bruto ficam 120 dias (o resumo diário fica para sempre).
  delete from rt_stop_events where service_date < lisbon_today() - 120;
  delete from rt_cancellations where service_date < lisbon_today() - 400;
  return n;
end $$;

create or replace function carril_nightly() returns void
language plpgsql security definer set search_path = public as $$
begin
  perform carril_summarize(lisbon_today() - 1);
  perform carril_summarize(lisbon_today() - 2);  -- comboios que passam a meia-noite
end $$;

-- ---------- Leitura das métricas (usadas pela app) ----------

-- Suprimidos hoje (total acumulado do dia).
create or replace function cancelled_on(d date default lisbon_today())
returns table (train int, first_seen timestamptz, category text)
language sql stable as $$
  select c.train, c.first_seen, (select t.category from gtfs_trips t where t.train = c.train limit 1)
    from rt_cancellations c where c.service_date = d order by c.first_seen
$$;

-- Fiabilidade de um comboio nos últimos p_days dias.
create or replace function train_reliability(p_train int, p_days int default 30)
returns table (days_observed int, days_cancelled int, on_time_pct numeric, avg_final_delay int,
               p90_final_delay int, max_final_delay int, first_day date)
language sql stable as $$
  select count(*) filter (where not cancelled)::int,
         count(*) filter (where cancelled)::int,
         round(100.0 * count(*) filter (where not cancelled and coalesce(final_delay, 0) <= 300)
               / nullif(count(*) filter (where not cancelled), 0), 1),
         avg(final_delay) filter (where not cancelled)::int,
         (percentile_cont(0.9) within group (order by final_delay) filter (where not cancelled))::int,
         max(final_delay) filter (where not cancelled),
         min(service_date)
    from rt_train_days
   where train = p_train and service_date >= lisbon_today() - p_days and service_date < lisbon_today()
$$;

-- Atraso médio de um comboio em cada estação (últimos p_days dias, máx. 120).
create or replace function train_station_delays(p_train int, p_days int default 30)
returns table (seq int, code text, name text, samples int, avg_delay int, p90_delay int)
language sql stable as $$
  select e.seq, replace(e.station, '_', '-'), coalesce(s.name, e.station), count(*)::int,
         avg(coalesce(e.arr_delay, e.dep_delay))::int,
         (percentile_cont(0.9) within group (order by coalesce(e.arr_delay, e.dep_delay)))::int
    from rt_stop_events e left join gtfs_stations s on s.station_id = e.station
   where e.train = p_train and e.service_date >= lisbon_today() - least(p_days, 120)
   group by e.seq, e.station, s.name
   order by e.seq
$$;

-- Visão geral por categoria.
create or replace function reliability_overview(p_days int default 30)
returns table (category text, trains int, runs int, cancelled int, on_time_pct numeric, avg_final_delay int)
language sql stable as $$
  select coalesce(category, '?'), count(distinct train)::int,
         count(*) filter (where not cancelled)::int, count(*) filter (where cancelled)::int,
         round(100.0 * count(*) filter (where not cancelled and coalesce(final_delay, 0) <= 300)
               / nullif(count(*) filter (where not cancelled), 0), 1),
         avg(final_delay) filter (where not cancelled)::int
    from rt_train_days
   where service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by 1 order by 1
$$;

-- Comboios com pior pontualidade (mínimo de 5 dias observados).
create or replace function worst_trains(p_days int default 30, p_limit int default 15)
returns table (train int, category text, runs int, on_time_pct numeric, avg_final_delay int)
language sql stable as $$
  select train, max(category), count(*)::int,
         round(100.0 * count(*) filter (where coalesce(final_delay, 0) <= 300) / count(*), 1),
         avg(final_delay)::int
    from rt_train_days
   where not cancelled and service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by train having count(*) >= 5
   order by 5 desc nulls last limit p_limit
$$;

-- Fiabilidade por rota (as duas direções juntas, ex.: Caldas da Rainha – Torres Vedras).
-- A rota de cada comboio vem do horário GTFS atual (origem e destino mais longos desse número).
create or replace function reliability_by_route(p_days int default 30)
returns table (a text, a_name text, b text, b_name text, categories text[], trains int, runs int,
               cancelled int, on_time_pct numeric, avg_final_delay int, p90_final_delay int)
language sql stable as $$
  with tr as (
    select distinct on (train) train, origin, destination, category
      from gtfs_trips where agency = 'CP'
     order by train, n_stops desc
  ), d as (
    select r.train, r.cancelled, r.final_delay, coalesce(r.category, tr.category) cat,
           least(tr.origin, tr.destination) ka, greatest(tr.origin, tr.destination) kb
      from rt_train_days r join tr on tr.train = r.train
     where r.service_date >= lisbon_today() - p_days and r.service_date < lisbon_today()
  )
  select replace(d.ka, '_', '-'), coalesce(sa.name, d.ka), replace(d.kb, '_', '-'), coalesce(sb.name, d.kb),
         array_agg(distinct d.cat), count(distinct d.train)::int,
         count(*) filter (where not d.cancelled)::int, count(*) filter (where d.cancelled)::int,
         round(100.0 * count(*) filter (where not d.cancelled and coalesce(d.final_delay, 0) <= 300)
               / nullif(count(*) filter (where not d.cancelled), 0), 1),
         avg(d.final_delay) filter (where not d.cancelled)::int,
         (percentile_cont(0.9) within group (order by d.final_delay) filter (where not d.cancelled))::int
    from d
    left join gtfs_stations sa on sa.station_id = d.ka
    left join gtfs_stations sb on sb.station_id = d.kb
   group by d.ka, sa.name, d.kb, sb.name
   order by count(*) desc
$$;

-- Comboios de uma rota, com a pontualidade de cada um.
create or replace function route_trains(p_a text, p_b text, p_days int default 30)
returns table (train int, category text, origin_name text, destination_name text, runs int, cancelled int,
               on_time_pct numeric, avg_final_delay int)
language sql stable as $$
  with tr as (
    select distinct on (train) train, origin, destination, category
      from gtfs_trips where agency = 'CP'
     order by train, n_stops desc
  )
  select r.train, max(coalesce(r.category, tr.category)), max(so.name), max(sd.name),
         count(*) filter (where not r.cancelled)::int, count(*) filter (where r.cancelled)::int,
         round(100.0 * count(*) filter (where not r.cancelled and coalesce(r.final_delay, 0) <= 300)
               / nullif(count(*) filter (where not r.cancelled), 0), 1),
         avg(r.final_delay) filter (where not r.cancelled)::int
    from rt_train_days r
    join tr on tr.train = r.train
    left join gtfs_stations so on so.station_id = tr.origin
    left join gtfs_stations sd on sd.station_id = tr.destination
   where least(tr.origin, tr.destination) = replace(p_a, '-', '_')
     and greatest(tr.origin, tr.destination) = replace(p_b, '-', '_')
     and r.service_date >= lisbon_today() - p_days and r.service_date < lisbon_today()
   group by r.train
   order by 7 nulls last, r.train
$$;

-- A app (anon) pode chamar só as funções de leitura.
revoke execute on function carril_ingest_feed(jsonb), carril_ingest_live(jsonb), carril_ingest(), carril_summarize(date), carril_nightly()
  from public, anon, authenticated;
grant execute on function lisbon_today(), gtfs_services_on(date), trips_on(date), trip_stops(int, date),
  station_services(text, date), crossing_candidates(int, date), cancelled_on(date),
  train_reliability(int, int), train_station_delays(int, int), reliability_overview(int), worst_trains(int, int),
  reliability_by_route(int), route_trains(text, text, int)
  to anon, authenticated;
