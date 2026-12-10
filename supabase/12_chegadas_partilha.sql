-- CarrilPT 1.14 — Chegadas ao destino, gráficos e partilha de comboios
--   1. Chegada ao destino em falta: o tempo real costuma parar pouco antes da última estação
--      (o comboio sai do feed). Fica gravada uma chegada estimada com o último atraso conhecido
--      (marcada como inferred = true), também para trás nos 90 dias que existem.
--   2. Gráficos: atraso de cada dia de um comboio (com a chegada ao destino) e pontualidade por dia.
--   3. train_live: o comboio em direto para a página web dos links partilhados.
-- Correr depois do 11_partilha.sql. Pode ser corrido mais do que uma vez.
--
-- Antes de correr, para ver quantos comboios de ontem ficaram sem chegada ao destino:
--   select count(*) filter (where o.station = l.station) com_destino, count(*) filter (where o.station <> l.station) sem_destino
--     from (select distinct on (train) train, station from rt_stop_events where service_date = lisbon_today() - 1 order by train, seq desc) o
--     join (select distinct on (t.train) t.train, st.station
--             from gtfs_trips t join gtfs_services_on(lisbon_today() - 1) s(service_id) on s.service_id = t.service_id
--             join gtfs_stop_times st on st.trip_id = t.trip_id
--            order by t.train, (t.agency = 'CP') desc, st.seq desc) l using (train);

-- ---------- 1. Chegada ao destino ----------

alter table rt_stop_events add column if not exists inferred boolean not null default false;

-- Para cada comboio do dia d que foi visto até perto do fim (≤ 30 min previstos antes do destino)
-- mas sem registo na estação de destino, grava a chegada com o último atraso conhecido.
create or replace function carril_fill_terminus(d date) returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  with obs as (
    select distinct on (e.train) e.train, e.station, coalesce(e.dep_delay, e.arr_delay) dl
      from rt_stop_events e
     where e.service_date = d and coalesce(e.dep_delay, e.arr_delay) is not null
     order by e.train, e.seq desc
  ), trip as (
    select distinct on (t.train) t.train, t.trip_id
      from gtfs_trips t join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
     where t.train in (select train from obs)
     order by t.train, (t.agency = 'CP') desc
  ), last as (
    select distinct on (st.trip_id) st.trip_id, st.seq, st.station, coalesce(st.arr, st.dep) t
      from gtfs_stop_times st
     where st.trip_id in (select trip_id from trip)
     order by st.trip_id, st.seq desc
  ), cand as (
    select o.train, o.dl, l.seq, l.station, l.t,
           (select coalesce(st.dep, st.arr) from gtfs_stop_times st
             where st.trip_id = tr.trip_id and st.station = o.station order by st.seq desc limit 1) obs_t,
           (select max(e.seq) from rt_stop_events e where e.service_date = d and e.train = o.train) max_seq
      from obs o join trip tr on tr.train = o.train join last l on l.trip_id = tr.trip_id
     where o.station <> l.station
       and not exists (select 1 from rt_stop_events e where e.service_date = d and e.train = o.train and e.station = l.station)
       and not exists (select 1 from rt_cancellations c where c.service_date = d and c.train = o.train)
  )
  insert into rt_stop_events (service_date, train, seq, station, arr_delay, arr_time, updated_at, inferred)
  select d, train, greatest(seq, max_seq + 1), station, dl,
         (d::timestamp + make_interval(secs => t + dl)) at time zone 'Europe/Lisbon', now(), true
    from cand
   where t is not null and obs_t is not null and t - obs_t between 0 and 1800
  on conflict do nothing;
  get diagnostics n = row_count;
  return n;
end $$;

revoke execute on function carril_fill_terminus(date) from public, anon, authenticated;

-- Todas as noites, antes dos resumos (04:30 e 04:45): ontem e anteontem.
select cron.unschedule(jobname) from cron.job where jobname = 'carril-chegadas';
select cron.schedule('carril-chegadas', '20 4 * * *',
  $$ select public.carril_fill_terminus(public.lisbon_today() - 1), public.carril_fill_terminus(public.lisbon_today() - 2) $$);

-- Para trás: os dias que ainda estão em rt_stop_events (até 90), e refaz os resumos desses dias.
do $$
declare d date; n int := 0;
begin
  for d in select distinct service_date from rt_stop_events where service_date < lisbon_today() order by 1 loop
    n := n + carril_fill_terminus(d);
    perform carril_summarize(d);
    perform stats_summarize(d);
  end loop;
  raise notice 'Chegadas ao destino acrescentadas: %', n;
end $$;

-- ---------- 2. Gráficos ----------

-- Cada dia de um comboio: chegada ao destino (fiabilidade) e paragens (pontualidade).
drop function if exists train_punctuality_days(int, int);
create function train_punctuality_days(p_train int, p_days int default 30)
returns table (service_date date, avg_delay int, stops int, max_delay int, final_delay int, cancelled boolean)
language sql stable as $$
  select r.service_date, s.avg_delay, coalesce(s.stops, 0)::int, s.max_delay,
         case when r.cancelled then null else r.final_delay end, r.cancelled
    from rt_train_days r
    left join stats_train_day s on s.service_date = r.service_date and s.train = r.train
   where r.train = p_train and r.service_date >= lisbon_today() - p_days and r.service_date < lisbon_today()
   order by r.service_date
$$;

-- Pontualidade da rede, dia a dia (aba "Pontualidade").
create or replace function punctuality_daily(p_days int default 30)
returns table (service_date date, departures int, on_time_pct numeric, avg_delay int)
language sql stable as $$
  select service_date, sum(stops)::int, round(100.0 * sum(on_time) / nullif(sum(stops), 0), 1),
         (sum(avg_delay::bigint * stops) / nullif(sum(stops), 0))::int
    from stats_train_day
   where service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by service_date order by service_date
$$;

-- ---------- 3. Comboio em direto (página dos links partilhados) ----------

-- Horário previsto + paragens já feitas com o atraso real. Só ontem, hoje e amanhã.
create or replace function train_live(p_train int, p_date date default null)
returns jsonb
language sql stable security definer set search_path = public as $$
  with d as (
    select coalesce(p_date, lisbon_today()) d
  ), ok as (
    select d from d where d between lisbon_today() - 1 and lisbon_today() + 1
  ), trip as (
    select t.trip_id, t.category, t.origin, t.destination
      from ok, gtfs_trips t join gtfs_services_on((select d from ok)) s(service_id) on s.service_id = t.service_id
     where t.train = p_train
     order by (t.agency = 'CP') desc limit 1
  ), ev as (
    select distinct on (e.station) e.station, e.seq, coalesce(e.arr_delay, e.dep_delay) arr_dl,
           coalesce(e.dep_delay, e.arr_delay) dep_dl, e.updated_at
      from ok, rt_stop_events e
     where e.service_date = ok.d and e.train = p_train and not e.inferred
     order by e.station, e.seq desc
  ), plan as (
    select st.seq, st.station, st.arr, st.dep from trip, gtfs_stop_times st where st.trip_id = trip.trip_id
    union all  -- comboios sem horário no GTFS (ex.: Celta): só as paragens vistas
    select ev.seq, ev.station, null, null from ev where not exists (select 1 from trip)
  ), stops as (
    select p.seq, coalesce(s.name, p.station) name, p.arr, p.dep, ev.arr_dl, ev.dep_dl, ev.station is not null passed
      from plan p left join ev on ev.station = p.station left join gtfs_stations s on s.station_id = p.station
  ), cur as (
    select coalesce(dep_dl, arr_dl) dl from stops where passed order by seq desc limit 1
  )
  select case when exists (select 1 from plan) then jsonb_build_object(
    'train', p_train,
    'date', (select d from ok),
    'cat', (select category from trip),
    'from', (select name from gtfs_stations where station_id = (select origin from trip)),
    'to', (select name from gtfs_stations where station_id = (select destination from trip)),
    'cancelled', exists (select 1 from rt_cancellations c, ok where c.service_date = ok.d and c.train = p_train),
    'delay', (select dl from cur),
    'updated', (select max(updated_at) from ev),
    'stops', (select jsonb_agg(jsonb_build_object(
                'name', name,
                'arr', extract(epoch from ((select d from ok)::timestamp + make_interval(secs => arr)) at time zone 'Europe/Lisbon')::bigint,
                'dep', extract(epoch from ((select d from ok)::timestamp + make_interval(secs => dep)) at time zone 'Europe/Lisbon')::bigint,
                'delay', case when passed then coalesce(dep_dl, arr_dl) end,
                'passed', passed) order by seq) from stops)
  ) end
$$;

grant execute on function train_punctuality_days(int, int), punctuality_daily(int), train_live(int, date)
  to anon, authenticated;

-- Verificação:
--   select count(*) from rt_stop_events where inferred;                 -- chegadas estimadas
--   select jobname, schedule from cron.job where jobname = 'carril-chegadas';
--   select train_live(521);
