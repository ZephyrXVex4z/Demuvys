# MuZicBit — Reproductor de Música Hi-Res

**Maked by: Zephyr**  
**© 2026 Zephyr. Todos los derechos reservados.**  
Licencia: **Software propietario, todos los derechos reservados** (distribución exclusiva desde el sitio web oficial).

MuZicBit es un reproductor de música local **100% offline salvo funciones opcionales (letras, actualizaciones, Last.fm y asistente IA)** (sin telemetría, cookies ni anuncios), construido en **Kotlin + Jetpack Compose (Material 3 Expressive) + Media3/ExoPlayer**.

---

## Características principales

1. **Audio Hi-Res (hasta 32-bit / 384 kHz)**
   - Formatos soportados: `FLAC`, `WAV`, `ALAC`, `MP3`, `AAC/M4A`, `OGG`, `OPUS` y `DSD (.dsf)` mediante decodificador integrado a PCM Float 32-bit.
   - Salida en coma flotante (`setEnableFloatOutput(true)`) sin remuestreo innecesario.
   - Reproducción en segundo plano con `MediaSessionService`, controles en notificación/pantalla de bloqueo/auriculares, *gapless playback*, *crossfade* configurable (`0–12 s`), *shuffle*, *repeat* y cola editable.

2. **Biblioteca por carpetas (SAF + Room + Paging 3)**
   - Selección de múltiples carpetas con permisos persistentes (`ACTION_OPEN_DOCUMENT_TREE`).
   - Escaneo recursivo de subcarpetas optimizado para bibliotecas de +10,000 canciones.
   - Pestañas personalizables en orden y visibilidad: **Reproduciendo ahora, Canciones, Álbumes, Artistas, Sencillos, Carpetas, Playlists, Favoritos**.
   - Función **Sencillos**: marca/desmarca pistas individuales para mostrarlas en su sección y excluirlas automáticamente de la vista de Álbumes.

3. **Letras palabra por palabra (.lrc, LRC+, TTML, RichSync JSON, QRC/YRC/KRC plano y proveedores)**
   - **Formatos locales e importados (`LyricsFormatParser`)**: `.lrc` estándar, LRC mejorado (`<mm:ss.xx>`), spans estilo Metrolist/Apple Music, **TTML** (`<tt>/<p>/<span>` con tiempos por palabra/línea y segunda línea traducida o romanizada con protección XXE), **RichSync JSON** (sincronía por palabra) y versiones en **texto plano** sin cifrado de **QRC, YRC y KRC** (`.qrc`, `.yrc`, `.krc`, `.txt`). MuZicBit no implementa descifrado ni ofuscación de formatos propietarios: si un archivo está cifrado o binario protegido, lo rechaza con un aviso claro.
   - **Importación segura (SAF)**: botón **Importar letra** en la pantalla de letras con vista previa de formato, tipo (`Palabra` / `Línea` / `Texto`), conteo de líneas y opción de exportar `.lrc` junto a la canción; además de **importación por lotes** asociando nombres de archivo con la biblioteca y reporte detallado.
   - **Personalización y reloj suave a 60 FPS**: presets integrados (**Pixel, Apple, Neón, Karaoke, Minimal**) + fuentes, colores, degradados y **tamaño del panel de letras** (50%, 64% o Pantalla completa estilo Metrolist + vista apaisada en 2 columnas).
   - **Proveedores configurables (`LyricsProvider`)**: incluye **LRCLIB** por defecto (únicamente APIs abiertas/oficiales), permite activar, desactivar y priorizar proveedores desde **Ajustes → Letras y fuentes → Proveedores de letras** o por terminal (`lyrics providers list`, `lyrics providers enable <id>`, `lyrics providers disable <id>`, `lyrics providers priority <id> <num|up|down>`). El ranking estricto prioriza `Palabra > Línea > Texto` y desempata por duración (`±3 s`), título, artista, álbum y prioridad configurada.
   - **Modos online y caché offline**: modos (`Manual`, `Auto-buscar`, `Auto-mejorar` sin sobrescribir la versión previa, `Preferir local`), restricción **Solo Wi-Fi**, cola offline persistente (`pending_lyrics_jobs`) y selector por canción (`Local` / `Online` / `Original`).
   - **Cómo añadir otro proveedor oficial/abierto (`LyricsProvider`)**:
     ```kotlin
     class MyOfficialProvider : LyricsProvider {
         override val id = "my_provider"
         override val displayName = "Mi Proveedor Oficial"
         override val priority = 80
         override suspend fun getBestMatch(query: LyricsSearchQuery): LyricsProviderResult? {
             return search(query).firstOrNull()
         }
         override suspend fun search(query: LyricsSearchQuery): List<LyricsProviderResult> {
             // Consultar únicamente APIs abiertas/oficiales y mapear resultados a LyricsProviderResult
             return emptyList()
         }
     }
     onlineLyricsRepository.registerProvider(MyOfficialProvider())
     ```

4. **Ecualizador DSP propio en 32-bit Float**
   - Implementado con `ZephyrEqualizerAudioProcessor` (`Media3 BaseAudioProcessor`) usando filtros **Biquad IIR** en coma flotante de 32 bits.
   - **Modo Básico**: Graves, Medios, Agudos, Refuerzo de bajos, Virtualizer estéreo y Ganancia.
   - **Modo Avanzado**: 10 a 31 bandas paramétricas (Frecuencia, Ganancia y Factor Q), Preamp, Limitador anti-clipping, Balance L/R y gráfica de respuesta en tiempo real.
   - 13 presets integrados + creación, edición, borrado, importación/exportación JSON y asignación automática por canción o álbum.

5. **Sistema completo de Tipografía, Interfaz Material 3 Expressive + Terminal `.zx`**
   - **Fuente del sistema** por defecto (`FontFamily.Default`) + tipografías ligeras incluidas (`Roboto Flex`, `Plus Jakarta Sans`, `Space Grotesk`, `Playfair Display`, `JetBrains Mono`, `Inter`, `Poppins`, `Nunito`, `Lora`, `Fira Code`), documentadas en `FONT_LICENSES.md` y dentro de la app en **Ajustes → Acerca de y créditos → Licencias de terceros**.
   - **Importación local (SAF)**: admite `.ttf`, `.otf` y `.ttc` con validación binaria OpenType/TrueType (`FontFileParser`), ejes variables (`wght`/`slnt`), favoritas, renombrado y borrado físico seguro.
   - **Buscador opcional Fontsource**: desactivado por defecto (0 peticiones de red); al activarse permite explorar el catálogo público, previsualizar y descargar TTF offline vía CDN jsDelivr.
   - **Zonas, escalas, colores y presets**: zonas independientes (`Toda la app`, `Títulos`, `Cuerpo`, `Reproductor`, `Letras`, `Terminal`, `Números y tiempos` con dígitos tabulares `tnum`), escala global (`80–150%`), seguir tamaño del sistema, 5 presets incluidos (`Sistema`, `Moderno`, `Minimalista`, `Editorial`, `Código`), presets propios y paquetes portables JSON.
   - Consola dentro de la app (`MuZicBit Shell`) con autocompletado, macros, alias, scripts `.zx` y sincronización en vivo con DataStore.
   - Ejemplos:
     - `theme set amoled`
     - `accent set #FF4081`
     - `font list` / `font set titles "Playfair Display"` / `font size numbers 110` / `font preset "Editorial"`
     - `ui effects balanced`
     - `lyrics preset "Pixel"`
     - `lyrics panel full` / `lyrics online auto-upgrade` / `lyrics online upgrade`
     - `eq preset "Rock"`
     - `lastfm status` / `lastfm sync` / `lastfm queue`
     - `scan`
     - `help`

6. **Integración opcional con Last.fm / Audioscrobbler (Libre.fm y servidores compatibles)**
   - **Los datos de escucha se envían a Last.fm solo si activas esta función** (requiere activar Last.fm y el interruptor de red; por defecto está apagada).
   - Autenticación web oficial (`auth.getToken` / `auth.getSession`) y credenciales cifradas mediante `AndroidKeyStore` AES-GCM (con soporte para `BuildConfig.LASTFM_API_KEY` / `LASTFM_API_SECRET` vía `.env` o ingreso propio en **Ajustes → Servicios → Last.fm**).
   - Cola offline de scrobbles y Likes (`track.love` / `track.unlove`), sincronización por lotes de hasta 50 pistas al reconectar, filtros por fuente/duración/artistas/carpetas y limpieza de `(feat. ...)`.
   - Paneles de **Tu actividad** (resumen, recientes y tops por periodo), **Descubrir** (artistas/canciones similares con reproducción directa si están en tu biblioteca) y biografías/reseñas expandibles con caché local.

7. **Protección auditiva ("Volumen seguro")**
   - **Límite de volumen por salida (30%–100%)**: topes independientes para altavoz, auriculares con cable, Bluetooth y DAC USB mediante `AudioDeviceMonitor`, aplicados **únicamente mientras MuZicBit reproduce localmente** (respetando Cast y otras apps). Control en el reproductor con zona bloqueada visual, aviso `"Límite de protección activo"` y extensión temporal `"Permitir 10 minutos más"` bajo confirmación explícita.
   - **Techo digital complementario**: atenúa `ExoPlayer.volume` cuando preamp, EQ, ReplayGain o normalización exceden el techo configurado (`-6.0..0.0 dBFS`).
   - **Protección contra picos y saltos**: presets rápidos (**Seguro**, **Equilibrado**, **Sin límite** con confirmación), limitador anti-clipping, normalización LUFS, **Modo noche** (compresión suave con restauración del compresor previo), **Arranque suave** (`1–3 s` / `Off`) y **Volumen seguro al conectar auriculares**.
   - **Estimación de exposición local y bloqueo con PIN**: gráficos de barras diarios y semanales (7 días) por dispositivo y banda de volumen (`Bajo <50%`, `Moderado 50–70%`, `Alto >70%`), recordatorios diarios silenciables (`Silenciar avisos hoy`) y bloqueo opcional con PIN numérico (hash SHA-256 con salt). *Nota: Es una estimación basada en el volumen del dispositivo; el nivel real depende de tus auriculares. No es un dispositivo médico.*
   - **Terminal**: `safevolume status|on|off|cap <salida> <30-100>|preset <nombre>|stats|night|softstart|override|unlock`.

8. **Avisos opcionales de nueva versión**
   - **Privacidad total y consentimiento explícito**: al iniciar pregunta si deseas activar los avisos (`"¿Quieres que MuZicBit te avise cuando haya una nueva versión?"` con **Sí / No**). Realiza únicamente un `GET` HTTPS simple sin cookies ni identificadores personales hacia `https://musicfile.site/MuZicBit/version.json`, verificando estrictamente que `apkUrl` y `pageUrl` compartan el mismo host HTTPS.
   - **Control completo en Ajustes → Acerca de**: botón **"Buscar actualizaciones ahora"**, intervalo configurable (cada 24 h por defecto), opción **Solo Wi-Fi**, insignia discreta cuando hay versión nueva, diálogo con **"Descargar"**, **"Más tarde"** y **"Omitir esta versión"** (oculto si la versión es inferior a `minSupportedVersionCode`, sin bloquear la reproducción) y respuesta cacheada para consulta offline.
   - **Notificación semanal opcional (desactivada por defecto)**: mediante `WorkManager`; solo solicita `POST_NOTIFICATIONS` si la activas expresamente.
   - **Instalación dentro de la app (solo modo Avanzado)**: descarga verificada contra `sizeBytes` y `sha256` en almacenamiento privado (`FileProvider`), borrando inmediatamente cualquier archivo si falla la integridad o tras completar la actualización.
   - **Terminal**: `update check on|off|now|status|url <dirección>`.

9. **Asistente IA conversacional (BETA — tu propia API key)**
   - **Cero claves incluidas y compuerta doble**: la app no incluye API keys en código, `BuildConfig`, `.env` ni secretos. Requiere activar el asistente, habilitar el acceso de red, aceptar el aviso de privacidad e introducir tu propia clave BYOK cifrada localmente con `AndroidKeyStore` AES-256-GCM (`muzicbit_ai_secure_prefs`), excluida de Auto Backup, backups `.zbk`, logs y terminal.
   - **Proveedores configurables**: **DeepSeek** (`deepseek-v4-flash`, por defecto), **Gemini** (`gemini-3.5-flash-lite`) y endpoint **Personalizado (OpenAI compatible)** exclusivamente por HTTPS, con asistente de configuración guiado y botón **"Probar conexión"**.
   - **Privacidad, caché y control de gasto**: índice local atómico `filesDir/ai/catalog.json` sin rutas ni URIs, inspector **"Ver exactamente lo que se enviará"**, límite diario de mensajes (`50`) y tope mensual en USD (`5.0`) con tarifas editables por 1M tokens.
   - **Acciones locales y ThinkOrbs**: reproduce, encola, mezcla, crea playlists bajo confirmación explícita y permite deshacer (`"Deshacer"`) o detener (`"Detener"`); terminal `ai status|on|off|ask <texto>|key set|key clear|test|provider|model|context|clear|usage|catalog|orb`.

---

## Estructura del proyecto

```text
app/src/main/java/com/example/
├── ZephyrApp.kt                  # Koin DI, caché Coil, notificación y script startup.zx
├── MainActivity.kt               # Navegación adaptativa, permisos y tema dinámico
├── model/                        # Modelos de Audio, EQ, Ajustes y parser LRC
├── data/
│   ├── db/                       # Room Entities, DAOs (Paging 3), ZephyrDatabase
│   ├── preferences/              # SettingsRepository (DataStore) y ScriptRepository (.zx)
│   ├── scanner/                  # AudioHeaderParser y LibraryScanner (SAF recursivo)
│   ├── coil/                     # AudioArtworkFetcher y extracción Palette
│   └── repository/               # LibraryRepository y EqRepository
├── audio/                        # ZephyrEqualizerAudioProcessor, DsdWavDataSource, PlaybackService, PlaybackController
├── terminal/                     # TerminalEngine (CommandRegistry) y BuiltInCommands
├── di/                           # AppModule (Koin)
└── ui/
    ├── theme/                    # Color (Claro/Oscuro/AMOLED), Type (fuentes locales), Theme
    ├── components/               # MiniPlayer, SongListRow, SongArtwork, Badges
    ├── viewmodel/                # Library, Player, Equalizer, Terminal, Settings ViewModels
    └── screens/                  # LibraryScreen, NowPlayingScreen, EqualizerScreen, TerminalScreen, SettingsScreen
```

---

## Licencia y distribución

**Software propietario, todos los derechos reservados.**  
Consulta el archivo [`LICENSE`](LICENSE) en la raíz del repositorio privado o dentro de la aplicación en **Ajustes → Acerca de y créditos → Licencia de MuZicBit**.  
MuZicBit se distribuye únicamente a través del sitio web oficial de distribución. Queda prohibida la redistribución, descompilación o publicación no autorizada del código fuente o de sus compilados binarios.

© 2026 Zephyr. Todos los derechos reservados.
