-- CarrilPT 1.15 — Várias fotos por estação (até 5) e fotos "a rever"
-- Correr DEPOIS do 10_fotos.sql. Pode ser corrido mais do que uma vez.
-- A Action "Fotos das estações" (tools/station_photos.py) passa a gravar uma linha por foto.
--
-- Fotos geolocalizadas perto da estação (sem foto na Wikidata) entram com approved = false
-- e só aparecem na app depois de aprovadas:
--   select station_code, file, page_url from station_photos where not approved order by station_code;
--   update station_photos set approved = true where file = 'Nome do ficheiro.jpg';
-- (a aprovação mantém-se nas execuções seguintes da Action)

alter table station_photos add column if not exists position int not null default 0;
alter table station_photos add column if not exists approved boolean not null default true;

-- Chave: estação + posição (antes era só a estação).
do $$
begin
  if exists (select 1 from pg_constraint where conname = 'station_photos_pkey'
             and pg_get_constraintdef(oid) = 'PRIMARY KEY (station_code)') then
    alter table station_photos drop constraint station_photos_pkey;
    alter table station_photos add primary key (station_code, position);
  end if;
end $$;

-- A app (anon) só vê as aprovadas.
drop policy if exists "leitura publica" on station_photos;
create policy "leitura publica" on station_photos for select to anon, authenticated using (approved);
