// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AppIcon
import com.example.model.AppUpdateDownloadState
import com.example.model.AppUpdateManifest
import com.example.model.UPDATE_CONSENT_PROMPT_TEXT
import com.example.ui.icons.AppVectorIcon
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb

/**
 * Pregunta explícita al primer inicio o al actualizar a esta versión para activar avisos de actualización.
 */
@Composable
fun UpdateConsentDialog(
    onAllow: () -> Unit,
    onDecline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        icon = {
            AppVectorIcon(
                icon = AppIcon.CLOUD_DOWNLOAD,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Avisos de nueva versión",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = UPDATE_CONSENT_PROMPT_TEXT,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("update_consent_prompt_text")
                )
                Text(
                    text = "Consulta únicamente un archivo JSON HTTPS sin cookies, identificadores ni datos personales. Puedes cambiarlo en Ajustes → Acerca de.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAllow,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("update_consent_yes_button")
            ) {
                Text("Sí")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDecline,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("update_consent_no_button")
            ) {
                Text("No")
            }
        }
    )
}

/**
 * Diálogo de nueva versión disponible u obligatoria (sin botón Omitir cuando es obligatoria),
 * con soporte de instalación interna verificada por SHA-256 únicamente en modo Avanzado.
 */
@Composable
fun AppUpdateAvailableDialog(
    manifest: AppUpdateManifest,
    installedVersionCode: Long,
    installedVersionName: String,
    isMandatory: Boolean,
    canAdvancedMode: Boolean,
    downloadState: AppUpdateDownloadState,
    onSnoozeTomorrow: () -> Unit,
    onSkipVersion: () -> Unit,
    onDismissTemporarily: () -> Unit,
    onStartInAppDownload: () -> Unit,
    onCancelInAppDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onRefreshInstallPermission: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, downloadState.requiresInstallPermission, downloadState.readyApkPath) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && downloadState.readyApkPath != null && downloadState.requiresInstallPermission) {
                onRefreshInstallPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AlertDialog(
        onDismissRequest = {
            if (!downloadState.isDownloading) onDismissTemporarily()
        },
        icon = {
            AppVectorIcon(
                icon = if (isMandatory) AppIcon.WARNING else AppIcon.CLOUD_DOWNLOAD,
                contentDescription = null,
                tint = if (isMandatory) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isMandatory) {
                        "Actualización recomendada (versión mínima)"
                    } else {
                        "Nueva versión disponible"
                    },
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("update_dialog_title")
                )
                Text(
                    text = "MuZicBit v${manifest.versionName} (código ${manifest.versionCode})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("update_dialog_version_header")
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (isMandatory) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_mandatory_banner")
                    ) {
                        Text(
                            text = "Tu versión instalada ($installedVersionName • código $installedVersionCode) es anterior a la mínima soportada (${manifest.minSupportedVersionCode}). Actualiza cuando puedas; tu reproducción local sigue funcionando sin bloqueos.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Instalada: v$installedVersionName (código $installedVersionCode)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Tamaño: ${manifest.formattedSize()}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("update_dialog_size")
                        )
                        if (manifest.releasedAt.isNotBlank()) {
                            Text(
                                text = "Fecha: ${manifest.releasedAt}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("update_dialog_date")
                            )
                        }
                    }
                }

                if (manifest.releaseNotes.isNotBlank()) {
                    Text(
                        text = "Novedades",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = manifest.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("update_dialog_notes")
                    )
                }

                if (canAdvancedMode && manifest.hasValidInAppApkPackage) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Text(
                                text = "Instalación en la app (Modo Avanzado • SHA-256)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )

                            when {
                                downloadState.isDownloading -> {
                                    val pct = (downloadState.progressFraction * 100f).toInt().coerceIn(0, 100)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        ThinkingOrb(
                                            state = OrbState.WORKING,
                                            size = 24.dp,
                                            progress = if (downloadState.isVerifying) null else downloadState.progressFraction,
                                            active = true
                                        )
                                        LinearProgressIndicator(
                                            progress = { downloadState.progressFraction },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        text = if (downloadState.isVerifying) {
                                            "Verificando integridad SHA-256..."
                                        } else {
                                            "Descargando APK... $pct%"
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    OutlinedButton(
                                        onClick = onCancelInAppDownload,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("update_download_cancel_button")
                                    ) {
                                        Text("Cancelar descarga")
                                    }
                                }

                                downloadState.readyApkPath != null -> {
                                    if (downloadState.requiresInstallPermission) {
                                        Text(
                                            text = "APK verificado. Permite instalar aplicaciones desde MuZicBit en Ajustes de Android para iniciar la instalación.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Button(
                                            onClick = onOpenInstallPermissionSettings,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("update_grant_install_permission_button")
                                        ) {
                                            Text("Permitir instalación")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onInstallApk(downloadState.readyApkPath) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("update_install_apk_button")
                                        ) {
                                            Text("Instalar APK verificado")
                                        }
                                    }
                                }

                                else -> {
                                    OutlinedButton(
                                        onClick = onStartInAppDownload,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("update_in_app_download_button")
                                    ) {
                                        AppVectorIcon(AppIcon.DOWNLOAD, contentDescription = null, size = 16.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Descargar e instalar dentro de la app")
                                    }
                                }
                            }

                            downloadState.errorMessage?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.testTag("update_download_error")
                                )
                            }
                        }
                    }
                }

                if (!isMandatory) {
                    TextButton(
                        onClick = onSkipVersion,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_dialog_skip_button")
                    ) {
                        Text("Omitir esta versión")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(manifest.pageUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    onDismissTemporarily()
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("update_dialog_download_button")
            ) {
                Text("Descargar")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSnoozeTomorrow,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("update_dialog_later_button")
            ) {
                Text("Más tarde")
            }
        }
    )
}
