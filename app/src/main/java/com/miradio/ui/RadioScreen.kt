package com.miradio.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.miradio.podcast.ui.AddRssUiState
import com.miradio.podcast.ui.PodcastViewModel
import com.miradio.podcast.ui.components.ExpandedPlayerBottomSheet
import com.miradio.podcast.ui.components.GoogleCastButton
import com.miradio.podcast.ui.components.MiniPlayerBar
import com.miradio.podcast.ui.screens.DownloadsHistoryScreen
import com.miradio.podcast.ui.screens.FavoritesScreen
import com.miradio.podcast.ui.screens.PodcastDetailScreen
import com.miradio.podcast.ui.screens.SearchScreen as PodcastSearchScreen
import com.miradio.ui.screens.HomeScreen as RadioHomeScreen
import com.miradio.ui.screens.RadioPlayerBar
import com.miradio.ui.screens.SearchScreen as RadioSearchScreen
import com.miradio.ui.viewmodel.RadioViewModel
import kotlinx.coroutines.launch

enum class MainMode {
    RADIO,
    PODCASTS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioScreen(
    radioViewModel: RadioViewModel,
    podcastViewModel: PodcastViewModel
) {
    var currentMode by rememberSaveable { mutableStateOf(MainMode.RADIO) }

    // Sub-pestañas:
    // Radio: 0 -> Mis emisoras, 1 -> Buscar
    // Podcasts: 0 -> Favoritos, 1 -> Explorar, 2 -> Offline, 3 -> Detalle de podcast
    var radioSubTab by rememberSaveable { mutableIntStateOf(0) }
    var podcastSubTab by rememberSaveable { mutableIntStateOf(0) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Estados de Radio
    val radioCurrentStation by radioViewModel.currentStation.collectAsStateWithLifecycle()
    val radioIsPlaying by radioViewModel.isPlaying.collectAsStateWithLifecycle()
    val radioIsLoading by radioViewModel.isLoading.collectAsStateWithLifecycle()
    val radioError by radioViewModel.error.collectAsStateWithLifecycle()

    // Estados de Podcasts
    val podcastPlaybackState by podcastViewModel.playbackState.collectAsStateWithLifecycle()
    val podcastSearchState by podcastViewModel.searchState.collectAsStateWithLifecycle()
    val subscribedPodcasts by podcastViewModel.subscribedPodcasts.collectAsStateWithLifecycle()
    val downloadedEpisodes by podcastViewModel.downloadedEpisodes.collectAsStateWithLifecycle()
    val historyEpisodes by podcastViewModel.historyEpisodes.collectAsStateWithLifecycle()
    val selectedPodcast by podcastViewModel.selectedPodcast.collectAsStateWithLifecycle()
    val selectedEpisodes by podcastViewModel.selectedPodcastEpisodes.collectAsStateWithLifecycle()
    val podcastDetailState by podcastViewModel.detailState.collectAsStateWithLifecycle()
    val addRssState by podcastViewModel.addRssState.collectAsStateWithLifecycle()
    val podcastSnackbarMessage by podcastViewModel.snackbarMessage.collectAsStateWithLifecycle()

    var showFullPlayerSheet by rememberSaveable { mutableStateOf(false) }
    var showAddRssDialog by rememberSaveable { mutableStateOf(false) }
    var showImportConfirm by remember { mutableStateOf(false) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    // Botón Atrás del sistema: navegar dentro de la app antes de salir
    // (detalle de podcast -> lista, sub-pestañas -> inicio, Podcasts -> Radio).
    BackHandler(
        enabled = (currentMode == MainMode.PODCASTS) || radioSubTab != 0
    ) {
        when {
            currentMode == MainMode.PODCASTS && podcastSubTab == 3 -> {
                podcastViewModel.clearSelectedPodcast()
                podcastSubTab = 0
            }
            currentMode == MainMode.PODCASTS && podcastSubTab != 0 -> podcastSubTab = 0
            currentMode == MainMode.PODCASTS -> currentMode = MainMode.RADIO
            radioSubTab != 0 -> radioSubTab = 0
        }
    }

    // Tras una muerte del proceso el podcast seleccionado no se restaura: evitar detalle vacío
    LaunchedEffect(podcastSubTab, selectedPodcast) {
        if (podcastSubTab == 3 && selectedPodcast == null) {
            kotlinx.coroutines.delay(500)
            if (podcastViewModel.selectedPodcast.value == null) {
                podcastSubTab = 0
            }
        }
    }

    LaunchedEffect(podcastSnackbarMessage) {
        podcastSnackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            podcastViewModel.clearSnackbarMessage()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = radioViewModel.writeBackup(uri, radioViewModel.exportBackupJson())
                Toast.makeText(
                    context,
                    if (ok) "Backup guardado (Radio + Podcasts)" else "Error al guardar el backup",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = radioViewModel.readBackup(uri)
                if (json.isNullOrBlank()) {
                    Toast.makeText(context, "No se pudo leer el archivo", Toast.LENGTH_SHORT).show()
                } else {
                    pendingImportJson = json
                    showImportConfirm = true
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        // Selector segmentado grande y cómodo para alternar entre Radio y Podcasts en el coche
                        SingleChoiceSegmentedButtonRow {
                            SegmentedButton(
                                selected = currentMode == MainMode.RADIO,
                                onClick = { currentMode = MainMode.RADIO },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.Radio,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            ) {
                                Text("Radio", fontWeight = FontWeight.Bold)
                            }
                            SegmentedButton(
                                selected = currentMode == MainMode.PODCASTS,
                                onClick = { currentMode = MainMode.PODCASTS },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.RssFeed,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            ) {
                                Text("Podcasts", fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    navigationIcon = {
                        if (currentMode == MainMode.PODCASTS && podcastSubTab == 3) {
                            IconButton(onClick = {
                                podcastViewModel.clearSelectedPodcast()
                                podcastSubTab = 0
                            }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Volver a podcasts"
                                )
                            }
                        }
                    },
                    actions = {
                        if (currentMode == MainMode.PODCASTS) {
                            IconButton(
                                onClick = {
                                    podcastViewModel.clearAddRssError()
                                    showAddRssDialog = true
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RssFeed,
                                    contentDescription = "Añadir feed RSS manual"
                                )
                            }
                        }

                        GoogleCastButton()

                        BackupMenu(
                            onExport = { exportLauncher.launch("mi_radio_backup.json") },
                            onImport = {
                                importLauncher.launch(
                                    arrayOf("application/json", "application/octet-stream", "text/plain")
                                )
                            }
                        )
                    }
                )

                // Indicador cuando Cast está conectado activamente
                if (podcastPlaybackState.isCasting) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CastConnected,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Conectado a ${podcastPlaybackState.castDeviceName ?: "Google Home Mini"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            Column {
                // Mini-reproductor inteligente unificado (muestra Podcast si suena podcast, o Radio si suena radio)
                val showPodcastPlayer = podcastPlaybackState.currentEpisode != null &&
                    (podcastPlaybackState.isPlaying || !radioIsPlaying)

                if (showPodcastPlayer) {
                    MiniPlayerBar(
                        playbackState = podcastPlaybackState,
                        onExpandClick = { showFullPlayerSheet = true },
                        onPlayPauseClick = { podcastViewModel.togglePlayPause() },
                        onSkipForwardClick = { podcastViewModel.skipForward() }
                    )
                } else if (radioCurrentStation != null) {
                    RadioPlayerBar(
                        station = radioCurrentStation!!,
                        isPlaying = radioIsPlaying,
                        isLoading = radioIsLoading,
                        onPrevious = { radioViewModel.playPreviousStation() },
                        onTogglePlayPause = { radioViewModel.togglePlayPause() },
                        onNext = { radioViewModel.playNextStation() }
                    )
                }

                if (radioError != null && (!showPodcastPlayer || radioIsPlaying)) {
                    val isReconnecting = radioError?.contains("Reconectando") == true
                    Text(
                        text = radioError ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isReconnecting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                    )
                }

                // Barra de navegación inferior dinámica según el modo seleccionado (Opción B)
                NavigationBar {
                    if (currentMode == MainMode.RADIO) {
                        NavigationBarItem(
                            selected = radioSubTab == 0,
                            onClick = { radioSubTab = 0 },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Mis emisoras") },
                            label = { Text("Mis emisoras") }
                        )
                        NavigationBarItem(
                            selected = radioSubTab == 1,
                            onClick = { radioSubTab = 1 },
                            icon = { Icon(Icons.Default.Search, contentDescription = "Buscar emisoras") },
                            label = { Text("Buscar") }
                        )
                    } else {
                        NavigationBarItem(
                            selected = podcastSubTab == 0,
                            onClick = { podcastSubTab = 0 },
                            icon = { Icon(Icons.Default.Bookmarks, contentDescription = "Favoritos") },
                            label = { Text("Favoritos") }
                        )
                        NavigationBarItem(
                            selected = podcastSubTab == 1,
                            onClick = { podcastSubTab = 1 },
                            icon = { Icon(Icons.Default.Explore, contentDescription = "Explorar") },
                            label = { Text("Explorar") }
                        )
                        NavigationBarItem(
                            selected = podcastSubTab == 2,
                            onClick = { podcastSubTab = 2 },
                            icon = { Icon(Icons.Default.Download, contentDescription = "Offline") },
                            label = { Text("Offline") }
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (currentMode == MainMode.RADIO) {
                when (radioSubTab) {
                    0 -> RadioHomeScreen(radioViewModel)
                    1 -> RadioSearchScreen(radioViewModel)
                }
            } else {
                when (podcastSubTab) {
                    0 -> FavoritesScreen(
                        subscribedPodcasts = subscribedPodcasts,
                        onPodcastClick = { podcast ->
                            podcastViewModel.openPodcastDetail(podcast)
                            podcastSubTab = 3
                        },
                        onToggleFavorite = podcastViewModel::toggleSubscription,
                        onAddCustomRssClick = {
                            podcastViewModel.clearAddRssError()
                            showAddRssDialog = true
                        }
                    )
                    1 -> PodcastSearchScreen(
                        searchState = podcastSearchState,
                        onQueryChange = podcastViewModel::onSearchQueryChange,
                        onSearchSubmit = { podcastViewModel.searchPodcasts() },
                        onQuickCategorySelect = { cat -> podcastViewModel.searchPodcasts(cat) },
                        onPodcastClick = { podcast ->
                            podcastViewModel.openPodcastDetail(podcast)
                            podcastSubTab = 3
                        },
                        onToggleFavorite = podcastViewModel::toggleSubscription
                    )
                    2 -> DownloadsHistoryScreen(
                        downloadedEpisodes = downloadedEpisodes,
                        historyEpisodes = historyEpisodes,
                        playbackState = podcastPlaybackState,
                        onPlayEpisode = { ep ->
                            if (podcastPlaybackState.currentEpisode?.guid == ep.guid) {
                                podcastViewModel.togglePlayPause()
                            } else {
                                podcastViewModel.playEpisode(ep)
                            }
                        },
                        onDownloadToggle = podcastViewModel::toggleEpisodeDownload
                    )
                    3 -> PodcastDetailScreen(
                        podcast = selectedPodcast,
                        episodes = selectedEpisodes,
                        detailState = podcastDetailState,
                        playbackState = podcastPlaybackState,
                        onToggleSubscription = podcastViewModel::toggleSubscription,
                        onRefreshFeed = podcastViewModel::refreshSelectedPodcast,
                        onPlayEpisode = podcastViewModel::playEpisode,
                        onTogglePlayPause = podcastViewModel::togglePlayPause,
                        onDownloadEpisode = podcastViewModel::toggleEpisodeDownload
                    )
                }
            }
        }
    }

    if (showAddRssDialog) {
        AddCustomRssDialog(
            addRssState = addRssState,
            onDismiss = {
                if (!addRssState.isAdding) {
                    podcastViewModel.clearAddRssError()
                    showAddRssDialog = false
                }
            },
            onConfirmUrl = { rssUrl ->
                podcastViewModel.addCustomPodcastByRss(
                    rssUrl = rssUrl,
                    onSuccess = {
                        showAddRssDialog = false
                        currentMode = MainMode.PODCASTS
                        podcastSubTab = 0
                    }
                )
            },
            onClearError = podcastViewModel::clearAddRssError
        )
    }

    if (showFullPlayerSheet && podcastPlaybackState.currentEpisode != null) {
        ExpandedPlayerBottomSheet(
            playbackState = podcastPlaybackState,
            onDismiss = { showFullPlayerSheet = false },
            onPlayPauseClick = podcastViewModel::togglePlayPause,
            onSeekTo = podcastViewModel::seekTo,
            onSkipBackwardClick = podcastViewModel::skipBackward,
            onSkipForwardClick = podcastViewModel::skipForward,
            onCycleSpeedClick = podcastViewModel::cyclePlaybackSpeed
        )
    }

    if (showImportConfirm) {
        AlertDialog(
            onDismissRequest = { showImportConfirm = false; pendingImportJson = null },
            title = { Text("Importar backup") },
            text = { Text("Se restaurarán las emisoras y suscripciones/historial de podcasts del backup. ¿Continuar?") },
            confirmButton = {
                TextButton(onClick = {
                    val json = pendingImportJson
                    showImportConfirm = false
                    pendingImportJson = null
                    if (json != null) {
                        radioViewModel.importBackup(json) { ok, msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }) {
                    Text("Importar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportConfirm = false; pendingImportJson = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun BackupMenu(
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Opciones")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("Exportar backup") },
                onClick = {
                    expanded = false
                    onExport()
                }
            )
            DropdownMenuItem(
                text = { Text("Importar backup") },
                onClick = {
                    expanded = false
                    onImport()
                }
            )
        }
    }
}

@Composable
private fun AddCustomRssDialog(
    addRssState: AddRssUiState,
    onDismiss: () -> Unit,
    onConfirmUrl: (String) -> Unit,
    onClearError: () -> Unit
) {
    var rssUrl by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.RssFeed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Añadir podcast por RSS",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Introduce la URL directa del feed RSS o XML para añadir el podcast a favoritos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = rssUrl,
                    onValueChange = {
                        rssUrl = it
                        if (addRssState.errorMessage != null) {
                            onClearError()
                        }
                    },
                    label = { Text("URL del feed RSS") },
                    placeholder = { Text("https://ejemplo.com/feed.xml") },
                    singleLine = true,
                    enabled = !addRssState.isAdding,
                    isError = addRssState.errorMessage != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (rssUrl.isNotBlank() && !addRssState.isAdding) {
                                onConfirmUrl(rssUrl)
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (addRssState.isAdding) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Descargando feed RSS...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (addRssState.errorMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = addRssState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmUrl(rssUrl) },
                enabled = rssUrl.isNotBlank() && !addRssState.isAdding
            ) {
                Text("Suscribirse")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !addRssState.isAdding
            ) {
                Text("Cancelar")
            }
        }
    )
}
