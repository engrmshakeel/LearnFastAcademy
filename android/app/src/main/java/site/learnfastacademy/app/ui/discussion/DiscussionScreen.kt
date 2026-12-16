package site.learnfastacademy.app.ui.discussion

import androidx.compose.foundation.clickable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.DiscussionRepository
import site.learnfastacademy.app.domain.model.DiscussionMessage
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import javax.inject.Inject

data class RoomState(
    val batchId: Long? = null,
    val loading: Boolean = false,
    val messages: List<DiscussionMessage> = emptyList(),
    val canPost: Boolean = false,
    val error: AppError? = null,
    val hasOlder: Boolean = false,
    val sending: Boolean = false,
    val blocked: List<site.learnfastacademy.app.domain.model.NamedId> = emptyList(), // v2.5
)

@HiltViewModel
class DiscussionViewModel @Inject constructor(private val repo: DiscussionRepository) : ActionViewModel() {
    private val _state = MutableStateFlow(RoomState())
    val state = _state.asStateFlow()

    fun open(batchId: Long) {
        if (_state.value.batchId == batchId) return
        _state.value = RoomState(batchId = batchId, loading = true)
        reload()
    }

    /** Full reload: picks up deletions and pins as well as new messages. */
    fun reload() = viewModelScope.launch {
        val b = _state.value.batchId ?: return@launch
        when (val r = repo.page(b)) {
            is Outcome.Success -> _state.update {
                if (it.batchId != b) it else it.copy(loading = false, error = null, messages = r.value.messages,
                    canPost = r.value.canPost, hasOlder = r.value.messages.size >= PAGE, blocked = r.value.blocked)
            }
            is Outcome.Failure -> _state.update { it.copy(loading = false, error = r.error) }
        }
    }

    /** Cheap poll: only messages newer than the last one we have. */
    suspend fun poll() {
        val st = _state.value
        val b = st.batchId ?: return
        val last = st.messages.lastOrNull()?.id ?: return run { reload() }
        (repo.page(b, afterId = last) as? Outcome.Success)?.value?.let { p ->
            _state.update {
                if (it.batchId != b) it else it.copy(canPost = p.canPost, error = null,
                    messages = (it.messages + p.messages).distinctBy { m -> m.id })
            }
        }
    }

    fun loadOlder() = viewModelScope.launch {
        val st = _state.value
        val b = st.batchId ?: return@launch
        val first = st.messages.firstOrNull()?.id ?: return@launch
        (repo.page(b, beforeId = first) as? Outcome.Success)?.value?.let { p ->
            _state.update { it.copy(messages = (p.messages + it.messages).distinctBy { m -> m.id }, hasOlder = p.messages.size >= PAGE) }
        }
    }

    fun send(text: String, replyTo: Long?, done: () -> Unit) {
        val b = _state.value.batchId ?: return
        if (text.isBlank() || _state.value.sending) return
        _state.update { it.copy(sending = true) }
        viewModelScope.launch {
            when (val r = repo.post(b, text, replyTo)) {
                is Outcome.Success -> { _state.update { it.copy(sending = false, messages = (it.messages + r.value).distinctBy { m -> m.id }) }; done() }
                is Outcome.Failure -> { _state.update { it.copy(sending = false) }; say(r.error.message) }
            }
        }
    }

    fun delete(m: DiscussionMessage) = act("Message removed", { repo.delete(m.id) }) { reload() }
    fun pin(m: DiscussionMessage) = act(if (m.isPinned) "Unpinned" else "Pinned for everyone", { repo.pin(m.id) }) { reload() }
    // v2.5 report and block (Google Play user-content rules)
    fun report(m: DiscussionMessage, reason: String) = act(null, { repo.report(m.id, reason) }) { say(it.message.ifBlank { "Reported" }) }
    fun block(m: DiscussionMessage) = act("${m.authorName} blocked — you will no longer see their messages", { repo.block(m.authorId) }) { reload() }
    fun unblock(id: Long) = act("Unblocked", { repo.unblock(id) }) { reload() }

    companion object { const val PAGE = 60 }
}

/** Students discussion room (v1.3): one chat room per batch. New messages arrive every few seconds. */
@Composable
fun DiscussionScreen(app: AppViewModel, user: User, onBack: () -> Unit, onReports: (() -> Unit)? = null, vm: DiscussionViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val batches by app.batches.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)

    LaunchedEffect(batch?.id) { batch?.id?.let(vm::open) }
    // Poll only while the screen is visible; a full reload every 4th round picks up pins and deletions.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var round = 0
            while (true) {
                delay(8_000)
                if (++round % 4 == 0) vm.reload() else vm.poll()
            }
        }
    }

    var replyTo by remember { mutableStateOf<DiscussionMessage?>(null) }
    var reporting by remember { mutableStateOf<DiscussionMessage?>(null) } // v2.5
    var blocking by remember { mutableStateOf<DiscussionMessage?>(null) }
    var manageBlocks by remember { mutableStateOf(false) }
    reporting?.let { m -> ReportDialog(m, onDismiss = { reporting = null }) { reason -> vm.report(m, reason); reporting = null } }
    blocking?.let { m ->
        AlertDialog(onDismissRequest = { blocking = null }, title = { Text("Block ${m.authorName}?") },
            text = { Text("You will no longer see messages from ${m.authorName} in any class room. They are not told. You can unblock them any time.") },
            confirmButton = { Button({ vm.block(m); blocking = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Block") } },
            dismissButton = { TextButton({ blocking = null }) { Text("Cancel") } })
    }
    if (manageBlocks) AlertDialog(onDismissRequest = { manageBlocks = false }, title = { Text("Blocked classmates") },
        text = {
            Column {
                if (s.blocked.isEmpty()) Text("Nobody is blocked.")
                s.blocked.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(b.name, Modifier.weight(1f)); TextButton({ vm.unblock(b.id) }) { Text("Unblock") } }
                }
            }
        },
        confirmButton = { TextButton({ manageBlocks = false }) { Text("Close") } })
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val lastId = s.messages.lastOrNull()?.id
    LaunchedEffect(lastId) { if (s.messages.isNotEmpty()) list.animateScrollToItem(s.messages.size) }

    Scaffold(
        topBar = {
            AppTopBar("Discussion room", batch?.name ?: "Choose a batch", onBack = onBack) {
                if (user.isTeacher && onReports != null) IconButton(onReports) { Icon(Icons.Default.Flag, "Reported messages") } // v2.5
                if (batches.size > 1) BatchSelector(app, onGradient = true)
            }
        },
        bottomBar = {
            if (batch != null && s.error == null) Composer(
                canPost = s.canPost, sending = s.sending, text = text, onText = { text = it.take(2000) },
                replyTo = replyTo, onCancelReply = { replyTo = null },
                onSend = { vm.send(text, replyTo?.id) { text = ""; replyTo = null } },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                batch == null -> EmptyState(Icons.Default.Forum, "No batch yet", "Join a batch to chat with your class.")
                s.error != null && s.messages.isEmpty() -> ErrorState(s.error!!, vm::reload)
                s.loading -> LoadingSkeleton(5)
                s.messages.isEmpty() -> EmptyState(Icons.Default.Forum, "Say hello 👋",
                    "Ask questions, share tips and help your classmates. Be kind — teachers can see every message.")
                else -> Column(Modifier.fillMaxSize()) {
                    if (s.blocked.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("You blocked ${s.blocked.size} classmate(s); their messages are hidden for you.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton({ manageBlocks = true }) { Text("Manage") }
                    }
                    s.messages.lastOrNull { it.isPinned && !it.isDeleted }?.let { PinnedBanner(it) }
                    LazyColumn(state = list, modifier = Modifier.weight(1f).readableWidth(), contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            if (s.hasOlder) TextButton(vm::loadOlder, Modifier.fillMaxWidth()) { Text("Load earlier messages") }
                        }
                        items(s.messages, key = { it.id }) { m ->
                            Bubble(m, canModerate = user.isTeacher, onReply = { replyTo = m }, onDelete = { vm.delete(m) }, onPin = { vm.pin(m) },
                                onReport = { reporting = m }, onBlock = if (!user.isTeacher && m.authorRole == "student") ({ blocking = m }) else null,
                                modifier = Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedBanner(m: DiscussionMessage) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PushPin, null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("${m.authorName}: ${m.body}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: DiscussionMessage, canModerate: Boolean, onReply: () -> Unit, onDelete: () -> Unit, onPin: () -> Unit,
                   onReport: () -> Unit = {}, onBlock: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val mine = m.isMine
    val shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 4.dp else 18.dp, if (mine) 18.dp else 4.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Box {
            Column(
                Modifier.widthIn(max = 300.dp).clip(shape)
                    .then(if (mine) Modifier.background(heroBrush()) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))
                    .combinedClickable(onClick = {}, onLongClick = { if (!m.isDeleted) menu = true })
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val fg = if (mine) Color.White else MaterialTheme.colorScheme.onSurface
                if (!mine) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.authorName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    if (m.authorRole != "student") {
                        Spacer(Modifier.width(6.dp))
                        Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = RoundedCornerShape(6.dp)) {
                            Text(if (m.authorRole == "admin") "Admin" else "Teacher", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
                m.replyPreview?.let { rp ->
                    Surface(color = fg.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(m.replyAuthor.orEmpty(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = fg)
                            Text(rp, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (m.isDeleted) Text("Message removed", style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = fg.copy(alpha = 0.7f))
                else Text(m.body, style = MaterialTheme.typography.bodyLarge, color = fg)
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    if (m.isPinned) Icon(Icons.Default.PushPin, "Pinned", Modifier.size(12.dp), tint = fg.copy(alpha = 0.7f))
                    Text(m.createdAt.drop(11).take(5), style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp))
                }
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Reply") }, { menu = false; onReply() }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) })
                DropdownMenuItem({ Text("Copy") }, {
                    menu = false
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Message", m.body))
                }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) })
                if (canModerate) DropdownMenuItem({ Text(if (m.isPinned) "Unpin" else "Pin for everyone") }, { menu = false; onPin() },
                    leadingIcon = { Icon(Icons.Default.PushPin, null) })
                if (canModerate || m.isMine) DropdownMenuItem({ Text("Delete") }, { menu = false; onDelete() },
                    leadingIcon = { Icon(Icons.Default.Delete, null) })
                if (!m.isMine) DropdownMenuItem({ Text("Report") }, { menu = false; onReport() }, leadingIcon = { Icon(Icons.Default.Flag, null) }) // v2.5
                if (!m.isMine && onBlock != null) DropdownMenuItem({ Text("Block ${m.authorName}") }, { menu = false; onBlock() },
                    leadingIcon = { Icon(Icons.Default.Block, null) })
            }
        }
    }
}

@Composable
private fun Composer(
    canPost: Boolean, sending: Boolean, text: String, onText: (String) -> Unit,
    replyTo: DiscussionMessage?, onCancelReply: () -> Unit, onSend: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (!canPost) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                    Icon(Icons.Default.Lock, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp))
                    Text("Only teachers can write here right now.", style = MaterialTheme.typography.bodyMedium)
                }
                return@Column
            }
            AnimatedVisibility(replyTo != null) {
                replyTo?.let { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("Replying to ${r.authorName}: ${r.body}", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onCancelReply, Modifier.size(28.dp)) { Icon(Icons.Default.Close, "Cancel reply", Modifier.size(16.dp)) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(text, onText, placeholder = { Text("Message your class…") }, maxLines = 5,
                    shape = RoundedCornerShape(24.dp), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onSend, enabled = text.isNotBlank() && !sending, modifier = Modifier.size(52.dp)) {
                    if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.AutoMirrored.Filled.Send, "Send")
                }
            }
        }
    }
}


// ============================================================ v2.5 report a message + teachers' review screen
private val REPORT_REASONS = listOf("Rude or insulting", "Bullying or threats", "Inappropriate content", "Spam or advertising", "Sharing private information", "Something else")

@Composable
private fun ReportDialog(m: DiscussionMessage, onDismiss: () -> Unit, onReport: (String) -> Unit) {
    var reason by remember { mutableStateOf(REPORT_REASONS.first()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Report this message?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Your teacher or the academy admin will check it. ${m.authorName} is not told who reported it.", style = MaterialTheme.typography.bodySmall)
                Text("“${m.body.take(200)}”", style = MaterialTheme.typography.bodyMedium)
                REPORT_REASONS.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { reason = r }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(reason == r, { reason = r }); Text(r)
                    }
                }
            }
        },
        confirmButton = { Button({ onReport(reason) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Report") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@HiltViewModel
class DiscussionReportsViewModel @Inject constructor(private val repo: DiscussionRepository) : ActionViewModel() {
    val status = MutableStateFlow("open")
    val data = Loader(viewModelScope) { repo.reports(status.value) }
    fun setStatus(s: String) { status.value = s; data.refresh() }
    fun handle(r: site.learnfastacademy.app.domain.model.DiscussionReport, action: String) =
        act(if (action == "remove") "Message removed for everyone" else "Report closed, message kept", { repo.handle(r.id, action) }) { data.refresh() }
}

/** Reported messages in the classes this teacher (or admin) manages: remove the message or keep it. */
@Composable
fun DiscussionReportsScreen(onBack: () -> Unit, vm: DiscussionReportsViewModel = hiltViewModel()) {
    val s by vm.data.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    Scaffold(topBar = { AppTopBar("Reported messages", "From your classes' discussion rooms", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("open" to "Waiting (${s.data?.open ?: 0})", "removed" to "Removed", "dismissed" to "Kept").forEach { (k, l) ->
                    FilterChip(status == k, { vm.setStatus(k) }, label = { Text(l) })
                }
            }
            StateContent(s, vm.data::refresh, isEmpty = { it.items.isEmpty() }, emptyIcon = Icons.Default.Flag,
                emptyTitle = if (status == "open") "Nothing to review" else "Nothing here",
                emptyMessage = if (status == "open") "Reported messages from your classes appear here." else null) { d ->
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.readableWidth()) {
                    items(d.items, key = { it.id }) { r ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${r.batchName} · ${r.authorName}" + if (r.reportCount > 1) " · reported ${r.reportCount} times" else "",
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if (r.messageRemoved) "Message removed" else r.body, style = MaterialTheme.typography.bodyLarge)
                                Text("🚩 ${r.reason ?: "No reason given"} — reported by ${r.reporterName}", style = MaterialTheme.typography.bodySmall)
                                if (status == "open") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button({ vm.handle(r, "remove") }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Remove message") }
                                    OutlinedButton({ vm.handle(r, "dismiss") }) { Text("Keep it") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
