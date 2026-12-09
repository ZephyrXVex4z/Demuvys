package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.BatchAudioMetadataEdit
import com.example.data.scanner.CoverArtUpdate
import com.example.model.AppIcon
import com.example.model.Song
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.ZephyrModalBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Editor individual de metadatos y portada para FLAC, MP3 y M4A/ALAC.
 * Usa Photo Picker sin permisos adicionales para cumplir políticas de Google Play.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingleMetadataEditorSheet(
    song: Song,
    onDismiss: () -> Unit,
    onSave: (AudioMetadataEdit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember(song.id) { mutableStateOf(song.title) }
    var artist by remember(song.id) { mutableStateOf(song.artist) }
    var album by remember(song.id) { mutableStateOf(song.album) }
    var albumArtist by remember(song.id) { mutableStateOf(song.albumArtist) }
    var genre by remember(song.id) { mutableStateOf(song.genre) }
    var composer by remember(song.id) { mutableStateOf(song.composer) }
    var trackText by remember(song.id) { mutableStateOf(if (song.trackNumber > 0) song.trackNumber.toString() else "") }
    var discText by remember(song.id) { mutableStateOf(song.discNumber.coerceAtLeast(1).toString()) }
    var yearText by remember(song.id) { mutableStateOf(if (song.year > 0) song.year.toString() else "") }
    var coverUpdate by remember(song.id) { mutableStateOf<CoverArtUpdate>(CoverArtUpdate.Keep) }
    var createBackup by remember(song.id) { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                        if (bytes != null && bytes.isNotEmpty()) CoverArtUpdate.Replace(bytes, mime) else null
                    }.getOrNull()
                }
                if (loaded != null) coverUpdate = loaded
            }
        }
    }

    val writableExt = song.fileName.substringAfterLast('.', "").lowercase() in setOf("flac", "mp3", "m4a", "mp4", "alac")

    ZephyrModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Editar metadatos",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (writableExt) {
                        "Archivo ${song.format}: los cambios se escribirán en el archivo (${song.fileName}) y en la biblioteca."
                    } else {
                        "Formato ${song.format}: los cambios se guardarán en la base de datos local."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }

            // Vista previa y selector de portada
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                when (val cov = coverUpdate) {
                    is CoverArtUpdate.Replace -> {
                        val bmp = remember(cov.bytes) {
                            BitmapFactory.decodeByteArray(cov.bytes, 0, cov.bytes.size)?.asImageBitmap()
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "Nueva portada",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(MaterialTheme.shapes.medium)
                            )
                        }
                    }
                    CoverArtUpdate.Remove -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.size(72.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text("Sin\nportada", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    CoverArtUpdate.Keep -> {
                        SongArtwork(
                            audioUri = song.uri,
                            contentDescription = "Portada actual",
                            size = 72.dp,
                            seed = "${song.album}|${song.artist}|${song.title}"
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AppVectorIcon(AppIcon.IMAGE, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cambiar portada")
                    }
                    TextButton(
                        onClick = { coverUpdate = CoverArtUpdate.Remove }
                    ) {
                        AppVectorIcon(AppIcon.DELETE, null, size = 18.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Quitar portada embebida")
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Título") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("meta_title_input")
            )
            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text("Artista") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("meta_artist_input")
            )
            OutlinedTextField(
                value = album,
                onValueChange = { album = it },
                label = { Text("Álbum") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("meta_album_input")
            )
            OutlinedTextField(
                value = albumArtist,
                onValueChange = { albumArtist = it },
                label = { Text("Artista del álbum") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = genre,
                    onValueChange = { genre = it },
                    label = { Text("Género") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = composer,
                    onValueChange = { composer = it },
                    label = { Text("Compositor") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = trackText,
                    onValueChange = { trackText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Pista") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = discText,
                    onValueChange = { discText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Disco") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = yearText,
                    onValueChange = { yearText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("Año") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            if (writableExt) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Copia de seguridad (.bak)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Guarda una copia .bak del archivo original antes de sobrescribirlo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = createBackup,
                        onCheckedChange = { createBackup = it },
                        modifier = Modifier.testTag("meta_create_backup_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Cancelar")
                }
                Button(
                    onClick = {
                        onSave(
                            AudioMetadataEdit(
                                title = title,
                                artist = artist,
                                album = album,
                                albumArtist = albumArtist,
                                genre = genre,
                                composer = composer,
                                trackNumber = trackText.toIntOrNull() ?: 0,
                                discNumber = (discText.toIntOrNull() ?: 1).coerceAtLeast(1),
                                year = yearText.toIntOrNull() ?: 0,
                                coverArt = coverUpdate,
                                createBackup = createBackup
                            )
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("save_metadata_button")
                ) {
                    AppVectorIcon(AppIcon.SAVE, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Guardar")
                }
            }
        }
    }
}

/**
 * Editor de metadatos por lotes para varias canciones seleccionadas.
 * Los campos dejados vacíos conservan el valor original de cada pista.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchMetadataEditorSheet(
    songs: List<Song>,
    onDismiss: () -> Unit,
    onApplyBatch: (BatchAudioMetadataEdit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var albumArtist by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var composer by remember { mutableStateOf("") }
    var discText by remember { mutableStateOf("") }
    var yearText by remember { mutableStateOf("") }
    var autoNumber by remember { mutableStateOf(false) }
    var createBackup by remember { mutableStateOf(false) }
    var coverUpdate by remember { mutableStateOf<CoverArtUpdate>(CoverArtUpdate.Keep) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                        if (bytes != null && bytes.isNotEmpty()) CoverArtUpdate.Replace(bytes, mime) else null
                    }.getOrNull()
                }
                if (loaded != null) coverUpdate = loaded
            }
        }
    }

    ZephyrModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Edición por lotes (${songs.size} pistas)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Deja un campo en blanco para conservar el valor individual de cada pista.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text("Artista (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = album,
                onValueChange = { album = it },
                label = { Text("Álbum (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = albumArtist,
                onValueChange = { albumArtist = it },
                label = { Text("Artista del álbum (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = genre,
                    onValueChange = { genre = it },
                    label = { Text("Género (opcional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = composer,
                    onValueChange = { composer = it },
                    label = { Text("Compositor (opcional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = discText,
                    onValueChange = { discText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Disco (opcional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = yearText,
                    onValueChange = { yearText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("Año (opcional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Autonumerar pistas (1..${songs.size})", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Asigna nº de pista consecutivo según el orden seleccionado",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = autoNumber, onCheckedChange = { autoNumber = it })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    AppVectorIcon(AppIcon.IMAGE, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (coverUpdate is CoverArtUpdate.Replace) "Portada lista" else "Portada lote")
                }
                OutlinedButton(
                    onClick = { coverUpdate = CoverArtUpdate.Remove },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (coverUpdate is CoverArtUpdate.Remove) "Se quitará" else "Quitar portadas")
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Copia de seguridad (.bak)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Crea respaldo .bak antes de sobrescribir cada archivo compatible",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = createBackup,
                    onCheckedChange = { createBackup = it },
                    modifier = Modifier.testTag("batch_meta_create_backup_switch")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Cancelar")
                }
                Button(
                    onClick = {
                        onApplyBatch(
                            BatchAudioMetadataEdit(
                                artist = artist.takeIf { it.isNotBlank() },
                                album = album.takeIf { it.isNotBlank() },
                                albumArtist = albumArtist.takeIf { it.isNotBlank() },
                                genre = genre.takeIf { it.isNotBlank() },
                                composer = composer.takeIf { it.isNotBlank() },
                                discNumber = discText.toIntOrNull()?.coerceAtLeast(1),
                                year = yearText.toIntOrNull()?.takeIf { it > 0 },
                                autoNumberTracks = autoNumber,
                                coverArt = coverUpdate,
                                createBackup = createBackup
                            )
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("apply_batch_metadata_button")
                ) {
                    AppVectorIcon(AppIcon.SAVE, null, size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Aplicar lote")
                }
            }
        }
    }
}
