-- =====================================================================
-- BacheCero · Backend en Supabase
--   SQL     -> tabla relacional `baches` (Postgres)
--   NoSQL   -> columna `detalles` JSONB (documento libre, indexado con GIN)
--   Bucket  -> Supabase Storage `fotos-baches` (multimedia)
-- Ejecuta este script en: Supabase Dashboard > SQL Editor.
-- =====================================================================

create table if not exists public.baches (
    id              uuid primary key,
    descripcion     text        not null check (char_length(descripcion) between 1 and 280),
    severidad       text        not null check (severidad in ('LEVE', 'MODERADO', 'GRAVE')),
    latitud         double precision not null check (latitud between -90 and 90),
    longitud        double precision not null check (longitud between -180 and 180),
    direccion       text,
    municipio       text,
    estado          text,
    foto_url        text,
    estatus         text        not null default 'REPORTADO'
                    check (estatus in ('REPORTADO', 'EN_REVISION', 'EN_REPARACION', 'REPARADO')),
    autor           text check (char_length(autor) <= 30),
    device_id       text        not null,
    detalles        jsonb       not null default '{}'::jsonb,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now()
);

-- Índices: sincronización incremental, consultas por zona y por documento JSONB.
create index if not exists baches_actualizado_en_idx on public.baches (actualizado_en);
create index if not exists baches_municipio_idx      on public.baches (estado, municipio);
create index if not exists baches_detalles_gin       on public.baches using gin (detalles);

-- `actualizado_en` lo controla el servidor: es el cursor de la sincronización.
create or replace function public.tocar_actualizado_en()
returns trigger language plpgsql as $$
begin
    new.actualizado_en := now();
    if tg_op = 'INSERT' then
        new.creado_en := now();
    end if;
    return new;
end $$;

drop trigger if exists baches_tocar on public.baches;
create trigger baches_tocar
    before insert or update on public.baches
    for each row execute function public.tocar_actualizado_en();

-- ---------------------------------------------------------------------
-- Seguridad (Row Level Security)
--  · Cualquiera puede LEER los reportes (son información pública).
--  · Cualquiera puede CREAR un reporte, pero siempre con estatus REPORTADO.
--  · Solo el rol de servicio (autoridad/moderador desde el dashboard)
--    puede cambiar el estatus o borrar cualquier reporte.
--  · El autor puede borrar el suyo con la función eliminar_bache().
-- ---------------------------------------------------------------------
alter table public.baches enable row level security;

drop policy if exists "baches_lectura_publica" on public.baches;
create policy "baches_lectura_publica" on public.baches
    for select to anon, authenticated using (true);

-- Privacidad: el identificador anónimo del dispositivo NO se expone en lecturas públicas.
revoke select on public.baches from anon, authenticated;
grant select (id, descripcion, severidad, latitud, longitud, direccion, municipio, estado,
              foto_url, estatus, autor, detalles, creado_en, actualizado_en)
    on public.baches to anon, authenticated;
grant insert on public.baches to anon, authenticated;
grant usage on schema public to anon, authenticated;

drop policy if exists "baches_alta_ciudadana" on public.baches;
create policy "baches_alta_ciudadana" on public.baches
    for insert to anon, authenticated with check (estatus = 'REPORTADO');

-- ---------------------------------------------------------------------
-- Borrado de reportes
--  · El autor borra su reporte con eliminar_bache(): se valida su device_id,
--    que no es legible públicamente.
--  · Cada fila borrada (desde la app o el dashboard) deja su id en
--    `baches_eliminados` para que los demás teléfonos la quiten de su caché.
-- ---------------------------------------------------------------------
create table if not exists public.baches_eliminados (
    id           uuid primary key,
    eliminado_en timestamptz not null default now()
);
create index if not exists baches_eliminados_en_idx on public.baches_eliminados (eliminado_en);

alter table public.baches_eliminados enable row level security;

drop policy if exists "baches_eliminados_lectura" on public.baches_eliminados;
create policy "baches_eliminados_lectura" on public.baches_eliminados
    for select to anon, authenticated using (true);
grant select on public.baches_eliminados to anon, authenticated;

create or replace function public.registrar_bache_eliminado()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    insert into public.baches_eliminados (id) values (old.id)
    on conflict (id) do update set eliminado_en = now();
    return old;
end $$;

drop trigger if exists baches_registrar_eliminado on public.baches;
create trigger baches_registrar_eliminado
    after delete on public.baches
    for each row execute function public.registrar_bache_eliminado();

create or replace function public.eliminar_bache(p_id uuid, p_device_id text)
returns void language sql security definer set search_path = '' as $$
    delete from public.baches where id = p_id and device_id = p_device_id;
$$;

revoke all on function public.registrar_bache_eliminado() from public, anon, authenticated;
revoke all on function public.eliminar_bache(uuid, text) from public, anon, authenticated;
grant execute on function public.eliminar_bache(uuid, text) to anon, authenticated;

-- ---------------------------------------------------------------------
-- Bucket multimedia para las fotos
-- ---------------------------------------------------------------------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('fotos-baches', 'fotos-baches', true, 5242880, array['image/jpeg'])
on conflict (id) do nothing;

drop policy if exists "fotos_lectura_publica" on storage.objects;
create policy "fotos_lectura_publica" on storage.objects
    for select to anon, authenticated using (bucket_id = 'fotos-baches');

drop policy if exists "fotos_subida_ciudadana" on storage.objects;
create policy "fotos_subida_ciudadana" on storage.objects
    for insert to anon, authenticated
    with check (bucket_id = 'fotos-baches' and (storage.foldername(name))[1] = 'reportes');

-- x-upsert (reintentos idempotentes) necesita permiso de UPDATE sobre el mismo objeto.
drop policy if exists "fotos_reintento_ciudadano" on storage.objects;
create policy "fotos_reintento_ciudadano" on storage.objects
    for update to anon, authenticated
    using (bucket_id = 'fotos-baches' and (storage.foldername(name))[1] = 'reportes');

-- Solo se pueden borrar las fotos de reportes que ya fueron eliminados.
drop policy if exists "fotos_borrado_reporte_eliminado" on storage.objects;
create policy "fotos_borrado_reporte_eliminado" on storage.objects
    for delete to anon, authenticated
    using (
        bucket_id = 'fotos-baches'
        and exists (
            select 1 from public.baches_eliminados e
            where storage.objects.name = 'reportes/' || e.id::text || '.jpg'
        )
    );

-- =====================================================================
-- Autoridades (Supabase Auth) e historial de atención
--  · Cada funcionario tiene una cuenta de Supabase Auth (correo + contraseña)
--    registrada (y activa) en `autoridades`.
--  · Puede cambiar el estatus de cualquier reporte, pero únicamente mediante
--    atender_bache(): no hay permiso de UPDATE directo sobre `baches`.
--  · Todo cambio de estatus (desde la app o el dashboard) queda en `bache_eventos`,
--    que es de lectura pública y se sincroniza a los teléfonos.
-- =====================================================================

create table if not exists public.autoridades (
    user_id    uuid primary key references auth.users (id) on delete cascade,
    nombre     text not null check (char_length(nombre) between 1 and 80), -- p. ej. "Obras Públicas de Puebla"
    activo     boolean not null default true,
    creado_en  timestamptz not null default now()
);

-- Versiones anteriores limitaban a cada autoridad por estado/municipio: ya no se usa.
alter table public.autoridades drop column if exists estado, drop column if exists municipio;
drop function if exists public.normalizar_lugar(text);

alter table public.autoridades enable row level security;

-- Cada funcionario solo puede leer su propio registro (la app lo usa al iniciar sesión).
drop policy if exists "autoridades_lectura_propia" on public.autoridades;
create policy "autoridades_lectura_propia" on public.autoridades
    for select to authenticated using (user_id = (select auth.uid()));
revoke all on public.autoridades from anon, authenticated;
grant select on public.autoridades to authenticated;

create table if not exists public.bache_eventos (
    id            bigint generated always as identity primary key,
    bache_id      uuid not null references public.baches (id) on delete cascade,
    estatus       text not null
                  check (estatus in ('REPORTADO', 'EN_REVISION', 'EN_REPARACION', 'REPARADO')),
    nota          text check (char_length(nota) <= 500),
    autor         text not null,  -- nombre público de la dependencia (no el correo)
    autoridad_id  uuid references public.autoridades (user_id) on delete set null,
    creado_en     timestamptz not null default now()
);
create index if not exists bache_eventos_bache_idx on public.bache_eventos (bache_id);

alter table public.bache_eventos enable row level security;

drop policy if exists "bache_eventos_lectura_publica" on public.bache_eventos;
create policy "bache_eventos_lectura_publica" on public.bache_eventos
    for select to anon, authenticated using (true);
-- Lectura pública sin exponer qué cuenta hizo el cambio; nadie escribe directo.
revoke all on public.bache_eventos from anon, authenticated;
grant select (id, bache_id, estatus, nota, autor, creado_en)
    on public.bache_eventos to anon, authenticated;

-- Registra cada cambio de estatus. atender_bache() pasa nota y autor por variables
-- de la transacción; un cambio hecho desde el dashboard queda como "Administración".
create or replace function public.registrar_evento_estatus()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    if new.estatus is distinct from old.estatus then
        insert into public.bache_eventos (bache_id, estatus, nota, autor, autoridad_id)
        values (
            new.id,
            new.estatus,
            nullif(current_setting('bachecero.nota', true), ''),
            coalesce(nullif(current_setting('bachecero.autor', true), ''), 'Administración'),
            nullif(current_setting('bachecero.autoridad_id', true), '')::uuid
        );
    end if;
    return new;
end $$;

drop trigger if exists baches_registrar_evento on public.baches;
create trigger baches_registrar_evento
    after update of estatus on public.baches
    for each row execute function public.registrar_evento_estatus();

-- Cambia el estatus de un reporte (o agrega solo una nota). Requiere ser autoridad activa.
create or replace function public.atender_bache(p_id uuid, p_estatus text, p_nota text default null)
returns void language plpgsql security definer set search_path = '' as $$
declare
    v_autoridad public.autoridades;
    v_bache     public.baches;
    v_nota      text := nullif(btrim(p_nota), '');
begin
    select * into v_autoridad from public.autoridades
    where user_id = (select auth.uid()) and activo;
    if not found then
        raise exception 'no_autorizado' using errcode = '42501',
            hint = 'La cuenta no está registrada como autoridad activa.';
    end if;

    select * into v_bache from public.baches where id = p_id for update;
    if not found then
        raise exception 'reporte_no_encontrado' using errcode = 'P0002';
    end if;

    if v_bache.estatus = p_estatus and v_nota is null then
        raise exception 'sin_cambios' using errcode = '22023';
    end if;

    if v_bache.estatus = p_estatus then
        -- Solo una nota de seguimiento: no cambia el estatus, el trigger no se dispara.
        insert into public.bache_eventos (bache_id, estatus, nota, autor, autoridad_id)
        values (p_id, p_estatus, v_nota, v_autoridad.nombre, v_autoridad.user_id);
    else
        perform set_config('bachecero.nota', coalesce(v_nota, ''), true);
        perform set_config('bachecero.autor', v_autoridad.nombre, true);
        perform set_config('bachecero.autoridad_id', v_autoridad.user_id::text, true);
        update public.baches set estatus = p_estatus where id = p_id;
    end if;
end $$;

revoke all on function public.registrar_evento_estatus() from public, anon, authenticated;
revoke all on function public.atender_bache(uuid, text, text) from public, anon, authenticated;
grant execute on function public.atender_bache(uuid, text, text) to authenticated;

-- Alta de una autoridad (desde el dashboard):
--   1. Authentication > Users > Add user (correo + contraseña, "Auto Confirm User").
--   2. SQL Editor:
--      insert into autoridades (user_id, nombre)
--      select id, 'Obras Públicas de Puebla'
--      from auth.users where email = 'obras@puebla.gob.mx';
--   Baja: update autoridades set activo = false where user_id = '...';

-- ---------------------------------------------------------------------
-- Ejemplos de consultas útiles para la autoridad
-- ---------------------------------------------------------------------
-- Baches graves sin reparar por municipio:
--   select estado, municipio, count(*) from baches
--   where severidad = 'GRAVE' and estatus <> 'REPARADO'
--   group by 1, 2 order by 3 desc;
--
-- Consulta sobre el documento JSONB (NoSQL): reportes con GPS de baja precisión
--   select id, detalles->>'precision_m' from baches
--   where (detalles->>'precision_m')::numeric > 50;
--
-- Marcar un bache como reparado (desde el dashboard, rol de servicio):
--   update baches set estatus = 'REPARADO' where id = '...';
