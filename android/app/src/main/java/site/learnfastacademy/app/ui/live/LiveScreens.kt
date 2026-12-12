package site.learnfastacademy.app.ui.live

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.repository.LiveClassRepository
import site.learnfastacademy.app.domain.model.LiveClass
import site.learnfastacademy.app.domain.model.LiveJoin
import site.learnfastacademy.app.ui.navigation.MeetRoute
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.LiveClassRoute
import site.learnfastacademy.app.ui.tests.DateTimeField
import site.learnfastacademy.app.ui.theme.LfaColors
import site.learnfastacademy.app.ui.theme.LfaGradients
import javax.inject.Inject

// ============================================================ view models
@HiltViewModel
class LiveClassesViewModel @Inject constructor(private val repo: LiveClassRepository) : ActionViewModel() {
    private var batchId: Long? = null
    private val _upcoming = MutableStateFlow(UiState<List<LiveClass>>(loading = true))
    val upcoming = _upcoming.asStateFlow()
    private val _past = MutableStateFlow(UiState<List<LiveClass>>(loading = true))
    val past = _past.asStateFlow()
    /** A room to open once (after join / go live). */
    private val _open = MutableStateFlow<LiveJoin?>(null)
    val open = _open.asStateFlow()
    fun opened() { _open.value = null }

    fun load(batch: Long?) { batchId = batch; refresh() }
    fun refresh() {
        val b = batchId ?: return
        viewModelScope.launch { _upcoming.value = fetch(b, false) }
        viewModelScope.launch { _past.value = fetch(b, true) }
    }
    private suspend fun fetch(b: Long, past: Boolean): UiState<List<LiveClass>> = when (val r = repo.list(b, past)) {
        is Outcome.Success -> UiState(loading = false, data = r.value)
        is Outcome.Failure -> UiState(loading = false, error = r.error)
    }

    fun join(l: LiveClass) = act(null, { repo.join(l.id) }) { _open.value = it; refresh() }

    fun create(title: String, description: String, startsAt: String?, duration: Int, startNow: Boolean, postNotice: Boolean, done: (LiveClass) -> Unit) {
        val b = batchId ?: return
        viewModelScope.launch {
            when (val r = repo.create(b, title, description, startsAt, duration, startNow, postNotice)) {
                is Outcome.Success -> {
                    refresh(); done(r.value)
                    if (startNow) (repo.join(r.value.id) as? Outcome.Success)?.let { _open.value = it.value; say("You are live! Students can join now.") }
                    else say("Class scheduled — students got a notice")
                }
                is Outcome.Failure -> say(r.error.message)
            }
        }
    }
}

@HiltViewModel
class LiveClassViewModel @Inject constructor(handle: SavedStateHandle, private val repo: LiveClassRepository) : ActionViewModel() {
    private val id = handle.toRoute<LiveClassRoute>().id
    val item = Loader(viewModelScope) { repo.get(id) }
    private val _open = MutableStateFlow<LiveJoin?>(null)
    val open = _open.asStateFlow()
    fun opened() { _open.value = null }
    private val _deleted = MutableStateFlow(false)
    val deleted = _deleted.asStateFlow()

    fun join() = act(null, { repo.join(id) }) { _open.value = it; item.refresh() }
    fun end(wasLive: Boolean) = act(if (wasLive) "Class ended" else "Class cancelled", { repo.end(id) }) { item.refresh() }
    fun delete() = act("Deleted", { repo.delete(id) }) { _deleted.value = true }
    fun save(title: String, description: String, startsAt: String?, duration: Int) =
        act("Saved", { repo.update(id, title, description, startsAt, duration) }) { item.refresh() }
}

/** v1.5: inside the app when the server gives a JaaS room; otherwise the Jitsi app or the browser. */
fun launchRoom(ctx: Context, nav: NavHostController, j: LiveJoin) {
    val e = j.embed
    if (e != null) { MeetHolder.join = j; nav.navigate(MeetRoute(j.liveClass?.id ?: 0L)) } else openRoom(ctx, j.url)
}

/** Opens the Jitsi room: the Jitsi Meet app if installed, otherwise the browser. */
fun openRoom(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(ctx, "Install a web browser or the Jitsi Meet app to join the class", Toast.LENGTH_LONG).show()
    }
}

fun liveWhen(l: LiveClass): String {
    val start = Dates.parse(l.startsAt)
    val day = when {
        start == null -> l.startsAt
        Dates.toServer(start).take(10) == Dates.today() -> "Today"
        else -> Dates.day(l.startsAt)
    }
    val time = start?.let { java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(it) }.orEmpty()
    return "$day · $time · ${l.durationMin} min"
}

// ============================================================ shared card (home screens)
@Composable
fun LiveClassCard(l: LiveClass, isTeacher: Boolean, onJoin: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val live = l.isLive
    ElevatedCard(onClick = onOpen, modifier = modifier.fillMaxWidth(),
        colors = if (live) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.errorContainer) else CardDefaults.elevatedCardColors()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Default.Videocam, if (live) LfaGradients.Rose else LfaGradients.Royal)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (live) "🔴 Live class now" else "Next live online class", style = MaterialTheme.typography.labelMedium)
                Text(l.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(liveWhen(l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (l.canJoin) Button(onJoin, colors = if (live) ButtonDefaults.buttonColors(containerColor = LfaColors.Danger) else ButtonDefaults.buttonColors()) {
                Text(if (isTeacher && !live) "Start" else "Join")
            }
        }
    }
}

// ============================================================ list screen
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveClassesScreen(app: AppViewModel, user: User, nav: NavHostController, vm: LiveClassesViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val batches by app.batches.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val open by vm.open.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    MessageEffect(msg, snack, vm::clearMessage)
    LaunchedEffect(batch?.id) { vm.load(batch?.id) }
    LaunchedEffect(open) { open?.let { launchRoom(ctx, nav, it); vm.opened() } }
    var editor by remember { mutableStateOf<Boolean?>(null) } // true = go live now, false = schedule
    val featureOff = user.isTeacher && user.settings?.liveClassesEnabled == false

    Scaffold(
        topBar = { AppTopBar("Live classes", batch?.name ?: "Online video classes", onBack = { nav.popBackStack() }) { if (batches.size > 1) BatchSelector(app, onGradient = true) } },
        floatingActionButton = {
            if (user.isTeacher && batch != null && user.can("teacher.live_classes")) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallFloatingActionButton({ editor = false }) { Icon(Icons.Default.Schedule, "Schedule a class") }
                ExtendedFloatingActionButton(onClick = { editor = true }, icon = { Icon(Icons.Default.Videocam, null) }, text = { Text("Go live now") },
                    containerColor = LfaColors.Danger, contentColor = Color.White)
            }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (batch == null) { EmptyState(Icons.Default.Videocam, "No batch yet", "Join a batch to see its live classes."); return@Column }
            if (featureOff) Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Text("Live classes are turned off for students in the access rules. Students cannot see or join them.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
            LfaTabs(listOf(TabSpec("Live & upcoming", Icons.Default.Videocam), TabSpec("Past", Icons.Default.History))) { p ->
                val st by (if (p == 0) vm.upcoming else vm.past).collectAsStateWithLifecycle()
                StateContent(st, vm::refresh, emptyIcon = Icons.Default.Videocam,
                    emptyTitle = if (p == 0) "No live classes planned" else "No past classes",
                    emptyMessage = if (p == 1) null else if (user.isTeacher) "Tap Go live now or schedule a class. Students get a notice and a Join button."
                    else "When your teacher starts an online class, a Join button appears here and on your home screen.") { list ->
                    LazyColumn(contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 8.dp, bottom = 140.dp)) {
                        items(list, key = { it.id }) { l -> LiveRow(l, user.isTeacher, onJoin = { vm.join(l) }) { nav.navigate(LiveClassRoute(l.id)) } }
                        if (p == 0) item { HowItWorks(user.isTeacher) }
                    }
                }
            }
        }
    }
    editor?.let { now ->
        LiveEditorDialog(null, startNow = now, onDismiss = { editor = null }) { t, d, at, dur, notice ->
            vm.create(t, d, at, dur, now, notice) { c -> editor = null; if (now) nav.navigate(LiveClassRoute(c.id)) }
        }
    }
}

@Composable
private fun LiveRow(l: LiveClass, isTeacher: Boolean, onJoin: () -> Unit, onOpen: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onOpen)) {
        ListItem(
            headlineContent = { Text(l.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Column {
                    Text(liveWhen(l) + (l.teacherName?.let { " · $it" } ?: ""))
                    when {
                        isTeacher && l.joinedCount != null -> Text("${l.joinedCount} joined", style = MaterialTheme.typography.labelSmall)
                        !isTeacher && l.iJoined -> Text("✓ You attended", style = MaterialTheme.typography.labelSmall, color = LfaColors.Success)
                    }
                }
            },
            leadingContent = { IconBubble(Icons.Default.Videocam, if (l.isLive) LfaGradients.Rose else if (l.isOpen) LfaGradients.Royal else LfaGradients.Mint) },
            trailingContent = {
                Column(horizontalAlignment = Alignment.End) {
                    StatusChip(l)
                    if (l.canJoin) {
                        Spacer(Modifier.height(6.dp))
                        Button(onJoin, contentPadding = PaddingValues(horizontal = 14.dp),
                            colors = if (l.isLive) ButtonDefaults.buttonColors(containerColor = LfaColors.Danger) else ButtonDefaults.buttonColors()) {
                            Text(if (isTeacher && !l.isLive) "Start" else "Join")
                        }
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
private fun StatusChip(l: LiveClass) {
    val (text, color) = when (l.status) {
        "live" -> "● LIVE" to LfaColors.Danger
        "scheduled" -> "Scheduled" to MaterialTheme.colorScheme.primary
        "cancelled" -> "Cancelled" to MaterialTheme.colorScheme.outline
        else -> "Ended" to LfaColors.Success
    }
    Surface(color = color.copy(alpha = 0.14f), contentColor = color, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@Composable
private fun HowItWorks(isTeacher: Boolean) {
    val lines = if (isTeacher) listOf(
        "Tap Go live now or Start. The class opens in the Jitsi Meet app or your browser.",
        "The first time, Jitsi may ask the teacher to sign in with Google to open the room. It is free.",
        "Students in the batch get a red Join button. Who joined is recorded on the class page.",
        "Tap End class when you finish. Forgotten classes end automatically.",
    ) else listOf(
        "Tap Join when your teacher has started the class. It opens in the Jitsi Meet app or your browser.",
        "Allow the camera and microphone. Use headphones for the best sound.",
        "Your name and roll number are filled in so your teacher knows you attended.",
    )
    SectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("How live classes work", fontWeight = FontWeight.SemiBold)
            lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
}

// ============================================================ detail screen
@Composable
fun LiveClassScreen(nav: NavHostController, vm: LiveClassViewModel = hiltViewModel()) {
    val s by vm.item.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val open by vm.open.collectAsStateWithLifecycle()
    val deleted by vm.deleted.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    MessageEffect(msg, snack, vm::clearMessage)
    LaunchedEffect(open) { open?.let { launchRoom(ctx, nav, it); vm.opened() } }
    LaunchedEffect(deleted) { if (deleted) nav.popBackStack() }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var edit by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        AppTopBar(s.data?.title ?: "Live class", s.data?.let { listOfNotNull(it.batchName, it.teacherName).joinToString(" · ") }, onBack = { nav.popBackStack() }) {
            if (s.data?.canManage == true && s.data?.isOpen == true) IconButton({ edit = true }) { Icon(Icons.Default.Edit, "Edit", tint = Color.White) }
        }
    }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.item::refresh, Modifier.padding(pad)) { l ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                SectionCard(index = 0) {
                    ListItem(
                        headlineContent = { Text(liveWhen(l), fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            Text(listOfNotNull(l.startedAt?.let { "Started ${Dates.pretty(it)}" }, l.endedAt?.let { "ended ${Dates.pretty(it)}" }).joinToString(" · ").ifBlank { "Not started yet" })
                        },
                        leadingContent = { IconBubble(Icons.Default.Videocam, if (l.isLive) LfaGradients.Rose else LfaGradients.Royal) },
                        trailingContent = { StatusChip(l) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    l.description?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        if (l.canManage && l.isOpen) OutlinedButton({
                            confirm = (if (l.isLive) "End this class?" else "Cancel this class?") to { vm.end(l.isLive); Unit }
                        }) { Text(if (l.isLive) "End class" else "Cancel") }
                        if (l.canJoin) Button(vm::join, colors = if (l.isLive) ButtonDefaults.buttonColors(containerColor = LfaColors.Danger) else ButtonDefaults.buttonColors()) {
                            Icon(Icons.Default.Videocam, null); Spacer(Modifier.width(6.dp))
                            Text(if (l.canManage && !l.isLive) "Start class" else if (l.canManage) "Open room" else "Join")
                        }
                    }
                }
                if (!l.canJoin && l.status == "scheduled" && !l.canManage) {
                    Text("The Join button appears here when your teacher starts the class.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                }
                l.attendees?.let { att ->
                    SectionHeader("Joined (${att.size})")
                    SectionCard(index = 1) {
                        if (att.isEmpty()) Text("No one has joined yet.", Modifier.padding(16.dp))
                        att.sortedBy { if (it.role == "student") 0 else 1 }.forEach { a ->
                            ListItem(headlineContent = { Text(a.name + (a.rollNo?.let { " · $it" } ?: "")) },
                                supportingContent = { Text("Joined ${Dates.pretty(a.firstJoinedAt)}" + if (a.joins > 1) " · ${a.joins} times" else "") },
                                leadingContent = { IconBubble(Icons.Default.Check, LfaGradients.Mint, size = 32.dp, iconSize = 16.dp) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                        }
                    }
                }
                l.absent?.takeIf { it.isNotEmpty() }?.let { ab ->
                    SectionHeader("Not joined (${ab.size})")
                    SectionCard(index = 2) {
                        ab.forEach { a ->
                            ListItem(headlineContent = { Text(a.name + (a.rollNo?.let { " · $it" } ?: "")) },
                                leadingContent = { IconBubble(Icons.Default.Remove, LfaGradients.Rose, size = 32.dp, iconSize = 16.dp) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                        }
                    }
                }
                if (l.canManage) TextButton({ confirm = "Delete this class?" to { vm.delete(); Unit } }, Modifier.padding(horizontal = 8.dp)) {
                    Text("Delete class", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    confirm?.let { (title, action) ->
        ConfirmDialog(title, "Students will see the change at once.", "Yes", onConfirm = { confirm = null; action() }, onDismiss = { confirm = null })
    }
    if (edit) s.data?.let { l ->
        LiveEditorDialog(l, startNow = false, onDismiss = { edit = false }) { t, d, at, dur, _ -> vm.save(t, d, at, dur); edit = false }
    }
}

// ============================================================ editor
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveEditorDialog(initial: LiveClass?, startNow: Boolean, onDismiss: () -> Unit,
                             onSave: (title: String, description: String, startsAt: String?, duration: Int, postNotice: Boolean) -> Unit) {
    var title by rememberSaveable { mutableStateOf(initial?.title.orEmpty()) }
    var desc by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var at by rememberSaveable { mutableStateOf(initial?.startsAt.orEmpty()) }
    var dur by rememberSaveable { mutableIntStateOf(initial?.durationMin ?: 60) }
    var notice by rememberSaveable { mutableStateOf(true) }
    val ok = title.isNotBlank() && (startNow || at.isNotBlank())
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (initial != null) "Edit live class" else if (startNow) "Go live now" else "Schedule a live class") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(190) }, label = { Text("Topic *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it.take(1000) }, label = { Text("Notes for students") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (!startNow) DateTimeField("Date & time *", at) { at = it }
                Text("Duration", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30 to "30 min", 45 to "45 min", 60 to "1 h", 90 to "1½ h", 120 to "2 h").forEach { (m, l) ->
                        FilterChip(dur == m, { dur = m }, label = { Text(l) })
                    }
                }
                if (initial == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(notice, { notice = it }); Spacer(Modifier.width(8.dp)); Text("Post a notice to the batch")
                }
            }
        },
        confirmButton = { Button({ onSave(title, desc, if (startNow) null else at, dur, notice) }, enabled = ok) { Text(if (initial != null) "Save" else if (startNow) "Start" else "Schedule") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
