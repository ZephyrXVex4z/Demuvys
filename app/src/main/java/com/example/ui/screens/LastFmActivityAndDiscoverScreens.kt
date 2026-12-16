package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppIcon
import com.example.model.LastFmPeriod
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pantalla "Tu actividad" en Last.fm:
 * - Total de scrobbles, pistas recientes y Top artistas / álbumes / canciones con selector de periodo.
 * - Caché local en Room para visualizar el último resumen sin conexión.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LastFmActivityScreen(
    settingsViewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var selectedPeriod by rememberSaveable { mutableStateOf(LastFmPeriod.OVERALL) }
    val activityState by settingsViewModel.lastFmActivityState.collectAsStateWithLifecycle()
    val credStatus by settingsViewModel.lastFmCredentialStatus.collectAsStateWithLifecycle()
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }

    LaunchedEffect(selectedPeriod, credStatus.connectedUsername) {
        settingsViewModel.loadLastFmActivity(selectedPeriod, forceRefresh = true)
    }

    val activityItemCount = remember(activityState) {
        val data = activityState.data
        1 + (if (activityState.error != null) 1 else 0) + when {
            data == null && !activityState.loading -> 1
            data != null -> 1 +
                (if (data.recentTracks.isNotEmpty()) 1 + data.recentTracks.take(10).size else 0) +
                (if (data.topArtists.isNotEmpty()) 1 + data.topArtists.take(10).size else 0) +
                (if (data.topAlbums.isNotEmpty()) 1 + data.topAlbums.take(10).size else 0) +
                (if (data.topTracks.isNotEmpty()) 1 + data.topTracks.take(10).size else 0)
            else -> 0
        }
    }
    val listState = rememberRestorableLazyListState(
        screenKey = "lastfm/activity",
        itemCount = activityItemCount
    )
    val hazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topBarHeightDp + 12.dp,
                bottom = maxOf(104.dp, bottomOverlayPadding + 24.dp)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
        ) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LastFmPeriod.entries.forEach { period ->
                        FilterChip(
                            selected = selectedPeriod == period,
                            onClick = { selectedPeriod = period },
                            label = { Text(period.label) }
                        )
                    }
                }
            }

            activityState.error?.let { err ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            val data = activityState.data
            if (data == null && !activityState.loading) {
                item {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp)
                    ) {
                        Text(
                            text = if (credStatus.isConnected) "Sin datos guardados todavía para este periodo."
                            else "Conecta tu cuenta en Ajustes → Servicios → Last.fm.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (data != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = data.userInfo.name.ifBlank { credStatus.connectedUsername },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (data.fromCache) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            AppVectorIcon(AppIcon.CLOUD_OFF, null, size = 12.dp)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Caché", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "${numFmt.format(data.userInfo.playCount)} scrobbles totales",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${numFmt.format(data.userInfo.artistCount)} artistas • ${numFmt.format(data.userInfo.albumCount)} álbumes • ${numFmt.format(data.userInfo.trackCount)} pistas",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                if (data.recentTracks.isNotEmpty()) {
                    item {
                        SectionHeaderRow(icon = AppIcon.HISTORY, title = "Escuchado recientemente")
                    }
                    itemsIndexed(
                        items = data.recentTracks.take(10),
                        key = { idx, t -> "recent_${idx}_${t.artist}_${t.title}_${t.playedAtEpochSec}" },
                        contentType = { _, _ -> "activity_rank_row" }
                    ) { _, track ->
                        ActivityRankRow(
                            title = track.title,
                            subtitle = if (track.album.isNotBlank()) "${track.artist} • ${track.album}" else track.artist,
                            badge = if (track.nowPlaying) "En vivo" else formatEpochShort(track.playedAtEpochSec)
                        )
                    }
                }

                if (data.topArtists.isNotEmpty()) {
                    item {
                        SectionHeaderRow(icon = AppIcon.ARTIST, title = "Top artistas (${selectedPeriod.label})")
                    }
                    itemsIndexed(
                        items = data.topArtists.take(10),
                        key = { idx, a -> "top_artist_${idx}_${a.name}" },
                        contentType = { _, _ -> "activity_rank_row" }
                    ) { _, artist ->
                        ActivityRankRow(
                            title = artist.name,
                            subtitle = "Artista",
                            badge = "${numFmt.format(artist.playCount)} plays"
                        )
                    }
                }

                if (data.topAlbums.isNotEmpty()) {
                    item {
                        SectionHeaderRow(icon = AppIcon.ALBUM, title = "Top álbumes (${selectedPeriod.label})")
                    }
                    itemsIndexed(
                        items = data.topAlbums.take(10),
                        key = { idx, a -> "top_album_${idx}_${a.artist}_${a.name}" },
                        contentType = { _, _ -> "activity_rank_row" }
                    ) { _, album ->
                        ActivityRankRow(
                            title = album.name,
                            subtitle = album.artist,
                            badge = "${numFmt.format(album.playCount)} plays"
                        )
                    }
                }

                if (data.topTracks.isNotEmpty()) {
                    item {
                        SectionHeaderRow(icon = AppIcon.MUSIC_NOTE, title = "Top canciones (${selectedPeriod.label})")
                    }
                    itemsIndexed(
                        items = data.topTracks.take(10),
                        key = { idx, t -> "top_track_${idx}_${t.artist}_${t.name}" },
                        contentType = { _, _ -> "activity_rank_row" }
                    ) { _, track ->
                        ActivityRankRow(
                            title = track.name,
                            subtitle = track.artist,
                            badge = "${numFmt.format(track.playCount)} plays"
                        )
                    }
                }
            }
        }

        val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .onSizeChanged { topBarHeightPx = it.height }
                .zephyrGlassSurface(
                    hazeState = hazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = topBarGlassActive,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        ) {
            TopAppBar(
                title = { Text("Tu actividad Last.fm", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("lastfm_activity_back")) {
                        AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Volver")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { settingsViewModel.loadLastFmActivity(selectedPeriod, forceRefresh = true) },
                        modifier = Modifier.testTag("lastfm_activity_refresh")
                    ) {
                        AppVectorIcon(AppIcon.REFRESH, contentDescription = "Actualizar actividad")
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (topBarGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
                )
            )
            if (activityState.loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    ThinkingOrb(
                        state = OrbState.CONNECTING,
                        size = 22.dp,
                        active = true
                    )
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * Pantalla "Descubrir" con artistas y canciones similares de Last.fm:
 * - Si coinciden con canciones de la biblioteca local permite reproducir directamente.
 * - Incluye botón para buscar externamente en fuentes online.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LastFmDiscoverScreen(
    settingsViewModel: SettingsViewModel,
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val playbackMeta by playerViewModel.playbackMetaState.collectAsStateWithLifecycle()
    val discoverState by settingsViewModel.lastFmDiscoverState.collectAsStateWithLifecycle()

    val currentSong = playbackMeta.currentSong
    var artistInput by rememberSaveable { mutableStateOf(currentSong?.artist.orEmpty()) }
    var trackInput by rememberSaveable { mutableStateOf(currentSong?.title.orEmpty()) }

    LaunchedEffect(Unit) {
        if (artistInput.isNotBlank() && discoverState.data == null) {
            settingsViewModel.loadLastFmDiscover(artistInput, trackInput)
        }
    }

    val openOnlineSearch: (String) -> Unit = { query ->
        val encoded = URLEncoder.encode(query, "UTF-8")
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
            context.startActivity(intent)
        }
    }

    val discoverItemCount = remember(discoverState) {
        val data = discoverState.data
        1 + (if (discoverState.error != null) 1 else 0) + if (data != null) {
            (if (data.similarTracks.isNotEmpty()) 1 + data.similarTracks.size else 0) +
                (if (data.similarArtists.isNotEmpty()) 1 + data.similarArtists.size else 0)
        } else 0
    }
    val listState = rememberRestorableLazyListState(
        screenKey = "lastfm/discover",
        itemCount = discoverItemCount
    )
    val hazeState = rememberHazeState()
    val barPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }
    val density = LocalDensity.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = if (topBarHeightPx > 0) with(density) { topBarHeightPx.toDp() } else 64.dp
    val bottomOverlayPadding = LocalBottomOverlayPadding.current

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topBarHeightDp + 12.dp,
                bottom = maxOf(104.dp, bottomOverlayPadding + 24.dp)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState, zIndex = 0f)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Text(
                            text = "Basado en artista y canción",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = artistInput,
                            onValueChange = { artistInput = it },
                            label = { Text("Artista semilla") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = trackInput,
                            onValueChange = { trackInput = it },
                            label = { Text("Canción semilla (opcional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { settingsViewModel.loadLastFmDiscover(artistInput, trackInput) },
                                enabled = artistInput.isNotBlank() && !discoverState.loading,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lastfm_discover_search_button")
                            ) {
                                AppVectorIcon(AppIcon.EXPLORE, null, size = 16.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buscar similares")
                            }
                            if (currentSong != null) {
                                OutlinedButton(
                                    onClick = {
                                        artistInput = currentSong.artist
                                        trackInput = currentSong.title
                                        settingsViewModel.loadLastFmDiscover(currentSong.artist, currentSong.title)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    AppVectorIcon(AppIcon.GRAPHIC_EQ, null, size = 16.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pista actual")
                                }
                            }
                        }
                    }
                }
            }

            discoverState.error?.let { err ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            val data = discoverState.data
            if (data != null) {
                if (data.similarTracks.isNotEmpty()) {
                    item {
                        SectionHeaderRow(icon = AppIcon.MUSIC_NOTE, title = "Canciones similares")
                    }
                    itemsIndexed(
                        items = data.similarTracks,
                        key = { idx, item -> "sim_track_${idx}_${item.artist}_${item.title}" },
                        contentType = { _, _ -> "similar_track_card" }
                    ) { _, item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.isPlayableLocally) "${item.artist} • En tu biblioteca"
                                        else item.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (item.isPlayableLocally) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (item.isPlayableLocally && item.localSongId != null) {
                                    Button(
                                        onClick = { libraryViewModel.playLocalSongById(item.localSongId) },
                                        modifier = Modifier.testTag("discover_play_local_${item.localSongId}")
                                    ) {
                                        AppVectorIcon(AppIcon.PLAY, contentDescription = "Reproducir en biblioteca")
                                    }
                                }
                                IconButton(
                                    onClick = { openOnlineSearch("${item.artist} ${item.title}") },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    AppVectorIcon(
                                        icon = AppIcon.OPEN_IN_BROWSER,
                                        contentDescription = "Buscar en fuentes online"
                                    )
                                }
                            }
                        }
                    }
                }

                if (data.similarArtists.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        SectionHeaderRow(icon = AppIcon.ARTIST, title = "Artistas similares")
                    }
                    itemsIndexed(
                        items = data.similarArtists,
                        key = { idx, artist -> "sim_artist_${idx}_${artist.name}" },
                        contentType = { _, _ -> "similar_artist_card" }
                    ) { _, artist ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = artist.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (artist.localTrackCount > 0)
                                            "${artist.localTrackCount} canciones en tu biblioteca"
                                        else "Disponible para buscar online",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (artist.localTrackCount > 0) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        artistInput = artist.name
                                        trackInput = ""
                                        settingsViewModel.loadLastFmDiscover(artist.name, "")
                                    }
                                ) {
                                    Text("Explorar")
                                }
                                IconButton(
                                    onClick = { openOnlineSearch(artist.name) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    AppVectorIcon(
                                        icon = AppIcon.OPEN_IN_BROWSER,
                                        contentDescription = "Buscar artista online"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val topBarGlassActive = isScrolled && barPolicy.isGlassVisualEnabled
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .onSizeChanged { topBarHeightPx = it.height }
                .zephyrGlassSurface(
                    hazeState = hazeState,
                    surfaceType = ZephyrGlassSurfaceType.BAR,
                    isActive = topBarGlassActive,
                    tintColor = MaterialTheme.colorScheme.surfaceContainer,
                    fallbackColor = MaterialTheme.colorScheme.surface,
                    progressive = HazeProgressive.verticalGradient(
                        startIntensity = 1f,
                        endIntensity = 0.72f
                    )
                )
        ) {
            TopAppBar(
                title = { Text("Descubrir similares", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("lastfm_discover_back")) {
                        AppVectorIcon(AppIcon.ARROW_BACK, contentDescription = "Volver")
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (topBarGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
                )
            )
            if (discoverState.loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    ThinkingOrb(
                        state = OrbState.COMPOSING,
                        size = 22.dp,
                        label = "Buscando artistas y pistas similares...",
                        active = true
                    )
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(
    icon: AppIcon,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp)
    ) {
        AppVectorIcon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, size = 18.dp)
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ActivityRankRow(
    title: String,
    subtitle: String,
    badge: String
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (badge.isNotBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private fun formatEpochShort(epochSec: Long): String {
    if (epochSec <= 0L) return ""
    return SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(epochSec * 1000L))
}
