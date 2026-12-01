-- =====================================================================
-- CarrilPT · Supabase · 2/2: recolha automática do tempo real
-- Corre isto DEPOIS do 01_schema.sql. Liga o pg_cron e o pg_net e agenda:
--   • a cada minuto: pede o feed GTFS-RT (paragens feitas, suprimidos) e a lista do
--     comboios.live (suprimidos) e guarda-os;
--   • às 04:30 (UTC): resume o dia anterior e limpa dados antigos.
-- =====================================================================

create extension if not exists pg_cron;
create extension if not exists pg_net;

-- Remove agendamentos antigos com os mesmos nomes (para poderes voltar a correr este ficheiro).
select cron.unschedule(jobname) from cron.job
 where jobname in ('carril-rt-pedido', 'carril-cl-pedido', 'carril-rt-guardar', 'carril-resumo-diario');

-- 1) Pedido ao feed (a resposta chega uns segundos depois à tabela net._http_response).
select cron.schedule(
  'carril-rt-pedido', '* * * * *',
  $$ insert into public.rt_requests (id)
     select net.http_get(
       url := 'https://cp-gtfsrt.jdcp.workers.dev/trip-updates?includes=platforms',
       headers := '{"Accept": "application/json", "User-Agent": "CarrilPT-collector"}'::jsonb,
       timeout_milliseconds := 20000) $$
);

-- 1b) Veículos do comboios.live (para juntar os suprimidos do dia).
select cron.schedule(
  'carril-cl-pedido', '* * * * *',
  $$ insert into public.rt_requests (id, kind)
     select net.http_get(
       url := 'https://comboios.live/api/vehicles',
       headers := '{"Accept": "application/json", "Referer": "https://comboios.live/", "User-Agent": "CarrilPT-collector"}'::jsonb,
       timeout_milliseconds := 20000), 'cl' $$
);

-- 2) Guarda as respostas mais recentes.
select cron.schedule('carril-rt-guardar', '* * * * *', $$ select public.carril_ingest() $$);

-- 3) Resumo diário e limpeza.
select cron.schedule('carril-resumo-diario', '30 4 * * *', $$ select public.carril_nightly() $$);

-- Verificação: deve listar os 4 agendamentos.
select jobid, jobname, schedule from cron.job where jobname like 'carril-%';
