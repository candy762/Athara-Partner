package soc.athara.app.modules.partner

import soc.athara.app.modules.partner.home.components.showcaseRevision
import soc.athara.app.modules.partner.home.components.requestShowcaseSync
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import soc.athara.app.core.identityapi.AuthUser
import soc.athara.app.core.identityapi.PartnerBrand
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import soc.athara.app.modules.partner.data.DashboardRange
import soc.athara.app.modules.partner.home.PartnerHomeViewModel
import soc.athara.app.modules.partner.home.CollapsingHeaderState
import soc.athara.app.modules.partner.home.HomeUiState
import soc.athara.app.modules.partner.home.collapsingSection
import soc.athara.app.modules.partner.home.components.AddPostScreen
import soc.athara.app.modules.partner.home.components.PostScreen
import soc.athara.app.modules.partner.home.components.createPostFromDraft
import soc.athara.app.modules.partner.home.components.ShowcaseCard
import soc.athara.app.modules.partner.home.components.PostDetailScreen
import soc.athara.app.modules.partner.home.components.loadNewestShowcaseCard
import soc.athara.app.modules.partner.home.components.BottomNavBar
import soc.athara.app.modules.partner.home.components.PartnerSection
import soc.athara.app.modules.partner.home.components.SectionPlaceholderScreen
import soc.athara.app.modules.partner.home.components.FreeformShape
import soc.athara.app.modules.partner.home.components.NavTab
import soc.athara.app.modules.partner.home.components.PartnerSidebar
import soc.athara.app.modules.partner.home.components.LoadNotice
import soc.athara.app.modules.partner.home.components.SkeletonProfileHeader
import soc.athara.app.modules.partner.home.components.SkeletonRecentPosts
import soc.athara.app.modules.partner.home.components.SkeletonQuickActions
import soc.athara.app.modules.partner.home.components.SkeletonRecentActivity
import soc.athara.app.modules.partner.home.components.PerformanceCard
import soc.athara.app.modules.partner.home.components.ProfileHeader
import soc.athara.app.modules.partner.home.components.RecentPosts
import soc.athara.app.modules.partner.home.components.QuickActions
import soc.athara.app.modules.partner.home.components.HomeSectionGap
import soc.athara.app.modules.partner.home.components.RecentActivity
import soc.athara.app.modules.partner.home.components.SectionHeader
import soc.athara.app.modules.partner.home.components.RangeSwitch
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import soc.athara.app.modules.partner.reader.BleCollector
import soc.athara.app.shared.designsystem.SyncNoticeHost
import soc.athara.app.shared.designsystem.theme.SurfaceMuted
import soc.athara.app.shared.designsystem.theme.Teal








@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PartnerHomeScreen(
    user: AuthUser?,
    onSaveBrand: suspend (PartnerBrand) -> Boolean,
    onSignOut: () -> Unit,
    onLogin: () -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    var bottomBarHeight by remember { mutableIntStateOf(0) }
    
    val hazeState = remember { HazeState() }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var showProfile by rememberSaveable { mutableStateOf(false) }
    
    
    var baseTab by rememberSaveable { mutableStateOf(NavTab.Home) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val selectedTab = when {
        drawerState.targetValue == DrawerValue.Open -> NavTab.Menu
        showProfile -> NavTab.Profile
        else -> baseTab
    }
    var section by rememberSaveable { mutableStateOf<PartnerSection?>(null) }
    // The Add post form, opened straight from Home's "Create post" buttons.
    var showAddPost by remember { mutableStateOf(false) }
    var viewingPost by remember { mutableStateOf<ShowcaseCard?>(null) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    // Re-read whenever a section closes so a post just published shows up on Home.
    androidx.compose.runtime.LaunchedEffect(user?.id) { requestShowcaseSync(appContext, "${user?.id}") }
    val newestPost = remember(user?.id, section, showcaseRevision()) { loadNewestShowcaseCard(appContext, "${user?.id}") }

    
    var pillVisible by remember { mutableStateOf(true) }
    val pillScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -12f) pillVisible = false else if (available.y > 12f) pillVisible = true
                return Offset.Zero
            }
        }
    }
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 } }
    LaunchedEffect(atTop) { if (atTop) pillVisible = true }

    val viewModel: PartnerHomeViewModel = viewModel()
    val uiState by viewModel.state.collectAsState()
    val range by viewModel.range.collectAsState()
    LaunchedEffect(user?.id) { if (user != null) viewModel.load() }

    
    val snackbar = remember { SnackbarHostState() }
    val comingSoon = stringResource(R.string.partner_coming_soon)
    val soon: () -> Unit = { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(comingSoon) } }


    SyncNoticeHost()
    
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val listTop = if (user == null) statusTop + 16.dp else statusTop + 76.dp

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { PartnerSidebar(onItemClick = { scope.launch { drawerState.close() }; soon() }) },
    ) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Box(modifier = Modifier.onSizeChanged { bottomBarHeight = it.height }) {
                BottomNavBar(
                    selected = selectedTab,
                    hazeState = hazeState,
                    onPartnerPaymentClick = {
                        if (user == null) onLogin() else scanning = !scanning
                    },
                    onHomeClick = {
                        baseTab = NavTab.Home
                        scope.launch { listState.animateScrollToItem(0) }
                    },
                    
                    onPartnerClick = { baseTab = NavTab.Partner },
                    onMenuClick = { scope.launch { drawerState.open() } },
                    
                    onProfileClick = { if (user == null) onLogin() else showProfile = true },
                    profilePhotoPath = user?.photoPath,
                )
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().nestedScroll(pillScroll)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().hazeSource(hazeState),
                state = listState,
                contentPadding = PaddingValues(
                    start = 20.dp + innerPadding.calculateStartPadding(layoutDirection),
                    end = 20.dp + innerPadding.calculateEndPadding(layoutDirection),
                    top = listTop,
                    bottom = 24.dp + innerPadding.calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (user == null) {
                    item {
                        Text(
                            text = stringResource(R.string.partner_home_greeting_guest),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(stringResource(R.string.partner_collect_payment), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.partner_collect_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                    item {
                        Button(onClick = onLogin, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                            Text(stringResource(R.string.partner_guest_cta))
                        }
                    }
                } else {
                    
                    
                    val ready = uiState as? HomeUiState.Ready
                    item {
                        PerformanceCard(dashboard = ready?.home?.dashboard, topBleed = listTop)
                    }
                    (uiState as? HomeUiState.Failed)?.let { failed ->
                        item { LoadNotice(failed.error, onRetry = viewModel::load) }
                    }
                    item {
                        if (ready != null) {
                            ProfileHeader(
                                name = user.displayName,
                                category = user.details.industry,
                                location = user.location,
                                logoPath = user.logoPath,
                                labelPath = user.labelPath,
                            )
                        } else {
                            SkeletonProfileHeader()
                        }
                    }
                    item {
                        if (ready != null) {
                            QuickActions(
                                onCreatePost = { showAddPost = true },
                                onAnalytics = { section = PartnerSection.Analytics },
                                onPartnerMap = { section = PartnerSection.PartnerMap },
                                onRatingsAndReviews = { section = PartnerSection.RatingsAndReviews },
                                onCustomerSupport = { section = PartnerSection.CustomerSupport },
                            )
                        } else {
                            SkeletonQuickActions()
                        }
                    }
                    item { HomeSectionGap() }
                    item {
                        if (ready != null) {
                            RecentPosts(
                                post = newestPost, partnerName = user?.displayName.orEmpty(),
                                logoPath = user?.logoPath,
                                onSeeAll = { section = PartnerSection.Post },
                                onCreatePost = { showAddPost = true },
                                onOpenPost = { viewingPost = newestPost },
                            )
                        } else SkeletonRecentPosts()
                    }
                    item { HomeSectionGap() }
                    item { if (ready != null) RecentActivity(ready.home.activity, onSeeAll = soon) else SkeletonRecentActivity() }
                }
            }
            if (user != null) {
                AnimatedVisibility(
                    visible = pillVisible,
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = statusTop + 12.dp),
                ) {
                    RangeSwitch(selected = range, onSelected = viewModel::selectRange, hazeState = hazeState)
                }
            }
        }
    }

    
    if (user != null) {
        val barHeight = with(LocalDensity.current) { bottomBarHeight.toDp() }
        Box(Modifier.fillMaxSize()) {
            val pillModifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = barHeight + 12.dp)
            BleCollector(
                scanning = scanning,
                onScanningChange = { scanning = it },
                pillModifier = pillModifier,
                onPaymentCollected = viewModel::load,
            )
        }
    }
    }

    section?.let {
        if (it == PartnerSection.Post) {
            PostScreen(
                ownerKey = "${user?.id}", defaultLocation = user?.location.orEmpty(),
                partnerName = user?.displayName.orEmpty(), logoPath = user?.logoPath, onBack = { section = null },
            )
        } else {
            SectionPlaceholderScreen(it, onBack = { section = null })
        }
    }

    viewingPost?.let { PostDetailScreen(it, onBack = { viewingPost = null }) }

    // Back closes the form and stays on Home; publishing closes it and opens the Post list with the new post on top.
    if (showAddPost) {
        AddPostScreen(
            ownerKey = "${user?.id}", defaultLocation = user?.location.orEmpty(),
            onDismiss = { showAddPost = false },
            onSave = { draft ->
                createPostFromDraft(appContext, scope, "${user?.id}", draft)
                showAddPost = false
                section = PartnerSection.Post
            },
        )
    }

    if (showProfile && user != null) {
        PartnerProfileScreen(
            user = user,
            onSaveBrand = onSaveBrand,
            onSignOut = { showProfile = false; onSignOut() },
            onClose = { showProfile = false },
        )
    }
}
