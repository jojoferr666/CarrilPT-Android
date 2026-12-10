-- CarrilPT 1.14 — Pontualidade
--   1. Regra única de atrasos (a horas 0–5 min, moderado 6–15, elevado 16–30, severo > 30).
--   2. Resumos noturnos por comboio, estação e hora (tabelas pequenas, a app lê só estas).
--   3. Métricas para a aba "Pontualidade", o cartão do comboio e a estação.
--   4. Probabilidade de chegar a horas e de fazer um transbordo.
-- Correr depois do 08_correcoes.sql. Pode ser corrido mais do que uma vez.

-- ---------- 1. Regra única ----------

-- Categoria de um atraso em segundos, pelos minutos que a app mostra (+N min = segundos / 60):
-- 0 = a horas (0–5), 1 = moderado (6–15), 2 = elevado (16–30), 3 = severo (> 30).
create or replace function carril_delay_level(sec int) returns int
language sql immutable as $$
  select case when sec is null then null
              when sec / 60 <= 5 then 0
              when sec / 60 <= 15 then 1
              when sec / 60 <= 30 then 2
              else 3 end
$$;

-- As funções de fiabilidade que já existiam passam a contar "a horas" até 5 min mostrados
-- (antes: até 300 s exatos). Reescreve cada uma a partir da definição atual.
do $$
declare f text; def text;
begin
  foreach f in array array[
    'train_reliability(integer,integer)', 'reliability_overview(integer)', 'worst_trains(integer,integer)',
    'reliability_by_route(integer)', 'route_trains(text,text,integer)',
    'train_weekdays(integer,integer)', 'route_weekdays(text,text,integer)'
  ] loop
    def := regexp_replace(pg_get_functiondef(f::regprocedure), 'final_delay, 0\) <= 300', 'final_delay, 0) < 360', 'g');
    execute def;
  end loop;
end $$;

-- ---------- 2. Resumos noturnos ----------

create table if not exists stats_train_day (
  service_date date not null,
  train        int  not null,
  category     text,
  stops        int  not null,          -- paragens observadas (atraso à partida; à chegada na última)
  on_time      int  not null,
  moderate     int  not null,
  high         int  not null,          -- elevado
  severe       int  not null,
  avg_delay    int,                    -- segundos (atrasos negativos contam como 0)
  max_delay    int,
  primary key (service_date, train)
);
create index if not exists stats_train_day_train on stats_train_day (train, service_date);

create table if not exists stats_station_day (
  service_date date not null,
  station      text not null,          -- "94_39008"
  departures   int  not null,
  on_time      int  not null,
  moderate     int  not null,
  high         int  not null,
  severe       int  not null,
  avg_delay    int,
  max_delay    int,
  primary key (service_date, station)
);
create index if not exists stats_station_day_station on stats_station_day (station, service_date);

create table if not exists stats_hour_day (
  service_date date not null,
  hour         int  not null,          -- hora prevista (Lisboa)
  category     text not null,
  departures   int  not null,
  on_time      int  not null,
  sum_delay    bigint not null,
  primary key (service_date, hour, category)
);

do $$
declare t text;
begin
  foreach t in array array['stats_train_day', 'stats_station_day', 'stats_hour_day'] loop
    execute format('alter table %I enable row level security', t);
    execute format('drop policy if exists "leitura publica" on %I', t);
    execute format('create policy "leitura publica" on %I for select to anon, authenticated using (true)', t);
    execute format('grant select on %I to anon, authenticated', t);
  end loop;
end $$;

-- Resume um dia (rt_stop_events → três tabelas pequenas).
create or replace function stats_summarize(d date) returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  delete from stats_train_day where service_date = d;
  delete from stats_station_day where service_date = d;
  delete from stats_hour_day where service_date = d;

  drop table if exists pg_temp.stats_ev;
  create temp table stats_ev as
    select e.train, e.station,
           greatest(coalesce(e.dep_delay, e.arr_delay), 0) dl,
           carril_delay_level(coalesce(e.dep_delay, e.arr_delay)) lvl,
           extract(hour from ((coalesce(e.dep_time, e.arr_time)
                               - make_interval(secs => coalesce(e.dep_delay, e.arr_delay)))
                              at time zone 'Europe/Lisbon'))::int hr,
           coalesce(r.category, carril_train_category(e.train, d), '?') cat
      from rt_stop_events e
      left join rt_train_days r on r.service_date = d and r.train = e.train
     where e.service_date = d and coalesce(e.dep_delay, e.arr_delay) is not null;

  insert into stats_train_day
  select d, train, max(cat), count(*), count(*) filter (where lvl = 0), count(*) filter (where lvl = 1),
         count(*) filter (where lvl = 2), count(*) filter (where lvl = 3), avg(dl)::int, max(dl)
    from stats_ev group by train;
  get diagnostics n = row_count;

  insert into stats_station_day
  select d, station, count(*), count(*) filter (where lvl = 0), count(*) filter (where lvl = 1),
         count(*) filter (where lvl = 2), count(*) filter (where lvl = 3), avg(dl)::int, max(dl)
    from stats_ev group by station;

  insert into stats_hour_day
  select d, hr, cat, count(*), count(*) filter (where lvl = 0), sum(dl)
    from stats_ev where hr is not null group by hr, cat;

  drop table pg_temp.stats_ev;
  return n;
end $$;

-- Ontem e anteontem (comboios que passam a meia-noite). Os resumos ficam ~13 meses.
create or replace function stats_nightly() returns void
language plpgsql security definer set search_path = public as $$
begin
  perform stats_summarize(lisbon_today() - 1);
  perform stats_summarize(lisbon_today() - 2);
  delete from stats_train_day where service_date < lisbon_today() - 400;
  delete from stats_station_day where service_date < lisbon_today() - 400;
  delete from stats_hour_day where service_date < lisbon_today() - 400;
end $$;

select cron.unschedule(jobname) from cron.job where jobname = 'carril-pontualidade';
-- Depois do resumo diário (carril-resumo-diario, 04:30 UTC), que preenche rt_train_days.
select cron.schedule('carril-pontualidade', '45 4 * * *', $$ select public.stats_nightly() $$);

-- Preencher já com os dias que ainda estão em rt_stop_events (até 90).
do $$
declare d date;
begin
  for d in select distinct service_date from rt_stop_events where service_date < lisbon_today() order by 1 loop
    perform stats_summarize(d);
  end loop;
end $$;

-- ---------- 3. Métricas (usadas pela app) ----------

-- Por tipo de serviço: paragens, % a horas, atraso médio e % com atraso elevado ou severo.
create or replace function punctuality_by_service(p_days int default 30)
returns table (category text, trains int, departures int, on_time_pct numeric, avg_delay int, high_pct numeric)
language sql stable as $$
  select category, count(distinct train)::int, sum(stops)::int,
         round(100.0 * sum(on_time) / nullif(sum(stops), 0), 1),
         (sum(avg_delay::bigint * stops) / nullif(sum(stops), 0))::int,
         round(100.0 * (sum(high) + sum(severe)) / nullif(sum(stops), 0), 1)
    from stats_train_day
   where service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by category
   order by 4 desc nulls last
$$;

-- Tendência: últimos 7 (e 30) dias contra os 7 (e 30) anteriores.
create or replace function punctuality_trend()
returns table (window_days int, cur_pct numeric, cur_avg int, prev_pct numeric, prev_avg int)
language sql stable as $$
  select w,
         round(100.0 * sum(on_time) filter (where service_date >= lisbon_today() - w)
               / nullif(sum(stops) filter (where service_date >= lisbon_today() - w), 0), 1),
         (sum(avg_delay::bigint * stops) filter (where service_date >= lisbon_today() - w)
          / nullif(sum(stops) filter (where service_date >= lisbon_today() - w), 0))::int,
         round(100.0 * sum(on_time) filter (where service_date < lisbon_today() - w)
               / nullif(sum(stops) filter (where service_date < lisbon_today() - w), 0), 1),
         (sum(avg_delay::bigint * stops) filter (where service_date < lisbon_today() - w)
          / nullif(sum(stops) filter (where service_date < lisbon_today() - w), 0))::int
    from unnest(array[7, 30]) w
    join stats_train_day on service_date >= lisbon_today() - 2 * w and service_date < lisbon_today()
   group by w order by w
$$;

-- Por hora prevista.
create or replace function punctuality_by_hour(p_days int default 30)
returns table (hour int, departures int, on_time_pct numeric, avg_delay int)
language sql stable as $$
  select hour, sum(departures)::int, round(100.0 * sum(on_time) / nullif(sum(departures), 0), 1),
         (sum(sum_delay) / nullif(sum(departures), 0))::int
    from stats_hour_day
   where service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by hour order by hour
$$;

-- Por dia da semana (feriados contam como domingo).
create or replace function punctuality_by_weekday(p_days int default 30)
returns table (dow int, days int, departures int, on_time_pct numeric, avg_delay int)
language sql stable as $$
  select carril_weekday(service_date), count(distinct service_date)::int, sum(stops)::int,
         round(100.0 * sum(on_time) / nullif(sum(stops), 0), 1),
         (sum(avg_delay::bigint * stops) / nullif(sum(stops), 0))::int
    from stats_train_day
   where service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by 1 order by 1
$$;

-- Estações com pior pontualidade (mínimo de p_min partidas no período).
create or replace function station_ranking(p_days int default 7, p_min int default 30, p_limit int default 15)
returns table (code text, name text, departures int, on_time_pct numeric, avg_delay int, max_delay int)
language sql stable as $$
  select replace(d.station, '_', '-'), coalesce(max(s.name), d.station), sum(d.departures)::int,
         round(100.0 * sum(d.on_time) / nullif(sum(d.departures), 0), 1),
         (sum(d.avg_delay::bigint * d.departures) / nullif(sum(d.departures), 0))::int,
         max(d.max_delay)
    from stats_station_day d left join gtfs_stations s on s.station_id = d.station
   where d.service_date >= lisbon_today() - p_days and d.service_date < lisbon_today()
   group by d.station having sum(d.departures) >= p_min
   order by 4 nulls last, 3 desc limit p_limit
$$;

-- Pontualidade de uma estação (código "94-39008").
create or replace function station_punctuality(p_code text, p_days int default 7)
returns table (departures int, on_time int, moderate int, high int, severe int, avg_delay int, max_delay int)
language sql stable as $$
  select sum(departures)::int, sum(on_time)::int, sum(moderate)::int, sum(high)::int, sum(severe)::int,
         (sum(avg_delay::bigint * departures) / nullif(sum(departures), 0))::int, max(max_delay)
    from stats_station_day
   where station = replace(p_code, '-', '_')
     and service_date >= lisbon_today() - p_days and service_date < lisbon_today()
$$;

-- Pontualidade de um comboio: resumo (a mediana vem das paragens em bruto, até 90 dias).
create or replace function train_punctuality(p_train int, p_days int default 30)
returns table (trips int, stops int, on_time int, moderate int, high int, severe int,
               avg_delay int, median_delay int, max_delay int, cancelled_days int)
language sql stable as $$
  select count(*)::int, coalesce(sum(t.stops), 0)::int, coalesce(sum(t.on_time), 0)::int,
         coalesce(sum(t.moderate), 0)::int, coalesce(sum(t.high), 0)::int, coalesce(sum(t.severe), 0)::int,
         (sum(t.avg_delay::bigint * t.stops) / nullif(sum(t.stops), 0))::int,
         (select (percentile_cont(0.5) within group (order by greatest(coalesce(e.dep_delay, e.arr_delay), 0)))::int
            from rt_stop_events e
           where e.train = p_train and e.service_date >= lisbon_today() - least(p_days, 90)
             and e.service_date < lisbon_today() and coalesce(e.dep_delay, e.arr_delay) is not null),
         max(t.max_delay),
         (select count(*)::int from rt_cancellations c
           where c.train = p_train and c.service_date >= lisbon_today() - p_days and c.service_date < lisbon_today())
    from stats_train_day t
   where t.train = p_train and t.service_date >= lisbon_today() - p_days and t.service_date < lisbon_today()
$$;

-- Atraso médio por dia de um comboio (gráfico de barras).
create or replace function train_punctuality_days(p_train int, p_days int default 30)
returns table (service_date date, avg_delay int, stops int)
language sql stable as $$
  select service_date, avg_delay, stops from stats_train_day
   where train = p_train and service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   order by service_date
$$;

-- ---------- 4. Probabilidades ----------

-- Chegar a horas a uma estação (até 5 min mostrados), nos últimos p_days dias.
create or replace function arrival_odds(p_train int, p_code text, p_days int default 90)
returns table (days_observed int, days_on_time int, days_cancelled int, avg_delay int)
language sql stable as $$
  with ev as (
    select service_date, max(coalesce(arr_delay, dep_delay)) dl
      from rt_stop_events
     where train = p_train and station = replace(p_code, '-', '_')
       and service_date >= lisbon_today() - least(p_days, 90) and service_date < lisbon_today()
       and coalesce(arr_delay, dep_delay) is not null
     group by service_date
  )
  select (select count(*) from ev)::int,
         (select count(*) from ev where carril_delay_level(dl) = 0)::int,
         (select count(*) from rt_cancellations c
           where c.train = p_train and c.service_date >= lisbon_today() - least(p_days, 90)
             and c.service_date < lisbon_today()
             and c.service_date not in (select service_date from ev))::int,
         (select avg(greatest(dl, 0))::int from ev)
$$;

-- Fazer o transbordo do comboio A para o B numa estação: em cada dia com dados dos dois,
-- folga real = folga prevista + atraso de partida do B − atraso de chegada do A.
create or replace function transfer_odds(p_train_a int, p_train_b int, p_code text,
                                         p_planned_min int, p_min_transfer int, p_days int default 90)
returns table (days_observed int, days_ok int, days_cancelled int)
language sql stable as $$
  with a as (
    select service_date, max(coalesce(arr_delay, dep_delay)) dl from rt_stop_events
     where train = p_train_a and station = replace(p_code, '-', '_')
       and service_date >= lisbon_today() - least(p_days, 90) and service_date < lisbon_today()
     group by service_date
  ), b as (
    select service_date, max(coalesce(dep_delay, arr_delay)) dl from rt_stop_events
     where train = p_train_b and station = replace(p_code, '-', '_')
       and service_date >= lisbon_today() - least(p_days, 90) and service_date < lisbon_today()
     group by service_date
  ), j as (
    select a.service_date, p_planned_min * 60 + greatest(coalesce(b.dl, 0), 0) - greatest(coalesce(a.dl, 0), 0) slack
      from a join b using (service_date)
  )
  select (select count(*) from j)::int,
         (select count(*) from j where slack >= p_min_transfer * 60)::int,
         (select count(distinct c.service_date) from rt_cancellations c
           where c.train in (p_train_a, p_train_b)
             and c.service_date >= lisbon_today() - least(p_days, 90) and c.service_date < lisbon_today())::int
$$;

grant execute on function carril_delay_level(int), punctuality_by_service(int), punctuality_trend(),
  punctuality_by_hour(int), punctuality_by_weekday(int), station_ranking(int, int, int),
  station_punctuality(text, int), train_punctuality(int, int), train_punctuality_days(int, int),
  arrival_odds(int, text, int), transfer_odds(int, int, text, int, int, int)
  to anon, authenticated;
