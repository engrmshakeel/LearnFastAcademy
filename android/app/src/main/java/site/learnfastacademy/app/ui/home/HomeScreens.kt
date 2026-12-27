package site.learnfastacademy.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import site.learnfastacademy.app.ui.theme.LfaGradients
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.getOrNull
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.core.util.SyncBus
import site.learnfastacademy.app.data.repository.AssignmentRepository
import site.learnfastacademy.app.data.repository.InsightsRepository
import site.learnfastacademy.app.data.repository.LiveClassRepository
import site.learnfastacademy.app.ui.live.LiveClassCard
import site.learnfastacademy.app.ui.live.openRoom
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.TestRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.theme.LfaColors
import javax.inject.Inject

data class HomeData(
    val notices: List<Notice> = emptyList(),
    val assignments: List<Assignment> = emptyList(),
    val tests: List<TestInfo> = emptyList(),
    val scoreboard: Scoreboard? = null,
    val insights: BatchInsights? = null,
    val live: LiveClass? = null,          // v1.4: live now, else the next scheduled class
    val teachers: MyTeachers? = null,     // v1.4: student's teachers (contacts when allowed)
    val loading: Boolean = true,
    val offline: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val insights: InsightsRepository,
    private val assignments: AssignmentRepository,
    private val tests: TestRepository,
    private val live: LiveClassRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeData())
    val state = _state.asStateFlow()
    private val _room = MutableStateFlow<String?>(null)
    /** Room URL to open once after tapping Join / Start. */
    val room = _room.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    fun roomOpened() { _room.value = null }
    fun clearError() { _error.value = null }

    fun join(l: LiveClass) = viewModelScope.launch {
        when (val r = live.join(l.id)) {
            is Outcome.Success -> { _room.value = r.value.url; last?.let { (b, u) -> load(b, u) } }
            is Outcome.Failure -> _error.value = r.error.message
        }
    }
    private var last: Pair<Long?, User>? = null

    init {
        viewModelScope.launch { SyncBus.events.collect { last?.let { (b, u) -> load(b, u) } } }
    }

    fun load(batchId: Long?, user: User) = viewModelScope.launch {
        last = batchId to user
        _state.value = _state.value.copy(loading = true)
        val n = insights.notices().getOrNull()
        val a = assignments.list(batchId).getOrNull()
        val t = tests.list(batchId).getOrNull()
        val liveOn = user.isTeacher || user.settings?.liveClassesEnabled != false
        val lives = if (liveOn && batchId != null) live.list(batchId).getOrNull().orEmpty() else emptyList()
        val teachers = if (!user.isTeacher) live.myTeachers().getOrNull() else null
        _state.value = HomeData(
            live = lives.firstOrNull { it.isLive } ?: lives.firstOrNull(),
            teachers = teachers,
            notices = n?.data.orEmpty().filter { it.batchId == null || it.batchId == batchId }.take(5),
            assignments = a?.data.orEmpty(),
            tests = t?.data.orEmpty(),
            scoreboard = if (!user.isTeacher) insights.scoreboard(user.id).getOrNull()?.data else null,
            insights = if (user.isTeacher && batchId != null) insights.insights(batchId).getOrNull()?.data else null,
            loading = false,
            offline = listOfNotNull(n, a, t).any { it.fromCache } || (n == null && a == null),
        )
    }
}

@Composable
fun StudentHomeTab(app: AppViewModel, user: User, nav: NavHostController, vm: HomeViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(batch?.id) { vm.load(batch?.id, user) }
    val pending = s.assignments.filter { it.myStatus == "pending" || it.myStatus == "overdue" }
    val openTests = s.tests.filter { it.state == "open" && it.myStatus != "submitted" }
    LiveRoomEffect(vm)

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item { TabHeader("Assalam-o-Alaikum, ${user.name.substringBefore(' ')} 👋", app, subtitle = "Ready to learn something new today?") }
        item { site.learnfastacademy.app.ui.news.LatestNewsCard(nav, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } // v1.9
        item { site.learnfastacademy.app.ui.news.EduHomeCarousel(onSeeAll = { nav.navigate(site.learnfastacademy.app.ui.navigation.NewsRoute("edu")) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } // v2.1
        item { AnimatedVisibility(s.loading) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) } }
        // v2.6 "Complete your profile" reminder (never locks anything)
        user.profileCompletion?.takeIf { it.percent < 100 }?.let { pc ->
            item { site.learnfastacademy.app.ui.more.ProfileCompletionCard(pc, onClick = { nav.navigate(site.learnfastacademy.app.ui.navigation.ProfileRoute) },
                modifier = Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) }
        }
        // v1.6 student ID card (read-only: only the admin changes assigned details)
        item {
            Card(Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(user.name, style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(user.studentCode?.let { "Student ID $it" }, user.rollNo?.let { "Roll no. $it" }).joinToString(" · ").ifBlank { "Student" },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("Class / batch: " + (batch?.let { b -> listOfNotNull(b.grade?.let { g -> if (g.all(Char::isDigit)) "Class $g" else g }, b.name).joinToString(" · ") } ?: "Not assigned yet"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    user.profile?.subjects?.let { Text("Subjects: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        s.live?.let { l -> item { LiveClassCard(l, false, onJoin = { vm.join(l) }, onOpen = { nav.navigate(LiveClassRoute(l.id)) }, Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) } }
        batch?.let { b ->
            item {
                Card(
                    Modifier.readableWidth().padding(16.dp).enterAnimation(1), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), elevation = CardDefaults.cardElevation(2.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Default.Schedule, LfaGradients.Ocean, size = 48.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Next class at teacher's home", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(listOfNotNull(b.days, b.timeSlot).joinToString(" · ").ifBlank { "Timing will be announced" }, style = MaterialTheme.typography.titleMedium)
                            b.locationNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
        if (batch != null && user.settings?.discussionEnabled != false) {
            item {
                Card(
                    onClick = { nav.navigate(DiscussionRoute) },
                    modifier = Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).enterAnimation(2), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), elevation = CardDefaults.cardElevation(2.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Default.Forum, LfaGradients.Grape, size = 48.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Discussion room", style = MaterialTheme.typography.titleMedium)
                            Text("Ask classmates, share notes, get help", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }
        }
        // v1.4: new students choose a class here; the academy approves the request.
        item {
            Card(
                onClick = { nav.navigate(ClassesRoute) },
                modifier = Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = if (batch == null) 16.dp else 0.dp).enterAnimation(3),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = if (batch == null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest),
                elevation = CardDefaults.cardElevation(2.dp),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Default.Groups, LfaGradients.Mint, size = 48.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (batch == null) "Join a class to begin" else "Join another class", style = MaterialTheme.typography.titleMedium)
                        Text(if (batch == null) "Choose your class and send a request. Lessons, homework and tests open here once the academy approves it."
                            else "See every class and its teachers, and send a join request", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
        }
        if (user.settings?.coursesEnabled != false) {
            item {
                Card(
                    onClick = { nav.navigate(CoursesRoute) },
                    modifier = Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).enterAnimation(3),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), elevation = CardDefaults.cardElevation(2.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Default.School, LfaGradients.Sunset, size = 48.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Freelancing Courses", style = MaterialTheme.typography.titleMedium)
                            Text("Design, web & app development, video editing, AI tools, marketing — plus academic courses", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }
        }
        s.scoreboard?.let { sb ->
            item {
                StatGrid(Modifier.readableWidth().padding(horizontal = 16.dp)) { m ->
                    GradientStat("Average", sb.avgPercent?.let { "%.0f%%".format(it) } ?: "—", Icons.Default.Percent, LfaGradients.Ocean, m, 1)
                    GradientStat("XP points", "${sb.totalXp}", Icons.Default.Bolt, LfaGradients.Sunset, m, 2)
                    GradientStat("Class rank", sb.batchRanks.firstOrNull()?.let { "#${it.rank}" } ?: "—", Icons.Default.EmojiEvents, LfaGradients.Mint, m, 3)
                }
            }
        }
        item { SectionHeader("Open tests", Modifier.readableWidth()) }
        item {
            SectionCard(Modifier.readableWidth(), index = 2) {
                if (openTests.isEmpty()) EmptyRow(Icons.Default.Quiz, "No tests open right now.")
                openTests.forEach { t ->
                    ListItem(
                        headlineContent = { Text(t.title, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("${t.questionCount} questions · ${t.durationMin} min" + (t.availableUntil?.let { " · closes ${Dates.pretty(it)}" } ?: "")) },
                        leadingContent = { IconBubble(Icons.Default.Quiz, LfaGradients.Grape) },
                        trailingContent = { Button(onClick = { nav.navigate(ExamRoute(t.id)) }) { Text("Start") } },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
        item { SectionHeader("Homework due", Modifier.readableWidth()) }
        item {
            SectionCard(Modifier.readableWidth(), index = 3) {
                if (pending.isEmpty()) EmptyRow(Icons.Default.TaskAlt, "All caught up! ✅")
                pending.forEach { a ->
                    ListItem(
                        headlineContent = { Text(a.title, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(Dates.relativeDue(a.dueAt)) },
                        leadingContent = { IconBubble(Icons.AutoMirrored.Filled.Assignment, if (a.myStatus == "overdue") LfaGradients.Rose else LfaGradients.Sunset) },
                        trailingContent = { StatusChip(a.myStatus ?: "pending") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { nav.navigate(AssignmentDetailRoute(a.id)) },
                    )
                }
            }
        }
        item { SectionHeader("Tuition notices", Modifier.readableWidth()) { TextButton({ nav.navigate(NoticesRoute) }) { Text("See all") } } }
        if (s.notices.isEmpty() && !s.loading) item { Box(Modifier.readableWidth()) { EmptyRow(Icons.Default.Campaign, "No notices yet.") } }
        itemsIndexed(s.notices, key = { _, n -> "n${n.id}" }) { i, n -> Box(Modifier.readableWidth().enterAnimation(i + 4)) { NoticeCard(n) } }
        s.teachers?.takeIf { it.teachers.isNotEmpty() }?.let { mt ->
            item { SectionHeader(if (mt.teachers.size > 1) "My teachers" else "My teacher", Modifier.readableWidth()) }
            item { SectionCard(Modifier.readableWidth(), index = 5) { mt.teachers.forEach { TeacherContactRow(it, mt.contactVisible) } } }
        }
    }
}

/** Opens the live class room once the server has recorded the join; shows join errors as a toast. */
@Composable
private fun LiveRoomEffect(vm: HomeViewModel) {
    val ctx = LocalContext.current
    val room by vm.room.collectAsStateWithLifecycle()
    val err by vm.error.collectAsStateWithLifecycle()
    LaunchedEffect(room) { room?.let { openRoom(ctx, it); vm.roomOpened() } }
    LaunchedEffect(err) { err?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); vm.clearError() } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeacherContactRow(t: TeacherContact, visible: Boolean) {
    val ctx = LocalContext.current
    fun open(uri: String) = try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) } catch (_: Exception) {
        android.widget.Toast.makeText(ctx, "No app found to open this", android.widget.Toast.LENGTH_SHORT).show()
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Default.CoPresent, LfaGradients.Grape)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.name, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(t.qualification, t.subjects, t.batches).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (visible) FlowRow(Modifier.padding(top = 8.dp, start = 52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            t.whatsapp?.let { w -> FilledTonalButton({ open("https://wa.me/" + w.filter(Char::isDigit).replaceFirst(Regex("^0"), "92")) }) { Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("WhatsApp") } }
            t.phone?.let { p -> OutlinedButton({ open("tel:$p") }) { Icon(Icons.Default.Call, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Call") } }
            t.email?.let { e -> TextButton({ open("mailto:$e") }) { Icon(Icons.Default.Email, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Email") } }
        } else Text("Contact your teacher through the discussion room or at class.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, start = 52.dp))
    }
}

@Composable
private fun EmptyRow(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun NoticeCard(n: Notice, onDelete: (() -> Unit)? = null) {
    val icon = when (n.category) {
        "holiday" -> Icons.Default.BeachAccess; "reschedule", "schedule" -> Icons.Default.Schedule
        "test" -> Icons.Default.Quiz; "homework" -> Icons.Default.EditNote; "fee" -> Icons.Default.Payments
        else -> Icons.Default.Campaign
    }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Row(Modifier.padding(14.dp)) {
            IconBubble(icon, when (n.category) {
                "fee" -> LfaGradients.Rose; "holiday" -> LfaGradients.Mint; "test" -> LfaGradients.Grape
                "homework" -> LfaGradients.Sunset; else -> LfaGradients.Ocean
            }, size = 38.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.isPinned) Icon(Icons.Default.PushPin, null, Modifier.size(14.dp))
                    Text(n.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(n.body, style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOfNotNull(n.batchName ?: "All batches", n.eventAt?.let { "📅 " + Dates.pretty(it) }, Dates.day(n.createdAt)).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            onDelete?.let { IconButton(it) { Icon(Icons.Default.Delete, "Delete") } }
        }
    }
}

@Composable
fun TeacherHomeTab(app: AppViewModel, user: User, nav: NavHostController, vm: HomeViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(batch?.id) { vm.load(batch?.id, user) }
    val toReview = s.assignments.sumOf { it.submittedCount - it.reviewedCount }
    LiveRoomEffect(vm)

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item { TabHeader("Teacher dashboard", app, subtitle = "Welcome, ${user.name.substringBefore(' ')}") }
        item { site.learnfastacademy.app.ui.news.LatestNewsCard(nav, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } // v1.9
        item { site.learnfastacademy.app.ui.news.EduHomeCarousel(onSeeAll = { nav.navigate(site.learnfastacademy.app.ui.navigation.NewsRoute("edu")) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) } // v2.1
        item { AnimatedVisibility(s.loading) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) } }
        s.live?.let { l -> item { LiveClassCard(l, true, onJoin = { vm.join(l) }, onOpen = { nav.navigate(LiveClassRoute(l.id)) }, Modifier.readableWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) } }
        item {
            StatGrid(Modifier.readableWidth().padding(16.dp)) { m ->
                GradientStat("Students", "${batch?.studentCount ?: 0}", Icons.Default.Groups, LfaGradients.Ocean, m, 1)
                GradientStat("Class avg", s.insights?.overview?.get("avg_percent")?.let { "%.0f%%".format(it) } ?: "—", Icons.Default.Percent, LfaGradients.Mint, m, 2)
                GradientStat("To review", "$toReview", Icons.Default.RateReview, if (toReview > 0) LfaGradients.Rose else LfaGradients.Grape, m, 3)
            }
        }
        item { SectionHeader("Quick actions", Modifier.readableWidth()) }
        item {
            LazyRow(Modifier.readableWidth(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item { QuickAction("Upload video", Icons.Default.VideoCall, LfaGradients.Rose, 0) { nav.navigate(VideoUploadRoute) } }
                item { QuickAction("Upload PDF", Icons.Default.UploadFile, LfaGradients.Ocean, 1) { nav.navigate(MaterialEditorRoute()) } }
                item { QuickAction("Homework", Icons.AutoMirrored.Filled.Assignment, LfaGradients.Sunset, 2) { nav.navigate(AssignmentEditorRoute()) } }
                item { QuickAction("New test", Icons.Default.Quiz, LfaGradients.Grape, 3) { nav.navigate(TestEditorRoute()) } }
                item { QuickAction("Notice", Icons.Default.Campaign, LfaGradients.Mint, 4) { nav.navigate(NoticesRoute) } }
                batch?.let { b -> item { QuickAction("Attendance", Icons.Default.HowToReg, LfaGradients.Royal, 5) { nav.navigate(SessionsRoute(b.id)) } } }
                item { QuickAction("Live class", Icons.Default.Videocam, LfaGradients.Rose, 6) { nav.navigate(LiveClassesRoute) } }
                item { QuickAction("Freelancing Courses", Icons.Default.Work, LfaGradients.Grape, 6) { nav.navigate(CoursesRoute) } }
                item { QuickAction("Discussion", Icons.Default.Forum, LfaGradients.Ocean, 7) { nav.navigate(DiscussionRoute) } }
                if (user.admin) item { QuickAction("Ad leads", Icons.Default.Campaign, LfaGradients.Sunset, 8) { nav.navigate(LeadsRoute) } }
            }
        }
        s.insights?.let { ins ->
            item { SectionHeader("Needs attention", Modifier.readableWidth()) { batch?.let { b -> TextButton({ nav.navigate(InsightsRoute(b.id)) }) { Text("Full report") } } } }
            item {
                SectionCard(Modifier.readableWidth(), index = 2) {
                    if (ins.strugglingStudents.isEmpty()) EmptyRow(Icons.Default.Celebration, "No struggling students flagged. 🎉")
                    ins.strugglingStudents.take(5).forEach { st ->
                        ListItem(
                            headlineContent = { Text(st.name, fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text("Avg %.0f%%".format(st.avgPercent) + if (st.declining) " · scores declining" else "") },
                            leadingContent = { IconBubble(Icons.Default.TrendingDown, LfaGradients.Rose) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { nav.navigate(ScoreboardRoute(st.studentId, st.name)) },
                        )
                    }
                }
            }
        }
        item { SectionHeader("Submissions to review", Modifier.readableWidth()) }
        item {
            SectionCard(Modifier.readableWidth(), index = 3) {
                val waiting = s.assignments.filter { it.submittedCount > it.reviewedCount }
                if (waiting.isEmpty()) EmptyRow(Icons.Default.TaskAlt, "Nothing waiting for review.")
                waiting.forEach { a ->
                    ListItem(
                        headlineContent = { Text(a.title, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("${a.submittedCount - a.reviewedCount} waiting · ${a.submittedCount}/${a.studentCount} submitted") },
                        leadingContent = { IconBubble(Icons.Default.RateReview, LfaGradients.Sunset) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { nav.navigate(SubmissionsRoute(a.id, a.title)) },
                    )
                }
            }
        }
        item { SectionHeader("Recent notices", Modifier.readableWidth()) }
        itemsIndexed(s.notices, key = { _, n -> "n${n.id}" }) { i, n -> Box(Modifier.readableWidth().enterAnimation(i + 4)) { NoticeCard(n) } }
    }
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, colors: List<Color>, index: Int, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = Modifier.width(104.dp).enterAnimation(index), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Column(Modifier.padding(vertical = 14.dp, horizontal = 8.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            IconBubble(icon, colors, size = 46.dp, iconSize = 24.dp)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** v2.6 home for a teacher waiting for approval: what is open now (free courses, news) and what opens after approval. */
@Composable
fun PendingTeacherHome(app: AppViewModel, user: User, nav: NavHostController) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item { TabHeader("Assalam-o-Alaikum, ${user.name.substringBefore(' ')} 👋", app, subtitle = "Welcome to Learn Fast Academy") }
        item {
            Card(Modifier.readableWidth().padding(16.dp), shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Default.HourglassTop, LfaGradients.Sunset, size = 48.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Your account is waiting for approval", style = MaterialTheme.typography.titleMedium)
                        Text("The academy admin will check your details soon. Meanwhile you can look around and take free courses. " +
                            "Classes, students, content, tests, attendance and live classes open after approval.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Card(Modifier.readableWidth().padding(horizontal = 16.dp).clickable { nav.navigate(site.learnfastacademy.app.ui.navigation.CoursesRoute) }, shape = MaterialTheme.shapes.large) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Default.Work, LfaGradients.Grape, size = 48.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Free courses", style = MaterialTheme.typography.titleMedium)
                        Text("Open Freelancing Courses and start a free course now. Paid courses open after approval.", style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
        }
        item { site.learnfastacademy.app.ui.news.LatestNewsCard(nav, Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
    }
}
