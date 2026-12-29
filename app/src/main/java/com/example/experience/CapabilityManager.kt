package com.example.experience

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.logging.LogCategory
import com.example.logging.ZephyrLogManager
import com.example.model.LibraryTab
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

private val Context.experienceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "muzicbit_experience"
)

/**
 * Administrador centralizado de capacidades y experiencia de Demuvys.
 * - Persiste el modo de experiencia y plugins desactivados en un DataStore dedicado, separado de UserSettings.
 * - Decide en un único punto qué capacidades están habilitadas según el modo activo y toggles individuales.
 * - Nunca permite desactivar la reproducción principal (PLAYBACK_HI_RES / LIBRARY_CORE).
 * - Permite registrar nuevas capacidades/plugins futuros sin modificar pantallas.
 */
class CapabilityManager(
    private val context: Context,
    private val logManager: ZephyrLogManager? = null
) {
    private object Keys {
        val HAS_SELECTED_EXPERIENCE = booleanPreferencesKey("has_selected_experience")
        val EXPERIENCE_MODE = stringPreferencesKey("experience_mode")
        val ACKNOWLEDGED_WARNINGS = stringSetPreferencesKey("acknowledged_warnings")
        val DISABLED_CAPABILITIES = stringSetPreferencesKey("disabled_capabilities")
        val ENABLED_OPT_IN_CAPABILITIES = stringSetPreferencesKey("enabled_optin_capabilities")
        val LAST_CHANGED_AT = longPreferencesKey("last_changed_at")
    }

    private val registryState = MutableStateFlow<Map<String, CapabilityDescriptor>>(buildDefaultRegistry())

    val experienceStateFlow: Flow<ExperienceState> = context.experienceDataStore.data.map { prefs ->
        ExperienceState(
            hasSelectedExperience = prefs[Keys.HAS_SELECTED_EXPERIENCE] ?: false,
            mode = ExperienceMode.fromKey(prefs[Keys.EXPERIENCE_MODE]),
            acknowledgedWarnings = prefs[Keys.ACKNOWLEDGED_WARNINGS] ?: emptySet(),
            disabledCapabilities = prefs[Keys.DISABLED_CAPABILITIES] ?: emptySet(),
            enabledOptInCapabilities = prefs[Keys.ENABLED_OPT_IN_CAPABILITIES] ?: emptySet(),
            lastChangedAtMs = prefs[Keys.LAST_CHANGED_AT] ?: 0L
        )
    }

    val capabilitiesFlow: Flow<CapabilitySnapshot> = combine(
        experienceStateFlow,
        registryState
    ) { expState, descriptors ->
        val enabled = descriptors.values
            .filter { desc ->
                if (!desc.isAvailableInCode || !expState.mode.includes(desc.minimumMode)) {
                    false
                } else if (desc.enabledByDefault) {
                    !desc.canBeDisabledIndividually || desc.id !in expState.disabledCapabilities
                } else {
                    desc.id in expState.enabledOptInCapabilities && desc.id !in expState.disabledCapabilities
                }
            }
            .mapTo(LinkedHashSet()) { it.id }

        CapabilitySnapshot(
            experienceState = expState,
            descriptors = descriptors,
            enabledCapabilityIds = enabled
        )
    }

    suspend fun getCurrentSnapshot(): CapabilitySnapshot = capabilitiesFlow.first()

    suspend fun getCurrentExperienceState(): ExperienceState = experienceStateFlow.first()

    suspend fun getCurrentMode(): ExperienceMode = experienceStateFlow.first().mode

    suspend fun isEnabled(capabilityId: String): Boolean =
        getCurrentSnapshot().isEnabled(capabilityId)

    /**
     * Registra una capacidad adicional en tiempo de ejecución para extender la app en el futuro
     * sin necesidad de duplicar lógica condicional en las pantallas.
     */
    fun registerCapability(descriptor: CapabilityDescriptor) {
        registryState.update { current ->
            current + (descriptor.id to descriptor)
        }
        logManager?.i(LogCategory.CAPABILITY, "CapabilityManager", "Capacidad registrada: ${descriptor.id} (${descriptor.minimumMode.key})")
    }

    /**
     * Guarda la elección inicial de primer inicio.
     */
    suspend fun completeInitialSelection(mode: ExperienceMode) {
        context.experienceDataStore.edit { prefs ->
            prefs[Keys.HAS_SELECTED_EXPERIENCE] = true
            prefs[Keys.EXPERIENCE_MODE] = mode.key
            prefs[Keys.LAST_CHANGED_AT] = System.currentTimeMillis()
        }
        logManager?.i(LogCategory.CAPABILITY, "CapabilityManager", "Experiencia inicial seleccionada: ${mode.title}")
    }

    /**
     * Cambia la experiencia en cualquier momento conservando absolutamente todos los ajustes y datos.
     */
    suspend fun switchExperience(
        newMode: ExperienceMode,
        hasCustomStartupScript: Boolean = false
    ): ExperienceSwitchResult {
        val currentState = experienceStateFlow.first()
        val prevMode = currentState.mode

        context.experienceDataStore.edit { prefs ->
            prefs[Keys.HAS_SELECTED_EXPERIENCE] = true
            prefs[Keys.EXPERIENCE_MODE] = newMode.key
            prefs[Keys.LAST_CHANGED_AT] = System.currentTimeMillis()
        }

        if (prevMode == newMode) {
            return ExperienceSwitchResult(
                previousMode = prevMode,
                newMode = newMode,
                requiresRestart = false,
                message = "Ya estás usando el modo ${newMode.title}."
            )
        }

        logManager?.i(LogCategory.CAPABILITY, "CapabilityManager", "Cambio de experiencia: ${prevMode.title} -> ${newMode.title}")

        val needsRestart = newMode == ExperienceMode.EXPERIMENTAL && hasCustomStartupScript
        val msg = if (needsRestart) {
            "Cambiado a ${newMode.title}. Tus datos y ajustes se conservan; reinicia la app si deseas ejecutar tu script .zx de inicio."
        } else {
            "Experiencia cambiada a ${newMode.title}. Tus datos y ajustes se conservan intactos."
        }

        return ExperienceSwitchResult(
            previousMode = prevMode,
            newMode = newMode,
            requiresRestart = needsRestart,
            message = msg
        )
    }

    /**
     * Activa o desactiva individualmente un plugin o función beta/experimental sin afectar
     * nunca a la reproducción principal ni a los datos del usuario.
     */
    suspend fun setCapabilityEnabled(capabilityId: String, enabled: Boolean): Result<String> {
        val desc = registryState.value[capabilityId]
            ?: return Result.failure(IllegalArgumentException("Plugin o capacidad '$capabilityId' no encontrada."))
        if (!desc.isAvailableInCode) {
            return Result.failure(IllegalStateException("'${desc.title}' aún no está disponible (Próximamente)."))
        }
        if (!enabled && !desc.canBeDisabledIndividually) {
            return Result.failure(IllegalStateException("'${desc.title}' forma parte de la reproducción esencial y no puede desactivarse."))
        }
        context.experienceDataStore.edit { prefs ->
            if (desc.enabledByDefault) {
                val current = prefs[Keys.DISABLED_CAPABILITIES] ?: emptySet()
                prefs[Keys.DISABLED_CAPABILITIES] = if (enabled) {
                    current - capabilityId
                } else {
                    current + capabilityId
                }
            } else {
                val currentOptIn = prefs[Keys.ENABLED_OPT_IN_CAPABILITIES] ?: emptySet()
                prefs[Keys.ENABLED_OPT_IN_CAPABILITIES] = if (enabled) {
                    currentOptIn + capabilityId
                } else {
                    currentOptIn - capabilityId
                }
                val currentDisabled = prefs[Keys.DISABLED_CAPABILITIES] ?: emptySet()
                if (enabled && capabilityId in currentDisabled) {
                    prefs[Keys.DISABLED_CAPABILITIES] = currentDisabled - capabilityId
                }
            }
            prefs[Keys.LAST_CHANGED_AT] = System.currentTimeMillis()
        }
        val stateLabel = if (enabled) "activado" else "desactivado"
        logManager?.i(LogCategory.CAPABILITY, "Plugins", "Plugin '${desc.title}' ($capabilityId) $stateLabel individualmente.")
        return Result.success("'${desc.title}' $stateLabel.")
    }

    /**
     * Restaura modo y toggles de capacidades desde un punto de restauración guardado.
     */
    suspend fun restoreExperienceState(
        mode: ExperienceMode,
        disabledCapabilities: Set<String>,
        acknowledgedWarnings: Set<String>,
        enabledOptInCapabilities: Set<String> = emptySet()
    ) {
        context.experienceDataStore.edit { prefs ->
            prefs[Keys.HAS_SELECTED_EXPERIENCE] = true
            prefs[Keys.EXPERIENCE_MODE] = mode.key
            prefs[Keys.DISABLED_CAPABILITIES] = disabledCapabilities
            prefs[Keys.ENABLED_OPT_IN_CAPABILITIES] = enabledOptInCapabilities
            prefs[Keys.ACKNOWLEDGED_WARNINGS] = acknowledgedWarnings
            prefs[Keys.LAST_CHANGED_AT] = System.currentTimeMillis()
        }
        logManager?.i(
            LogCategory.CAPABILITY,
            "Snapshot",
            "Estado de experiencia restaurado: ${mode.title} (${disabledCapabilities.size} plugins desactivados)."
        )
    }

    /**
     * Marca una advertencia BETA/EXPERIMENTAL/INESTABLE como aceptada explícitamente por el usuario.
     */
    suspend fun acknowledgeWarning(capabilityId: String) {
        context.experienceDataStore.edit { prefs ->
            val current = prefs[Keys.ACKNOWLEDGED_WARNINGS] ?: emptySet()
            prefs[Keys.ACKNOWLEDGED_WARNINGS] = current + capabilityId
        }
    }

    suspend fun resetForTesting() {
        context.experienceDataStore.edit { it.clear() }
    }

    companion object {
        fun allowedLibraryTabs(
            snapshot: CapabilitySnapshot,
            userConfiguredTabs: List<LibraryTab>
        ): List<LibraryTab> {
            val filtered = userConfiguredTabs.filter { tab ->
                when (tab) {
                    LibraryTab.SINGLES -> snapshot.isEnabled(CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
                    else -> true
                }
            }
            return filtered.ifEmpty { listOf(LibraryTab.SONGS) }
        }

        private fun buildDefaultRegistry(): Map<String, CapabilityDescriptor> {
            val list = listOf(
                // === SIMPLE (Reproducción esencial: no desactivable individualmente) ===
                CapabilityDescriptor(
                    id = CapabilityIds.PLAYBACK_HI_RES,
                    title = "Motor Hi-Res 32-bit Float",
                    description = "Reproducción lossless hasta 32 bits / 384 kHz sin pérdida ni remuestreo en los 3 modos.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LIBRARY_CORE,
                    title = "Biblioteca esencial",
                    description = "Canciones, álbumes, artistas, carpetas, búsqueda, favoritos, playlists básicas y cola.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.HISTORY_STATS,
                    title = "Historial y recientes",
                    description = "Canciones reproducidas recientemente, historial y tiempo total.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SLEEP_TIMER,
                    title = "Temporizador de apagado",
                    description = "Detener la música tras X minutos o al terminar la pista actual.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.EQ_BASIC,
                    title = "Ecualizador básico y presets",
                    description = "Graves, medios, agudos, refuerzo de bajos y presets integrados.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.THEME_BASIC,
                    title = "Temas esenciales",
                    description = "Modo Claro, Oscuro y Automático según el sistema.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SETTINGS_BASIC,
                    title = "Ajustes esenciales",
                    description = "Crossfade, reproducción continua (gapless) y escaneo al abrir.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LYRICS_VIEW,
                    title = "Letras sincronizadas (.lrc)",
                    description = "Visualización sincronizada con salto al tocar línea.",
                    minimumMode = ExperienceMode.SIMPLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LASTFM_SERVICES,
                    title = "Servicios externos (Last.fm / Libre.fm)",
                    description = "Scrobbling en la nube opcional, Likes, Actividad, Bios y Descubrir (desactivado por defecto).",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.CUSTOM_ICONS_CORE,
                    title = "Motor vectorial AppIcons y portadas generadas",
                    description = "Iconos SVG nativos sin imágenes raster por defecto y carátulas deterministas.",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.TYPOGRAPHY_BASIC,
                    title = "Fuentes esenciales y del sistema",
                    description = "Selector base de fuente del sistema y tipografías integradas incluidas.",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.RATINGS_CORE,
                    title = "Calificaciones con estrellas",
                    description = "Estrellas tocables, calificación en lote y promedio por álbum, artista o playlist.",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.CAST_STREAMING,
                    title = "Google Cast / Chromecast",
                    description = "Transmisión de cola por Wi-Fi con servidor HTTP temporal seguro, metadatos y control remoto.",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SAFE_VOLUME_CORE,
                    title = "Protección auditiva esencial (Volumen seguro)",
                    description = "Presets rápidos de volumen seguro, tope protector mientras reproduce y aviso de límite activo.",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.TRANSITION_MANUAL_BASIC,
                    title = "Transición suave al cambiar de canción",
                    description = "Fundido por muestra sin chasquidos al saltar manualmente entre pistas (50–1500 ms).",
                    minimumMode = ExperienceMode.SIMPLE,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = false
                ),

                // === AVANZADO ===
                CapabilityDescriptor(
                    id = CapabilityIds.EQ_PARAMETRIC,
                    title = "EQ paramétrico (10–31 bandas) y Limitador",
                    description = "Control por frecuencia y factor Q, limitador anti-clipping, balance L/R, Auto-EQ y JSON.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.EQ_ADAPTIVE,
                    title = "EQ adaptativo dinámico",
                    description = "Capa correctiva en tiempo real sobre el ecualizador según análisis espectral y género (máx. ±6 dB).",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.BETA,
                    warningMessage = "El EQ adaptativo está en BETA: analiza 5 bandas en tiempo real y aplica hasta ±6 dB de corrección sobre tu curva actual.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.AUDIO_DSP_PRO,
                    title = "Cadena DSP 32-bit y Perfiles de Dispositivo",
                    description = "ReplayGain, normalización, crossfeed, compresor, dither y perfiles USB DAC / Bluetooth.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.AUDIO_TECHNICAL_INFO,
                    title = "Diagnóstico e información técnica",
                    description = "Insignias de formato/kHz/bits, ruta AudioSink y DAC activo.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.METADATA_EDITOR,
                    title = "Editor de metadatos y herramientas offline",
                    description = "Edición individual y por lotes para FLAC/MP3/M4A, duplicados y distribución de calidad.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SINGLES_AND_SMART_PLAYLISTS,
                    title = "Sencillos y Playlists inteligentes",
                    description = "Sección de sencillos y listas dinámicas con reglas personalizadas.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.CUSTOMIZATION_FULL,
                    title = "Personalización completa",
                    description = "AMOLED, acento/tema de portada, forma de onda, gestos, swipe, fondos, pestañas y letras.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.FOLDER_MANAGEMENT,
                    title = "Gestión de carpetas SAF",
                    description = "Añadir, organizar y quitar carpetas persistentes de biblioteca.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.FILE_EXPLORER,
                    title = "Explorador de archivos local",
                    description = "Navegación por almacenamiento interno/SD, reproducción externa, copia/movimiento y recientes.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.BACKUP_RESTORE,
                    title = "Respaldo y restauración JSON",
                    description = "Exportar e importar ajustes, playlists y presets offline.",
                    minimumMode = ExperienceMode.ADVANCED,
                    canBeDisabledIndividually = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.CUSTOM_ICONS_ADVANCED,
                    title = "Iconos personalizados y paquetes SVG/JSON",
                    description = "Estilos Minimal/Moderno/Bold/Sharp/Personalizado, ajustes finos e importación de paquetes SVG.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.ONLINE_LYRICS_AUTO,
                    title = "Letras online automáticas y auto-mejora",
                    description = "Auto-búsqueda en segundo plano, cola de reintento, reemplazo solo por mayor calidad y mejora masiva.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.TYPOGRAPHY_ADVANCED,
                    title = "Sistema avanzado de fuentes y zonas",
                    description = "Importación SAF, buscador opcional Fontsource, fuentes por zona, ejes variables, presets y paquetes JSON.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.RATINGS_ADVANCED,
                    title = "Filtros, orden y estadísticas de estrellas",
                    description = "Filtros por calificación, orden por estrellas, distribución y mejores canciones.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.RATINGS_ONLINE,
                    title = "Valoraciones y popularidad online (opcional)",
                    description = "Consulta puntuaciones comunitarias (MusicBrainz, Discogs) y popularidad (Last.fm) con caché local (apagado por defecto).",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SAFE_VOLUME_ADVANCED,
                    title = "Protección auditiva avanzada y exposición",
                    description = "Límites por salida (altavoz/cable/BT/USB), techo digital, Modo noche, arranque suave, gráficas de exposición y bloqueo PIN.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.MIXED_PLAYLISTS_CUSTOM,
                    title = "Playlists mixeadas con transiciones por par",
                    description = "Configura transiciones personalizadas (Crossfade, Filtro, Eco, Reverb, Corte, beats/ms, cue-in/out y BPM) en cada playlist y reprodúcelas o expórtalas.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.STABLE,
                    canBeDisabledIndividually = true
                ),

                // === EXPERIMENTAL Y EN BETA (cada plugin desactivable por separado) ===
                CapabilityDescriptor(
                    id = CapabilityIds.TERMINAL_SHELL,
                    title = "Terminal integrada Demuvys",
                    description = "Consola interactiva de comandos, alias persistentes e inspección en vivo.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "La Terminal permite alterar múltiples parámetros del reproductor y DSP en tiempo real. Úsala con precaución.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.ZX_SCRIPTING,
                    title = "Editor y motor de scripts .zx",
                    description = "Editor con análisis de sandbox, permiso previo en operaciones sensibles y automatización segura.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "Los scripts .zx están en fase BETA y pueden modificar ajustes de interfaz y audio al ejecutarse.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.MACROS_CUSTOM_COMMANDS,
                    title = "Macros y comandos personalizados",
                    description = "Secuencias reutilizables y comandos propios integrados en la Terminal.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "Las macros y comandos personalizados ejecutan múltiples pasos encadenados sobre la app.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LOGS_VIEWER,
                    title = "Visor de logs y archivo de errores",
                    description = "Stream en tiempo real de audio, scripts y sistema junto al historial persistente de fallos.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "El visor captura eventos internos de diagnóstico en tiempo real y conserva registros de errores en disco.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_LUFS,
                    title = "Demuvys Lab: Análisis LUFS (BS.1770)",
                    description = "Medición Momentánea, Corto Plazo, Integrada, True Peak dBTP y análisis offline completo.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.EXPERIMENTAL,
                    warningMessage = "El análisis LUFS continuo ejecuta filtros de ponderación K sobre audio 32-bit en tiempo real y aumenta el consumo de CPU/batería.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_CONVOLVER_IR,
                    title = "Demuvys Lab: Convolver IR (FFT)",
                    description = "Convolución acústica particionada con archivos .wav externos o presets de sala.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.EXPERIMENTAL,
                    warningMessage = "El Convolver IR está en fase EXPERIMENTAL: impulsos muy largos o con mucha ganancia pueden generar picos de CPU, latencia o saturación.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_VISUALIZERS,
                    title = "Demuvys Lab: Visualizadores avanzados",
                    description = "Osciloscopio PCM, Halo Radial, Espejo Dual y Medidor VU + LUFS.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "Los visualizadores experimentales están en BETA y realizan renderizado continuo de alta frecuencia.",
                    canBeDisabledIndividually = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_DJ_MODE,
                    title = "Demuvys Lab: Modo DJ (Motor separado)",
                    description = "Mesa doble deck con decodificación PCM 32-bit propia, AudioTrack baja latencia, SYNC/BPM/key-lock, EQ/Kill, FX, 8 hot cues, loops y grabación en vivo (desactivado por defecto).",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "El Modo DJ está en fase BETA: usa un motor de audio independiente en PCM 32-bit con alto uso de CPU/RAM. Nunca altera el reproductor principal ni su ecualizador, pero puede experimentar cortes si el buffer es muy bajo.",
                    canBeDisabledIndividually = true,
                    enabledByDefault = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_DJ_MIX_BUILDER,
                    title = "Demuvys Lab: Constructor de Mezclas + AutoDJ",
                    description = "Editor timeline de sesiones, transiciones por beats/efectos, AutoDJ por BPM y tonalidad y renderizado offline en servicio (desactivado por defecto).",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.UNSTABLE,
                    warningMessage = "El Constructor de Mezclas y AutoDJ está en fase INESTABLE/BETA: decodifica y mezcla pistas completas fuera de línea en PCM 32-bit float, consumiendo memoria y batería adicionales durante el render.",
                    canBeDisabledIndividually = true,
                    enabledByDefault = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.TRANSITION_REAL_CROSSFADE,
                    title = "Crossfade real superpuesto (BETA)",
                    description = "Superpone la cola de la pista saliente con la entrada de la siguiente usando un segundo motor de audio sincronizado.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "El Crossfade real está en fase BETA: abre temporalmente un segundo decodificador y cadena DSP aislada durante cada transición. Si ocurre un error o usas Cast, cae al fundido simple.",
                    canBeDisabledIndividually = true,
                    enabledByDefault = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.AUTO_MIX_PLAYLISTS,
                    title = "Mezcla automática de playlists (BETA)",
                    description = "Analiza BPM, tonalidad Camelot y energía para elegir transiciones y emparejar tempo (±8%) automáticamente.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "La Mezcla automática está en fase BETA: analiza tus pistas en segundo plano y ajusta automáticamente tipos, duración y tempo (±8% máx.) entre pares.",
                    canBeDisabledIndividually = true,
                    enabledByDefault = false
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.AI_ASSISTANT,
                    title = "Asistente IA conversacional (BETA)",
                    description = "Asistente musical con tu propia clave API (DeepSeek, Gemini u OpenAI compatible) para consultar y reproducir tu biblioteca.",
                    minimumMode = ExperienceMode.ADVANCED,
                    stability = FeatureStability.BETA,
                    warningMessage = com.example.model.AI_BETA_WARNING_MESSAGE,
                    canBeDisabledIndividually = true,
                    enabledByDefault = true
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.DEVELOPER_TOOLS,
                    title = "Herramientas de desarrollo e inspector",
                    description = "Control individual de plugins beta, puntos de restauración de configuración e inspector.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.UNSTABLE,
                    warningMessage = "Estas herramientas muestran estado interno de laboratorio y controles de plugins marcados como INESTABLES.",
                    canBeDisabledIndividually = false
                ),

                // === PRÓXIMAMENTE (no simuladas) ===
                CapabilityDescriptor(
                    id = CapabilityIds.UPCOMING_LAN_SYNC,
                    title = "Sincronización local P2P (Red doméstica)",
                    description = "Compartir listas e historial entre tus dispositivos en Wi-Fi local sin nube.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.COMING_SOON
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.UPCOMING_PLUGIN_CHAIN,
                    title = "Cadena modular DSP extensible",
                    description = "Reordenar y apilar módulos experimentales personalizados de audio 32-bit.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.COMING_SOON
                )
            )
            return list.associateBy { it.id }
        }
    }
}
