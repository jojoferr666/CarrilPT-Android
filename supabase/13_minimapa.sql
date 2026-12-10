-- CarrilPT 1.14 — Minimapa na página dos links partilhados
-- Acrescenta ao train_live as coordenadas das estações e o traçado da linha (do GTFS).
-- A posição do comboio na página é estimada pelo horário com o atraso conhecido
-- (ou, numa viagem partilhada, é a que a app do viajante enviou). Correr depois do 12.

-- Horário previsto + paragens já feitas com o atraso real. Só ontem, hoje e amanhã.
create or replace function train_live(p_train int, p_date date default null)
returns jsonb
language sql stable security definer set search_path = public as $$
  with d as (
    select coalesce(p_date, lisbon_today()) d
  ), ok as (
    select d from d where d between lisbon_today() - 1 and lisbon_today() + 1
  ), trip as (
    select t.trip_id, t.category, t.origin, t.destination, t.shape_id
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
    select p.seq, coalesce(s.name, p.station) name, s.lat, s.lon, p.arr, p.dep, ev.arr_dl, ev.dep_dl, ev.station is not null passed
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
    'shape', (select polyline from gtfs_shapes where shape_id = (select shape_id from trip)),
    'stops', (select jsonb_agg(jsonb_build_object(
                'name', name, 'lat', round(lat::numeric, 5), 'lon', round(lon::numeric, 5),
                'arr', extract(epoch from ((select d from ok)::timestamp + make_interval(secs => arr)) at time zone 'Europe/Lisbon')::bigint,
                'dep', extract(epoch from ((select d from ok)::timestamp + make_interval(secs => dep)) at time zone 'Europe/Lisbon')::bigint,
                'delay', case when passed then coalesce(dep_dl, arr_dl) end,
                'passed', passed) order by seq) from stops)
  ) end
$$;

grant execute on function train_live(int, date) to anon, authenticated;

-- Verificação: select train_live(521) -> 'shape' e 'lat'/'lon' em cada paragem.
