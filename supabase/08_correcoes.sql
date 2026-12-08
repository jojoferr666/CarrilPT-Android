-- CarrilPT 1.13.1 — correções. Corre depois do 07. Pode ser corrido de novo.
--
--   • atrasos de 24 h (ex.: comboio 16049): o tempo real às vezes troca o dia e manda um atraso de
--     quase 86 400 s. Passam a ser corrigidos ao gravar, e os que já estavam gravados também;
--   • ocorrências do trainstatus: a faixa da página inicial junta várias ("… (Autor) || 98206 | …")
--     e o texto seguinte da página ("Recent Contributions…"); agora cada uma fica separada e limpa,
--     e a mesma ocorrência vista em dias seguidos fica uma só vez.

-- ---------- 1. Atrasos com um dia a mais ou a menos ----------

create or replace function carril_fix_day_wrap(x int) returns int
language sql immutable as $$
  select case when x > 43200 then x - 86400 when x < -43200 then x + 86400 else x end
$$;

create or replace function carril_fix_event_delays() returns trigger
language plpgsql as $$
begin
  new.arr_delay := carril_fix_day_wrap(new.arr_delay);
  new.dep_delay := carril_fix_day_wrap(new.dep_delay);
  return new;
end $$;

drop trigger if exists carril_fix_delays on rt_stop_events;
create trigger carril_fix_delays before insert or update on rt_stop_events
  for each row execute function carril_fix_event_delays();

-- O que já estava gravado: corrige as paragens e volta a resumir esses dias.
do $$
declare d date;
begin
  for d in
    select distinct service_date from rt_stop_events
     where abs(coalesce(arr_delay, 0)) > 43200 or abs(coalesce(dep_delay, 0)) > 43200
  loop
    update rt_stop_events set arr_delay = arr_delay, dep_delay = dep_delay   -- o trigger corrige
     where service_date = d and (abs(coalesce(arr_delay, 0)) > 43200 or abs(coalesce(dep_delay, 0)) > 43200);
    perform carril_summarize(d);
  end loop;
end $$;
-- Dias antigos (sem as paragens, já apagadas): corrige o resumo.
update rt_train_days
   set final_delay = carril_fix_day_wrap(final_delay), max_delay = carril_fix_day_wrap(max_delay),
       avg_delay = carril_fix_day_wrap(avg_delay)
 where abs(coalesce(final_delay, 0)) > 43200 or abs(coalesce(max_delay, 0)) > 43200 or abs(coalesce(avg_delay, 0)) > 43200;

-- ---------- 2. Ocorrências do trainstatus ----------

-- "5601 | Aguarda 722 Atrasado (Tiago Henriques)" → (5601, "Aguarda 722 Atrasado", "Tiago Henriques").
create or replace function ts_occurrence_part(part text, out train int, out body text, out author text)
language plpgsql immutable as $$
begin
  -- O que vem depois da faixa de ocorrências é outra secção da página.
  part := btrim(regexp_replace(part, '\s*(Recent Contributions|Top Trains|The most searched).*$', '', 's'));
  train := substring(part from '^(\d{2,6})\s*\|')::int;
  body := btrim(regexp_replace(part, '^\d{2,6}\s*\|\s*', ''));
  author := substring(body from '\(([^()]{2,60})\)\s*$');
  if author is not null then body := btrim(regexp_replace(body, '\([^()]{2,60}\)\s*$', '')); end if;
end $$;

create or replace function ts_parse_home(html text, d date) returns int
language plpgsql security definer set search_path = public as $$
declare m text[]; whole text; part text; o record; n int := 0;
begin
  for m in select regexp_matches(html, '<div class="alert[^"]*"[^>]*>(.*?)</div>', 'gs') loop
    whole := ts_unescape(regexp_replace(regexp_replace(m[1], '<button.*?</button>', '', 'gs'), '<[^>]+>', ' ', 'g'));
    -- A faixa junta várias ocorrências separadas por "||".
    foreach part in array string_to_array(whole, '||') loop
      select * into o from ts_occurrence_part(part);
      if o.train is null or o.body = '' or length(o.body) > 1000 then continue; end if;
      -- A mesma ocorrência continua na página nos dias seguintes: guarda-se só uma vez.
      if exists (select 1 from ts_occurrences x
                  where coalesce(x.train, 0) = o.train and x.text = o.body and x.service_date >= d - 3) then
        continue;
      end if;
      insert into ts_occurrences (train, service_date, text, author) values (o.train, d, o.body, o.author)
        on conflict do nothing;
      n := n + 1;
    end loop;
  end loop;
  return n;
end $$;
revoke execute on function ts_parse_home(text, date), ts_occurrence_part(text) from public, anon, authenticated;

-- Limpa as já gravadas: separa as juntas, tira o texto da página e apaga as repetidas.
do $$
declare r record; part text; o record; first boolean;
begin
  for r in select * from ts_occurrences where text like '%||%' or text ~ '(Recent Contributions|Top Trains|The most searched)' loop
    first := true;
    foreach part in array string_to_array(r.text, '||') loop
      -- A 1.ª parte é a desta linha (o número do comboio já tinha sido tirado).
      select * into o from ts_occurrence_part(case when first then r.train || ' | ' || part else part end);
      if o.train is not null and o.body <> '' then
        if first then
          begin
            update ts_occurrences set text = o.body, author = coalesce(o.author, r.author) where id = r.id;
          exception when unique_violation then
            delete from ts_occurrences where id = r.id;   -- já existia limpa
          end;
        else
          insert into ts_occurrences (train, service_date, text, author, first_seen)
          values (o.train, r.service_date, o.body, o.author, r.first_seen) on conflict do nothing;
        end if;
      end if;
      first := false;
    end loop;
  end loop;
  -- Repetidas (mesmo comboio e texto em dias seguidos): fica a mais antiga.
  delete from ts_occurrences a using ts_occurrences b
   where coalesce(a.train, 0) = coalesce(b.train, 0) and a.text = b.text
     and a.service_date between b.service_date and b.service_date + 3 and a.id > b.id;
end $$;

-- Verificação:
--   select max(final_delay) from rt_train_days;                         -- nunca mais de 43200 (12 h)
--   select train, service_date, text, author from ts_occurrences order by first_seen desc limit 10;
