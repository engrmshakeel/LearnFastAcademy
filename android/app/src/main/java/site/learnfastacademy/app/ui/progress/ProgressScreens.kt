package site.learnfastacademy.app.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.repository.AcademyRepository
import site.learnfastacademy.app.data.repository.InsightsRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.theme.LfaColors
import site.learnfastacademy.app.ui.theme.LfaGradients
import javax.inject.Inject

// ============================================================ view models
@HiltViewModel
class StudentProgressViewModel @Inject constructor(private val repo: InsightsRepository) : ActionViewModel() {
    private var studentId = 0L
    val scoreboard = CachedLoader(viewModelScope, autoLoad = false) { repo.scoreboard(studentId) }
    val history = CachedLoader(viewModelScope, autoLoad = false) { repo.history(studentId) }
    fun load(id: Long) { if (id != studentId) { studentId = id; refresh() } }
    fun refresh() { scoreboard.refresh(); history.refresh() }
}

@HiltViewModel
class ScoreboardViewModel @Inject constructor(handle: SavedStateHandle, repo: InsightsRepository) : ActionViewModel() {
    val route = handle.toRoute<ScoreboardRoute>()
    val scoreboard = CachedLoader(viewModelScope) { repo.scoreboard(route.studentId) }
    val history = CachedLoader(viewModelScope) { repo.history(route.studentId) }
}

@HiltViewModel
class ImprovementViewModel @Inject constructor(handle: SavedStateHandle, repo: InsightsRepository) : ActionViewModel() {
    val studentId = handle.toRoute<ImprovementRoute>().studentId
    val data = CachedLoader(viewModelScope) { repo.improvement(studentId) }
}

@HiltViewModel
class LeaderboardViewModel @Inject constructor(handle: SavedStateHandle, private val repo: InsightsRepository, private val academy: AcademyRepository) : ActionViewModel() {
    val testId = handle.toRoute<LeaderboardRoute>().testId.takeIf { it > 0 }
    val scope = MutableStateFlow(if (testId != null) "test" else "batch")
    val metric = MutableStateFlow("points")
    val subject = MutableStateFlow<Subject?>(null)
    val subjects = MutableStateFlow<List<Subject>>(emptyList())
    private var batchId: Long? = null
    val board = CachedLoader(viewModelScope, autoLoad = false) {
        repo.leaderboard(scope.value, metric.value, batchId, subject.value?.id, testId.takeIf { scope.value == "test" })
    }
    fun setBatch(id: Long?) {
        if (id == batchId && board.state.value.data != null) return
        batchId = id; board.refresh()
        if (id != null) viewModelScope.launch { (academy.subjects(id) as? Outcome.Success)?.let { subjects.value = it.value.data } }
    }
    fun setScope(s: String) { scope.value = s; if (s == "subject" && subject.value == null) subject.value = subjects.value.firstOrNull(); board.refresh() }
    fun setMetric(m: String) { metric.value = m; board.refresh() }
    fun setSubject(s: Subject?) { subject.value = s; board.refresh() }
}

@HiltViewModel
class InsightsViewModel @Inject constructor(handle: SavedStateHandle, repo: InsightsRepository) : ActionViewModel() {
    val batchId = handle.toRoute<InsightsRoute>().batchId
    val data = CachedLoader(viewModelScope) { repo.insights(batchId) }
}

// ============================================================ student tab
@Composable
fun StudentProgressTab(app: AppViewModel, user: User, nav: NavHostController, vm: StudentProgressViewModel = hiltViewModel()) {
    LaunchedEffect(user.id) { vm.load(user.id) }
    val sb by vm.scoreboard.state.collectAsStateWithLifecycle()
    val hist by vm.history.state.collectAsStateWithLifecycle()
    // v1.9: the header slides away while the list scrolls, so the list gets the whole screen
    CollapsingHeaderLayout(header = {
        TabHeader("My progress", app, subtitle = "Scores, ranks and test history")
    }) {
        LfaTabs(listOf(TabSpec("Overview", Icons.Default.Insights), TabSpec("History", Icons.Default.History))) { page ->
            if (page == 0) StateContent(sb, vm::refresh, isEmpty = { false }) { s ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item { ScoreSummary(s) }
                    item {
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton({ nav.navigate(ImprovementRoute(user.id)) }, Modifier.weight(1f)) { Icon(Icons.Default.TrendingUp, null); Spacer(Modifier.width(6.dp)); Text("Improvement", maxLines = 1) }
                            FilledTonalButton({ nav.navigate(LeaderboardRoute()) }, Modifier.weight(1f)) { Icon(Icons.Default.Leaderboard, null); Spacer(Modifier.width(6.dp)); Text("Leaderboard", maxLines = 1) }
                        }
                    }
                }
            } else StateContent(hist, vm::refresh, emptyIcon = Icons.Default.History, emptyTitle = "No tests taken yet",
                emptyMessage = "Your results appear here after you finish a test.") { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) { historyItems(list, nav) }
            }
        }
    }
}

@Composable
private fun ScoreSummary(s: Scoreboard) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatGrid { m ->
            GradientStat("Tests", s.testsTaken.toString(), Icons.Default.Quiz, LfaGradients.Grape, m, 0)
            GradientStat("Average", s.avgPercent?.let { "%.0f%%".format(it) } ?: "—", Icons.Default.Percent, LfaGradients.Ocean, m, 1)
            GradientStat("XP", s.totalXp.toString(), Icons.Default.Bolt, LfaGradients.Sunset, m, 2)
            GradientStat("Best", s.bestPercent?.let { "%.0f%%".format(it) } ?: "—", Icons.Default.EmojiEvents, LfaGradients.Royal, m, 3)
            GradientStat("Accuracy", s.accuracy?.let { "%.0f%%".format(it) } ?: "—", Icons.Default.GpsFixed, LfaGradients.Rose, m, 4)
            GradientStat("Passed", "${s.passed}/${s.passed + s.failed}", Icons.Default.CheckCircle, LfaGradients.Mint, m, 5)
        }
        s.batchRanks.forEach { r -> Text("🏆 Rank #${r.rank} of ${r.of} in ${r.batchName}", style = MaterialTheme.typography.titleSmall) }
        if (s.rankTrend.size >= 2) {
            Text("Rank trend (lower is better)", style = MaterialTheme.typography.labelLarge)
            LineChart(s.rankTrend.map { it.rank.toDouble() }, Modifier.fillMaxWidth().height(120.dp), invert = true, maxY = s.rankTrend.maxOf { it.participants }.toDouble())
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.historyItems(list: List<AttemptResult>, nav: NavHostController) {
    item { SectionHeader("Test history") }
    if (list.isEmpty()) item { Text("No tests taken yet.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium) }
    items(list, key = { it.attemptId }) { a ->
        ListItem(
            headlineContent = { Text(a.testTitle ?: "Test") },
            supportingContent = { Text(listOfNotNull(a.subjectName, Dates.pretty(a.submittedAt), "%.1f/%.0f".format(a.score, a.maxScore), a.rankInTest?.let { "rank #$it" }).joinToString(" · ")) },
            trailingContent = { Text("%.0f%%".format(a.percent), fontWeight = FontWeight.Bold, color = if (a.passed) LfaColors.Success else LfaColors.Danger) },
            modifier = Modifier.clickable { nav.navigate(AttemptReviewRoute(a.attemptId)) },
        )
    }
}

// ============================================================ scoreboard (teacher view of any student / deep link)
@Composable
fun ScoreboardScreen(nav: NavHostController, user: User, vm: ScoreboardViewModel = hiltViewModel()) {
    val sb by vm.scoreboard.state.collectAsStateWithLifecycle()
    val hist by vm.history.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar("Scoreboard", vm.route.name.ifBlank { null }, onBack = { nav.popBackStack() }) {
        IconButton({ nav.navigate(ImprovementRoute(vm.route.studentId)) }) { Icon(Icons.Default.TrendingUp, "Improvement") }
    } }) { pad ->
        StateContent(sb, { vm.scoreboard.refresh(); vm.history.refresh() }, Modifier.padding(pad), isEmpty = { false }) { s ->
            LazyColumn { item { ScoreSummary(s) }; historyItems(hist.data.orEmpty(), nav) }
        }
    }
}

// ============================================================ improvement dashboard
@Composable
fun ImprovementScreen(nav: NavHostController, vm: ImprovementViewModel = hiltViewModel()) {
    val s by vm.data.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { AppTopBar("Improvement", onBack = { nav.popBackStack() }) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.data::refresh, Modifier.padding(pad), isEmpty = { it.progression.isEmpty() && it.subjects.isEmpty() },
            emptyIcon = Icons.Default.Insights, emptyTitle = "No data yet", emptyMessage = "Take a few tests to see your progress here.") { d ->
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (d.progression.isNotEmpty()) {
                    item { SectionHeader("Score progression") }
                    item {
                        ElevatedCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                LineChart(d.progression.map { it.percent }, Modifier.fillMaxWidth().height(180.dp), maxY = 100.0, guide = 40.0)
                                val first = d.progression.first().percent; val last = d.progression.last().percent
                                Text(when {
                                    d.progression.size < 2 -> "One test so far"
                                    last > first -> "▲ Up %.0f points since your first test".format(last - first)
                                    last < first -> "▼ Down %.0f points — let's work on weak topics below".format(first - last)
                                    else -> "Steady"
                                }, style = MaterialTheme.typography.labelLarge, color = if (last >= first) LfaColors.Success else LfaColors.Danger)
                            }
                        }
                    }
                }
                if (d.subjects.isNotEmpty()) {
                    item { SectionHeader("Accuracy by subject") }
                    items(d.subjects) { r -> Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { ProgressRow(r.subject ?: "—", (r.accuracy / 100).toFloat(), "%.0f%% · %d Q".format(r.accuracy, r.answered)) } }
                }
                if (d.chapters.isNotEmpty()) {
                    item { SectionHeader("Accuracy by chapter") }
                    items(d.chapters) { r -> Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { ProgressRow("${r.subject ?: ""} · ${r.chapter ?: "—"}", (r.accuracy / 100).toFloat(), "%.0f%%".format(r.accuracy)) } }
                }
                if (d.weakTopics.isNotEmpty()) {
                    item { SectionHeader("Weak topics — revise these") }
                    items(d.weakTopics) { w ->
                        OutlinedCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${w.subject} · ${w.chapter}", style = MaterialTheme.typography.titleSmall)
                                Text("Accuracy %.0f%%".format(w.accuracy) + if (w.topics.isNotEmpty()) " · topics: ${w.topics.joinToString()}" else "",
                                    style = MaterialTheme.typography.bodySmall, color = LfaColors.Danger)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(w.materials) { m -> AssistChip({ nav.navigate(PdfViewerRoute(m.id, 1)) }, label = { Text(m.title, maxLines = 1) }, leadingIcon = { Icon(Icons.Default.MenuBook, null) }) }
                                    items(w.videos) { v -> AssistChip({ nav.navigate(VideoPlayerRoute(v.id)) }, label = { Text(v.title, maxLines = 1) }, leadingIcon = { Icon(Icons.Default.PlayCircle, null) }) }
                                }
                                CitationList(w.citations) { c -> nav.openCitation(c) { m -> scope.launch { snack.showSnackbar(m) } } }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Minimal dependency-free line chart. */
@Composable
fun LineChart(values: List<Double>, modifier: Modifier, maxY: Double? = null, invert: Boolean = false, guide: Double? = null) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val top = maxY ?: (values.max().coerceAtLeast(1.0))
        val bottom = if (invert) 1.0 else 0.0
        fun y(v: Double): Float {
            val f = ((v - bottom) / (top - bottom).coerceAtLeast(1e-6)).toFloat().coerceIn(0f, 1f)
            return if (invert) f * size.height else size.height - f * size.height
        }
        fun x(i: Int) = if (values.size == 1) size.width / 2 else i * size.width / (values.size - 1)
        for (g in 0..4) drawLine(grid, Offset(0f, size.height * g / 4), Offset(size.width, size.height * g / 4), 1f)
        guide?.let { drawLine(LfaColors.Danger.copy(alpha = .6f), Offset(0f, y(it)), Offset(size.width, y(it)), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) }
        val path = Path().apply { values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
        drawPath(path, line, style = Stroke(width = 4f))
        values.forEachIndexed { i, v -> drawCircle(line, 6f, Offset(x(i), y(v))); drawCircle(Color.White, 3f, Offset(x(i), y(v))) }
    }
}

// ============================================================ leaderboard
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardScreen(app: AppViewModel, nav: NavHostController, vm: LeaderboardViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val batches by app.batches.collectAsStateWithLifecycle()
    LaunchedEffect(batch?.id) { vm.setBatch(batch?.id) }
    val s by vm.board.state.collectAsStateWithLifecycle()
    val scope by vm.scope.collectAsStateWithLifecycle()
    val metric by vm.metric.collectAsStateWithLifecycle()
    val subjects by vm.subjects.collectAsStateWithLifecycle()
    val subject by vm.subject.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar("Leaderboard", batch?.name, onBack = { nav.popBackStack() }) {
        IconButton({ nav.navigate(SettingsRoute) }) { Icon(Icons.Default.PrivacyTip, "Leaderboard privacy") }
    } }) { pad ->
        Column(Modifier.padding(pad)) {
            if (vm.testId == null) {
                if (batches.size > 1) BatchSelector(app)
                val scopes = listOf("batch" to "Class", "subject" to "Subject")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    scopes.forEachIndexed { i, (k, l) -> SegmentedButton(scope == k, { vm.setScope(k) }, SegmentedButtonDefaults.itemShape(i, scopes.size)) { Text(l) } }
                }
                if (scope == "subject") DropdownField("Subject", subjects, subject, { it.name }, vm::setSubject, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), allowNone = false)
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("points" to "XP points", "score" to "Average %", "accuracy" to "Accuracy").forEach { (k, l) -> FilterChip(metric == k, { vm.setMetric(k) }, label = { Text(l) }) }
                }
            }
            StateContent(s, vm.board::refresh, isEmpty = { it.entries.isEmpty() }, emptyIcon = Icons.Default.Leaderboard, emptyTitle = "No ranked results yet") { b ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(b.entries, key = { it.studentId }) { e ->
                        val medal = when (e.rank) { 1 -> "🥇"; 2 -> "🥈"; 3 -> "🥉"; else -> "#${e.rank}" }
                        ListItem(
                            colors = if (e.isMe) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.primaryContainer) else ListItemDefaults.colors(),
                            leadingContent = { Text(medal, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(40.dp)) },
                            headlineContent = { Text(e.displayName + if (e.isMe) "  (You)" else "", fontWeight = if (e.isMe) FontWeight.Bold else FontWeight.Normal) },
                            supportingContent = { Text("${e.testsTaken} tests · avg %.0f%%".format(e.avgPercent) + (e.accuracy?.let { " · acc %.0f%%".format(it) } ?: "")) },
                            trailingContent = {
                                Text(when (b.metric) { "score" -> "%.0f%%".format(e.avgPercent); "accuracy" -> e.accuracy?.let { "%.0f%%".format(it) } ?: "—"; else -> "${e.points} XP" },
                                    fontWeight = FontWeight.Bold)
                            },
                        )
                    }
                }
            }
        }
    }
}

// ============================================================ teacher insights
@Composable
fun InsightsScreen(nav: NavHostController, vm: InsightsViewModel = hiltViewModel()) {
    val s by vm.data.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar("Class insights", onBack = { nav.popBackStack() }) }) { pad ->
        StateContent(s, vm.data::refresh, Modifier.padding(pad), isEmpty = { it.studentAverages.isEmpty() }, emptyIcon = Icons.Default.Insights, emptyTitle = "No test data yet") { d ->
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Class avg", d.overview["avg_percent"]?.let { "%.0f%%".format(it) } ?: "—", Modifier.weight(1f))
                        StatTile("Pass rate", d.overview["pass_rate"]?.let { "%.0f%%".format(it) } ?: "—", Modifier.weight(1f))
                        StatTile("Attempts", d.overview["attempts"]?.toInt()?.toString() ?: "—", Modifier.weight(1f))
                    }
                }
                if (d.strugglingStudents.isNotEmpty()) {
                    item { SectionHeader("Struggling students") }
                    items(d.strugglingStudents) { st ->
                        ListItem(headlineContent = { Text(st.name) },
                            supportingContent = { Text("Avg %.0f%%".format(st.avgPercent) + (if (st.declining) " · declining ▼" else "") + " · recent: " + st.recent.joinToString { "%.0f".format(it) }) },
                            leadingContent = { Icon(Icons.Default.Warning, null, tint = if (st.declining) LfaColors.Danger else LfaColors.Warning) },
                            modifier = Modifier.clickable { nav.navigate(ImprovementRoute(st.studentId)) })
                    }
                }
                if (d.mostMissedQuestions.isNotEmpty()) {
                    item { SectionHeader("Most-missed questions") }
                    items(d.mostMissedQuestions) { q ->
                        ListItem(headlineContent = { Text(q.body, maxLines = 2) },
                            supportingContent = { Text("${q.testTitle} · ${q.wrong}/${q.answered} wrong") },
                            trailingContent = { Text("%.0f%%".format(q.wrongRate), color = LfaColors.Danger, fontWeight = FontWeight.Bold) })
                    }
                }
                if (d.lowScoringChapters.isNotEmpty()) {
                    item { SectionHeader("Low-scoring chapters") }
                    items(d.lowScoringChapters) { c -> Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { ProgressRow("${c.subject} · ${c.chapter}", (c.accuracy / 100).toFloat(), "%.0f%%".format(c.accuracy)) } }
                }
                item { SectionHeader("All students") }
                items(d.studentAverages) { st ->
                    ListItem(headlineContent = { Text(st.name) }, supportingContent = { Text("${st.tests} tests") },
                        trailingContent = { Text(st.avgPercent?.let { "%.0f%%".format(it) } ?: "—") },
                        modifier = Modifier.clickable { nav.navigate(ScoreboardRoute(st.studentId, st.name)) })
                }
            }
        }
    }
}
