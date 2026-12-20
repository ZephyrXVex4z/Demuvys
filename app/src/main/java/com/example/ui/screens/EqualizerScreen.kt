package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.CapabilityDescriptor
import com.example.experience.CapabilityIds
import com.example.model.AdaptiveEqBands
import com.example.model.AdaptiveEqMode
import com.example.model.AdaptiveEqSpeed
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.EqBandConfig
import com.example.model.EqMode
import com.example.model.EqPreset
import com.example.model.EqualizerLiveDiagnostics
import com.example.ui.components.AudioQualityBadge
import com.example.ui.components.DeviceProfilesPanel
import com.example.ui.components.DspEffectsPanel
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.rememberRestorableScrollState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.navigation.BackPriority
import com.example.navigation.RegisterBackConsumer
import com.example.ui.components.SectionBackButton
import com.example.ui.viewmodel.EqualizerViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private enum class EqTabSection(val key: String, val label: String) {
    EQ("eq", "Ecualizador"),
    DSP("dsp", "DSP 32-bit"),
    DEVICES("devices", "Dispositivos")
}

/**
 * Pantalla del Ecualizador propio implementado con AudioProcessor Biquad en 32-bit float.
 * Incluye Modo Básico, Modo Avanzado (10 a 31 bandas), gráfica de respuesta en tiempo real,
 * limitador anti-clipping, balance L/R, gestión/import/export de presets y Auto-EQ por pista/álbum.
 */
@Composable
fun EqualizerScreen(
    equalizerViewModel: EqualizerViewModel,
    onOpenDrawer: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val caps = LocalCapabilities.current
    val canParametric = caps.isEnabled(CapabilityIds.EQ_PARAMETRIC)
    val canAdaptive = caps.isEnabled(CapabilityIds.EQ_ADAPTIVE)
    val canDsp = caps.isEnabled(CapabilityIds.AUDIO_DSP_PRO)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)

    val eqState by equalizerViewModel.eqState.collectAsStateWithLifecycle()
    val eqLiveDiag by equalizerViewModel.eqLiveDiagnostics.collectAsStateWithLifecycle()
    val presets by equalizerViewModel.presets.collectAsStateWithLifecycle()
    val statusMessage by equalizerViewModel.statusMessage.collectAsStateWithLifecycle()
    val dspSettings by equalizerViewModel.dspSettings.collectAsStateWithLifecycle()
    val dspTelemetry by equalizerViewModel.dspTelemetry.collectAsStateWithLifecycle()
    val dspBypassedActive by equalizerViewModel.dspBypassedActive.collectAsStateWithLifecycle()
    val activeDevice by equalizerViewModel.activeDevice.collectAsStateWithLifecycle()
    val connectedDevices by equalizerViewModel.connectedDevices.collectAsStateWithLifecycle()
    val deviceAutoSwitch by equalizerViewModel.deviceProfilesAutoSwitch.collectAsStateWithLifecycle()
    val deviceProfiles by equalizerViewModel.deviceProfiles.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            equalizerViewModel.clearMessage()
        }
    }

    val memoryStore = LocalUiMemoryStore.current
    val animLevel = LocalAnimationLevel.current
    val coroutineScope = rememberCoroutineScope()
    val memoryRevision by remember(memoryStore) {
        memoryStore?.revision ?: MutableStateFlow(0L)
    }.collectAsStateWithLifecycle()
    val initialEqSection = remember(memoryStore) {
        val key = memoryStore?.getEqualizerMemory()?.activeSectionKey
        EqTabSection.entries.find { it.name == key || it.key == key } ?: EqTabSection.EQ
    }
    var activeSection by rememberSaveable { mutableStateOf(initialEqSection) }
    var userInteractedEq by rememberSaveable { mutableStateOf(false) }
    var appliedHydratedEq by rememberSaveable { mutableStateOf(initialEqSection != EqTabSection.EQ) }

    LaunchedEffect(memoryRevision) {
        if (userInteractedEq || appliedHydratedEq || memoryRevision <= 0L) return@LaunchedEffect
        val key = memoryStore?.getEqualizerMemory()?.activeSectionKey ?: return@LaunchedEffect
        val restored = EqTabSection.entries.find { it.name == key || it.key == key }
        if (restored != null && restored != EqTabSection.EQ) {
            activeSection = restored
            appliedHydratedEq = true
        }
    }

    LaunchedEffect(activeSection, userInteractedEq, appliedHydratedEq) {
        if (!userInteractedEq && !appliedHydratedEq && activeSection == EqTabSection.EQ) return@LaunchedEffect
        memoryStore?.updateEqualizerMemory { it.copy(activeSectionKey = activeSection.key) }
    }

    LaunchedEffect(canDsp) {
        if (!canDsp && activeSection != EqTabSection.EQ) {
            activeSection = EqTabSection.EQ
        }
    }

    var showSaveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<EqPreset?>(null) }
    var selectedBandIndex by remember { mutableIntStateOf(0) }
    var pendingBetaDialogDesc by remember { mutableStateOf<CapabilityDescriptor?>(null) }

    RegisterBackConsumer(
        key = "eq_save_dialog",
        priority = BackPriority.SHEET_DIALOG_MENU,
        enabled = showSaveDialog
    ) { showSaveDialog = false }
    RegisterBackConsumer(
        key = "eq_rename_dialog",
        priority = BackPriority.SHEET_DIALOG_MENU,
        enabled = renameTarget != null
    ) { renameTarget = null }
    RegisterBackConsumer(
        key = "eq_beta_dialog",
        priority = BackPriority.SHEET_DIALOG_MENU,
        enabled = pendingBetaDialogDesc != null
    ) { pendingBetaDialogDesc = null }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) equalizerViewModel.exportPresetToUri(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) equalizerViewModel.importPresetFromUri(uri)
    }

    val scrollState = rememberRestorableScrollState("equalizer")
    val eqHazeState = rememberHazeState()
    val isEqScrolled = scrollState.value > 8
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val density = LocalDensity.current
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeightDp = if (headerHeightPx > 0) with(density) { headerHeightPx.toDp() } else 76.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = eqHazeState, zIndex = 0f)
                .verticalScroll(scrollState)
                .padding(
                    top = headerHeightDp + 8.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomOverlayPadding + 16.dp
                )
        ) {
            Spacer(modifier = Modifier.height(2.dp))

            if (canDsp) {
                // Navegación interna: EQ Paramétrico | DSP 32-bit | Dispositivos
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    EqTabSection.entries.forEachIndexed { index, sec ->
                        SegmentedButton(
                            selected = activeSection == sec,
                            onClick = {
                                userInteractedEq = true
                                activeSection = sec
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, EqTabSection.entries.size),
                            modifier = Modifier.testTag("eq_section_${sec.key}")
                        ) {
                            Text(sec.label)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (canDsp && activeSection == EqTabSection.DSP) {
                DspEffectsPanel(
                    dsp = dspSettings,
                    telemetry = dspTelemetry,
                    onUpdateDsp = { equalizerViewModel.updateAudioDsp(it) },
                    dspBypassedActive = dspBypassedActive,
                    onReactivateDsp = { equalizerViewModel.reactivateDspAfterError() }
                )
            } else if (canDsp && activeSection == EqTabSection.DEVICES) {
                DeviceProfilesPanel(
                    activeDevice = activeDevice,
                    connectedDevices = connectedDevices,
                    autoSwitchEnabled = deviceAutoSwitch,
                    profiles = deviceProfiles,
                    onToggleAutoSwitch = { equalizerViewModel.setDeviceProfilesAutoSwitch(it) },
                    onRefreshDevices = { equalizerViewModel.refreshDevices() },
                    onSaveProfile = { equalizerViewModel.saveProfileForDevice(it) },
                    onApplyProfile = { equalizerViewModel.applyProfileForDevice(it) },
                    onResetProfile = { equalizerViewModel.resetProfileForDevice(it) }
                )
            } else {
            if (canParametric || canAdaptive) {
                // Gráfica de curva de respuesta en tiempo real: EQ del usuario + capa adaptativa
                val curveDb = remember(eqState) { equalizerViewModel.computeResponseDb(eqState) }
                val adaptiveCurveDb = remember(eqState, eqLiveDiag, canAdaptive) {
                    if (canAdaptive && eqState.adaptive.enabled) {
                        equalizerViewModel.computeAdaptiveResponseDb(eqState, eqLiveDiag)
                    } else {
                        FloatArray(0)
                    }
                }
                EqResponseCurveCanvas(
                    curveDb = curveDb,
                    adaptiveCurveDb = adaptiveCurveDb,
                    enabled = eqState.enabled,
                    showAdaptiveCurve = canAdaptive && eqState.adaptive.enabled,
                    adaptiveProfileLabel = eqLiveDiag.adaptiveProfileName,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))
            }

            if (canParametric) {
                // Selector de modo Básico / Avanzado (solo decide qué controles muestra la UI)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    EqMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = eqState.mode == mode,
                            onClick = { equalizerViewModel.setMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, EqMode.entries.size),
                            modifier = Modifier.testTag("eq_mode_${mode.key}")
                        ) {
                            Text(mode.label)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
            }

            // Presets
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Presets",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (canParametric) {
                    IconButton(onClick = { showSaveDialog = true }) {
                        AppVectorIcon(AppIcon.SAVE, contentDescription = "Guardar preset")
                    }
                    IconButton(onClick = { exportLauncher.launch("${eqState.presetName}.zephyreq.json") }) {
                        AppVectorIcon(AppIcon.UPLOAD, contentDescription = "Exportar preset JSON")
                    }
                    IconButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
                        AppVectorIcon(AppIcon.DOWNLOAD, contentDescription = "Importar preset JSON")
                    }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(presets, key = { it.id }, contentType = { "eq_preset_chip" }) { preset ->
                    val selected = preset.name.equals(eqState.presetName, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { equalizerViewModel.applyPreset(preset) },
                        label = { Text(preset.name) },
                        trailingIcon = if (canParametric && !preset.isBuiltIn && selected) {
                            {
                                Row {
                                    IconButton(
                                        onClick = { renameTarget = preset },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.EDIT, contentDescription = "Renombrar", size = 14.dp)
                                    }
                                    IconButton(
                                        onClick = { equalizerViewModel.deletePreset(preset.id) },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        AppVectorIcon(AppIcon.DELETE, contentDescription = "Borrar", size = 14.dp)
                                    }
                                }
                            }
                        } else null
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!canParametric || eqState.mode == EqMode.BASIC) {
                // MODO BÁSICO
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        LabeledSlider(
                            label = "Graves (Bass)",
                            valueText = "${formatSignedDb(eqState.basicBassDb)} dB",
                            value = eqState.basicBassDb,
                            range = -12f..12f,
                            onValueChange = { equalizerViewModel.setBasicControls(bassDb = it) }
                        )
                        LabeledSlider(
                            label = "Medios (Mids)",
                            valueText = "${formatSignedDb(eqState.basicMidDb)} dB",
                            value = eqState.basicMidDb,
                            range = -12f..12f,
                            onValueChange = { equalizerViewModel.setBasicControls(midDb = it) }
                        )
                        LabeledSlider(
                            label = "Agudos (Treble)",
                            valueText = "${formatSignedDb(eqState.basicTrebleDb)} dB",
                            value = eqState.basicTrebleDb,
                            range = -12f..12f,
                            onValueChange = { equalizerViewModel.setBasicControls(trebleDb = it) }
                        )
                        LabeledSlider(
                            label = "Refuerzo de bajos (Bass Boost)",
                            valueText = "${eqState.bassBoostPercent}%",
                            value = eqState.bassBoostPercent.toFloat(),
                            range = 0f..100f,
                            onValueChange = { equalizerViewModel.setBasicControls(bassBoostPercent = it.roundToInt()) }
                        )
                        LabeledSlider(
                            label = "Virtualizer estéreo",
                            valueText = "${eqState.virtualizerPercent}%",
                            value = eqState.virtualizerPercent.toFloat(),
                            range = 0f..100f,
                            onValueChange = { equalizerViewModel.setBasicControls(virtualizerPercent = it.roundToInt()) }
                        )
                        LabeledSlider(
                            label = "Ganancia / Preamp",
                            valueText = "${formatSignedDb(eqState.preampDb)} dB",
                            value = eqState.preampDb,
                            range = -15f..12f,
                            onValueChange = { equalizerViewModel.setPreampDb(it) }
                        )
                    }
                }
            } else {
                // MODO AVANZADO (10 a 31 bandas paramétricas)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Bandas paramétricas: ${eqState.bandCount}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(10, 15, 20, 31).forEach { count ->
                                    FilterChip(
                                        selected = eqState.bandCount == count,
                                        onClick = {
                                            equalizerViewModel.setBandCount(count)
                                            selectedBandIndex = 0
                                        },
                                        label = { Text("$count") }
                                    )
                                }
                            }
                        }

                        Slider(
                            value = eqState.bandCount.toFloat(),
                            onValueChange = {
                                val nextCount = it.roundToInt().coerceIn(10, 31)
                                if (nextCount != eqState.bandCount) {
                                    equalizerViewModel.setBandCount(nextCount)
                                    selectedBandIndex = selectedBandIndex.coerceIn(0, nextCount - 1)
                                }
                            },
                            valueRange = 10f..31f,
                            steps = 20
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Fila deslizable de faders verticales por banda
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 8.dp)
                        ) {
                            eqState.bands.forEachIndexed { index, band ->
                                BandColumnControl(
                                    band = band,
                                    isSelected = index == selectedBandIndex,
                                    onSelect = { selectedBandIndex = index },
                                    onGainChange = { newGain ->
                                        selectedBandIndex = index
                                        equalizerViewModel.updateBand(index, gainDb = newGain)
                                    }
                                )
                            }
                        }

                        // Editor paramétrico fino (Frecuencia, Ganancia y Q) para la banda seleccionada
                        val safeIdx = selectedBandIndex.coerceIn(0, (eqState.bands.size - 1).coerceAtLeast(0))
                        eqState.bands.getOrNull(safeIdx)?.let { activeBand ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Text(
                                        text = "Banda ${activeBand.index + 1} (${activeBand.filterType.name})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    LabeledSlider(
                                        label = "Frecuencia",
                                        valueText = formatFreqHz(activeBand.frequencyHz),
                                        value = activeBand.frequencyHz,
                                        range = 20f..20000f,
                                        onValueChange = {
                                            equalizerViewModel.updateBand(safeIdx, freqHz = it)
                                        }
                                    )
                                    LabeledSlider(
                                        label = "Ganancia",
                                        valueText = "${formatSignedDb(activeBand.gainDb)} dB",
                                        value = activeBand.gainDb,
                                        range = -15f..15f,
                                        onValueChange = {
                                            equalizerViewModel.updateBand(safeIdx, gainDb = it)
                                        }
                                    )
                                    LabeledSlider(
                                        label = "Factor Q",
                                        valueText = String.format("%.2f", activeBand.qFactor),
                                        value = activeBand.qFactor,
                                        range = 0.3f..10f,
                                        onValueChange = {
                                            equalizerViewModel.updateBand(safeIdx, qFactor = it)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Controles maestros: Preamp, Limitador, Balance L/R
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        LabeledSlider(
                            label = "Preamp maestro",
                            valueText = "${formatSignedDb(eqState.preampDb)} dB",
                            value = eqState.preampDb,
                            range = -15f..12f,
                            onValueChange = { equalizerViewModel.setPreampDb(it) }
                        )
                        LabeledSlider(
                            label = "Balance L / R",
                            valueText = when {
                                eqState.balanceLr < -0.05f -> "L ${(-eqState.balanceLr * 100).roundToInt()}%"
                                eqState.balanceLr > 0.05f -> "R ${(eqState.balanceLr * 100).roundToInt()}%"
                                else -> "Centro"
                            },
                            value = eqState.balanceLr,
                            range = -1f..1f,
                            onValueChange = { equalizerViewModel.setBalanceLr(it) }
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Limitador anti-clipping", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Protege contra distorsión digital (> 0 dBFS)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = eqState.limiterEnabled,
                                onCheckedChange = { equalizerViewModel.setLimiterEnabled(it) }
                            )
                        }
                    }
                }
            }

            if (canAdaptive) {
                Spacer(modifier = Modifier.height(12.dp))
                AdaptiveEqCard(
                    adaptive = eqState.adaptive,
                    eqEnabled = eqState.enabled,
                    liveDiag = eqLiveDiag,
                    onToggleEnabled = { targetEnabled ->
                        if (targetEnabled && caps.requiresWarning(CapabilityIds.EQ_ADAPTIVE)) {
                            val desc = caps.descriptor(CapabilityIds.EQ_ADAPTIVE)
                            if (desc != null) {
                                pendingBetaDialogDesc = desc
                            } else {
                                equalizerViewModel.setAdaptiveEnabled(true)
                            }
                        } else {
                            equalizerViewModel.setAdaptiveEnabled(targetEnabled)
                        }
                    },
                    onModeChange = { equalizerViewModel.setAdaptiveMode(it) },
                    onIntensityChange = { equalizerViewModel.setAdaptiveIntensity(it) },
                    onSpeedChange = { equalizerViewModel.setAdaptiveSpeed(it) },
                    onFrozenChange = { equalizerViewModel.setAdaptiveFrozen(it) }
                )
            }

            if (canParametric) {
                Spacer(modifier = Modifier.height(12.dp))

                // Preset automático por canción o álbum
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Preset automático por pista / álbum", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Cambia automáticamente el ecualizador al reproducir canciones o álbumes vinculados.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = eqState.autoEqPerTrack,
                                onCheckedChange = { equalizerViewModel.setAutoEqPerTrack(it) }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { equalizerViewModel.assignCurrentPresetToCurrentSong() },
                                modifier = Modifier.weight(1f)
                            ) {
                                AppVectorIcon(AppIcon.MUSIC_NOTE, null, size = 16.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Fijar a canción")
                            }
                            OutlinedButton(
                                onClick = { equalizerViewModel.assignCurrentPresetToCurrentAlbum() },
                                modifier = Modifier.weight(1f)
                            ) {
                                AppVectorIcon(AppIcon.ALBUM, null, size = 16.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Fijar a álbum")
                            }
                        }
                    }
                }
            }
            } // fin rama EQ
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .onSizeChanged { headerHeightPx = it.height }
                .zephyrGlassSurface(
                    hazeState = eqHazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = isEqScrolled && barPolicy.isGlassVisualEnabled,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.background,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
                .padding(
                    start = if (onOpenDrawer != null) 6.dp else 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = 10.dp
                )
        ) {
            SectionBackButton(testTag = "equalizer_back_button")
            if (onOpenDrawer != null) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("equalizer_open_drawer_button")
                ) {
                    AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú lateral")
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        coroutineScope.launch {
                            scrollToTopAndClearMemory(
                                scrollState,
                                memoryStore,
                                "equalizer",
                                animLevel != AnimationLevel.OFF
                            )
                        }
                    }
            ) {
                Text(
                    text = if (canDsp) "Ecualizador DSP" else "Ecualizador",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Preset: ${eqState.presetName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (canTechInfo) {
                AudioQualityBadge(
                    text = if (eqLiveDiag.processorActive) "32-bit Float" else "Bypass",
                    isHiRes = eqLiveDiag.processorActive
                )
            }
            Switch(
                checked = eqState.enabled,
                onCheckedChange = { equalizerViewModel.setEnabled(it) },
                modifier = Modifier.testTag("eq_master_switch")
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomOverlayPadding + 12.dp)
        )
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Guardar preset de EQ") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre del preset") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) equalizerViewModel.savePreset(name)
                    showSaveDialog = false
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancelar") }
            }
        )
    }

    renameTarget?.let { target ->
        var name by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar preset") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) equalizerViewModel.renamePreset(target.id, name)
                    renameTarget = null
                }) { Text("Renombrar") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancelar") }
            }
        )
    }
    pendingBetaDialogDesc?.let { desc ->
        AlertDialog(
            onDismissRequest = { pendingBetaDialogDesc = null },
            title = { Text("${desc.title} (${desc.stability.badgeLabel ?: "BETA"})") },
            text = {
                Text(
                    desc.warningMessage
                        ?: "Esta función está en fase BETA. Se aplica sobre tu ecualizador sin sobrescribir tus bandas."
                )
            },
            confirmButton = {
                Button(onClick = {
                    equalizerViewModel.acknowledgeAdaptiveBetaWarning()
                    equalizerViewModel.setAdaptiveEnabled(true)
                    pendingBetaDialogDesc = null
                }) {
                    Text("Activar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBetaDialogDesc = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdaptiveEqCard(
    adaptive: com.example.model.AdaptiveEqSettings,
    eqEnabled: Boolean,
    liveDiag: EqualizerLiveDiagnostics,
    onToggleEnabled: (Boolean) -> Unit,
    onModeChange: (AdaptiveEqMode) -> Unit,
    onIntensityChange: (Int) -> Unit,
    onSpeedChange: (AdaptiveEqSpeed) -> Unit,
    onFrozenChange: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("eq_adaptive_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                AppVectorIcon(
                    AppIcon.AUTO_AWESOME,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    size = 22.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "EQ adaptativo",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "BETA",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "Capa dinámica (máx. ±6 dB) sobre tu curva • Perfil: ${liveDiag.adaptiveProfileName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = adaptive.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("eq_adaptive_switch")
                )
            }

            if (adaptive.enabled) {
                if (!eqEnabled) {
                    Text(
                        text = "El interruptor maestro del EQ está apagado; actívalo para escuchar la capa adaptativa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Text(
                    text = "Modo de adaptación",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AdaptiveEqMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = adaptive.mode == mode,
                            onClick = { onModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, AdaptiveEqMode.entries.size),
                            modifier = Modifier.testTag("eq_adaptive_mode_${mode.key}")
                        ) {
                            Text(mode.label)
                        }
                    }
                }

                LabeledSlider(
                    label = "Intensidad adaptativa",
                    valueText = "${adaptive.intensityPercent}%",
                    value = adaptive.intensityPercent.toFloat(),
                    range = 0f..100f,
                    onValueChange = { onIntensityChange(it.roundToInt()) },
                    sliderTestTag = "eq_adaptive_intensity_slider"
                )

                Text(
                    text = "Velocidad de respuesta",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AdaptiveEqSpeed.entries.forEachIndexed { index, speed ->
                        SegmentedButton(
                            selected = adaptive.speed == speed,
                            onClick = { onSpeedChange(speed) },
                            shape = SegmentedButtonDefaults.itemShape(index, AdaptiveEqSpeed.entries.size),
                            modifier = Modifier.testTag("eq_adaptive_speed_${speed.key}")
                        ) {
                            Text(speed.label)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    AppVectorIcon(
                        AppIcon.LOCK,
                        contentDescription = null,
                        tint = if (adaptive.frozen) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 18.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Congelar corrección actual", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Fija las 5 bandas adaptativas actuales sin volver a ajustar",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = adaptive.frozen,
                        onCheckedChange = onFrozenChange,
                        modifier = Modifier.testTag("eq_adaptive_freeze_switch")
                    )
                }

                // Lectura en vivo de las 5 bandas adaptativas + compensación de sonoridad
                val shownOffsets = if (adaptive.frozen) adaptive.frozenOffsetsDb else liveDiag.adaptiveBandOffsetsDb
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AdaptiveEqBands.BAND_LABELS.forEachIndexed { idx, label ->
                        val db = shownOffsets.getOrElse(idx) { 0f }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "$label ${formatSignedDb(db)} dB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = "Comp. ${formatSignedDb(liveDiag.adaptiveCompensationDb)} dB",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EqResponseCurveCanvas(
    curveDb: FloatArray,
    adaptiveCurveDb: FloatArray,
    enabled: Boolean,
    showAdaptiveCurve: Boolean,
    adaptiveProfileLabel: String,
    modifier: Modifier = Modifier
) {
    val lineColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val adaptiveColor = if (enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val zeroColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val bgColor = MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        color = bgColor,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.testTag("eq_response_graph")
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                LegendBadge(color = lineColor, label = "Tu EQ")
                if (showAdaptiveCurve) {
                    LegendBadge(color = adaptiveColor, label = "Adaptativo ($adaptiveProfileLabel)")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                // Rejilla horizontal (dB)
                listOf(0.15f, 0.5f, 0.85f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = if (frac == 0.5f) zeroColor else gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (frac == 0.5f) 1.5.dp.toPx() else 1.dp.toPx()
                    )
                }
                // Rejilla vertical logarítmica aproximada
                listOf(0.2f, 0.4f, 0.6f, 0.8f).forEach { frac ->
                    val x = w * frac
                    drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
                }

                if (curveDb.isNotEmpty()) {
                    val path = Path()
                    val fillPath = Path()
                    val stepX = w / (curveDb.size - 1).coerceAtLeast(1)

                    curveDb.forEachIndexed { idx, db ->
                        val x = idx * stepX
                        val norm = (-db / 18f).coerceIn(-1f, 1f)
                        val y = midY + norm * (h * 0.46f)
                        if (idx == 0) {
                            path.moveTo(x, y)
                            fillPath.moveTo(x, midY)
                            fillPath.lineTo(x, y)
                        } else {
                            path.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(w, midY)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = 0.30f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Curva adaptativa en segundo color diferenciado
                if (showAdaptiveCurve && adaptiveCurveDb.isNotEmpty()) {
                    val adaptPath = Path()
                    val stepX = w / (adaptiveCurveDb.size - 1).coerceAtLeast(1)
                    adaptiveCurveDb.forEachIndexed { idx, db ->
                        val x = idx * stepX
                        val norm = (-db / 18f).coerceIn(-1f, 1f)
                        val y = midY + norm * (h * 0.46f)
                        if (idx == 0) adaptPath.moveTo(x, y) else adaptPath.lineTo(x, y)
                    }
                    drawPath(
                        path = adaptPath,
                        color = adaptiveColor,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendBadge(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Canvas(modifier = Modifier.size(8.dp)) {
            drawCircle(color = color)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun BandColumnControl(
    band: EqBandConfig,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onGainChange: (Float) -> Unit
) {
    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        onClick = onSelect,
        modifier = Modifier.width(86.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            Text(
                text = formatFreqHz(band.frequencyHz),
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${formatSignedDb(band.gainDb)} dB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = band.gainDb,
                onValueChange = onGainChange,
                valueRange = -15f..15f
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TextButton(
                    onClick = { onGainChange((band.gainDb - 1f).coerceIn(-15f, 15f)) },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(28.dp)
                ) { Text("-") }
                TextButton(
                    onClick = { onGainChange((band.gainDb + 1f).coerceIn(-15f, 15f)) },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(28.dp)
                ) { Text("+") }
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    sliderTestTag: String? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = if (sliderTestTag != null) Modifier.testTag(sliderTestTag) else Modifier
        )
    }
}

private fun formatFreqHz(freq: Float): String {
    return if (freq >= 1000f) {
        val k = freq / 1000f
        if (k % 1f < 0.05f) "${k.roundToInt()}k" else String.format("%.1fk", k)
    } else {
        "${freq.roundToInt()}Hz"
    }
}

private fun formatSignedDb(db: Float): String {
    return if (db > 0.05f) "+${String.format("%.1f", db)}"
    else String.format("%.1f", db)
}
