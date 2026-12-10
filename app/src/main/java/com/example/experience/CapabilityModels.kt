package com.example.experience

/**
 * Los 3 modos de experiencia de MuZicBit / Zephyr sobre la misma base de código y motor de audio.
 */
enum class ExperienceMode(
    val key: String,
    val title: String,
    val shortLabel: String,
    val tagline: String,
    val description: String
) {
    SIMPLE(
        key = "simple",
        title = "Simple y básico",
        shortLabel = "Simple",
        tagline = "Directo y ligero",
        description = "Escuchar música local sin configurar demasiado."
    ),
    ADVANCED(
        key = "advanced",
        title = "Avanzado y libre",
        shortLabel = "Avanzado",
        tagline = "Control total",
        description = "Personalizar interfaz, audio y comportamiento."
    ),
    EXPERIMENTAL(
        key = "experimental",
        title = "Experimental y en BETA",
        shortLabel = "Experimental",
        tagline = "Lab & Shell .zx",
        description = "Terminal, scripts, funciones beta y herramientas de desarrollo."
    );

    fun includes(required: ExperienceMode): Boolean = this.ordinal >= required.ordinal

    companion object {
        fun fromKey(key: String?): ExperienceMode =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: SIMPLE
    }
}

/**
 * Nivel de madurez de cada capacidad registrada.
 */
enum class FeatureStability(val badgeLabel: String?) {
    STABLE(null),
    BETA("BETA"),
    EXPERIMENTAL("EXPERIMENTAL"),
    UNSTABLE("INESTABLE"),
    COMING_SOON("Próximamente");

    val requiresWarningBeforeEnable: Boolean
        get() = this == BETA || this == EXPERIMENTAL || this == UNSTABLE
}

/**
 * Identificadores centralizados de capacidades de la app.
 * El administrador está abierto a nuevas claves registradas dinámicamente en tiempo de ejecución.
 */
object CapabilityIds {
    // Simple (presente en los 3 modos)
    const val PLAYBACK_HI_RES = "playback_hi_res"
    const val LIBRARY_CORE = "library_core"
    const val HISTORY_STATS = "history_stats"
    const val SLEEP_TIMER = "sleep_timer"
    const val EQ_BASIC = "eq_basic"
    const val THEME_BASIC = "theme_basic"
    const val SETTINGS_BASIC = "settings_basic"
    const val LYRICS_VIEW = "lyrics_view"
    const val RATINGS_CORE = "ratings_core"
    const val CAST_STREAMING = "cast_streaming"
    const val SAFE_VOLUME_CORE = "safe_volume_core"
    const val TRANSITION_MANUAL_BASIC = "transition_manual_basic"

    // Avanzado (Simple + todo lo avanzado)
    const val EQ_PARAMETRIC = "eq_parametric"
    const val EQ_ADAPTIVE = "eq_adaptive"
    const val AUDIO_DSP_PRO = "audio_dsp_pro"
    const val AUDIO_TECHNICAL_INFO = "audio_technical_info"
    const val METADATA_EDITOR = "metadata_editor"
    const val SINGLES_AND_SMART_PLAYLISTS = "singles_and_smart_playlists"
    const val CUSTOMIZATION_FULL = "customization_full"
    const val FOLDER_MANAGEMENT = "folder_management"
    const val FILE_EXPLORER = "file_explorer"
    const val BACKUP_RESTORE = "backup_restore"
    const val LASTFM_SERVICES = "lastfm_services"
    const val CUSTOM_ICONS_CORE = "custom_icons_core"
    const val CUSTOM_ICONS_ADVANCED = "custom_icons_advanced"
    const val ONLINE_LYRICS_AUTO = "online_lyrics_auto"
    const val TYPOGRAPHY_BASIC = "typography_basic"
    const val TYPOGRAPHY_ADVANCED = "typography_advanced"
    const val RATINGS_ADVANCED = "ratings_advanced"
    const val RATINGS_ONLINE = "ratings_online"
    const val SAFE_VOLUME_ADVANCED = "safe_volume_advanced"
    const val MIXED_PLAYLISTS_CUSTOM = "mixed_playlists_custom"
    const val AI_ASSISTANT = "ai_assistant"

    // Experimental y en BETA (Avanzado + terminal, scripts, macros, logs y Lab)
    const val TERMINAL_SHELL = "terminal_shell"
    const val ZX_SCRIPTING = "zx_scripting"
    const val MACROS_CUSTOM_COMMANDS = "macros_custom_commands"
    const val LOGS_VIEWER = "logs_viewer"
    const val LAB_LUFS = "lab_lufs"
    const val LAB_CONVOLVER_IR = "lab_convolver_ir"
    const val LAB_VISUALIZERS = "lab_visualizers"
    const val LAB_DJ_MODE = "lab_dj_mode"
    const val LAB_DJ_MIX_BUILDER = "lab_dj_mix_builder"
    const val TRANSITION_REAL_CROSSFADE = "transition_real_crossfade"
    const val AUTO_MIX_PLAYLISTS = "auto_mix_playlists"
    const val DEVELOPER_TOOLS = "developer_tools"

    // Funciones futuras declaradas (no simuladas)
    const val UPCOMING_LAN_SYNC = "upcoming_lan_sync"
    const val UPCOMING_PLUGIN_CHAIN = "upcoming_plugin_chain"
}

/**
 * Descriptor de una función o capacidad controlada por el administrador centralizado.
 */
data class CapabilityDescriptor(
    val id: String,
    val title: String,
    val description: String,
    val minimumMode: ExperienceMode,
    val stability: FeatureStability = FeatureStability.STABLE,
    val warningMessage: String? = null,
    val requiresRestartOnEnable: Boolean = false,
    val canBeDisabledIndividually: Boolean = false,
    val enabledByDefault: Boolean = true
) {
    val isAvailableInCode: Boolean
        get() = stability != FeatureStability.COMING_SOON
}

/**
 * Estado persistido en DataStore separado de los ajustes individuales.
 */
data class ExperienceState(
    val hasSelectedExperience: Boolean = false,
    val mode: ExperienceMode = ExperienceMode.SIMPLE,
    val acknowledgedWarnings: Set<String> = emptySet(),
    val disabledCapabilities: Set<String> = emptySet(),
    val enabledOptInCapabilities: Set<String> = emptySet(),
    val lastChangedAtMs: Long = 0L
)

/**
 * Resultado al cambiar la experiencia desde Ajustes.
 */
data class ExperienceSwitchResult(
    val previousMode: ExperienceMode,
    val newMode: ExperienceMode,
    val requiresRestart: Boolean,
    val message: String
)

/**
 * Instantánea reactiva usada por las pantallas y ViewModels sin lógica duplicada.
 */
data class CapabilitySnapshot(
    val experienceState: ExperienceState = ExperienceState(),
    val descriptors: Map<String, CapabilityDescriptor> = emptyMap(),
    val enabledCapabilityIds: Set<String> = emptySet()
) {
    val mode: ExperienceMode get() = experienceState.mode
    val hasSelectedExperience: Boolean get() = experienceState.hasSelectedExperience

    fun isEnabled(capabilityId: String): Boolean = capabilityId in enabledCapabilityIds

    fun isDisabledIndividually(capabilityId: String): Boolean {
        val desc = descriptors[capabilityId] ?: return false
        return if (desc.enabledByDefault) {
            capabilityId in experienceState.disabledCapabilities
        } else {
            capabilityId !in experienceState.enabledOptInCapabilities
        }
    }

    fun descriptor(capabilityId: String): CapabilityDescriptor? = descriptors[capabilityId]

    fun requiresWarning(capabilityId: String): Boolean {
        val desc = descriptors[capabilityId] ?: return false
        return desc.stability.requiresWarningBeforeEnable &&
            capabilityId !in experienceState.acknowledgedWarnings
    }

    fun experimentalAndUpcomingDescriptors(): List<CapabilityDescriptor> =
        descriptors.values.filter { it.minimumMode == ExperienceMode.EXPERIMENTAL }

    fun toggleablePluginDescriptors(): List<CapabilityDescriptor> =
        descriptors.values.filter { it.isAvailableInCode && it.canBeDisabledIndividually && mode.includes(it.minimumMode) }

    fun allDescriptors(): List<CapabilityDescriptor> = descriptors.values.toList()
}
