-- 011_grants.sql — Permisos para los roles anon / authenticated.
--
-- Las tablas creadas vía SQL Editor NO reciben grants automáticos
-- (a diferencia de las creadas desde el dashboard de Supabase).
-- Sin GRANT, PostgREST devuelve 401 "permission denied for table ..."
-- aunque las políticas RLS existan. Este script alinea los grants
-- con las políticas de 001/003/004/008. Idempotente.
--
-- Causa del crash de v1.1.16 al abrir la app: lightsInCity() contra
-- traffic_lights sin grant para anon → HTTP 401 sin capturar.

-- traffic_lights: lectura pública (mapa sin login); insert/update con login
grant select on public.traffic_lights to anon, authenticated;
grant insert, update on public.traffic_lights to authenticated;

-- light_timings: lectura pública (tiempos agregados, sin datos personales)
grant select on public.light_timings to anon, authenticated;

-- timing_reports: insert anónimo permitido por política (user_id null,
-- SPEC §4.7); lectura solo del dueño/admin
grant insert on public.timing_reports to anon, authenticated;
grant select on public.timing_reports to authenticated;

-- users: solo el dueño/admin (políticas de 001)
grant select, update, delete on public.users to authenticated;

-- user_contributions / user_trust: lectura propia (escritura por triggers)
grant select on public.user_contributions to authenticated;
grant select on public.user_trust to authenticated;

-- removal_reports
grant insert, select on public.removal_reports to authenticated;

-- verification_requests (003)
grant insert, select on public.verification_requests to authenticated;

-- weekly_prizes (004)
grant select on public.weekly_prizes to authenticated;

-- light_questions / light_answers (008)
grant select, insert on public.light_questions to authenticated;
grant select, insert, update on public.light_answers to authenticated;

-- Funciones RPC que la app invoca vía PostgREST
grant execute on function public.lights_near(double precision, double precision, double precision) to anon, authenticated;
grant execute on function public.top_collaborators_week(date, int) to anon, authenticated;
grant execute on function public.delete_my_account() to authenticated;
