-- CarrilPT — contribuidor (conta exclusiva da CarrilPT)
-- Corre este ficheiro uma vez no SQL Editor do Supabase (depois do 01 e do 02).
--
-- Quem pode escrever: só as contas de Authentication que estejam na tabela carril_contributors.
-- Toda a gente (a app com a chave pública) pode ler as unidades e as ocorrências.

-- Lista privada de contribuidores (ninguém a lê pela API; só as funções abaixo).
create table if not exists carril_contributors (
    user_id uuid primary key references auth.users (id) on delete cascade,
    name    text not null default 'CarrilPT'
);
alter table carril_contributors enable row level security;
revoke all on carril_contributors from anon, authenticated;

-- Unidade(s) que fizeram cada serviço num dia (ex.: comboio 6412 em 2026-11-30 → {"0457"}).
create table if not exists carril_units (
    train        int  not null,
    service_date date not null,
    units        text[] not null check (cardinality(units) between 1 and 6),
    model        text,
    author       text,
    updated      timestamptz not null default now(),
    primary key (train, service_date)
);

-- Ocorrências escritas pelo contribuidor.
create table if not exists carril_occurrences (
    id       bigint generated always as identity primary key,
    created  timestamptz not null default now(),
    train    int,
    station  text,
    text     text not null check (length(btrim(text)) between 1 and 280),
    author   text
);
create index if not exists carril_occurrences_created on carril_occurrences (created desc);

-- É contribuidor? (security definer: lê a lista privada)
create or replace function is_contributor() returns boolean
language sql stable security definer set search_path = public as $$
    select exists (select 1 from carril_contributors where user_id = auth.uid())
$$;

create or replace function contributor_name() returns text
language sql stable security definer set search_path = public as $$
    select name from carril_contributors where user_id = auth.uid()
$$;

-- O autor é sempre o nome registado (não o que a app enviar).
create or replace function carril_set_author() returns trigger
language plpgsql security definer set search_path = public as $$
begin
    new.author := coalesce(contributor_name(), 'CarrilPT');
    if tg_table_name = 'carril_units' then new.updated := now(); end if;
    return new;
end $$;

drop trigger if exists carril_units_author on carril_units;
create trigger carril_units_author before insert or update on carril_units
    for each row execute function carril_set_author();
drop trigger if exists carril_occurrences_author on carril_occurrences;
create trigger carril_occurrences_author before insert or update on carril_occurrences
    for each row execute function carril_set_author();

alter table carril_units enable row level security;
alter table carril_occurrences enable row level security;

drop policy if exists "leitura publica" on carril_units;
create policy "leitura publica" on carril_units for select using (true);
drop policy if exists "contribuidor escreve" on carril_units;
create policy "contribuidor escreve" on carril_units for all to authenticated
    using (is_contributor()) with check (is_contributor());

drop policy if exists "leitura publica" on carril_occurrences;
create policy "leitura publica" on carril_occurrences for select using (true);
drop policy if exists "contribuidor escreve" on carril_occurrences;
create policy "contribuidor escreve" on carril_occurrences for all to authenticated
    using (is_contributor()) with check (is_contributor());

grant select on carril_units, carril_occurrences to anon, authenticated;
grant insert, update, delete on carril_units, carril_occurrences to authenticated;
revoke execute on function is_contributor(), contributor_name() from public;
grant execute on function is_contributor(), contributor_name() to anon, authenticated;
revoke execute on function carril_set_author() from public, anon, authenticated;

-- Depois de criares a tua conta em Authentication → Users, regista-a aqui
-- (troca o UID e o nome; o UID está na coluna "UID" da lista de utilizadores):
--
-- insert into carril_contributors (user_id, name)
-- values ('00000000-0000-0000-0000-000000000000', 'O teu nome')
-- on conflict (user_id) do update set name = excluded.name;

-- 1.7: hora de partida do serviço (para o histórico "que dia e hora fez que serviço").
alter table carril_units add column if not exists dep text;
