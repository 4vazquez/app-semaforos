-- 012_daily_cap.sql
-- Tope diario de semáforos nuevos: de 5 a 10 (decisión de Alan
-- 2026-11-29, para que los Colaboradores Uber/DiDi alcancen su cuota
-- de 20 semáforos/mes sin anuncios) y el ADMIN queda EXENTO de tope
-- (el dueño no tiene límite).
-- Reemplaza enforce_new_light_rules() con la única diferencia del tope;
-- el resto de reglas (seed bypass, status UNVERIFIED, dedup 30 m) queda
-- idéntico a 001_schema.sql.

create or replace function public.enforce_new_light_rules()
returns trigger
language plpgsql
as $$
declare
  v_today_count int;
  v_near text;
begin
  -- Inserciones de semilla/admin (reported_by nulo, p. ej. el seed OSM
  -- corrido desde el SQL Editor) pasan sin las reglas anti-abuso de
  -- usuario: conservan su status VERIFIED y no se les aplica el dedup
  -- de 30 m. Los envíos de usuarios siempre traen reported_by = auth.uid()
  -- (lo exige la política RLS lights_insert_login), así que este bypass
  -- nunca aplica a un alta de usuario.
  if new.reported_by is null then
    return new;
  end if;
  if new.status <> 'UNVERIFIED' and not public.is_admin() then
    new.status := 'UNVERIFIED';
  end if;
  -- Tope diario: 10 semáforos nuevos por usuario por día. El ADMIN no
  -- tiene tope (decisión de Alan 2026-11-29).
  if new.reported_by is not null and not public.is_admin() then
    select count(*) into v_today_count
    from public.traffic_lights
    where reported_by = new.reported_by
      and created_at >= date_trunc('day', now());
    if v_today_count >= 10 then
      raise exception 'daily_cap_reached' using errcode = 'P0001';
    end if;
  end if;
  select id into v_near
  from public.traffic_lights
  where status <> 'REMOVED'
    and st_dwithin(
      geo,
      st_setsrid(st_makepoint(new.longitude, new.latitude), 4326)::geography,
      30)
  limit 1;
  if v_near is not null then
    raise exception 'duplicate_light:%', v_near using errcode = 'P0002';
  end if;
  return new;
end;
$$;
