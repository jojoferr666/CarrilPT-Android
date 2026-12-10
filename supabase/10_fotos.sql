-- CarrilPT 1.14 — Fotografias das estações (Wikimedia Commons, via Wikidata)
-- Preenchida pela GitHub Action "Fotos das estações" (tools/station_photos.py), uma vez por semana.
-- A licença obriga a mostrar autor e licença junto da foto: a app mostra-os sempre.
-- Pode ser corrido mais do que uma vez.

create table if not exists station_photos (
  station_code text primary key,         -- "94-39008" (como na app)
  file         text not null,            -- nome do ficheiro na Commons
  thumb_url    text not null,            -- miniatura ~800 px
  author       text,
  license      text,
  license_url  text,
  page_url     text not null,            -- página do ficheiro na Commons
  wikidata     text,                     -- item da estação (ex.: Q55488)
  updated      timestamptz not null default now()
);

alter table station_photos enable row level security;
drop policy if exists "leitura publica" on station_photos;
create policy "leitura publica" on station_photos for select to anon, authenticated using (true);
grant select on station_photos to anon, authenticated;
