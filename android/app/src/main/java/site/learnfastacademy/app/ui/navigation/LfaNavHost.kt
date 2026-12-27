package site.learnfastacademy.app.ui.navigation

import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.key
import androidx.navigation.NavBackStackEntry
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import site.learnfastacademy.app.domain.model.Citation
import site.learnfastacademy.app.ui.live.LiveClassScreen
import site.learnfastacademy.app.ui.live.LiveClassesScreen
import site.learnfastacademy.app.ui.admin.LeadsScreen
import site.learnfastacademy.app.ui.courses.CourseScreen
import site.learnfastacademy.app.ui.courses.ClassScreen
import site.learnfastacademy.app.ui.courses.ClassesScreen
import site.learnfastacademy.app.ui.courses.CoursesScreen
import site.learnfastacademy.app.ui.courses.EnrollmentsScreen
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.SessionState
import site.learnfastacademy.app.ui.academy.*
import site.learnfastacademy.app.ui.assignments.*
import site.learnfastacademy.app.ui.auth.LoginScreen
import site.learnfastacademy.app.ui.auth.RegisterScreen
import site.learnfastacademy.app.ui.library.*
import site.learnfastacademy.app.ui.more.CreditsScreen
import site.learnfastacademy.app.ui.more.SettingsScreen
import site.learnfastacademy.app.ui.more.ChangelogScreen
import site.learnfastacademy.app.ui.admin.AdminUserScreen
import site.learnfastacademy.app.ui.admin.ApprovalsScreen
import site.learnfastacademy.app.ui.discussion.DiscussionScreen
import site.learnfastacademy.app.ui.notices.*
import site.learnfastacademy.app.ui.progress.*
import site.learnfastacademy.app.ui.tests.*
import site.learnfastacademy.app.ui.video.*

/** Tap a book citation → open the built-in PDF viewer at the page (or the video at the timestamp). */
fun NavController.openCitation(c: Citation, onUnavailable: (String) -> Unit) {
    when {
        c.materialId != null -> navigate(PdfViewerRoute(c.materialId, c.page ?: 1))
        c.videoId != null -> navigate(VideoPlayerRoute(c.videoId, c.timestampSec ?: 0))
        else -> onUnavailable("“${c.bookTitle}” is not uploaded in the app — see p. ${c.page ?: "?"} in your printed book.")
    }
}

private const val NAV_MS = 320

@Composable
fun LfaNavHost(app: AppViewModel) {
    val session by app.session.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    LaunchedEffect(Unit) {
        app.forcedLogout.collect { Toast.makeText(ctx, "Your session ended. Please sign in again.", Toast.LENGTH_LONG).show() }
    }

    // A fresh navigation graph (and fresh screen state) for every signed-in user: after a logout
    // nothing from the previous account's screens survives into the next session.
    val sessionKey = when (val s = session) {
        SessionState.Loading -> "loading"
        SessionState.SignedOut -> "signed-out"
        is SessionState.SignedIn -> "user-${s.user.id}"
    }
    Crossfade(sessionKey, animationSpec = tween(400), label = "session") { k ->
        // The outgoing session's screens are not kept alive while fading.
        if (k == sessionKey) key(k) { SessionGraph(app, session) }
    }
}

@Composable
private fun SessionGraph(app: AppViewModel, session: SessionState) {
    val nav = rememberNavController()
    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        slideInHorizontally(tween(NAV_MS)) { it / 5 } + fadeIn(tween(NAV_MS))
    }
    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        slideOutHorizontally(tween(NAV_MS)) { -it / 10 } + fadeOut(tween(NAV_MS / 2))
    }
    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        slideInHorizontally(tween(NAV_MS)) { -it / 10 } + fadeIn(tween(NAV_MS))
    }
    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        slideOutHorizontally(tween(NAV_MS)) { it / 5 } + fadeOut(tween(NAV_MS / 2))
    }
    when (val s = session) {
        SessionState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        SessionState.SignedOut -> NavHost(nav, startDestination = LoginRoute,
            enterTransition = enter, exitTransition = exit, popEnterTransition = popEnter, popExitTransition = popExit) {
            composable<LoginRoute> { LoginScreen(onRegister = { nav.navigate(RegisterRoute) }) }
            composable<RegisterRoute> { RegisterScreen(onBack = { nav.popBackStack() }) }
            composable<CreditsRoute> { CreditsScreen(onBack = { nav.popBackStack() }, onWhatsNew = { nav.navigate(ChangelogRoute) }) }
            composable<ChangelogRoute> { ChangelogScreen(onBack = { nav.popBackStack() }) }
        }
        is SessionState.SignedIn -> if (s.user.mustChangePassword) site.learnfastacademy.app.ui.auth.ForcePasswordScreen(s.user) else { // v2.1
            val user = s.user
            val openInApp = remember(nav) { { url: String, title: String? -> nav.navigate(BrowserRoute(url, title.orEmpty())) } } // v2.2
            CompositionLocalProvider(site.learnfastacademy.app.ui.browser.LocalInAppBrowser provides openInApp) {
            NavHost(nav, startDestination = MainRoute,
                enterTransition = enter, exitTransition = exit, popEnterTransition = popEnter, popExitTransition = popExit) {
                composable<MainRoute> { MainShell(app, user, nav) }

                composable<PdfViewerRoute> { PdfViewerScreen(onBack = { nav.popBackStack() }) }
                composable<VideoPlayerRoute> { VideoPlayerScreen(nav, isTeacher = user.isTeacher) }
                composable<MaterialEditorRoute> { MaterialEditorScreen(app, onBack = { nav.popBackStack() }) }
                composable<VideoUploadRoute> { VideoUploadScreen(app, onBack = { nav.popBackStack() }, onOpenUploads = { nav.navigate(UploadsRoute) }) }
                composable<DownloadsRoute> { DownloadsScreen(nav) }
                composable<UploadsRoute> { UploadsScreen(onBack = { nav.popBackStack() }) }

                composable<BatchDetailRoute> { BatchDetailScreen(nav, user) }
                composable<ChapterRoute> { ChapterScreen(nav, user) }
                composable<SessionsRoute> { SessionsScreen(nav) }
                composable<AttendanceRoute> { AttendanceScreen(onBack = { nav.popBackStack() }) }
                composable<StudentsRoute> { StudentsScreen(app, nav) }
                composable<FeesRoute> { FeesScreen(user, onBack = { nav.popBackStack() }) }
                composable<MyAttendanceRoute> { MyAttendanceScreen(onBack = { nav.popBackStack() }) }
                composable<MyFeesRoute> { site.learnfastacademy.app.ui.payment.StudentFeesScreen(onBack = { nav.popBackStack() }) }
                composable<AdminPaymentsRoute> { site.learnfastacademy.app.ui.payment.AdminPaymentsScreen(onBack = { nav.popBackStack() }) }
                composable<IntegrationsRoute> { site.learnfastacademy.app.ui.admin.IntegrationsScreen(onBack = { nav.popBackStack() }) }
                composable<NewsRoute> { site.learnfastacademy.app.ui.news.NewsScreen(user, nav, it.toRoute<NewsRoute>().tab, onBack = { nav.popBackStack() }) }
                composable<EduReviewRoute> { site.learnfastacademy.app.ui.news.EduReviewScreen(nav) }
                composable<EduSourcesRoute> { site.learnfastacademy.app.ui.news.EduSourcesScreen(nav) }
                composable<NewsPostRoute> { site.learnfastacademy.app.ui.news.NewsPostScreen(user, nav) }
                composable<NewsEditorRoute> { site.learnfastacademy.app.ui.news.NewsEditorScreen(nav) }
                composable<ContentLibraryRoute> { site.learnfastacademy.app.ui.admin.ContentLibraryScreen(nav) } // v2.4
                composable<TeachersRoute> { site.learnfastacademy.app.ui.admin.TeachersScreen(user, nav) }
                composable<AcademyContactRoute> { site.learnfastacademy.app.ui.admin.AcademyContactScreen(onBack = { nav.popBackStack() }) }

                composable<AssignmentDetailRoute> { AssignmentDetailScreen(nav, user) }
                composable<AssignmentEditorRoute> { AssignmentEditorScreen(app, onBack = { nav.popBackStack() }) }
                composable<SubmissionsRoute> { SubmissionsScreen(nav) }
                composable<SubmissionReviewRoute> { SubmissionReviewScreen(onBack = { nav.popBackStack() }) }
                composable<CameraCaptureRoute> { CameraCaptureScreen(nav) }

                composable<TestEditorRoute> { TestEditorScreen(app, nav) }
                composable<ImportQuestionsRoute> { ImportQuestionsScreen(onBack = { nav.popBackStack() }) }
                composable<TestResultsRoute> { TestResultsScreen(nav) }
                composable<ExamRoute> { ExamScreen(nav) }
                composable<AttemptReviewRoute> { AttemptReviewScreen(nav) }

                composable<ScoreboardRoute> { ScoreboardScreen(nav, user) }
                composable<ImprovementRoute> { ImprovementScreen(nav) }
                composable<LeaderboardRoute> { LeaderboardScreen(app, nav) }
                composable<InsightsRoute> { InsightsScreen(nav) }

                composable<NoticesRoute> { NoticesScreen(app, user, onBack = { nav.popBackStack() }) }
                composable<DoubtsRoute> { DoubtsScreen(nav) }
                composable<DoubtThreadRoute> { DoubtThreadScreen(user, onBack = { nav.popBackStack() }) }

                composable<SettingsRoute> { SettingsScreen(app, user, onBack = { nav.popBackStack() }) }
                composable<ProfileRoute> { site.learnfastacademy.app.ui.more.ProfileScreen(user, onBack = { nav.popBackStack() }) } // v2.6
                composable<CreditsRoute> {
                    if (user.showCredits) CreditsScreen(onBack = { nav.popBackStack() }, onWhatsNew = { nav.navigate(ChangelogRoute) })
                    else LaunchedEffect(Unit) { nav.popBackStack() } // v2.1 hidden for this person
                }
                composable<ChangelogRoute> { ChangelogScreen(onBack = { nav.popBackStack() }) }

                composable<AdminUserRoute> { AdminUserScreen(me = user, onBack = { nav.popBackStack() }) }
                composable<ApprovalsRoute> { ApprovalsScreen(onBack = { nav.popBackStack() }) }
                composable<DiscussionRoute> { DiscussionScreen(app, user, onBack = { nav.popBackStack() }, onReports = { nav.navigate(DiscussionReportsRoute) }) }
                composable<DiscussionReportsRoute> { site.learnfastacademy.app.ui.discussion.DiscussionReportsScreen(onBack = { nav.popBackStack() }) } // v2.5
                composable<LiveClassesRoute> { LiveClassesScreen(app, user, nav) }
                composable<LiveClassRoute> { LiveClassScreen(nav) }
                composable<LeadsRoute> { LeadsScreen(onBack = { nav.popBackStack() }) }
                composable<CoursesRoute> { CoursesScreen(user, nav) }
                composable<FreelancingRoute> { CoursesScreen(user, nav, initialKind = "skills") } // v1.7: part of Paid Courses
                composable<NotificationsRoute> { site.learnfastacademy.app.ui.notices.NotificationsScreen(nav) }
                composable<CourseRoute> { CourseScreen(app, user, nav) }
                composable<EnrollmentsRoute> { EnrollmentsScreen(onBack = { nav.popBackStack() }) }
                composable<ClassesRoute> { ClassesScreen(user, nav) }
                composable<ClassRoute> { ClassScreen(app, user, nav) }
                composable<TeacherRequestsRoute> { site.learnfastacademy.app.ui.teacher.TeacherRequestsScreen(user, onBack = { nav.popBackStack() }) }
                composable<MeetRoute> { site.learnfastacademy.app.ui.live.MeetScreen(onLeave = { nav.popBackStack() }) }
                composable<BrowserRoute> { e ->
                    val r = e.toRoute<BrowserRoute>()
                    site.learnfastacademy.app.ui.browser.BrowserScreen(r.url, r.title, onClose = { nav.popBackStack() })
                }
            }
            }
        }
    }
}
