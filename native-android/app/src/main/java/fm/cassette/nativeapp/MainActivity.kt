package fm.cassette.nativeapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fm.cassette.nativeapp.auth.AuthManager
import fm.cassette.nativeapp.auth.GoogleLoginActivity
import fm.cassette.nativeapp.data.*
import fm.cassette.nativeapp.player.PlayerController
import fm.cassette.nativeapp.ui.components.MiniPlayerBar
import fm.cassette.nativeapp.ui.components.NowPlayingOverlay
import fm.cassette.nativeapp.ui.screens.*
import fm.cassette.nativeapp.ui.theme.CassetteTheme
import kotlinx.coroutines.launch

sealed interface DetailRoute {
    data class Album(val browseId: String) : DetailRoute
    data class Artist(val browseId: String) : DetailRoute
}

class MainActivity : ComponentActivity() {
    private lateinit var authManager: AuthManager
    private lateinit var innerTube: YouTubeInnerTube
    private lateinit var playerController: PlayerController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        authManager = AuthManager(this)
        innerTube = YouTubeInnerTube(authManager)
        playerController = PlayerController(this, innerTube)

        setContent {
            CassetteTheme {
                CassetteApp(
                    authManager = authManager,
                    innerTube = innerTube,
                    playerController = playerController,
                    onLaunchLogin = { Intent(this, GoogleLoginActivity::class.java) }
                )
            }
        }
    }

    override fun onDestroy() {
        playerController.release()
        super.onDestroy()
    }
}

@Composable
fun CassetteApp(
    authManager: AuthManager,
    innerTube: YouTubeInnerTube,
    playerController: PlayerController,
    onLaunchLogin: () -> Intent
) {
    val scope = rememberCoroutineScope()
    val playerState by playerController.state.collectAsState()

    var currentTab by remember { mutableIntStateOf(0) } // 0=Home, 1=Search, 2=Library
    val detailStack = remember { mutableStateListOf<DetailRoute>() }
    var isPlayerOpen by remember { mutableStateOf(false) }

    var userProfile by remember { mutableStateOf(authManager.userProfile) }
    var homeFeed by remember { mutableStateOf(HomeFeed()) }
    var homeLoading by remember { mutableStateOf(true) }

    var libraryData by remember { mutableStateOf(LibraryData()) }
    var libraryLoading by remember { mutableStateOf(false) }
    var likedIds by remember { mutableStateOf(emptySet<String>()) }

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(SearchResults()) }
    var searchLoading by remember { mutableStateOf(false) }

    var currentAlbum by remember { mutableStateOf<AlbumDetail?>(null) }
    var currentArtist by remember { mutableStateOf<ArtistDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }

    fun refreshAll() {
        scope.launch {
            homeLoading = true
            homeFeed = innerTube.getHomeFeed()
            homeLoading = false
        }
        if (authManager.isLoggedIn()) {
            scope.launch {
                libraryLoading = true
                userProfile = innerTube.fetchAccountProfile() ?: authManager.userProfile
                val lib = innerTube.getLibrary()
                libraryData = lib
                likedIds = lib.likedSongs.map { it.id }.toSet()
                libraryLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshAll()
    }

    val loginLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val cookie = result.data?.getStringExtra("cookie")
            if (!cookie.isNullOrBlank()) {
                authManager.cookie = cookie
                refreshAll()
            }
        }
    }

    fun openDetail(route: DetailRoute) {
        detailStack.add(route)
        scope.launch {
            detailLoading = true
            when (route) {
                is DetailRoute.Album -> currentAlbum = innerTube.getAlbumOrPlaylist(route.browseId)
                is DetailRoute.Artist -> currentArtist = innerTube.getArtist(route.browseId)
            }
            detailLoading = false
        }
    }

    fun openShelfItem(item: ShelfItem) {
        when (item.type) {
            "artist" -> openDetail(DetailRoute.Artist(item.browseId))
            else -> openDetail(DetailRoute.Album(item.browseId))
        }
    }

    fun toggleLike(track: Track) {
        val currentlyLiked = likedIds.contains(track.id)
        likedIds = if (currentlyLiked) likedIds - track.id else likedIds + track.id
        scope.launch {
            innerTube.setLike(track.id, !currentlyLiked)
        }
    }

    // Native Android Back handling across all screens & tabs
    BackHandler(enabled = detailStack.isNotEmpty() || currentTab != 0) {
        if (detailStack.isNotEmpty()) {
            detailStack.removeAt(detailStack.lastIndex)
            val top = detailStack.lastOrNull()
            if (top != null) {
                scope.launch {
                    detailLoading = true
                    when (top) {
                        is DetailRoute.Album -> currentAlbum = innerTube.getAlbumOrPlaylist(top.browseId)
                        is DetailRoute.Artist -> currentArtist = innerTube.getArtist(top.browseId)
                    }
                    detailLoading = false
                }
            }
        } else if (currentTab != 0) {
            currentTab = 0
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Scaffold(
            containerColor = Color.Black,
            topBar = {
                if (detailStack.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "cassette.fm",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (userProfile?.isLoggedIn == true) currentTab = 2
                                    else loginLauncher.launch(onLaunchLogin())
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val avatar = userProfile?.avatarUrl
                            if (!avatar.isNullOrBlank()) {
                                AsyncImage(
                                    model = avatar,
                                    contentDescription = "Account",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = "Sign in",
                                    tint = Color(0xFFA1A1AA),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                Column(modifier = Modifier.background(Color.Black).windowInsetsPadding(WindowInsets.navigationBars)) {
                    MiniPlayerBar(
                        state = playerState,
                        onTogglePlay = { playerController.togglePlayPause() },
                        onNext = { playerController.playNext() },
                        onOpenSheet = { isPlayerOpen = true }
                    )
                    NavigationBar(
                        containerColor = Color(0xFF09090B),
                        contentColor = Color.White,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = currentTab == 0 && detailStack.isEmpty(),
                            onClick = { detailStack.clear(); currentTab = 0 },
                            icon = { Icon(Icons.Filled.Home, contentDescription = "Home") },
                            label = { Text("Home", fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.White,
                                selectedTextColor = Color.White,
                                unselectedIconColor = Color(0xFF71717A),
                                unselectedTextColor = Color(0xFF71717A),
                                indicatorColor = Color(0xFF1F1F24)
                            )
                        )
                        NavigationBarItem(
                            selected = currentTab == 1 && detailStack.isEmpty(),
                            onClick = { detailStack.clear(); currentTab = 1 },
                            icon = { Icon(Icons.Filled.Search, contentDescription = "Search") },
                            label = { Text("Search", fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.White,
                                selectedTextColor = Color.White,
                                unselectedIconColor = Color(0xFF71717A),
                                unselectedTextColor = Color(0xFF71717A),
                                indicatorColor = Color(0xFF1F1F24)
                            )
                        )
                        NavigationBarItem(
                            selected = currentTab == 2 && detailStack.isEmpty(),
                            onClick = { detailStack.clear(); currentTab = 2 },
                            icon = { Icon(Icons.Filled.LibraryMusic, contentDescription = "Library") },
                            label = { Text("Library", fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.White,
                                selectedTextColor = Color.White,
                                unselectedIconColor = Color(0xFF71717A),
                                unselectedTextColor = Color(0xFF71717A),
                                indicatorColor = Color(0xFF1F1F24)
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                val activeDetail = detailStack.lastOrNull()
                if (activeDetail != null) {
                    when (activeDetail) {
                        is DetailRoute.Album -> AlbumDetailScreen(
                            detail = currentAlbum,
                            loading = detailLoading,
                            activeTrackId = playerState.currentTrack?.id,
                            likedIds = likedIds,
                            onBack = { detailStack.removeAt(detailStack.lastIndex) },
                            onPlayTrack = { t, list -> playerController.playTrack(t, list) },
                            onToggleLike = ::toggleLike
                        )
                        is DetailRoute.Artist -> ArtistDetailScreen(
                            detail = currentArtist,
                            loading = detailLoading,
                            activeTrackId = playerState.currentTrack?.id,
                            likedIds = likedIds,
                            onBack = { detailStack.removeAt(detailStack.lastIndex) },
                            onPlayTrack = { t, list -> playerController.playTrack(t, list) },
                            onToggleLike = ::toggleLike,
                            onOpenShelfItem = ::openShelfItem
                        )
                    }
                } else {
                    when (currentTab) {
                        0 -> HomeScreen(
                            feed = homeFeed,
                            loading = homeLoading,
                            activeTrackId = playerState.currentTrack?.id,
                            likedIds = likedIds,
                            onPlayTrack = { t, list -> playerController.playTrack(t, list) },
                            onToggleLike = ::toggleLike,
                            onOpenShelfItem = ::openShelfItem
                        )
                        1 -> SearchScreen(
                            query = searchQuery,
                            results = searchResults,
                            loading = searchLoading,
                            activeTrackId = playerState.currentTrack?.id,
                            likedIds = likedIds,
                            onQueryChange = { q ->
                                searchQuery = q
                                if (q.isBlank()) searchResults = SearchResults()
                            },
                            onSubmit = {
                                if (searchQuery.isNotBlank()) {
                                    scope.launch {
                                        searchLoading = true
                                        searchResults = innerTube.search(searchQuery)
                                        searchLoading = false
                                    }
                                }
                            },
                            onPlayTrack = { t, list -> playerController.playTrack(t, list) },
                            onToggleLike = ::toggleLike,
                            onOpenShelfItem = ::openShelfItem
                        )
                        2 -> LibraryScreen(
                            user = userProfile,
                            library = libraryData,
                            loading = libraryLoading,
                            activeTrackId = playerState.currentTrack?.id,
                            likedIds = likedIds,
                            onSignInClick = { loginLauncher.launch(onLaunchLogin()) },
                            onSignOutClick = {
                                authManager.logout()
                                userProfile = null
                                libraryData = LibraryData()
                                likedIds = emptySet()
                            },
                            onPlayTrack = { t, list -> playerController.playTrack(t, list) },
                            onToggleLike = ::toggleLike,
                            onOpenShelfItem = ::openShelfItem
                        )
                    }
                }
            }
        }

        if (isPlayerOpen && playerState.currentTrack != null) {
            NowPlayingOverlay(
                state = playerState,
                likedIds = likedIds,
                onToggleLike = ::toggleLike,
                onTogglePlay = { playerController.togglePlayPause() },
                onNext = { playerController.playNext() },
                onPrev = { playerController.playPrev() },
                onSeek = { ms -> playerController.seekTo(ms) },
                onSelectQueueTrack = { t -> playerController.playTrack(t, playerState.queue) },
                onArtistClick = { _, artistId ->
                    if (!artistId.isNullOrBlank()) {
                        openDetail(DetailRoute.Artist(artistId))
                    }
                },
                onDismiss = { isPlayerOpen = false }
            )
        }
    }
}
