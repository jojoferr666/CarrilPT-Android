-- =====================================================================
-- CarrilPT 1.10 — limpeza, Fertagus, Celta, fiabilidade por dia da semana e contribuidores
-- Corre este ficheiro no SQL Editor do Supabase depois do 01 a 05. Pode ser corrido de novo.
--
--   1. Registo do cron (cron.job_run_details) guardado só 7 dias. As tarefas continuam iguais.
--   2. Tempo real em bruto (rt_stop_events) guardado 90 dias (o resumo diário fica para sempre).
--   3. Comboios que não estão no horário GTFS da CP (Celta e outros internacionais): o atraso em
--      cada estação vem da lista do comboios.live que o Supabase JÁ pede a cada minuto.
--   4. Fertagus: o Supabase pede o LiveTagus de 2 em 2 minutos e guarda o atraso em cada estação.
--   5. O resumo noturno passa a incluir a Fertagus (FT) e os internacionais (IN).
--   6. Fiabilidade por dia da semana (feriados nacionais contam como domingo).
--   7. Contribuidores: cada um só altera o que publicou; limites de tamanho.
-- =====================================================================

-- ---------- Comboios fora do GTFS (Celta…): categoria e percurso vistos em tempo real ----------

create table if not exists rt_extra_trains (
  service_date date not null,
  train        int  not null,
  category     text,
  origin       text,
  destination  text,
  primary key (service_date, train)
);
alter table rt_extra_trains enable row level security;
drop policy if exists "leitura publica" on rt_extra_trains;
create policy "leitura publica" on rt_extra_trains for select to anon, authenticated using (true);
grant select on rt_extra_trains to anon, authenticated;

-- Código de estação do comboios.live / IP ("94-2006", "94_02006", 9402006) → id do GTFS ("94_2006", sem zeros à esquerda).
create or replace function carril_station_id(raw text) returns text
language sql immutable as $$
  select case
    when raw ~ '^[0-9]+[-_][0-9]+$' then
      split_part(translate(raw, '-', '_'), '_', 1) || '_' || (split_part(translate(raw, '-', '_'), '_', 2)::bigint)::text
    when raw ~ '^[0-9]{6,}$' then
      (raw::bigint / 100000)::text || '_' || (raw::bigint % 100000)::text
  end
$$;

-- Data de serviço do comboios.live ("2026-12-03", "20261203", "03-12-2026").
create or replace function carril_run_date(raw text) returns date
language sql stable as $$
  select case
    when raw ~ '^[0-9]{4}-?[0-9]{2}-?[0-9]{2}' then to_date(left(replace(raw, '-', ''), 8), 'YYYYMMDD')
    when raw ~ '^[0-9]{2}[-/.][0-9]{2}[-/.][0-9]{4}' then to_date(left(translate(raw, '/.', '--'), 10), 'DD-MM-YYYY')
    else lisbon_today()
  end
$$;

-- Categoria a partir do serviço do comboios.live (as mesmas regras da app).
create or replace function carril_category(service text) returns text
language sql immutable as $$
  select case
    when s like '%ALFA%' or s = 'AP' then 'AP'
    when s like '%INTERCIDADE%' or s = 'IC' then 'IC'
    when s like '%INTERNACIONAL%' or s like '%CELTA%' or s = 'IN' then 'IN'
    when s like '%INTERREGIONAL%' or s = 'IR' then 'IR'
    when s like '%REGIONAL%' or s = 'R' then 'R'
    when s like '%URB%' or s like '%SUBUR%' or s = 'U' then 'U'
    when s like '%ESPECIAL%' or s like '%HIST%' or s like '%TURIST%' then 'E'
  end
  from (select upper(coalesce(service, '')) s) x
$$;

-- Suprimidos (como antes) + atraso por estação dos comboios que não estão no GTFS da CP.
create or replace function carril_ingest_live(feed jsonb) returns void
language plpgsql security definer set search_path = public as $$
declare
  arr jsonb;
  veh jsonb;
  d date;
  tr int;
  st text;
  dl int;
  s int;
  stat text;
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

  for veh in
    select x from jsonb_array_elements(arr) x
     where coalesce(upper(x->>'agencyId'), 'CP') = 'CP'
       and (x->>'trainNumber') ~ '^[0-9]+$'
       and upper(coalesce(x->>'status', '')) in ('AT_ORIGIN', 'AT_STATION', 'IN_TRANSIT', 'NEAR_NEXT', 'COMPLETED')
       and carril_station_id(x->>'lastStation') is not null
       and (x->>'delay') ~ '^-?[0-9]+$'
  loop
    tr := (veh->>'trainNumber')::int;
    -- Os comboios do GTFS já ficam gravados pelo feed GTFS-RT; aqui só os que lá faltam.
    continue when exists (select 1 from gtfs_trips t where t.train = tr and t.agency = 'CP');
    d := carril_run_date(veh->>'runDate');
    st := carril_station_id(veh->>'lastStation');
    dl := (veh->>'delay')::int;
    stat := upper(veh->>'status');

    insert into rt_extra_trains as x (service_date, train, category, origin, destination)
    values (d, tr,
            carril_category(coalesce(veh->'service'->>'designation', veh->'service'->>'code')),
            carril_station_id(veh->'origin'->>'code'),
            carril_station_id(veh->'destination'->>'code'))
    on conflict (service_date, train) do update
       set category = coalesce(excluded.category, x.category),
           origin = coalesce(excluded.origin, x.origin),
           destination = coalesce(excluded.destination, x.destination);

    select e.seq into s from rt_stop_events e where e.service_date = d and e.train = tr and e.station = st;
    if s is null then
      select coalesce(max(e.seq), -1) + 1 into s from rt_stop_events e where e.service_date = d and e.train = tr;
      insert into rt_stop_events (service_date, train, seq, station, arr_delay, dep_delay, arr_time, dep_time)
      values (d, tr, s, st, dl, dl, now(), now())
      on conflict do nothing;
    elsif stat in ('AT_ORIGIN', 'AT_STATION') then
      -- Enquanto está parado na estação, o atraso à partida é o mais recente.
      update rt_stop_events set dep_delay = dl, dep_time = now(), updated_at = now()
       where service_date = d and train = tr and seq = s and dep_delay is distinct from dl;
    end if;
  end loop;
end $$;

-- ---------- Fertagus pelo LiveTagus ----------

-- Atraso em segundos entre duas horas "HH:MM" (passa a meia-noite); null se o formato não servir.
create or replace function carril_hhmm_delay(sched text, actual text) returns int
language sql immutable as $$
  select case when coalesce(sched, '') ~ '^([01][0-9]|2[0-3]):[0-5][0-9]' and coalesce(actual, '') ~ '^([01][0-9]|2[0-3]):[0-5][0-9]' then
    ((extract(epoch from left(actual, 5)::time) - extract(epoch from left(sched, 5)::time))::int + 43200 + 86400) % 86400 - 43200
  end
$$;

create or replace function carril_ingest_ft(feed jsonb) returns void
language plpgsql security definer set search_path = public as $$
declare
  o jsonb;
  tr int;
  d date;
  raw text;
begin
  for o in
    select value from jsonb_each(case when jsonb_typeof(feed) = 'object' then feed else '{}'::jsonb end)
     where jsonb_typeof(value) = 'object' and value ? 'id-comboio'
    union all
    select value from jsonb_each(case when jsonb_typeof(feed->'extratrains') = 'object' then feed->'extratrains' else '{}'::jsonb end)
     where jsonb_typeof(value) = 'object' and value ? 'id-comboio'
  loop
    continue when (o->>'id-comboio') !~ '^[0-9]+$';
    tr := (o->>'id-comboio')::int;
    -- shortcut: se um número da Fertagus coincidir com um da CP, esse comboio fica de fora (não mistura dados).
    continue when exists (select 1 from gtfs_trips t where t.train = tr and t.agency = 'CP');
    raw := o->>'DataHoraOrigem';   -- "01/12/2026 00:03"
    d := case when raw ~ '^[0-9]{2}/[0-9]{2}/[0-9]{4}' then to_date(left(raw, 10), 'DD/MM/YYYY')
              when extract(hour from now() at time zone 'Europe/Lisbon') < 5 then lisbon_today() - 1
              else lisbon_today() end;

    if coalesce(o->>'SituacaoComboio', '') ilike '%suprim%' then
      insert into rt_cancellations (service_date, train) values (d, tr) on conflict do nothing;
      continue;
    end if;

    insert into rt_stop_events as e (service_date, train, seq, station, arr_delay, dep_delay, updated_at)
    select d, tr, (n.i - 1)::int,
           case carril_station_id(n.v->>'EstacaoID') when '94_67033' then '94_60004' else carril_station_id(n.v->>'EstacaoID') end,
           carril_hhmm_delay(n.v->>'HoraProgramada', n.v->>'HoraPrevista'),
           carril_hhmm_delay(n.v->>'HoraProgramada', n.v->>'HoraPrevista'), now()
      from jsonb_array_elements(case when jsonb_typeof(o->'NodesPassagemComboio') = 'array'
                                     then o->'NodesPassagemComboio' else '[]'::jsonb end) with ordinality n(v, i)
     where lower(coalesce(n.v->>'ComboioPassou', '')) in ('true', '1', 's', 'sim')
       and carril_hhmm_delay(n.v->>'HoraProgramada', n.v->>'HoraPrevista') is not null
       and carril_station_id(n.v->>'EstacaoID') is not null
    on conflict (service_date, train, seq) do update
       set arr_delay = excluded.arr_delay, dep_delay = excluded.dep_delay, updated_at = now()
     where (e.arr_delay, e.dep_delay) is distinct from (excluded.arr_delay, excluded.dep_delay);
  end loop;
end $$;

-- Processa a resposta mais recente de cada fonte ('tu' GTFS-RT, 'cl' comboios.live, 'lt' LiveTagus).
create or replace function carril_ingest() returns int
language plpgsql security definer set search_path = public as $$
declare
  k text;
  last_id bigint;
  body text;
  n int := 0;
begin
  foreach k in array array['tu', 'cl', 'lt'] loop
    last_id := null;
    select q.id, h.content into last_id, body
      from rt_requests q join net._http_response h on h.id = q.id
     where not q.done and q.kind = k and h.status_code = 200
     order by q.id desc limit 1;
    if last_id is not null then
      begin
        if k = 'tu' then perform carril_ingest_feed(body::jsonb);
        elsif k = 'cl' then perform carril_ingest_live(body::jsonb);
        else perform carril_ingest_ft(body::jsonb);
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

-- ---------- Resumo noturno: CP, Fertagus e internacionais ----------

-- Categoria de um comboio num dia: GTFS da CP → visto em tempo real (Celta…) → Fertagus.
create or replace function carril_train_category(p_train int, d date) returns text
language sql stable set search_path = public as $$
  select coalesce(
    (select t.category from gtfs_trips t where t.train = p_train and t.agency = 'CP' limit 1),
    (select x.category from rt_extra_trains x where x.service_date = d and x.train = p_train),
    (select 'FT' from gtfs_trips t where t.train = p_train and t.agency = 'FT' limit 1))
$$;

create or replace function carril_summarize(d date) returns int
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  delete from rt_train_days where service_date = d;
  insert into rt_train_days (service_date, train, category, stops_observed, stops_planned,
                             final_delay, max_delay, avg_delay, completed, cancelled)
  select d, ev.train, carril_train_category(ev.train, d), ev.n, pl.n_stops,
         ev.final_delay, ev.max_delay, ev.avg_delay,
         case when pl.n_stops is null then null else ev.max_seq + 1 >= pl.n_stops end,
         false
    from (
      select e.train, count(*)::int n, max(e.seq) max_seq,
             (array_agg(coalesce(e.arr_delay, e.dep_delay) order by e.seq desc))[1] final_delay,
             max(greatest(coalesce(e.arr_delay, 0), coalesce(e.dep_delay, 0)))::int max_delay,
             avg(coalesce(e.arr_delay, e.dep_delay))::int avg_delay
        from rt_stop_events e where e.service_date = d group by e.train
    ) ev
    left join lateral (
      select t.n_stops from gtfs_trips t join gtfs_services_on(d) s(service_id) on s.service_id = t.service_id
       where t.train = ev.train order by (t.agency = 'CP') desc limit 1
    ) pl on true;
  insert into rt_train_days (service_date, train, category, cancelled)
  select c.service_date, c.train, carril_train_category(c.train, d), true
    from rt_cancellations c where c.service_date = d
  on conflict (service_date, train) do update set cancelled = true;
  get diagnostics n = row_count;
  -- Os eventos em bruto ficam 90 dias (o resumo diário fica para sempre).
  delete from rt_stop_events where service_date < lisbon_today() - 90;
  delete from rt_cancellations where service_date < lisbon_today() - 400;
  return n;
end $$;

-- Atraso médio de um comboio em cada estação (últimos p_days dias, máx. 90).
create or replace function train_station_delays(p_train int, p_days int default 30)
returns table (seq int, code text, name text, samples int, avg_delay int, p90_delay int)
language sql stable as $$
  select e.seq, replace(e.station, '_', '-'), coalesce(s.name, e.station), count(*)::int,
         avg(coalesce(e.arr_delay, e.dep_delay))::int,
         (percentile_cont(0.9) within group (order by coalesce(e.arr_delay, e.dep_delay)))::int
    from rt_stop_events e left join gtfs_stations s on s.station_id = e.station
   where e.train = p_train and e.service_date >= lisbon_today() - least(p_days, 90)
   group by e.seq, e.station, s.name
   order by e.seq
$$;

-- Origem e destino de cada comboio: horário GTFS (CP primeiro, depois Fertagus) ou, para os
-- que não estão no GTFS, o que o tempo real mostrou.
create or replace function carril_train_routes()
returns table (train int, origin text, destination text, category text)
language sql stable as $$
  select distinct on (u.train) u.train, u.origin, u.destination, u.category
    from (
      select t.train, t.origin, t.destination,
             case when t.agency = 'FT' then 'FT' else t.category end category,
             case when t.agency = 'CP' then 0 else 1 end pri, t.n_stops, null::date sd
        from gtfs_trips t
      union all
      select x.train, x.origin, x.destination, x.category, 2, 0, x.service_date
        from rt_extra_trains x where x.origin is not null and x.destination is not null
    ) u
   order by u.train, u.pri, u.n_stops desc, u.sd desc nulls last
$$;

create or replace function reliability_by_route(p_days int default 30)
returns table (a text, a_name text, b text, b_name text, categories text[], trains int, runs int,
               cancelled int, on_time_pct numeric, avg_final_delay int, p90_final_delay int)
language sql stable as $$
  with tr as (select * from carril_train_routes()),
  d as (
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

create or replace function route_trains(p_a text, p_b text, p_days int default 30)
returns table (train int, category text, origin_name text, destination_name text, runs int, cancelled int,
               on_time_pct numeric, avg_final_delay int)
language sql stable as $$
  with tr as (select * from carril_train_routes())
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

-- ---------- Fiabilidade por dia da semana ----------

-- Feriados nacionais (fixos + Sexta-feira Santa, Páscoa e Corpo de Deus).
create or replace function pt_is_holiday(d date) returns boolean
language plpgsql immutable as $$
declare
  y int := extract(year from d);
  a int; b int; c int; dd int; e int; f int; g int; h int; i int; k int; l int; m int;
  easter date;
begin
  if to_char(d, 'MM-DD') in ('01-01', '04-25', '05-01', '06-10', '08-15', '10-05', '11-01', '12-01', '12-08', '12-25') then
    return true;
  end if;
  -- Páscoa (algoritmo gregoriano anónimo).
  a := y % 19; b := y / 100; c := y % 100; dd := b / 4; e := b % 4;
  f := (b + 8) / 25; g := (b - f + 1) / 3; h := (19 * a + b - dd - g + 15) % 30;
  i := c / 4; k := c % 4; l := (32 + 2 * e + 2 * i - h - k) % 7; m := (a + 11 * h + 22 * l) / 451;
  easter := make_date(y, (h + l - 7 * m + 114) / 31, ((h + l - 7 * m + 114) % 31) + 1);
  return d in (easter - 2, easter, easter + 60);
end $$;

-- 1 = segunda … 7 = domingo; feriados contam como domingo.
create or replace function carril_weekday(d date) returns int
language sql immutable as $$
  select case when pt_is_holiday(d) then 7 else extract(isodow from d)::int end
$$;

-- Por dia da semana: só os dias em que o comboio circulou (a app mostra barras com ≥ 3 dias).
create or replace function train_weekdays(p_train int, p_days int default 90)
returns table (dow int, runs int, cancelled int, on_time_pct numeric, avg_final_delay int)
language sql stable as $$
  select carril_weekday(service_date), count(*) filter (where not cancelled)::int,
         count(*) filter (where cancelled)::int,
         round(100.0 * count(*) filter (where not cancelled and coalesce(final_delay, 0) <= 300)
               / nullif(count(*) filter (where not cancelled), 0), 1),
         avg(final_delay) filter (where not cancelled)::int
    from rt_train_days
   where train = p_train and service_date >= lisbon_today() - p_days and service_date < lisbon_today()
   group by 1 order by 1
$$;

create or replace function route_weekdays(p_a text, p_b text, p_days int default 90)
returns table (dow int, runs int, cancelled int, on_time_pct numeric, avg_final_delay int)
language sql stable as $$
  with tr as (select * from carril_train_routes())
  select carril_weekday(r.service_date), count(*) filter (where not r.cancelled)::int,
         count(*) filter (where r.cancelled)::int,
         round(100.0 * count(*) filter (where not r.cancelled and coalesce(r.final_delay, 0) <= 300)
               / nullif(count(*) filter (where not r.cancelled), 0), 1),
         avg(r.final_delay) filter (where not r.cancelled)::int
    from rt_train_days r join tr on tr.train = r.train
   where least(tr.origin, tr.destination) = replace(p_a, '-', '_')
     and greatest(tr.origin, tr.destination) = replace(p_b, '-', '_')
     and r.service_date >= lisbon_today() - p_days and r.service_date < lisbon_today()
   group by 1 order by 1
$$;

-- ---------- Contribuidores: cada um só altera o que publicou; limites de tamanho ----------

alter table carril_units add column if not exists author_id uuid default auth.uid();
alter table carril_occurrences add column if not exists author_id uuid default auth.uid();
-- Linhas antigas: se só há um contribuidor, passam a ser dele.
update carril_units set author_id = (select user_id from carril_contributors limit 1)
 where author_id is null and (select count(*) from carril_contributors) = 1;
update carril_occurrences set author_id = (select user_id from carril_contributors limit 1)
 where author_id is null and (select count(*) from carril_contributors) = 1;

create or replace function carril_set_author() returns trigger
language plpgsql security definer set search_path = public as $$
begin
    new.author := coalesce(contributor_name(), 'CarrilPT');
    new.author_id := case when tg_op = 'UPDATE' then old.author_id else auth.uid() end;
    if tg_table_name = 'carril_units' then new.updated := now(); end if;
    return new;
end $$;
revoke execute on function carril_set_author() from public, anon, authenticated;

drop policy if exists "contribuidor escreve" on carril_units;
drop policy if exists "contribuidor cria" on carril_units;
drop policy if exists "contribuidor altera o seu" on carril_units;
drop policy if exists "contribuidor apaga o seu" on carril_units;
create policy "contribuidor cria" on carril_units for insert to authenticated with check (is_contributor());
create policy "contribuidor altera o seu" on carril_units for update to authenticated
    using (is_contributor() and author_id = auth.uid()) with check (is_contributor());
create policy "contribuidor apaga o seu" on carril_units for delete to authenticated
    using (is_contributor() and author_id = auth.uid());

drop policy if exists "contribuidor escreve" on carril_occurrences;
drop policy if exists "contribuidor cria" on carril_occurrences;
drop policy if exists "contribuidor altera o seu" on carril_occurrences;
drop policy if exists "contribuidor apaga o seu" on carril_occurrences;
create policy "contribuidor cria" on carril_occurrences for insert to authenticated with check (is_contributor());
create policy "contribuidor altera o seu" on carril_occurrences for update to authenticated
    using (is_contributor() and author_id = auth.uid()) with check (is_contributor());
create policy "contribuidor apaga o seu" on carril_occurrences for delete to authenticated
    using (is_contributor() and author_id = auth.uid());

-- Unidades até 12 caracteres, modelo até 40, hora "HH:MM". "not valid": não verifica linhas antigas.
create or replace function carril_units_ok(u text[]) returns boolean
language sql immutable as $$ select coalesce(bool_and(length(x) between 1 and 12), false) from unnest(u) x $$;
alter table carril_units drop constraint if exists carril_units_units_len;
alter table carril_units add constraint carril_units_units_len check (carril_units_ok(units)) not valid;
alter table carril_units drop constraint if exists carril_units_model_len;
alter table carril_units add constraint carril_units_model_len check (model is null or length(model) <= 40) not valid;
alter table carril_units drop constraint if exists carril_units_dep_len;
alter table carril_units add constraint carril_units_dep_len check (dep is null or length(dep) <= 5) not valid;

-- ---------- Permissões ----------

revoke execute on function carril_ingest_live(jsonb), carril_ingest_ft(jsonb), carril_ingest(),
  carril_summarize(date) from public, anon, authenticated;
grant execute on function carril_station_id(text), carril_run_date(text), carril_category(text),
  carril_train_category(int, date), carril_train_routes(), pt_is_holiday(date), carril_weekday(date),
  train_station_delays(int, int), reliability_by_route(int), route_trains(text, text, int),
  train_weekdays(int, int), route_weekdays(text, text, int), carril_units_ok(text[])
  to anon, authenticated;

-- ---------- Agendamentos ----------

select cron.unschedule(jobname) from cron.job where jobname in ('carril-lt-pedido', 'carril-limpa-registo');

-- LiveTagus (Fertagus) de 2 em 2 minutos. A chave é a pública que a página livetagus.pt/mapa usa.
select cron.schedule(
  'carril-lt-pedido', '*/2 * * * *',
  $$ insert into public.rt_requests (id, kind)
     select net.http_get(
       url := 'https://api.livetagus.pt/fertagus',
       headers := '{"Accept": "application/json", "x-api-key": "KoKi30rVWuwkF9lqKL6j4mb0VMg3dIXWs6QDHZ3de0G8lC5qvu", "User-Agent": "CarrilPT-collector"}'::jsonb,
       timeout_milliseconds := 20000), 'lt' $$
);

-- Registo do cron: só os últimos 7 dias (as tarefas não mudam).
select cron.schedule('carril-limpa-registo', '15 4 * * *',
  $$ delete from cron.job_run_details where end_time < now() - interval '7 days' $$);

-- Limpa já o registo antigo.
delete from cron.job_run_details where end_time < now() - interval '7 days';

-- Verificação: deve listar também carril-lt-pedido e carril-limpa-registo.
select jobid, jobname, schedule from cron.job where jobname like 'carril-%' order by jobname;
