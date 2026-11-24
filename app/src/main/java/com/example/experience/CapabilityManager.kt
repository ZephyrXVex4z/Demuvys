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
 * Administrador centralizado de capacidades y experiencia de MuZicBit.
 * - Persiste el modo de experiencia en un DataStore dedicado, totalmente separado de UserSettings.
 * - Decide en un único punto qué capacidades están habilitadas según el modo activo.
 * - Permite registrar nuevas capacidades futuras sin modificar las pantallas existentes.
 * - Al cambiar de modo nunca borra ajustes ni datos del usuario; solo habilita/oculta capacidades.
 */
class CapabilityManager(
    private val context: Context
) {
    private object Keys {
        val HAS_SELECTED_EXPERIENCE = booleanPreferencesKey("has_selected_experience")
        val EXPERIENCE_MODE = stringPreferencesKey("experience_mode")
        val ACKNOWLEDGED_WARNINGS = stringSetPreferencesKey("acknowledged_warnings")
        val LAST_CHANGED_AT = longPreferencesKey("last_changed_at")
    }

    private val registryState = MutableStateFlow<Map<String, CapabilityDescriptor>>(buildDefaultRegistry())

    val experienceStateFlow: Flow<ExperienceState> = context.experienceDataStore.data.map { prefs ->
        ExperienceState(
            hasSelectedExperience = prefs[Keys.HAS_SELECTED_EXPERIENCE] ?: false,
            mode = ExperienceMode.fromKey(prefs[Keys.EXPERIENCE_MODE]),
            acknowledgedWarnings = prefs[Keys.ACKNOWLEDGED_WARNINGS] ?: emptySet(),
            lastChangedAtMs = prefs[Keys.LAST_CHANGED_AT] ?: 0L
        )
    }

    val capabilitiesFlow: Flow<CapabilitySnapshot> = combine(
        experienceStateFlow,
        registryState
    ) { expState, descriptors ->
        val enabled = descriptors.values
            .filter { desc -> desc.isAvailableInCode && expState.mode.includes(desc.minimumMode) }
            .mapTo(LinkedHashSet()) { it.id }

        CapabilitySnapshot(
            experienceState = expState,
            descriptors = descriptors,
            enabledCapabilityIds = enabled
        )
    }

    suspend fun getCurrentSnapshot(): CapabilitySnapshot = capabilitiesFlow.first()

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
     * Marca una advertencia BETA/EXPERIMENTAL/INESTABLE como aceptada explícitamente por el usuario.
     */
    suspend fun acknowledgeWarning(capabilityId: String) {
        context.experienceDataStore.edit { prefs ->
            val current = prefs[Keys.ACKNOWLEDGED_WARNINGS] ?: emptySet()
            prefs[Keys.ACKNOWLEDGED_WARNINGS] = current + capabilityId
        }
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
                // === SIMPLE ===
                CapabilityDescriptor(
                    id = CapabilityIds.PLAYBACK_HI_RES,
                    title = "Motor Hi-Res 32-bit Float",
                    description = "Reproducción lossless hasta 32 bits / 384 kHz sin pérdida ni remuestreo en los 3 modos.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LIBRARY_CORE,
                    title = "Biblioteca esencial",
                    description = "Canciones, álbumes, artistas, carpetas, búsqueda, favoritos, playlists básicas y cola.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.HISTORY_STATS,
                    title = "Historial y recientes",
                    description = "Canciones reproducidas recientemente, historial y tiempo total.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SLEEP_TIMER,
                    title = "Temporizador de apagado",
                    description = "Detener la música tras X minutos o al terminar la pista actual.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.EQ_BASIC,
                    title = "Ecualizador básico y presets",
                    description = "Graves, medios, agudos, refuerzo de bajos y presets integrados.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.THEME_BASIC,
                    title = "Temas esenciales",
                    description = "Modo Claro, Oscuro y Automático según el sistema.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SETTINGS_BASIC,
                    title = "Ajustes esenciales",
                    description = "Crossfade, reproducción continua (gapless) y escaneo al abrir.",
                    minimumMode = ExperienceMode.SIMPLE
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LYRICS_VIEW,
                    title = "Letras sincronizadas (.lrc)",
                    description = "Visualización sincronizada con salto al tocar línea.",
                    minimumMode = ExperienceMode.SIMPLE
                ),

                // === AVANZADO ===
                CapabilityDescriptor(
                    id = CapabilityIds.EQ_PARAMETRIC,
                    title = "EQ paramétrico (10–31 bandas) y Limitador",
                    description = "Control por frecuencia y factor Q, limitador anti-clipping, balance L/R, Auto-EQ y JSON.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.AUDIO_DSP_PRO,
                    title = "Cadena DSP 32-bit y Perfiles de Dispositivo",
                    description = "ReplayGain, normalización, crossfeed, compresor, dither y perfiles USB DAC / Bluetooth.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.AUDIO_TECHNICAL_INFO,
                    title = "Diagnóstico e información técnica",
                    description = "Insignias de formato/kHz/bits, ruta AudioSink y DAC activo.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.METADATA_EDITOR,
                    title = "Editor de metadatos y herramientas offline",
                    description = "Edición individual y por lotes para FLAC/MP3/M4A, duplicados y distribución de calidad.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.SINGLES_AND_SMART_PLAYLISTS,
                    title = "Sencillos y Playlists inteligentes",
                    description = "Sección de sencillos y listas dinámicas con reglas personalizadas.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.CUSTOMIZATION_FULL,
                    title = "Personalización completa",
                    description = "AMOLED, acento/tema de portada, forma de onda, gestos, swipe, fondos, pestañas y letras.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.FOLDER_MANAGEMENT,
                    title = "Gestión de carpetas SAF",
                    description = "Añadir, organizar y quitar carpetas persistentes de biblioteca.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.FILE_EXPLORER,
                    title = "Explorador de archivos local",
                    description = "Navegación por almacenamiento interno/SD, reproducción externa, copia/movimiento y recientes.",
                    minimumMode = ExperienceMode.ADVANCED
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.BACKUP_RESTORE,
                    title = "Respaldo y restauración JSON",
                    description = "Exportar e importar ajustes, playlists y presets offline.",
                    minimumMode = ExperienceMode.ADVANCED
                ),

                // === EXPERIMENTAL Y EN BETA ===
                CapabilityDescriptor(
                    id = CapabilityIds.TERMINAL_SHELL,
                    title = "Terminal integrada MuZicBit",
                    description = "Consola interactiva de comandos, alias persistentes e inspección en vivo.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "La Terminal permite alterar múltiples parámetros del reproductor y DSP en tiempo real. Úsala con precaución."
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.ZX_SCRIPTING,
                    title = "Motor de scripts .zx (Sandbox)",
                    description = "Automatización segura con variables, condicionales y funciones.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "Los scripts .zx están en fase BETA y pueden modificar ajustes de interfaz y audio al ejecutarse."
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_LUFS,
                    title = "Zephyr Lab: Análisis LUFS (BS.1770)",
                    description = "Medición Momentánea, Corto Plazo, Integrada, True Peak dBTP y análisis offline completo.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.EXPERIMENTAL,
                    warningMessage = "El análisis LUFS continuo ejecuta filtros de ponderación K sobre audio 32-bit en tiempo real y aumenta el consumo de CPU/batería."
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_CONVOLVER_IR,
                    title = "Zephyr Lab: Convolver IR (FFT)",
                    description = "Convolución acústica particionada con archivos .wav externos o presets de sala.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.EXPERIMENTAL,
                    warningMessage = "El Convolver IR está en fase EXPERIMENTAL: impulsos muy largos o con mucha ganancia pueden generar picos de CPU, latencia o saturación."
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.LAB_VISUALIZERS,
                    title = "Zephyr Lab: Visualizadores avanzados",
                    description = "Osciloscopio PCM, Halo Radial, Espejo Dual y Medidor VU + LUFS.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.BETA,
                    warningMessage = "Los visualizadores experimentales están en BETA y realizan renderizado continuo de alta frecuencia."
                ),
                CapabilityDescriptor(
                    id = CapabilityIds.DEVELOPER_TOOLS,
                    title = "Herramientas de desarrollo e inspector",
                    description = "Registro de capacidades activas, estado del administrador centralizado y diagnóstico de laboratorio.",
                    minimumMode = ExperienceMode.EXPERIMENTAL,
                    stability = FeatureStability.UNSTABLE,
                    warningMessage = "Estas herramientas muestran estado interno de laboratorio y funciones marcadas como INESTABLES para pruebas avanzadas."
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
