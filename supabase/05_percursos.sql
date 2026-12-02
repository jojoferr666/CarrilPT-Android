-- CarrilPT 1.9 — horário completo de um dia, para o planeador de viagens (Percurso)
-- Corre este ficheiro no SQL Editor do Supabase depois do 01 a 04. Pode ser corrido de novo.
--
-- A app descarrega o horário do dia uma vez e calcula as viagens no telemóvel: inverter o
-- sentido, mudar a ordem ou os filtros não volta a pedir nada ao Supabase.
-- Uma linha por comboio, com as paragens num só campo: [código, nome, chegada, partida, linha].
-- As horas são segundos desde a meia-noite do dia de serviço (podem passar de 86400).

create or replace function day_timetable(d date default lisbon_today())
returns table (trip_id text, train int, category text, agency text, headsign text, stops jsonb)
language sql stable as $$
  select t.trip_id, t.train, t.category, t.agency, t.headsign,
         jsonb_agg(jsonb_build_array(s.code, s.name, st.arr, st.dep, st.platform) order by st.seq)
    from gtfs_trips t
    join gtfs_services_on(d) sv(service_id) on sv.service_id = t.service_id
    join gtfs_stop_times st on st.trip_id = t.trip_id
    join gtfs_stations s on s.station_id = st.station
   group by t.trip_id, t.train, t.category, t.agency, t.headsign
   order by t.trip_id   -- ordem fixa: a app pede em páginas de 1000
$$;

revoke execute on function day_timetable(date) from public;
grant execute on function day_timetable(date) to anon, authenticated;
