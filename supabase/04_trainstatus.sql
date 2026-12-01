-- CarrilPT — arquivo público das ocorrências e contribuições do trainstatus.pt
-- Corre este ficheiro no SQL Editor do Supabase depois do 03_contribuidor.sql.
-- Pode ser corrido de novo sem perder dados.
--
-- Quem recolhe: a app do contribuidor (sessão iniciada), de 15 em 15 minutos e ao abrir as
-- Ocorrências. O trainstatus só devolve as listas a um browser com sessão, por isso a recolha
-- é feita no telemóvel e não num servidor. Toda a gente lê; só o contribuidor escreve.

create table if not exists ts_occurrences (
    id           bigint generated always as identity primary key,
    train        int not null,
    service_date date,
    published    timestamptz not null,
    text         text not null check (length(text) between 1 and 1000),
    author       text not null default '',
    collected    timestamptz not null default now(),
    unique (train, published, author)
);
create index if not exists ts_occurrences_published on ts_occurrences (published desc);
create index if not exists ts_occurrences_train on ts_occurrences (train, published desc);

-- Uma linha por unidade indicada (ex.: comboio 804 em 2026-12-01 → 0457).
create table if not exists ts_units (
    train        int not null,
    service_date date not null,
    unit         text not null check (length(unit) between 1 and 20),
    note         text,
    published    timestamptz not null,
    author       text not null default '',
    collected    timestamptz not null default now(),
    primary key (train, service_date, unit, published)
);
create index if not exists ts_units_unit on ts_units (unit, service_date desc);

alter table ts_occurrences enable row level security;
alter table ts_units enable row level security;

drop policy if exists "leitura publica" on ts_occurrences;
create policy "leitura publica" on ts_occurrences for select using (true);
drop policy if exists "contribuidor insere" on ts_occurrences;
create policy "contribuidor insere" on ts_occurrences for insert to authenticated with check (is_contributor());

drop policy if exists "leitura publica" on ts_units;
create policy "leitura publica" on ts_units for select using (true);
drop policy if exists "contribuidor insere" on ts_units;
create policy "contribuidor insere" on ts_units for insert to authenticated with check (is_contributor());

grant select on ts_occurrences, ts_units to anon, authenticated;
grant insert on ts_occurrences, ts_units to authenticated;

-- O que a app lê: CarrilPT e trainstatus juntos.
create or replace view public_occurrences with (security_invoker = true) as
    select id, created, train, station, text, author, 'carril'::text as source
      from carril_occurrences
    union all
    select -id, published, train, null::text, text, nullif(author, ''), 'trainstatus'
      from ts_occurrences;

-- Unidades por comboio e dia. As do trainstatus juntam-se numa linha (ex.: dupla 2240 + 2258).
create or replace view public_units with (security_invoker = true) as
    select train, service_date, units, model, author, dep, null::text as note,
           updated as reported, 'carril'::text as source
      from carril_units
    union all
    select train, service_date,
           array_agg(distinct unit order by unit),
           null::text,
           nullif(string_agg(distinct author, ', ') filter (where author <> ''), ''),
           null::text,
           string_agg(distinct note, ', '),
           max(published),
           'trainstatus'
      from ts_units
     group by train, service_date;

grant select on public_occurrences, public_units to anon, authenticated;
