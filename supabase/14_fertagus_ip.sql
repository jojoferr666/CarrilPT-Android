-- CarrilPT 1.14 — Fertagus pela Infraestruturas de Portugal (deixa de usar a LiveTagus)
--
-- A API da LiveTagus passou a ser só para o site deles (403 desde 5/12/2026) e o README pede que
-- não se use o servidor de produção. Os dados vêm, na origem, da IP; a CarrilPT vai lá diretamente:
--   1. De 2 em 2 minutos pede à IP o detalhe de cada comboio da Fertagus que está a circular
--      (os que estão no horário GTFS entre 5 min antes da partida e 15 min depois da chegada).
--   2. A IP só diz se o comboio já passou em cada estação (ComboioPassou), sem a hora. A hora de
--      passagem é a do primeiro pedido em que aparece como passada, menos 1 min (os pedidos são
--      de 2 em 2 minutos) — a mesma ideia da LiveTagus (licença MIT, github.com/simonsays16/livetagus).
--      Quando a IP escreve "Circula com atraso de N min." e isso é bem maior, vale esse número.
--   3. fertagus_live(): o que a app mostra (mesmo formato que a app já lia da LiveTagus). Comboios sem
--      dados da IP aparecem pelo horário e marcados como "sem tempo real" (Live = false).
-- Correr depois do 13_minimapa.sql. Pode ser corrido mais do que uma vez.

-- ---------- Recolha ----------

alter table rt_requests add column if not exists ref text;  -- 'ip': "comboio|dia"

-- Último estado de cada comboio da Fertagus, tal como a IP o deu.
create table if not exists ft_live (
  service_date date not null,
  train        int not null,
  situation    text,
  nodes        jsonb not null,           -- [{station, passed}]
  finished     boolean not null default false,
  updated      timestamptz not null default now(),
  primary key (service_date, train)
);
alter table ft_live enable row level security;   -- sem políticas: só pelas funções
revoke all on ft_live from anon, authenticated;

-- Pede à IP o detalhe dos comboios da Fertagus em circulação.
create or replace function carril_ft_request() returns int
language plpgsql security definer set search_path = public as $$
declare r record; n int := 0;
begin
  for r in
    with days as (select lisbon_today() as d union all select lisbon_today() - 1),
    t as (
      select days.d, tr.train, tr.dep, tr.arr
        from days cross join lateral gtfs_services_on(days.d) s(service_id)
        join gtfs_trips tr on tr.service_id = s.service_id
       where tr.agency = 'FT' and tr.dep is not null and tr.arr is not null
    )
    select distinct on (t.train) t.d, t.train from t
     where extract(epoch from now() - (t.d::timestamp at time zone 'Europe/Lisbon')) between t.dep - 300 and t.arr + 900
       and not exists (select 1 from ft_live f where f.service_date = t.d and f.train = t.train and f.finished)
       and not exists (select 1 from rt_cancellations c where c.service_date = t.d and c.train = t.train)
     order by t.train, t.d desc
  loop
    insert into rt_requests (id, kind, ref)
    select net.http_get(
      url := 'https://www.infraestruturasdeportugal.pt/negocios-e-servicos/horarios-ncombio/' || r.train || '/' || to_char(r.d, 'YYYY-MM-DD'),
      headers := jsonb_build_object(
        'Accept', 'application/json, text/javascript, */*; q=0.01',
        'X-Requested-With', 'XMLHttpRequest',
        'Referer', 'https://www.infraestruturasdeportugal.pt/negocios-e-servicos/horarios',
        'User-Agent', 'CarrilPT (+https://jojoferr666.github.io/CarrilPT-Android/)'),
      timeout_milliseconds := 20000), 'ip', r.train || '|' || r.d;
    n := n + 1;
  end loop;
  return n;
end $$;

-- Grava uma resposta da IP (comboio tr do dia d, recebida em seen).
create or replace function carril_ingest_ip(body jsonb, tr int, d date, seen timestamptz) returns void
language plpgsql security definer set search_path = public as $$
declare
  o jsonb;
  sit text;
  rep int;
  prev jsonb;
  obs text := to_char((seen - interval '60 seconds') at time zone 'Europe/Lisbon', 'HH24:MI');
begin
  o := case jsonb_typeof(body->'response') when 'object' then body->'response' when 'array' then body->'response'->0 end;
  if o is null or jsonb_typeof(o->'NodesPassagemComboio') is distinct from 'array' then return; end if;
  sit := o->>'SituacaoComboio';
  if coalesce(sit, '') ilike '%suprim%' then
    insert into rt_cancellations (service_date, train) values (d, tr) on conflict do nothing;
    return;
  end if;
  rep := (substring(sit from '(?i)atraso de ([0-9]+) ?min'))::int * 60;
  -- Estado do pedido anterior (só se for recente): só as estações que passaram desde então ganham hora.
  select f.nodes into prev from ft_live f
   where f.service_date = d and f.train = tr and f.updated > seen - interval '6 minutes';

  with n as (
    select (x.i - 1)::int seq, x.v,
           case carril_station_id(coalesce(x.v->>'NodeID', x.v->>'EstacaoID'))
             when '94_67033' then '94_60004' else carril_station_id(coalesce(x.v->>'NodeID', x.v->>'EstacaoID')) end station,
           lower(coalesce(x.v->>'ComboioPassou', '')) in ('true', '1', 's', 'sim') passed
      from jsonb_array_elements(o->'NodesPassagemComboio') with ordinality x(v, i)
  ), last as (select max(seq) seq from n where passed)
  insert into rt_stop_events (service_date, train, seq, station, arr_delay, dep_delay, arr_time, updated_at)
  select d, tr, n.seq, n.station, dl, dl, seen - interval '60 seconds', now()
    from n, last,
         lateral (select carril_hhmm_delay(n.v->>'HoraProgramada', obs) x) c,
         lateral (select greatest(0, case when rep > c.x + 350 then rep else c.x end) dl) z
   where n.passed and n.station is not null and c.x is not null
     and case
           when prev is null then n.seq = last.seq  -- sem estado anterior: só a última passada tem hora fiável
           else not exists (select 1 from jsonb_array_elements(prev) pn(e)
                             where pn.e->>'station' = n.station and (pn.e->>'passed')::boolean)
         end
  on conflict (service_date, train, seq) do nothing;

  insert into ft_live as f (service_date, train, situation, nodes, finished, updated)
  select d, tr, sit,
         jsonb_agg(jsonb_build_object('station', s, 'passed', p) order by i),
         coalesce(bool_and(p) filter (where i = (select count(*) from jsonb_array_elements(o->'NodesPassagemComboio'))), false),
         now()
    from (select x.i,
                 case carril_station_id(coalesce(x.v->>'NodeID', x.v->>'EstacaoID'))
                   when '94_67033' then '94_60004' else carril_station_id(coalesce(x.v->>'NodeID', x.v->>'EstacaoID')) end s,
                 lower(coalesce(x.v->>'ComboioPassou', '')) in ('true', '1', 's', 'sim') p
            from jsonb_array_elements(o->'NodesPassagemComboio') with ordinality x(v, i)) q
  having count(*) > 0
  on conflict (service_date, train) do update
     set situation = excluded.situation, nodes = excluded.nodes,
         finished = coalesce(excluded.finished, false), updated = now();
end $$;

-- Processamento a cada minuto: CP (GTFS-RT e comboios.live) como antes; Fertagus pela IP.
create or replace function carril_ingest() returns int
language plpgsql security definer set search_path = public as $$
declare
  k text;
  last_id bigint;
  body text;
  r record;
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

  -- Cada resposta da IP é de um comboio diferente: processa todas, pela ordem.
  for r in
    select q.id, q.ref, h.content, h.created, h.status_code
      from rt_requests q join net._http_response h on h.id = q.id
     where not q.done and q.kind = 'ip'
     order by q.id
  loop
    if r.status_code = 200 and r.ref ~ '^[0-9]+\|[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
      begin
        perform carril_ingest_ip(r.content::jsonb, split_part(r.ref, '|', 1)::int, split_part(r.ref, '|', 2)::date, r.created);
        n := n + 1;
      exception when others then
        raise warning 'carril_ingest ip %: %', r.ref, sqlerrm;
      end;
    end if;
    update rt_requests set done = true where id = r.id;
  end loop;

  delete from rt_requests where created < now() - interval '1 day';
  delete from ft_live where service_date < lisbon_today() - 1;
  return n;
end $$;

revoke execute on function carril_ft_request(), carril_ingest_ip(jsonb, int, date, timestamptz), carril_ingest()
  from public, anon, authenticated;

-- A LiveTagus sai; entra o pedido à IP de 2 em 2 minutos.
select cron.unschedule(jobname) from cron.job where jobname in ('carril-lt-pedido', 'carril-ft-pedido');
select cron.schedule('carril-ft-pedido', '*/2 * * * *', $$ select public.carril_ft_request() $$);

-- ---------- O que a app lê ----------

-- Comboios da Fertagus em circulação, no formato que a app já conhecia (por número):
-- NodesPassagemComboio com HoraProgramada, HoraPrevista (com o atraso) e ComboioPassou.
-- Sem dados da IP há menos de 10 min: Live = false e as passagens seguem o horário.
create or replace function fertagus_live() returns jsonb
language sql stable security definer set search_path = public as $$
  with days as (select lisbon_today() as d union all select lisbon_today() - 1),
  t as (
    select distinct on (tr.train) days.d, tr.train, tr.trip_id, tr.dep, tr.arr, tr.origin, tr.destination,
           extract(epoch from now() - (days.d::timestamp at time zone 'Europe/Lisbon'))::int now_sec
      from days cross join lateral gtfs_services_on(days.d) s(service_id)
      join gtfs_trips tr on tr.service_id = s.service_id
     where tr.agency = 'FT' and tr.dep is not null and tr.arr is not null
       and extract(epoch from now() - (days.d::timestamp at time zone 'Europe/Lisbon')) between tr.dep - 900 and tr.arr + 900
     order by tr.train, days.d desc
  ), live as (
    select f.* from ft_live f join t on t.train = f.train and t.d = f.service_date
     where f.updated > now() - interval '10 minutes'
  ), ev as (
    select e.train, e.station, e.seq, coalesce(e.dep_delay, e.arr_delay) dl, e.arr_time
      from rt_stop_events e join t on t.train = e.train and t.d = e.service_date
     where not e.inferred
  ), cur as (
    select distinct on (train) train, dl from ev order by train, seq desc
  )
  select coalesce(jsonb_object_agg(t.train::text, jsonb_build_object(
    'id-comboio', t.train::text,
    'DataHoraOrigem', to_char(t.d::timestamp + make_interval(secs => t.dep), 'DD/MM/YYYY HH24:MI'),
    'Origem', (select name from gtfs_stations where station_id = t.origin),
    'Destino', (select name from gtfs_stations where station_id = t.destination),
    'SituacaoComboio', case when exists (select 1 from rt_cancellations c where c.service_date = t.d and c.train = t.train)
                            then 'Suprimido' else (select situation from live where live.train = t.train) end,
    'Live', exists (select 1 from live where live.train = t.train),
    'NodesPassagemComboio', (
      select jsonb_agg(jsonb_build_object(
               'EstacaoID', case when st.station ~ '^[0-9]+_[0-9]+$'
                                 then split_part(st.station, '_', 1)::bigint * 100000 + split_part(st.station, '_', 2)::bigint end,
               'NomeEstacao', s.name,
               'HoraProgramada', to_char(time '00:00' + make_interval(secs => coalesce(st.dep, st.arr) % 86400), 'HH24:MI'),
               'HoraPrevista', case
                 when ev.arr_time is not null then to_char(ev.arr_time at time zone 'Europe/Lisbon', 'HH24:MI')
                 else to_char(time '00:00' + make_interval(secs => (coalesce(st.dep, st.arr) + coalesce(cur.dl, 0)) % 86400), 'HH24:MI') end,
               'ComboioPassou', case
                 when exists (select 1 from live where live.train = t.train) then
                   ev.station is not null or exists (
                     select 1 from live, jsonb_array_elements(live.nodes) x
                      where live.train = t.train and x->>'station' = st.station and (x->>'passed')::boolean)
                 else coalesce(st.dep, st.arr) <= t.now_sec end
             ) order by st.seq)
        from gtfs_stop_times st
        left join gtfs_stations s on s.station_id = st.station
        left join ev on ev.train = t.train and ev.station = st.station
        left join cur on cur.train = t.train
       where st.trip_id = t.trip_id)
  )), '{}'::jsonb)
  from t
$$;

grant execute on function fertagus_live() to anon, authenticated;

-- Verificação (alguns minutos depois de correr):
--   select h.status_code, count(*) from rt_requests q left join net._http_response h on h.id = q.id
--    where q.kind = 'ip' group by 1;                       -- devia dar quase tudo 200
--   select count(*) from ft_live where updated > now() - interval '10 minutes';
--   select jsonb_object_keys(fertagus_live()) limit 5;
