package com.miradio.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.miradio.BuildConfig
import com.miradio.update.UpdateUiState
import com.miradio.podcast.ui.AddRssUiState
import com.miradio.podcast.ui.PodcastViewModel
import com.miradio.podcast.ui.components.CastVolumeBar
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
    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600

    // Estados de Radio
    val radioCurrentStation by radioViewModel.currentStation.collectAsStateWithLifecycle()
    val radioIsPlaying by radioViewModel.isPlaying.collectAsStateWithLifecycle()
    val radioIsLoading by radioViewModel.isLoading.collectAsStateWithLifecycle()
    val radioError by radioViewModel.error.collectAsStateWithLifecycle()
    val sleepTimerMinutesLeft by radioViewModel.sleepTimerMinutesLeft.collectAsStateWithLifecycle()
    val isDarkMode by radioViewModel.isDarkMode.collectAsStateWithLifecycle()
    val updateUiState by radioViewModel.updateUiState.collectAsStateWithLifecycle()
    val syncUiState by radioViewModel.syncUiState.collectAsStateWithLifecycle()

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
    var showSleepTimerDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudSyncDialog by rememberSaveable { mutableStateOf(false) }
    var showImportConfirm by remember { mutableStateOf(false) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var lastAutoLaunchedApkPath by remember { mutableStateOf<String?>(null) }

    // Al volver de Ajustes tras conceder "Instalar apps desconocidas", reevaluar permiso
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                radioViewModel.refreshInstallPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Lanzar el instalador de Android automáticamente al terminar la descarga si ya hay permiso
    LaunchedEffect(updateUiState) {
        val ready = updateUiState as? UpdateUiState.ReadyToInstall ?: return@LaunchedEffect
        if (!ready.needsInstallPermission && lastAutoLaunchedApkPath != ready.apkFile.absolutePath) {
            lastAutoLaunchedApkPath = ready.apkFile.absolutePath
            runCatching {
                context.startActivity(radioViewModel.createInstallIntent(ready.apkFile))
            }.onFailure {
                Toast.makeText(
                    context,
                    "No se pudo abrir el instalador de Android",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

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

    // Carga perezosa del directorio de podcasts solo cuando el usuario entra en Explorar (M2)
    LaunchedEffect(currentMode, podcastSubTab) {
        if (currentMode == MainMode.PODCASTS && podcastSubTab == 1) {
            podcastViewModel.ensureInitialSearchLoaded()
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
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        val headerTitle = when {
                            currentMode == MainMode.PODCASTS && podcastSubTab == 3 ->
                                selectedPodcast?.collectionName ?: "Podcast"
                            currentMode == MainMode.PODCASTS -> "Podcasts"
                            else -> "Mi Radio"
                        }
                        Text(
                            text = headerTitle,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                        if (sleepTimerMinutesLeft != null) {
                            AssistChip(
                                onClick = { showSleepTimerDialog = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Bedtime,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text("${sleepTimerMinutesLeft}m") },
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }

                        if (syncUiState.isSyncing) {
                            IconButton(
                                onClick = { showCloudSyncDialog = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }

                        GoogleCastButton(isDarkMode = isDarkMode)

                        BackupMenu(
                            isDarkMode = isDarkMode,
                            onToggleDarkMode = { radioViewModel.toggleDarkMode() },
                            sleepTimerMinutesLeft = sleepTimerMinutesLeft,
                            onOpenSleepTimer = { showSleepTimerDialog = true },
                            onAddRss = {
                                podcastViewModel.clearAddRssError()
                                showAddRssDialog = true
                            },
                            isCloudSyncConfigured = syncUiState.isConfigured,
                            isCloudSyncing = syncUiState.isSyncing,
                            onOpenCloudSync = { showCloudSyncDialog = true },
                            onExport = { exportLauncher.launch("mi_radio_backup.json") },
                            onImport = {
                                importLauncher.launch(
                                    arrayOf("application/json", "application/octet-stream", "text/plain")
                                )
                            },
                            onCheckUpdates = { radioViewModel.checkForUpdates(manual = true) }
                        )
                    }
                )

                // Fila dedicada a todo el ancho para alternar cómodamente entre Radio y Podcasts (móvil y coche)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .height(if (isWideScreen) 48.dp else 44.dp)
                    ) {
                        SegmentedButton(
                            selected = currentMode == MainMode.RADIO,
                            onClick = { currentMode = MainMode.RADIO },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.weight(1f),
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Radio,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        ) {
                            Text("Radio", fontWeight = FontWeight.SemiBold)
                        }
                        SegmentedButton(
                            selected = currentMode == MainMode.PODCASTS,
                            onClick = { currentMode = MainMode.PODCASTS },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.weight(1f),
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.RssFeed,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        ) {
                            Text("Podcasts", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Control de volumen e indicador cuando Cast está conectado activamente
                if (podcastPlaybackState.isCasting) {
                    CastVolumeBar(
                        deviceName = podcastPlaybackState.castDeviceName,
                        volume = podcastPlaybackState.castVolume,
                        isMuted = podcastPlaybackState.isCastMuted,
                        onVolumeChange = podcastViewModel::setCastVolume,
                        onToggleMute = podcastViewModel::toggleCastMute
                    )
                }
            }
        },
        bottomBar = {
            Column(modifier = Modifier.navigationBarsPadding()) {
                // Mini-reproductor flotante unificado con transición suave
                val showPodcastPlayer = podcastPlaybackState.currentEpisode != null &&
                    (podcastPlaybackState.isPlaying || (currentMode == MainMode.PODCASTS && !radioIsPlaying))
                val activeDockType = when {
                    showPodcastPlayer -> 1
                    radioCurrentStation != null -> 2
                    else -> 0
                }

                AnimatedContent(
                    targetState = activeDockType,
                    transitionSpec = {
                        fadeIn(tween(200)) togetherWith fadeOut(tween(160))
                    },
                    label = "mini_player_dock"
                ) { dockType ->
                    when (dockType) {
                        1 -> MiniPlayerBar(
                            playbackState = podcastPlaybackState,
                            onExpandClick = { showFullPlayerSheet = true },
                            onPlayPauseClick = { podcastViewModel.togglePlayPause() },
                            onSkipBackwardClick = { podcastViewModel.skipBackward() },
                            onSkipForwardClick = { podcastViewModel.skipForward() }
                        )
                        2 -> radioCurrentStation?.let { station ->
                            RadioPlayerBar(
                                station = station,
                                isPlaying = radioIsPlaying,
                                isLoading = radioIsLoading,
                                errorMessage = radioError,
                                onPrevious = { radioViewModel.playPreviousStation() },
                                onTogglePlayPause = { radioViewModel.togglePlayPause() },
                                onNext = { radioViewModel.playNextStation() }
                            )
                        }
                        else -> Unit
                    }
                }

                // En pantallas compactas (móvil vertical) usamos NavigationBar; en anchas/coche usamos NavigationRail
                if (!isWideScreen) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 0.dp
                    ) {
                        if (currentMode == MainMode.RADIO) {
                            NavigationBarItem(
                                selected = radioSubTab == 0,
                                onClick = { radioSubTab = 0 },
                                icon = {
                                    Icon(
                                        imageVector = if (radioSubTab == 0) Icons.Filled.Home else Icons.Outlined.Home,
                                        contentDescription = "Mis emisoras"
                                    )
                                },
                                label = { Text("Mis emisoras") }
                            )
                            NavigationBarItem(
                                selected = radioSubTab == 1,
                                onClick = { radioSubTab = 1 },
                                icon = {
                                    Icon(
                                        imageVector = if (radioSubTab == 1) Icons.Filled.Search else Icons.Outlined.Search,
                                        contentDescription = "Buscar emisoras"
                                    )
                                },
                                label = { Text("Buscar") }
                            )
                        } else {
                            NavigationBarItem(
                                selected = podcastSubTab == 0,
                                onClick = { podcastSubTab = 0 },
                                icon = {
                                    Icon(
                                        imageVector = if (podcastSubTab == 0) Icons.Filled.Bookmarks else Icons.Outlined.Bookmarks,
                                        contentDescription = "Favoritos"
                                    )
                                },
                                label = { Text("Favoritos") }
                            )
                            NavigationBarItem(
                                selected = podcastSubTab == 1,
                                onClick = { podcastSubTab = 1 },
                                icon = {
                                    Icon(
                                        imageVector = if (podcastSubTab == 1) Icons.Filled.Explore else Icons.Outlined.Explore,
                                        contentDescription = "Explorar"
                                    )
                                },
                                label = { Text("Explorar") }
                            )
                            NavigationBarItem(
                                selected = podcastSubTab == 2,
                                onClick = { podcastSubTab = 2 },
                                icon = {
                                    Icon(
                                        imageVector = if (podcastSubTab == 2) Icons.Filled.Download else Icons.Outlined.Download,
                                        contentDescription = "Offline"
                                    )
                                },
                                label = { Text("Offline") }
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (isWideScreen) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    if (currentMode == MainMode.RADIO) {
                        NavigationRailItem(
                            selected = radioSubTab == 0,
                            onClick = { radioSubTab = 0 },
                            icon = {
                                Icon(
                                    imageVector = if (radioSubTab == 0) Icons.Filled.Home else Icons.Outlined.Home,
                                    contentDescription = "Mis emisoras"
                                )
                            },
                            label = { Text("Emisoras") }
                        )
                        NavigationRailItem(
                            selected = radioSubTab == 1,
                            onClick = { radioSubTab = 1 },
                            icon = {
                                Icon(
                                    imageVector = if (radioSubTab == 1) Icons.Filled.Search else Icons.Outlined.Search,
                                    contentDescription = "Buscar"
                                )
                            },
                            label = { Text("Buscar") }
                        )
                    } else {
                        NavigationRailItem(
                            selected = podcastSubTab == 0,
                            onClick = { podcastSubTab = 0 },
                            icon = {
                                Icon(
                                    imageVector = if (podcastSubTab == 0) Icons.Filled.Bookmarks else Icons.Outlined.Bookmarks,
                                    contentDescription = "Favoritos"
                                )
                            },
                            label = { Text("Favoritos") }
                        )
                        NavigationRailItem(
                            selected = podcastSubTab == 1,
                            onClick = { podcastSubTab = 1 },
                            icon = {
                                Icon(
                                    imageVector = if (podcastSubTab == 1) Icons.Filled.Explore else Icons.Outlined.Explore,
                                    contentDescription = "Explorar"
                                )
                            },
                            label = { Text("Explorar") }
                        )
                        NavigationRailItem(
                            selected = podcastSubTab == 2,
                            onClick = { podcastSubTab = 2 },
                            icon = {
                                Icon(
                                    imageVector = if (podcastSubTab == 2) Icons.Filled.Download else Icons.Outlined.Download,
                                    contentDescription = "Offline"
                                )
                            },
                            label = { Text("Offline") }
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                if (currentMode == MainMode.RADIO) {
                    when (radioSubTab) {
                        0 -> RadioHomeScreen(
                            viewModel = radioViewModel,
                            onNavigateToSearch = { radioSubTab = 1 }
                        )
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
                        onDownloadEpisode = podcastViewModel::toggleEpisodeDownload,
                        onToggleEpisodeCompleted = podcastViewModel::toggleEpisodeCompleted
                    )
                }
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
            onCycleSpeedClick = podcastViewModel::cyclePlaybackSpeed,
            onCastVolumeChange = podcastViewModel::setCastVolume,
            onToggleCastMute = podcastViewModel::toggleCastMute,
            sleepTimerMinutesLeft = sleepTimerMinutesLeft,
            onOpenSleepTimer = { showSleepTimerDialog = true }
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
    if (showSleepTimerDialog) {
        SleepTimerDialog(
            activeMinutes = sleepTimerMinutesLeft,
            onSelectMinutes = { minutes ->
                radioViewModel.setSleepTimer(minutes)
                showSleepTimerDialog = false
            },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showCloudSyncDialog) {
        CloudSyncDialog(
            syncState = syncUiState,
            onConnect = { token, gistId ->
                radioViewModel.connectCloudSync(token, gistId) { ok, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            },
            onSyncNow = {
                radioViewModel.syncCloudNow { ok, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onDisconnect = {
                radioViewModel.disconnectCloudSync()
                Toast.makeText(context, "Sincronización desconectada", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showCloudSyncDialog = false }
        )
    }

    UpdateDialog(
        state = updateUiState,
        onDownloadAndInstall = { info ->
            lastAutoLaunchedApkPath = null
            radioViewModel.startUpdateDownload(info)
        },
        onCancelDownload = { radioViewModel.cancelUpdateDownload() },
        onInstallApk = { apkFile ->
            runCatching {
                context.startActivity(radioViewModel.createInstallIntent(apkFile))
            }.onFailure {
                Toast.makeText(
                    context,
                    "No se pudo abrir el instalador de Android",
                    Toast.LENGTH_LONG
                ).show()
            }
        },
        onOpenInstallSettings = {
            runCatching {
                context.startActivity(radioViewModel.createUnknownSourcesSettingsIntent())
            }.onFailure {
                Toast.makeText(
                    context,
                    "Abre Ajustes > Aplicaciones > Mi Radio > Instalar apps desconocidas",
                    Toast.LENGTH_LONG
                ).show()
            }
        },
        onSkipVersion = { tag -> radioViewModel.skipUpdateVersion(tag) },
        onRetryCheck = { radioViewModel.checkForUpdates(manual = true) },
        onDismiss = { radioViewModel.dismissUpdateDialog() }
    )
}

@Composable
private fun BackupMenu(
    isDarkMode: Boolean,
    onToggleDarkMode: () -> Unit,
    sleepTimerMinutesLeft: Int?,
    onOpenSleepTimer: () -> Unit,
    onAddRss: () -> Unit,
    isCloudSyncConfigured: Boolean,
    isCloudSyncing: Boolean,
    onOpenCloudSync: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onCheckUpdates: () -> Unit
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
                text = { Text(if (isDarkMode) "Modo claro" else "Modo oscuro") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onToggleDarkMode()
                }
            )
            DropdownMenuItem(
                text = {
                    val label = if (sleepTimerMinutesLeft != null) {
                        "Temporizador (${sleepTimerMinutesLeft} min)"
                    } else {
                        "Temporizador de apagado"
                    }
                    Text(label)
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onOpenSleepTimer()
                }
            )
            DropdownMenuItem(
                text = { Text("Añadir podcast por RSS") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.RssFeed,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onAddRss()
                }
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = {
                    val label = when {
                        isCloudSyncing -> "Sincronizando nube..."
                        isCloudSyncConfigured -> "Sincronización nube (Activa)"
                        else -> "Sincronización en la nube"
                    }
                    Text(label)
                },
                leadingIcon = {
                    Icon(
                        imageVector = when {
                            isCloudSyncing -> Icons.Default.CloudSync
                            isCloudSyncConfigured -> Icons.Default.CloudDone
                            else -> Icons.Default.CloudOff
                        },
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onOpenCloudSync()
                }
            )
            DropdownMenuItem(
                text = { Text("Exportar backup") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.FileUpload,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onExport()
                }
            )
            DropdownMenuItem(
                text = { Text("Importar backup") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.FileDownload,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onImport()
                }
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Buscar actualizaciones (v${BuildConfig.VERSION_NAME})") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onCheckUpdates()
                }
            )
        }
    }
}

@Composable
private fun SleepTimerDialog(
    activeMinutes: Int?,
    onSelectMinutes: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf<Int?>(null, 15, 30, 45, 60)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Temporizador de apagado", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { minutes ->
                    val label = if (minutes == null) "Desactivado" else "$minutes minutos"
                    TextButton(
                        onClick = { onSelectMinutes(minutes) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = label,
                            fontWeight = if (activeMinutes == minutes) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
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
