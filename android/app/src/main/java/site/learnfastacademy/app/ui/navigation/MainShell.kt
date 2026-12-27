package site.learnfastacademy.app.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.TeacherContentTab
import site.learnfastacademy.app.ui.academy.TeacherStudentsTab
import site.learnfastacademy.app.ui.assignments.TasksTab
import site.learnfastacademy.app.ui.home.StudentHomeTab
import site.learnfastacademy.app.ui.home.TeacherHomeTab
import site.learnfastacademy.app.ui.library.StudentLibraryTab
import site.learnfastacademy.app.ui.more.MoreTab
import site.learnfastacademy.app.ui.more.WhatsNewDialog
import site.learnfastacademy.app.ui.admin.AdminTab
import site.learnfastacademy.app.ui.progress.StudentProgressTab

private data class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/**
 * Role-based shell. Bottom navigation on phones, navigation rail on tablets / landscape.
 * Switching tabs animates (fade + slide in the direction of travel).
 */
@Composable
fun MainShell(app: AppViewModel, user: User, nav: NavHostController) {
    site.learnfastacademy.app.ui.more.AutoUpdateCheck() // v1.7: quiet check; v1.9: dialog once per version, then a red notice
    val updateVm: site.learnfastacademy.app.ui.more.UpdateViewModel = androidx.hilt.navigation.compose.hiltViewModel(key = "auto-update")
    val updateAvailable by updateVm.available.collectAsStateWithLifecycle()
    site.learnfastacademy.app.ui.more.NotificationGate(user) // v1.9: asks for (or requires) phone notifications
    DeepLinkEffect(app, nav) // v1.9: a tapped phone notification opens its screen
    // v2.6: sign-up details shown once
    val welcome by app.welcome.collectAsStateWithLifecycle()
    welcome?.let { site.learnfastacademy.app.ui.more.WelcomeDialog(it, onDone = app::welcomeShown) }
    val pendingTeacher = user.isPendingTeacher // v2.6: teacher tools stay locked until the academy approves
    val tabs = if (pendingTeacher) listOf(
        Tab("Home", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
        Tab("More", Icons.Outlined.GridView, Icons.Filled.GridView),
    ) else if (user.admin) listOf(
        Tab("Home", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
        Tab("Content", Icons.AutoMirrored.Outlined.LibraryBooks, Icons.AutoMirrored.Filled.LibraryBooks),
        Tab("Tasks", Icons.AutoMirrored.Outlined.Assignment, Icons.AutoMirrored.Filled.Assignment),
        Tab("Admin", Icons.Outlined.AdminPanelSettings, Icons.Filled.AdminPanelSettings),
        Tab("More", Icons.Outlined.GridView, Icons.Filled.GridView),
    ) else if (user.isTeacher) listOf(
        Tab("Home", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
        Tab("Content", Icons.AutoMirrored.Outlined.LibraryBooks, Icons.AutoMirrored.Filled.LibraryBooks),
        Tab("Tasks", Icons.AutoMirrored.Outlined.Assignment, Icons.AutoMirrored.Filled.Assignment),
        Tab("Students", Icons.Outlined.Groups, Icons.Filled.Groups),
        Tab("More", Icons.Outlined.GridView, Icons.Filled.GridView),
    ) else listOf(
        Tab("Home", Icons.Outlined.Home, Icons.Filled.Home),
        Tab("Library", Icons.AutoMirrored.Outlined.LibraryBooks, Icons.AutoMirrored.Filled.LibraryBooks),
        Tab("Tasks", Icons.AutoMirrored.Outlined.Assignment, Icons.AutoMirrored.Filled.Assignment),
        Tab("Progress", Icons.Outlined.Insights, Icons.Filled.Insights),
        Tab("More", Icons.Outlined.GridView, Icons.Filled.GridView),
    )
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val tabRequest by app.tabRequest.collectAsStateWithLifecycle()
    LaunchedEffect(tabRequest) { tabRequest?.let { selected = it; app.tabOpened() } }
    val online by app.online.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { app.toasts.collect { snack.showSnackbar(it) } }
    val whatsNew by app.showWhatsNew.collectAsStateWithLifecycle()
    if (whatsNew) WhatsNewDialog(onDismiss = app::dismissWhatsNew, onOpenAll = { nav.navigate(ChangelogRoute) })

    val content: @Composable (Modifier) -> Unit = { mod ->
        Column(mod) {
            AnimatedVisibility(!online, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Surface(color = MaterialTheme.colorScheme.errorContainer) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WifiOff, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp))
                        Text("Offline — downloaded PDFs & videos still work", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            site.learnfastacademy.app.ui.more.UpdateNotice(updateVm)
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { dir * it / 12 }) togetherWith
                        (fadeOut(tween(160)) + slideOutHorizontally(tween(200)) { -dir * it / 16 })
                },
                // v1.9: the offline bar / red update notice already cover the status bar, so headers below must not add it again
                modifier = Modifier.weight(1f).then(if (!online || updateAvailable != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier),
                label = "tabs",
            ) { tab ->
                Box(Modifier.fillMaxSize()) {
                    when (if (pendingTeacher) (if (tab == 0) 30 else 99) else if (user.admin) tab + 20 else if (user.isTeacher) tab + 10 else tab) {
                        30 -> site.learnfastacademy.app.ui.home.PendingTeacherHome(app, user, nav)
                        0 -> StudentHomeTab(app, user, nav)
                        1 -> StudentLibraryTab(app, nav)
                        2 -> TasksTab(app, user, nav)
                        3 -> StudentProgressTab(app, user, nav)
                        10 -> TeacherHomeTab(app, user, nav)
                        11 -> TeacherContentTab(app, nav)
                        12 -> TasksTab(app, user, nav)
                        13 -> TeacherStudentsTab(app, nav)
                        20 -> TeacherHomeTab(app, user, nav)
                        21 -> TeacherContentTab(app, nav)
                        22 -> TasksTab(app, user, nav)
                        23 -> AdminTab(app, nav)
                        else -> MoreTab(app, user, nav)
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = { if (!wide) BottomBar(tabs, selected, badgeLast = updateAvailable != null) { selected = it } },
            contentWindowInsets = WindowInsets(0),
        ) { pad ->
            if (wide) {
                Row(Modifier.padding(pad).fillMaxSize()) {
                    NavigationRail(Modifier.fillMaxHeight(), containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Spacer(Modifier.height(12.dp))
                        tabs.forEachIndexed { i, t ->
                            NavigationRailItem(
                                selected = selected == i, onClick = { selected = i },
                                icon = { Icon(if (selected == i) t.selectedIcon else t.icon, t.label) }, label = { Text(t.label) },
                            )
                        }
                    }
                    content(Modifier.weight(1f).fillMaxHeight())
                }
            } else content(Modifier.padding(pad).fillMaxSize())
        }
    }
}

@Composable
private fun BottomBar(tabs: List<Tab>, selected: Int, badgeLast: Boolean = false, onSelect: (Int) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 12.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = 0.dp) {
            tabs.forEachIndexed { i, t ->
                val active = selected == i
                val scale by animateFloatAsState(if (active) 1.15f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "icon")
                NavigationBarItem(
                    selected = active, onClick = { onSelect(i) },
                    icon = {
                        // v1.9: red dot on More while an app update is waiting
                        BadgedBox(badge = { if (badgeLast && i == tabs.lastIndex) Badge() }) { Icon(if (active) t.selectedIcon else t.icon, t.label, Modifier.scale(scale)) }
                    },
                    label = { Text(t.label, maxLines = 1) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                )
            }
        }
    }
}

/** v1.9: opens the screen a tapped phone notification points to (e.g. /app/news/12). */
@Composable
private fun DeepLinkEffect(app: AppViewModel, nav: NavHostController) {
    val link by app.pendingLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        app.linkOpened()
        val parts = l.removePrefix("/app").trim('/').split('/')
        val id = parts.getOrNull(1)?.toLongOrNull()
        runCatching {
            when (parts.firstOrNull()) {
                "news" -> if (id != null) nav.navigate(NewsPostRoute(id)) else nav.navigate(NewsRoute(if (l.contains("tab=edu")) "edu" else "academy"))
                "notices" -> nav.navigate(NoticesRoute)
                "courses" -> if (id != null) nav.navigate(CourseRoute(id)) else nav.navigate(CoursesRoute)
                "live" -> if (id != null) nav.navigate(LiveClassRoute(id)) else nav.navigate(LiveClassesRoute)
                else -> nav.navigate(NotificationsRoute)
            }
        }
    }
}
