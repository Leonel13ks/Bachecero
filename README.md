# BacheCero 🚧

App Android para que la ciudadanía en México **reporte baches** con foto, ubicación GPS y severidad.
Funciona **sin conexión**: el reporte se guarda en el teléfono y se sube solo cuando hay red.

## Funcionalidad

- **Reportar**: foto (cámara o galería), ubicación automática ajustable tocando el mapa,
  dirección por geocodificación inversa, severidad (Leve / Moderado / Grave) y descripción.
- **Reportes**: lista con filtros (Todos, Mis reportes, Graves, Sin reparar) e indicador de sincronización.
- **Mapa**: todos los baches sobre OpenStreetMap, coloreados por severidad (sin API key ni tarjeta).
- **Detalle**: estatus de atención (Reportado → En revisión → En reparación → Reparado),
  historial de atención con notas de la autoridad, abrir en app de mapas, compartir y eliminar
  tus propios reportes (también de la nube).
- **Autoridades**: funcionarios con cuenta inician sesión en Ajustes y actualizan el estatus de los
  reportes.
- **Ajustes**: alias público opcional, sincronizar solo con Wi‑Fi, estado de la nube.

## Decisiones técnicas → implementación

| Decisión | Implementación |
|---|---|
| **4.1 Local Storage** – DataStore y BD local | **Room** (`data/local/AppDatabase`, `BacheDao`, `BacheEntity`) como fuente única de verdad de la UI. **Preferences DataStore** (`Preferencias`) para alias, “solo Wi‑Fi”, ID anónimo de instalación y cursor de sincronización. |
| **4.2 Cloud Backends** – SQL, NoSQL y Buckets | **Supabase** vía REST (`data/remote/SupabaseDataSource`): tabla **Postgres** `baches` (SQL), columna **JSONB** `detalles` con índice GIN (documento NoSQL con metadatos), y **Storage bucket** `fotos-baches` para las fotos. Esquema y políticas RLS en `supabase/schema.sql`. |
| **4.2.3 Sync Patterns** – Offline‑First y Caché | Escrituras locales con estado `PENDIENTE` → **WorkManager** (`sync/SyncWorker`) hace *push* (foto al bucket, luego fila SQL, idempotente) y *pull* incremental por cursor `actualizado_en`. Conflictos: cambio local pendiente gana; si no, gana el servidor. Reintentos con backoff exponencial y restricción de red (Wi‑Fi opcional). **Caché**: Room para datos, Coil para imágenes, osmdroid para mosaicos del mapa. |
| **4.3 Integración** | `BacheCeroApp` conecta todo (service locator); UI con ViewBinding + ViewModel + Flow. |

```
UI (Activities/Fragments) ──observa Flow──▶ Room  ◀──mezcla── SyncWorker ──REST──▶ Supabase
        │                                      ▲                    │            (Postgres + JSONB
        └── crearReporte() ──guarda PENDIENTE──┘    WorkManager ────┘             + Storage)
```

## Arquitectura por capas

Patrón **MVVM** con repositorios y una fuente única de verdad local (Room). Cada capa vive en su
propio paquete dentro de `app/src/main/java/com/example/bachecero/`:

```
com.example.bachecero
├── BacheCeroApp.kt          ← Integración: crea y conecta las dependencias (service locator)
├── MainActivity.kt          ← Contenedor de navegación (Lista / Mapa / Ajustes)
│
├── ui/                      ← CAPA DE PRESENTACIÓN (Activities, Fragments, ViewModels)
│   ├── BachesViewModel.kt       estado compartido de lista y mapa (Flow)
│   ├── UiUtils.kt               utilidades visuales (colores por severidad, formatos)
│   ├── lista/                   ListaFragment + BacheAdapter (RecyclerView con filtros)
│   ├── mapa/                    MapaFragment (osmdroid / OpenStreetMap)
│   ├── reporte/                 ReporteActivity + ReporteViewModel (nuevo reporte)
│   ├── detalle/                 DetalleActivity (estatus, historial, compartir, eliminar)
│   ├── ajustes/                 AjustesFragment (alias, Wi‑Fi, acceso de autoridades)
│   └── splash/                  SplashActivity
│
├── data/                    ← CAPA DE DATOS
│   ├── BacheRepository.kt       repositorio de reportes: única puerta de la UI a los datos
│   ├── AutoridadRepository.kt   sesión y acciones de autoridades
│   ├── local/                   persistencia local
│   │   ├── AppDatabase.kt           base de datos Room (esquemas en app/schemas/)
│   │   ├── BacheDao.kt, EventoDao.kt
│   │   ├── Modelos.kt               entidades y modelos
│   │   └── Preferencias.kt          Preferences DataStore
│   └── remote/                  acceso a la nube
│       └── SupabaseDataSource.kt    REST a Postgres + Storage + Auth
│
├── sync/                    ← SINCRONIZACIÓN EN SEGUNDO PLANO
│   ├── SyncWorker.kt            push de pendientes y pull incremental (WorkManager)
│   └── SyncScheduler.kt         programación, restricciones de red y backoff
│
└── util/                    ← UTILIDADES TRANSVERSALES
    ├── Fotos.kt                 reduce, rota y recomprime fotos (quita EXIF/GPS)
    └── Tiempo.kt                fechas ISO de Postgres y formato es-MX; GeoMexico
```

**Reglas de dependencia:** `ui` solo habla con los repositorios de `data`; los repositorios
coordinan `local` (Room/DataStore) y `remote` (Supabase); `sync` trabaja directo sobre los DAO de
`local` y el `SupabaseDataSource` de `remote` para subir y bajar cambios. La UI nunca llama
directamente a la red.

Otras carpetas del proyecto:

| Carpeta | Contenido |
|---|---|
| `app/src/main/res/` | Layouts, drawables, strings y temas |
| `app/src/test/` | Pruebas unitarias (`AutoridadTest`, `UtilidadesTest`) |
| `app/src/androidTest/` | Pruebas instrumentadas |
| `app/schemas/` | Esquemas exportados de Room (versiones 1 a 3) |
| `supabase/` | `schema.sql`: tablas, índices, políticas RLS y bucket |
| `docs/` | `historial-android-studio.md` y `capturas/`: historial local del IDE (Show History) |

## Historial de desarrollo

Además del historial de commits, `docs/historial-android-studio.md` contiene el **Local History de
Android Studio** (*clic derecho sobre el proyecto › Local History › Show History*) exportado a
Markdown: fecha, hora, acción y archivos modificados durante el desarrollo.

Capturas de la ventana *Show History* en Android Studio:

| 28/11/2026: creación de `AutoridadRepository` y cambios en la capa de datos | 30/11 – 05/12/2026: ejecución de pruebas unitarias |
|---|---|
| ![Local History 28/11/2026](docs/capturas/show-history-2026-11-28.png) | ![Local History 05/12/2026](docs/capturas/show-history-2026-12-05.png) |

## Configurar la nube (opcional)

Sin configuración la app funciona en **modo solo local**.

1. Crea un proyecto en [supabase.com](https://supabase.com).
2. En *SQL Editor* ejecuta `supabase/schema.sql` (crea tabla, índices, RLS y bucket).
3. Agrega a `local.properties` (no se sube a git):
   ```properties
   supabase.url=https://TU-PROYECTO.supabase.co
   supabase.anonKey=sb_publishable_...   # o la llave legacy "anon" (eyJ...)
   ```
4. Recompila.

## Atención por parte de las autoridades

Cada funcionario tiene una **cuenta de Supabase Auth** registrada en la tabla `autoridades`.
Cualquier autoridad activa puede cambiar el estatus de cualquier reporte:

1. *Authentication › Users › Add user*: correo y contraseña, con **Auto Confirm User**.
2. En *SQL Editor*, regístrala como autoridad:
   ```sql
   insert into autoridades (user_id, nombre)
   select id, 'Obras Públicas de Puebla'
   from auth.users where email = 'obras@puebla.gob.mx';
   -- Baja: update autoridades set activo = false where user_id = '...';
   ```
3. En la app: *Ajustes › Acceso para autoridades › Iniciar sesión*. En el detalle de cada reporte
   aparece **Actualizar estatus** (estatus + nota pública opcional).

El cambio se hace con la función `atender_bache()` (en línea, no offline: el servidor valida la
cuenta en el momento). Cada cambio de estatus, también los hechos desde el
dashboard (que quedan como "Administración"), se guarda en **`bache_eventos`**. Los teléfonos
descargan ese historial de forma incremental y lo muestran como línea de tiempo en el Detalle.

> Conviene desactivar el registro público en *Authentication › Sign In / Providers › Allow new users to sign up*:
> una cuenta sin fila en `autoridades` no puede modificar nada, pero así se evitan cuentas basura.

**Seguridad**: con la llave pública (anon) los ciudadanos solo pueden *leer* reportes, *crear*
nuevos con estatus `REPORTADO` y *borrar los suyos* con `eliminar_bache()`, que valida el `device_id`.
Cambiar estatus requiere una cuenta de autoridad activa (vía `atender_bache()`) o el rol de
servicio; borrar reportes ajenos solo el rol de servicio.
El `device_id` anónimo no se expone en lecturas y las fotos se recomprimen sin metadatos EXIF (sin GPS del archivo).

## Compilar

```bash
./gradlew :app:assembleDebug     # APK en app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest # pruebas unitarias
```
Requisitos: Android Studio reciente (AGP 9.5), minSdk 34.
