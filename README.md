# Zephyr — Reproductor de Música Offline Hi-Res (Open Source)

**Maked by: Zephyr • Open Source**  
Licencia: **GNU GPL-3.0**

Zephyr es un reproductor de música local **100% offline** (sin permiso `INTERNET`, sin telemetría ni anuncios) construido en **Kotlin + Jetpack Compose (Material 3) + Media3/ExoPlayer**.

---

## Características principales

1. **Audio Hi-Res (hasta 32-bit / 384 kHz)**
   - Formatos soportados: `FLAC`, `WAV`, `ALAC`, `MP3`, `AAC/M4A`, `OGG`, `OPUS` y `DSD (.dsf)` mediante decodificador integrado a PCM Float 32-bit.
   - Salida en coma flotante (`setEnableFloatOutput(true)`) sin remuestreo innecesario.
   - Reproducción en segundo plano con `MediaSessionService`, controles en notificación/pantalla de bloqueo/auriculares, *gapless playback*, *crossfade* configurable (`0–12 s`), *shuffle*, *repeat* y cola editable.

2. **Biblioteca por carpetas (SAF + Room + Paging 3)**
   - Selección de múltiples carpetas con permisos persistentes (`ACTION_OPEN_DOCUMENT_TREE`).
   - Escaneo recursivo de subcarpetas optimizado para bibliotecas de +10,000 canciones.
   - Pestañas personalizables en orden y visibilidad: **Canciones, Álbumes, Artistas, Sencillos, Carpetas, Playlists, Favoritos**.
   - Función **Sencillos**: marca/desmarca pistas individuales para mostrarlas en su sección y excluirlas automáticamente de la vista de Álbumes.

3. **Letras sincronizadas (.lrc)**
   - Detección automática de archivos `.lrc` con el mismo nombre base en la misma carpeta/subcarpeta.
   - Resaltado automático con desplazamiento fluido y salto al tocar cualquier línea; muestra `"Sin letras"` si no existe `.lrc`.

4. **Ecualizador DSP propio en 32-bit Float**
   - Implementado con `ZephyrEqualizerAudioProcessor` (`Media3 BaseAudioProcessor`) usando filtros **Biquad IIR** en coma flotante de 32 bits.
   - **Modo Básico**: Graves, Medios, Agudos, Refuerzo de bajos, Virtualizer estéreo y Ganancia.
   - **Modo Avanzado**: 10 a 31 bandas paramétricas (Frecuencia, Ganancia y Factor Q), Preamp, Limitador anti-clipping, Balance L/R y gráfica de respuesta en tiempo real.
   - 13 presets integrados + creación, edición, borrado, importación/exportación JSON y asignación automática por canción o álbum.

5. **Terminal integrada y scripts `.zx`**
   - Consola dentro de la app con autocompletado, historial y comandos modulares (`CommandRegistry`) sincronizados vía DataStore.
   - Soporte de scripts ejecutables al inicio (ej. `startup.zx`).
   - Ejemplos:
     - `theme set amoled`
     - `accent set #FF4081`
     - `eq preset "Rock"`
     - `eq band 3 +4.5`
     - `ui grid 3`
     - `tabs order songs,albums,singles`
     - `crossfade 5`
     - `scan`
     - `help`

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

## Cómo compilar el APK

1. Abre la carpeta raíz del proyecto en **Android Studio** (requiere JDK 11+ y Android SDK 36).
2. Espera a que Gradle sincronice las dependencias.
3. Para generar el APK de depuración desde terminal:
   ```bash
   ./gradlew assembleDebug
   ```
   O para release:
   ```bash
   ./gradlew assembleRelease
   ```
4. El APK compilado quedará en `app/build/outputs/apk/debug/app-debug.apk`.
