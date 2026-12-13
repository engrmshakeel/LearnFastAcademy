package site.learnfastacademy.app.ui.news

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.EduCategory
import site.learnfastacademy.app.domain.model.EduItem
import site.learnfastacademy.app.domain.model.EduPage
import site.learnfastacademy.app.domain.model.EduSource
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.EduReviewRoute
import site.learnfastacademy.app.ui.navigation.EduSourcesRoute
import javax.inject.Inject

/*
 * v2.0 Education updates: headlines from English and Urdu news websites (jobs, admissions, tests, scholarships, results,
 * education policy, tech). Students and teachers see only what an admin approved; tapping opens the source website.
 */

private val LANGS = listOf("" to "All", "en" to "English", "ur" to "اردو")
/** Urdu runs right-to-left; Text with TextDirection.Content follows the language of the text. */
private val contentDir = TextDirection.Content

@HiltViewModel
class EduListViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val category = MutableStateFlow("")
    val lang = MutableStateFlow("")
    val query = MutableStateFlow("")
    private val _items = MutableStateFlow<List<EduItem>>(emptyList())
    val items = _items.asStateFlow()
    private val _cats = MutableStateFlow<List<EduCategory>>(emptyList())
    val categories = _cats.asStateFlow()
    private val _loading = MutableStateFlow(true)
    val loading = _loading.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var page = 1
    var hasMore by mutableStateOf(false); private set

    init { load(reset = true) }

    fun load(reset: Boolean = false) = viewModelScope.launch {
        if (reset) page = 1
        _loading.value = true
        when (val r = safeCall { api.eduNews(category.value.ifBlank { null }, lang.value.ifBlank { null }, query.value.trim().ifBlank { null }, page) }) {
            is Outcome.Success -> { apply(r.value, reset); _error.value = null }
            is Outcome.Failure -> _error.value = r.error.message
        }
        _loading.value = false
    }

    private fun apply(p: EduPage, reset: Boolean) {
        _cats.value = p.categories
        _items.value = if (reset) p.items else _items.value + p.items
        hasMore = p.hasMore
    }

    fun more() { page++; load() }
    fun setCategory(c: String) { category.value = c; load(true) }
    fun setLang(l: String) { lang.value = l; load(true) }
}

@Composable
fun EduList(canReview: Boolean, vm: EduListViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val openLink = site.learnfastacademy.app.ui.browser.rememberLinkOpener() // v2.2: built-in browser
    val items by vm.items.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val cat by vm.category.collectAsStateWithLifecycle()
    val lang by vm.lang.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(q, { vm.query.value = it }, placeholder = { Text("Search jobs, admissions, tests…") }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (q.isNotEmpty()) IconButton({ vm.query.value = ""; vm.load(true) }) { Icon(Icons.Default.Close, "Clear") } },
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { vm.load(true) }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(cat.isEmpty(), { vm.setCategory("") }, label = { Text("All") })
            cats.forEach { c -> FilterChip(cat == c.key, { vm.setCategory(c.key) }, label = { Text(c.label) }) }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LANGS.forEach { (k, l) -> FilterChip(lang == k, { vm.setLang(k) }, label = { Text(l) }) }
        }
        if (loading && items.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.readableWidth()) {
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error); TextButton({ vm.load(true) }) { Text("Try again") } } }
            if (!loading && error == null && items.isEmpty()) item {
                EmptyState(Icons.Default.Public, "No education updates yet",
                    if (cat.isNotEmpty() || lang.isNotEmpty() || q.isNotBlank()) "Try another category, language or search."
                    else "Approved news about jobs, admissions, tests and scholarships will appear here.")
            }
            items(items, key = { it.id }) { i -> EduCard(i) { openLink(i.url, i.title) } }
            if (vm.hasMore) item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FilledTonalButton(vm::more, enabled = !loading) { Text("More") } } }
            if (items.isNotEmpty()) item {
                Text("Headlines from news websites, checked by the academy. Tap one to read the full story without leaving the app.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}



@Composable
private fun EduCard(i: EduItem, modifier: Modifier = Modifier, extra: @Composable ColumnScope.() -> Unit = {}, onClick: () -> Unit) {
    OutlinedCard(modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            i.imageUrl?.let { AsyncImage(it, null, Modifier.size(84.dp, 64.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (i.isPinned) Text("📌")
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(6.dp)) {
                        Text(i.categoryLabel, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Text(listOfNotNull(i.sourceName, Dates.day(i.publishedAt ?: i.createdAt)).joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(i.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall.copy(textDirection = contentDir), modifier = Modifier.fillMaxWidth())
                i.summary?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(textDirection = contentDir), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                }
                extra()
            }
        }
    }
}

// ============================================================ admin: review queue (review is mandatory)
@HiltViewModel
class EduReviewViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val status = MutableStateFlow("pending")
    val queue = Loader(viewModelScope) { safeCall { api.eduQueue(status.value) } }
    val picked = mutableStateMapOf<Long, Boolean>()
    val categoryOf = mutableStateMapOf<Long, String>()
    var fetching by mutableStateOf(false); private set

    fun setStatus(s: String) { status.value = s; picked.clear(); categoryOf.clear(); queue.refresh() }

    fun decide(approve: List<Long>, reject: List<Long>) {
        if (approve.isEmpty() && reject.isEmpty()) return say("Select items first.")
        act(null, { safeCall { api.eduDecide(buildJsonObject {
            put("approve", JsonArray(approve.map(::JsonPrimitive))); put("reject", JsonArray(reject.map(::JsonPrimitive)))
            put("categories", buildJsonObject { (approve + reject).forEach { id -> categoryOf[id]?.let { put(id.toString(), it) } } })
        }) } }) {
            say("${it.approved} approved, ${it.rejected} rejected" + if (it.approved > 0) " — everyone sees an in-app notification" else "")
            picked.clear(); queue.refresh()
        }
    }

    /** v2.3: delete every approved (or rejected) item; the server needs the typed word DELETE. */
    fun clearAll(status: String, confirm: String, includePinned: Boolean, done: () -> Unit) = act(null, {
        safeCall { api.eduClear(buildJsonObject { put("status", status); put("confirm", confirm.trim()); put("include_pinned", includePinned) }) }
    }) { say("${it.deleted} ${it.status} item(s) deleted"); picked.clear(); queue.refresh(); done() }

    fun pin(i: EduItem) = act(if (i.isPinned) "Unpinned" else "Pinned to the top", { safeCall { api.eduUpdate(i.id, buildJsonObject { put("is_pinned", !i.isPinned) }) } }) { queue.refresh() }

    fun fetchNow() {
        fetching = true
        viewModelScope.launch {
            when (val r = safeCall { api.eduFetch(buildJsonObject { }) }) {
                is Outcome.Success -> say("${r.value.new} new item(s) from ${r.value.sources} source(s)" + if (r.value.errors.isNotEmpty()) " · ${r.value.errors.size} had a problem" else "")
                is Outcome.Failure -> say(r.error.message)
            }
            fetching = false; queue.refresh()
        }
    }
}

@Composable
fun EduReviewScreen(nav: NavHostController, vm: EduReviewViewModel = hiltViewModel()) {
    val s by vm.queue.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val ctx = LocalContext.current
    val openLink = site.learnfastacademy.app.ui.browser.rememberLinkOpener() // v2.2: built-in browser
    var clearing by remember { mutableStateOf<String?>(null) } // v2.3 "approved" / "rejected"
    clearing?.let { st -> s.data?.let { q -> ClearAllDialog(st, q.counts, onDismiss = { clearing = null }) { word, pinned -> vm.clearAll(st, word, pinned) { clearing = null } } } }
    Scaffold(topBar = { AppTopBar("Review education updates", "Only approved items are shown to everyone", onBack = { nav.popBackStack() }) {
        IconButton({ nav.navigate(EduSourcesRoute) }) { Icon(Icons.Default.Tune, "Sources") }
    } }, snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            val sel = vm.picked.filterValues { it }.keys.toList()
            if (status == "pending" && sel.isNotEmpty()) Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${sel.size} selected", Modifier.weight(1f))
                    OutlinedButton({ vm.decide(emptyList(), sel) }) { Text("Reject") }
                    Button({ vm.decide(sel, emptyList()) }) { Text("Approve") }
                }
            }
        }) { pad ->
        Column(Modifier.padding(pad)) {
            val counts = s.data?.counts
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("pending" to "Waiting (${counts?.pending ?: 0})", "approved" to "Approved (${counts?.approved ?: 0})", "rejected" to "Rejected (${counts?.rejected ?: 0})")
                    .forEach { (k, l) -> FilterChip(status == k, { vm.setStatus(k) }, label = { Text(l) }) }
            }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val list = s.data?.items.orEmpty()
                if (status == "pending" && list.isNotEmpty()) {
                    val all = list.all { vm.picked[it.id] == true }
                    TextButton({ list.forEach { vm.picked[it.id] = !all } }) { Text(if (all) "Clear selection" else "Select all") }
                }
                Spacer(Modifier.weight(1f))
                FilledTonalButton(vm::fetchNow, enabled = !vm.fetching) {
                    if (vm.fetching) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(6.dp)); Text("Check now")
                }
            }
            s.data?.let { q ->
                val n = if (status == "approved") q.counts.approved else q.counts.rejected
                Text(autoLine(q.autoCheckMinutes, q.lastCheckAt) + when (status) {
                    "approved" -> " · " + keepLine(q.keepApprovedDays)
                    "rejected" -> " · Rejected items are deleted automatically after 30 days."
                    else -> ""
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                if (status != "pending" && n > 0) TextButton({ clearing = status }, Modifier.padding(horizontal = 8.dp)) {
                    Icon(Icons.Default.DeleteSweep, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(6.dp))
                    Text("Delete all $status ($n)…", color = MaterialTheme.colorScheme.error)
                }
            }
            StateContent(s, vm.queue::refresh, isEmpty = { it.items.isEmpty() }, emptyIcon = Icons.Default.FactCheck,
                emptyTitle = if (status == "pending") "Nothing waiting" else "Nothing here",
                emptyMessage = if (status == "pending") "New headlines are collected automatically every ${s.data?.autoCheckMinutes ?: 30} minutes. Tap Check now to look straight away." else null) { q ->
                LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(q.items, key = { it.id }) { i ->
                        EduCard(i.copy(categoryLabel = q.categories.firstOrNull { it.key == (vm.categoryOf[i.id] ?: i.category) }?.label ?: i.categoryLabel), extra = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                when (status) {
                                    "pending" -> {
                                        Checkbox(vm.picked[i.id] == true, { vm.picked[i.id] = it })
                                        CategoryMenu(q.categories, vm.categoryOf[i.id] ?: i.category) { vm.categoryOf[i.id] = it }
                                        Spacer(Modifier.weight(1f))
                                        IconButton({ vm.decide(emptyList(), listOf(i.id)) }) { Icon(Icons.Default.Close, "Reject", tint = MaterialTheme.colorScheme.error) }
                                        IconButton({ vm.decide(listOf(i.id), emptyList()) }) { Icon(Icons.Default.Check, "Approve", tint = MaterialTheme.colorScheme.primary) }
                                    }
                                    "approved" -> {
                                        TextButton({ vm.pin(i) }) { Text(if (i.isPinned) "Unpin" else "📌 Pin") }
                                        TextButton({ vm.decide(emptyList(), listOf(i.id)) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                                    }
                                    else -> TextButton({ vm.decide(listOf(i.id), emptyList()) }) { Text("Approve after all") }
                                }
                            }
                        }) { openLink(i.url, i.title) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryMenu(categories: List<EduCategory>, current: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip({ open = true }, label = { Text(categories.firstOrNull { it.key == current }?.label ?: current) }, trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
        DropdownMenu(open, { open = false }) { categories.forEach { c -> DropdownMenuItem(text = { Text(c.label) }, onClick = { open = false; onPick(c.key) }) } }
    }
}

// ============================================================ admin: sources and blocked words
@HiltViewModel
class EduSourcesViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val data = Loader(viewModelScope) { safeCall { api.eduSources() } }
    fun toggle(s: EduSource) = act(if (s.isActive) "Switched off" else "Switched on", { safeCall { api.eduUpdateSource(s.id, buildJsonObject { put("is_active", !s.isActive) }) } }) { data.refresh() }
    fun delete(s: EduSource) = act("Source deleted", { safeCall { api.eduDeleteSource(s.id) } }) { data.refresh() }
    fun saveKeep(days: Int) = act(null, { safeCall { api.eduSaveSettings(buildJsonObject { put("keep_approved_days", days) }) } }) {
        say("Saved · " + keepLine(it.keepApprovedDays) + if (it.removed > 0) " · ${it.removed} older item(s) deleted now" else ""); data.refresh()
    }
    fun saveBlocked(words: String) = act("Blocked words saved", { safeCall { api.eduSaveSettings(buildJsonObject { put("blocked_words", words) }) } }) { data.refresh() }
    fun add(name: String, search: String, url: String, lang: String, category: String, eduOnly: Boolean, done: () -> Unit) = act(null, {
        safeCall { api.eduAddSource(buildJsonObject {
            put("name", name.trim()); put("lang", lang); put("category", category); put("education_only", eduOnly)
            if (search.isNotBlank()) put("google_query", search.trim()) else put("url", url.trim())
        }) } }) { say("Source added · ${it.new} new item(s) waiting for review"); data.refresh(); done() }
}

@Composable
fun EduSourcesScreen(nav: NavHostController, vm: EduSourcesViewModel = hiltViewModel()) {
    val s by vm.data.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<EduSource?>(null) }
    Scaffold(topBar = { AppTopBar("News sources", "English and Urdu, read every 30 minutes", onBack = { nav.popBackStack() }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add source") }) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.data::refresh, Modifier.padding(pad), isEmpty = { false }) { d ->
            var blocked by remember(d.blockedWords) { mutableStateOf(d.blockedWords) }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                items(d.sources, key = { it.id }) { src ->
                    ListItem(
                        leadingContent = { Text(if (src.lang == "ur") "اردو" else "EN", fontWeight = FontWeight.Bold, color = if (src.lastStatus?.startsWith("error") == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(src.name, style = LocalTextStyle.current.copy(textDirection = contentDir)) },
                        supportingContent = {
                            Text(listOfNotNull(if (src.isGoogle) "Google News search" else "News feed",
                                d.categories.firstOrNull { it.key == src.category }?.label ?: "Automatic category",
                                "education stories only".takeIf { src.educationOnly }, "${src.pending} waiting".takeIf { src.pending > 0 },
                                src.lastFetchedAt?.let { "last read ${Dates.day(it)}: ${src.lastStatus.orEmpty()}" } ?: "not read yet").joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall)
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(src.isActive, { vm.toggle(src) })
                                IconButton({ deleting = src }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = MaterialTheme.colorScheme.error) }
                            }
                        })
                }
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Blocked words", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(blocked, { blocked = it }, label = { Text("Never collect headlines with these words") }, placeholder = { Text("e.g. betting, casino") },
                            supportingText = { Text("Separate with commas. English or Urdu.") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                        FilledTonalButton({ vm.saveBlocked(blocked) }, enabled = blocked != d.blockedWords) { Text("Save") }
                    }
                }
                item { // v2.3
                    var keep by remember(d.keepApprovedDays) { mutableIntStateOf(d.keepApprovedDays) }
                    var open by remember { mutableStateOf(false) }
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Automatic clean-up", style = MaterialTheme.typography.titleSmall)
                        Text(autoLine(d.autoCheckMinutes, d.lastCheckAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Delete approved updates after", style = MaterialTheme.typography.bodyMedium)
                        Box {
                            OutlinedButton({ open = true }) { Text(keepLabel(keep)); Icon(Icons.Default.ArrowDropDown, null) }
                            DropdownMenu(open, { open = false }) {
                                d.keepChoices.forEach { k -> DropdownMenuItem({ Text(keepLabel(k)) }, onClick = { keep = k; open = false }) }
                            }
                        }
                        Text("Counted from the day an item was approved. Pinned items always stay. Waiting and rejected items are deleted after 30 days.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FilledTonalButton({ vm.saveKeep(keep) }, enabled = keep != d.keepApprovedDays) { Text("Save") }
                    }
                }
            }
            if (adding) AddSourceDialog(d.categories, onDismiss = { adding = false }) { n, q, u, l, c, e -> vm.add(n, q, u, l, c, e) { adding = false } }
        }
    }
    deleting?.let { src ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete \"${src.name}\"?") }, text = { Text("Its waiting items are removed. Items already approved stay.") },
            confirmButton = { Button({ vm.delete(src); deleting = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun AddSourceDialog(categories: List<EduCategory>, onDismiss: () -> Unit, onAdd: (String, String, String, String, String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf("en") }
    var cat by remember { mutableStateOf("auto") }
    var eduOnly by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add a news source") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(search, { search = it }, label = { Text("Google News search words") }, placeholder = { Text("e.g. PPSC lecturer jobs") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("…or paste a news feed (RSS) address:", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(url, { url = it }, label = { Text("Feed address") }, placeholder = { Text("https://example.com/feed") }, singleLine = true, enabled = search.isBlank(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("en" to "English", "ur" to "اردو").forEach { (k, l) -> FilterChip(lang == k, { lang = k }, label = { Text(l) }) } }
                Text("Category", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(cat == "auto", { cat = "auto" }, label = { Text("Automatic") })
                    categories.forEach { c -> FilterChip(cat == c.key, { cat = c.key }, label = { Text(c.label) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(eduOnly, { eduOnly = it }); Text("Only education stories (for general newspapers)") }
                Text("The feed is read once now to check it works. New headlines wait for review.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button({ onAdd(name, search, url, lang, cat, eduOnly) }, enabled = name.trim().length >= 2 && (search.isNotBlank() || url.startsWith("http"))) { Text("Check & add") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}


// ============================================================ v2.1 Home carousel (one headline at a time)
@HiltViewModel
class EduCarouselViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val items = Loader(viewModelScope) { safeCall { api.eduNews(limit = 10).items } }
}

/**
 * Approved Education updates on Home: one headline fills the width, slides to the next every 6 seconds, can be swiped,
 * stops while touched and never moves on its own when the phone asks for reduced motion (animations off). Neutral style,
 * clearly different from the highlighted Academy News card above it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun EduHomeCarousel(onSeeAll: () -> Unit, modifier: Modifier = Modifier, vm: EduCarouselViewModel = hiltViewModel(key = "home-edu")) {
    val s by vm.items.state.collectAsStateWithLifecycle()
    val list = s.data.orEmpty()
    if (list.isEmpty()) return
    val ctx = LocalContext.current
    val openLink = site.learnfastacademy.app.ui.browser.rememberLinkOpener() // v2.2: built-in browser
    val pager = androidx.compose.foundation.pager.rememberPagerState { list.size }
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(list.size, still, dragged) {
        if (still || list.size < 2 || dragged) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(6_000)
            pager.animateScrollToPage((pager.currentPage + 1) % list.size)
        }
    }
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🗞 Education updates", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onSeeAll, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("See all ›") }
            }
            androidx.compose.foundation.pager.HorizontalPager(pager, pageSpacing = 12.dp) { k ->
                val i = list[k]
                Row(Modifier.fillMaxWidth().clickable { openLink(i.url, i.title) }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    i.imageUrl?.let { AsyncImage(it, null, Modifier.size(88.dp, 66.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(listOfNotNull(i.categoryLabel, i.sourceName).joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(i.title, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall.copy(textDirection = contentDir), modifier = Modifier.fillMaxWidth())
                        Text("Tap to read the full story", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (list.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                repeat(list.size) { k ->
                    val on = k == pager.currentPage
                    Box(Modifier.padding(horizontal = 2.dp).size(if (on) 14.dp else 6.dp, 6.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
        }
    }
}


// ============================================================ v2.3 automatic collection and clean-up
private fun autoLine(minutes: Int, last: String?) =
    "Checked automatically every $minutes minutes" + (last?.let { " · last check ${Dates.day(it)}" } ?: "")

private fun keepLabel(d: Int) = when (d) { 0 -> "Keep them (never delete)"; 7 -> "7 days (1 week)"; 365 -> "365 days (1 year)"; else -> "$d days" }

private fun keepLine(d: Int) = if (d == 0) "Approved updates are kept until you delete them"
    else "Approved updates are deleted automatically $d days after approval (pinned ones stay)"

/** Typed confirmation for "Delete all approved / rejected" (owner's rule: destructive actions need a typed word). */
@Composable
private fun ClearAllDialog(status: String, counts: site.learnfastacademy.app.domain.model.EduCounts, onDismiss: () -> Unit, onConfirm: (word: String, includePinned: Boolean) -> Unit) {
    var word by remember { mutableStateOf("") }
    var pinned by remember { mutableStateOf(false) }
    val pinnedCount = if (status == "approved") counts.approvedPinned else 0
    val n = if (status == "approved") counts.approved - (if (pinned) 0 else pinnedCount) else counts.rejected
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Delete all $status updates?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This removes $n $status item(s)" + (if (status == "approved") " from News for everyone" else "") +
                    ". It cannot be undone. The same headlines will not be collected again.")
                if (pinnedCount > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(pinned, { pinned = it }); Text("Also delete the $pinnedCount pinned item(s)")
                }
                OutlinedTextField(word, { word = it }, label = { Text("Type DELETE to confirm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button({ onConfirm(word, pinned) }, enabled = word.trim() == "DELETE",
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
