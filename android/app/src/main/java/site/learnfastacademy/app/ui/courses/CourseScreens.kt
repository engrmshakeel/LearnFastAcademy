package site.learnfastacademy.app.ui.courses

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.repository.CourseExtras
import site.learnfastacademy.app.data.repository.CourseRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.CourseRoute
import site.learnfastacademy.app.ui.navigation.EnrollmentsRoute
import site.learnfastacademy.app.ui.navigation.MainRoute
import site.learnfastacademy.app.ui.theme.LfaColors
import site.learnfastacademy.app.ui.theme.LfaGradients
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject
import site.learnfastacademy.app.data.repository.PaymentInput
import site.learnfastacademy.app.ui.payment.Chip
import site.learnfastacademy.app.ui.payment.PaymentFields
import site.learnfastacademy.app.ui.payment.ProofReview
import site.learnfastacademy.app.ui.payment.rememberPaymentForm

// ============================================================ helpers
fun rupees(v: Double?): String = if (v == null || v <= 0.0) "Free" else "Rs " + NumberFormat.getIntegerInstance(Locale.US).format(v.toLong())
private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
private val GRADS = listOf(LfaGradients.Royal, LfaGradients.Ocean, LfaGradients.Grape, LfaGradients.Sunset, LfaGradients.Mint, LfaGradients.Rose)
private fun grad(id: Long) = GRADS[(id % GRADS.size).toInt()]

private fun statusLabel(s: String?): Pair<String, Color>? = when (s) {
    "pending" -> "Waiting for approval" to LfaColors.Warning
    "active" -> "Enrolled" to LfaColors.Success
    "rejected" -> "Not approved" to LfaColors.Danger
    "expired" -> "Access ended" to Color.Gray
    else -> null
}

@Composable
private fun Pill(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.15f), contentColor = color, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

// ============================================================ view models
@HiltViewModel
class CoursesViewModel @Inject constructor(private val repo: CourseRepository) : ActionViewModel() {
    val courses = Loader(viewModelScope) { repo.list() }
    val lists = MutableStateFlow<site.learnfastacademy.app.domain.model.Lookups?>(null)
    init { viewModelScope.launch { lists.value = repo.lookups() } }
    fun save(id: Long?, name: String, price: Double, grade: String?, days: Int?, desc: String?, published: Boolean, extras: CourseExtras?, after: (Course) -> Unit) =
        act(if (id == null) "Course created — now add its lessons" else "Saved", { repo.save(id, name, price, grade, days, desc, published, null, extras) }) { courses.refresh(); after(it) }
}

@HiltViewModel
class CourseViewModel @Inject constructor(handle: SavedStateHandle, private val repo: CourseRepository) : ActionViewModel() {
    val id = handle.toRoute<CourseRoute>().courseId
    val course = Loader(viewModelScope) { repo.get(id) }
    val students = Loader(viewModelScope) { repo.enrollments(null, id) }
    val deleted = MutableStateFlow(false)
    val lists = MutableStateFlow<site.learnfastacademy.app.domain.model.Lookups?>(null)
    init { viewModelScope.launch { lists.value = repo.lookups() } }

    fun enroll(p: PaymentInput, done: () -> Unit = {}) =
        act(null, { repo.enroll(id, p) }) { course.set(it); say(when {
            it.hasAccess -> "Enrolled — enjoy the course!"
            p.freeRequest -> "Request sent. The admin will decide on free access."
            else -> "Thanks! The admin checks your payment screenshot and unlocks the course."
        }); done() }
    fun cancelRequest() = act("Request cancelled", { repo.cancelRequest(id) }) { course.set(it) }

    // ---- v2.5 Google Play Billing (Play edition only; the website edition never shows these)
    val playPrice = MutableStateFlow<String?>(null)
    var buying by mutableStateOf(false); private set
    fun loadPlayPrice(ctx: android.content.Context, productId: String) = viewModelScope.launch {
        playPrice.value = site.learnfastacademy.app.billing.StoreBilling.price(ctx, productId)
    }
    fun buyOnPlay(activity: android.app.Activity, c: Course) {
        val pid = c.playProductId ?: return
        if (buying) return
        buying = true
        viewModelScope.launch {
            when (val r = site.learnfastacademy.app.billing.StoreBilling.buy(activity, pid, c.playAccountTag)) {
                is site.learnfastacademy.app.billing.BuyResult.Purchased -> report(r.productId, r.token)
                site.learnfastacademy.app.billing.BuyResult.Pending -> say("Your payment is waiting to be completed. The course opens as soon as Google Play confirms it.")
                site.learnfastacademy.app.billing.BuyResult.Cancelled -> Unit
                site.learnfastacademy.app.billing.BuyResult.Unavailable -> say("Google Play purchases are not available in this version of the app.")
                is site.learnfastacademy.app.billing.BuyResult.Failed -> say(r.message)
            }
            buying = false
        }
    }
    /** Purchases Google holds that our server has not confirmed yet (e.g. the phone went offline after paying). */
    fun reportUnfinished(ctx: android.content.Context) = viewModelScope.launch {
        site.learnfastacademy.app.billing.StoreBilling.unfinished(ctx).forEach { report(it.productId, it.token, quiet = true) }
    }
    private suspend fun report(productId: String, token: String, quiet: Boolean = false) {
        when (val r = repo.playPurchase(productId, token)) {
            is site.learnfastacademy.app.core.network.Outcome.Success -> {
                r.value.course?.takeIf { it.id == id }?.let { course.set(it) } ?: course.refresh()
                if (!quiet || r.value.granted) say(if (r.value.granted) "Payment confirmed — enjoy the course!" else r.value.message ?: "Payment received.")
            }
            is site.learnfastacademy.app.core.network.Outcome.Failure -> if (!quiet) say(r.error.message + " If you were charged, reopen this course later — the app checks again automatically.")
        }
    }
    fun setPublished(on: Boolean) = act(if (on) "Published — students can see it now" else "Hidden from students", { repo.setPublished(id, on) }) { course.refresh() }
    fun save(name: String, price: Double, grade: String?, days: Int?, desc: String?, published: Boolean, archived: Boolean, extras: CourseExtras?) =
        act("Saved", { repo.save(id, name, price, grade, days, desc, published, archived, extras) }) { course.refresh() }
    fun delete() = act("Course deleted", { repo.delete(id) }) { deleted.value = true }
    fun approve(e: Enrollment, days: Int?) = act("${e.studentName} enrolled", { repo.approve(e.id, days) }) { students.refresh(); course.refresh() }
    fun reject(e: Enrollment, note: String?) = act("Request rejected", { repo.reject(e.id, note) }) { students.refresh(); course.refresh() }
    fun revoke(e: Enrollment) = act("Access removed", { repo.revoke(e.id) }) { students.refresh(); course.refresh() }
}

@HiltViewModel
class EnrollmentsViewModel @Inject constructor(private val repo: CourseRepository, private val classes: site.learnfastacademy.app.data.repository.ClassRepository) : ActionViewModel() {
    val status = MutableStateFlow<String?>("pending")
    val kind = MutableStateFlow<String?>(null)
    val requester = MutableStateFlow<String?>(null)   // v1.5: student | teacher
    val list = Loader(viewModelScope) { repo.enrollments(status.value, kind = kind.value, requester = requester.value) }
    fun setRequester(r: String?) { requester.value = r; list.refresh() }
    fun setStatus(s: String?) { status.value = s; list.refresh() }
    fun setKind(k: String?) { kind.value = k; list.refresh() }
    suspend fun loadClass(id: Long) = classes.get(id)
    fun approveClass(e: Enrollment, teachers: Map<Long, Long?>) = act("${e.studentName} added to the class", { repo.approve(e.id, null, teachers) }) { list.refresh() }
    fun approve(e: Enrollment, days: Int?) = act("${e.studentName} enrolled", { repo.approve(e.id, days) }) { list.refresh() }
    fun reject(e: Enrollment, note: String?) = act("Request rejected", { repo.reject(e.id, note) }) { list.refresh() }
    fun revoke(e: Enrollment) = act("Access removed", { repo.revoke(e.id) }) { list.refresh() }
}

// ============================================================ catalog
/** Paid courses. Students: catalog and "My courses". Teachers: every course. Admins also create courses. */
@Composable
fun CoursesScreen(user: User, nav: NavHostController, initialKind: String = "skills" /* v2.4: Freelancing first */, vm: CoursesViewModel = hiltViewModel()) {
    val s by vm.courses.state.collectAsStateWithLifecycle()
    // v1.7: one Paid Courses section — All / Academic / Freelancing & Skills (courses with a professional category)
    var kind by rememberSaveable { mutableStateOf(initialKind) }
    var cat by rememberSaveable { mutableStateOf<Long?>(null) }
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var editing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { AppTopBar("Freelancing Courses", if (user.isTeacher) "Videos, books & tests for enrolled students" else "Enrol and learn at your own pace",
            onBack = { nav.popBackStack() }) { if (user.admin) IconButton({ nav.navigate(EnrollmentsRoute) }) { Icon(Icons.Default.ReceiptLong, "Enrolments", tint = Color.White) } } },
        floatingActionButton = { if (user.admin && user.can("courses.manage")) ExtendedFloatingActionButton(onClick = { editing = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New course") }) },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (user.isTeacher && user.settings?.coursesEnabled == false) Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Text("Courses are turned off for students in the access rules. Students cannot see the catalog.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
            val list: @Composable (Boolean) -> Unit = { mine ->
                StateContent(s, vm.courses::refresh, isEmpty = { l -> l.none { !mine || it.myStatus in listOf("active", "pending", "expired") } },
                    emptyIcon = Icons.Default.School, emptyTitle = if (mine) "You have not enrolled yet" else "No courses yet",
                    emptyMessage = when {
                        user.admin -> "Create a course, add its videos and notes, then publish it. Students pay and you approve their enrolment."
                        user.isTeacher -> "The admin creates paid courses. You can add videos and notes to them like any batch."
                        mine -> "Open a course from All courses and tap Enrol."
                        else -> "New courses will appear here."
                    }) { all ->
                    val base = if (mine) all.filter { it.myStatus in listOf("active", "pending", "expired") } else all
                    val shown = when (kind) {
                        "skills" -> base.filter { it.categoryId != null && (cat == null || it.categoryId == cat) }
                        "academic" -> base.filter { it.categoryId == null }
                        else -> base
                    }
                    val cats = all.filter { it.categoryId != null }.distinctBy { it.categoryId }.map { it.categoryId!! to (it.categoryName ?: "") }
                    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("skills" to "Freelancing", "academic" to "Academic", "all" to "All courses")) { (k, l) ->
                                    FilterChip(kind == k, { kind = k; cat = null }, label = { Text(l) })
                                }
                            }
                        }
                        if (kind == "skills" && cats.isNotEmpty()) item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item { FilterChip(cat == null, { cat = null }, label = { Text("All skills") }) }
                                items(cats, key = { it.first }) { (id, n) -> FilterChip(cat == id, { cat = id }, label = { Text(n) }) }
                            }
                        }
                        if (shown.isEmpty()) item {
                            Text(if (kind == "skills") "Freelancing and professional skill courses will appear here." else "No courses here yet.",
                                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        itemsIndexed(shown, key = { _, c -> c.id }) { i, c -> CourseCard(c, user, i) { nav.navigate(CourseRoute(c.id)) } }
                    }
                }
            }
            if (user.isTeacher) list(false)
            else LfaTabs(listOf(TabSpec("All courses", Icons.Default.School), TabSpec("My courses", Icons.Default.Bookmarks))) { p -> list(p == 1) }
        }
    }
    val lists by vm.lists.collectAsStateWithLifecycle()
    if (editing) CourseEditorDialog(null, lists, onDismiss = { editing = false }, onDelete = null) { name, price, grade, days, desc, pub, _, extras ->
        editing = false
        vm.save(null, name, price, grade, days, desc, pub, extras) { nav.navigate(CourseRoute(it.id)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CourseCard(c: Course, user: User, index: Int, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.readableWidth().padding(horizontal = 16.dp, vertical = 6.dp).enterAnimation(index)) {
        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(grad(c.id))).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.School, null, tint = Color.White, modifier = Modifier.size(30.dp))
            Spacer(Modifier.weight(1f))
            Surface(color = Color.White.copy(alpha = 0.2f), contentColor = Color.White, shape = MaterialTheme.shapes.extraLarge) {
                Text(rupees(c.price), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (user.isTeacher) Pill(if (c.isArchived) "Archived" else if (c.isPublished) "Published" else "Draft", if (c.isPublished && !c.isArchived) LfaColors.Success else Color.Gray)
                else statusLabel(c.myStatus)?.let { (l, col) -> Pill(l, col) }
            }
            Text(listOfNotNull(c.grade?.let { "Class $it" }, c.teacherName, c.durationText, c.accessLabel).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (c.categoryName ?: c.courseTypeName)?.let { Text("💼 $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
            Text(listOfNotNull(plural(c.videoCount, "video"), plural(c.materialCount, "book or note", "books & notes"), c.testCount.takeIf { it > 0 }?.let { plural(it, "test") }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall)
            if (user.isTeacher) Text(buildString {
                append(plural(c.studentCount ?: 0, "student")); append(" enrolled")
                if ((c.pendingCount ?: 0) > 0) append(" · ${c.pendingCount} waiting")
            }, style = MaterialTheme.typography.bodySmall, color = if ((c.pendingCount ?: 0) > 0) LfaColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant)
            else if (c.myStatus == "active" && c.myExpiresAt != null) Text("Access until ${Dates.pretty(c.myExpiresAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ============================================================ course page
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CourseScreen(app: AppViewModel, user: User, nav: NavHostController, vm: CourseViewModel = hiltViewModel()) {
    val s by vm.course.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val deleted by vm.deleted.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    LaunchedEffect(deleted) { if (deleted) nav.popBackStack() }
    var enrolling by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }

    // v2.5 Play edition: Google's price for this course, and any paid purchase the server has not confirmed yet
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val play = site.learnfastacademy.app.billing.StoreBilling.AVAILABLE
    val playPrice by vm.playPrice.collectAsStateWithLifecycle()
    LaunchedEffect(s.data?.playProductId) { if (play) s.data?.playProductId?.let { vm.loadPlayPrice(ctx, it) } }
    LaunchedEffect(Unit) { if (play && !user.admin) vm.reportUnfinished(ctx) }
    fun buy(c: Course) { (ctx.findActivity())?.let { vm.buyOnPlay(it, c) } }

    fun openCourse(c: Course) {
        app.loadBatches(); app.selectBatch(c.id); app.openTab(1) // Library (students) / Content (teachers)
        nav.popBackStack(MainRoute, inclusive = false)
    }

    Scaffold(
        topBar = { AppTopBar(s.data?.name ?: "Course", s.data?.let { c -> listOfNotNull(c.grade?.let { "Class $it" }, c.teacherName).joinToString(" · ") }, onBack = { nav.popBackStack() }) {
            if (user.admin && user.can("courses.manage") && s.data != null) IconButton({ editing = true }) { Icon(Icons.Default.Edit, "Edit course", tint = Color.White) }
        } },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        StateContent(s, vm.course::refresh, Modifier.padding(pad)) { c ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                ElevatedCard(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth().background(Brush.linearGradient(grad(c.id))).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.School, null, tint = Color.White, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(rupees(c.price), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                            Text(c.accessLabel, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listOfNotNull(plural(c.lessonCount, "lesson"), plural(c.videoCount, "video"), plural(c.materialCount, "book or note", "books & notes"),
                            c.testCount.takeIf { it > 0 }?.let { plural(it, "test") }).joinToString(" · "), style = MaterialTheme.typography.labelLarge)
                        c.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                user.admin || c.canEdit -> {
                                    if (user.admin && user.can("courses.manage")) OutlinedButton({ vm.setPublished(!c.isPublished) }) { Text(if (c.isPublished) "Unpublish" else "Publish") }
                                    Button({ openCourse(c) }) { Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add lessons") }
                                }
                                c.hasAccess -> {
                                    if (c.myExpiresAt != null && !play) OutlinedButton({ enrolling = true }) { Text("Renew") }
                                    if (c.myExpiresAt != null && play && c.playProductId != null) OutlinedButton({ buy(c) }, enabled = !vm.buying) { Text("Renew on Google Play") }
                                    Button({ openCourse(c) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Open course") }
                                }
                                c.myStatus == "pending" -> {
                                    TextButton({ confirmCancel = true }) { Text("Cancel request") }
                                    if (!play) FilledTonalButton({ enrolling = true }) { Text("Update payment") }
                                }
                                // v2.5 Play edition: paid courses are bought with Google Play only (Play's payment rules)
                                play && !c.isFree -> if (c.playProductId != null) Button({ buy(c) }, enabled = !vm.buying) {
                                    if (vm.buying) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White) else Icon(Icons.Default.ShoppingCart, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp)); Text("Buy with Google Play" + (playPrice?.let { " · $it" } ?: ""))
                                } else Text("This course can't be bought in this app yet. Please contact the academy.", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                else -> Button({ if (c.isFree) vm.enroll(PaymentInput()) else enrolling = true }) {
                                    Text(when { c.isFree -> "Enrol for free"; user.isTeacher -> "Get access · ${rupees(c.price)}"; else -> "Enrol · ${rupees(c.price)}" })
                                }
                            }
                        }
                    }
                }
                if (!user.admin && !c.canEdit) StudentBanner(c)
                if (user.isTeacher && !user.admin && !c.canEdit && !c.hasAccess) Text(if (play) "You can see this course's outline. To open its lessons, buy it with Google Play." else "You can see this course's outline. To open its lessons, pay the fee or ask the admin for free access.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                SectionHeader("What you will learn")
                val outline = c.outline.orEmpty()
                if (outline.isEmpty()) Text(if (user.admin || c.canEdit) "No lessons yet. Tap Add lessons to create subjects and chapters, then upload videos and notes." else "Lessons are being added. Check back soon.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                outline.forEachIndexed { i, sub ->
                    SectionCard(index = i) {
                        ListItem(headlineContent = { Text(sub.name, fontWeight = FontWeight.SemiBold) }, supportingContent = { Text(plural(sub.chapters.size, "chapter")) },
                            leadingContent = { IconBubble(Icons.Default.MenuBook, LfaGradients.Royal, size = 36.dp, iconSize = 18.dp) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                        sub.chapters.forEachIndexed { n, ch -> ChapterRow(n + 1, ch, c.hasAccess) }
                    }
                }
                if (user.admin) AdminStudents(vm)
            }
        }
    }
    val c = s.data
    if (enrolling && c != null) EnrolDialog(c, teacher = user.isTeacher, onDismiss = { enrolling = false }) { p -> vm.enroll(p) { enrolling = false } }
    val lists by vm.lists.collectAsStateWithLifecycle()
    if (editing && c != null) CourseEditorDialog(c, lists, onDismiss = { editing = false }, onDelete = { editing = false; vm.delete() }) { name, price, grade, days, desc, pub, arch, extras ->
        editing = false; vm.save(name, price, grade, days, desc, pub, arch, extras)
    }
    if (confirmCancel) ConfirmDialog("Cancel your request?", "You can enrol again any time.", "Cancel request",
        onConfirm = { confirmCancel = false; vm.cancelRequest() }, onDismiss = { confirmCancel = false })
}

@Composable
private fun StudentBanner(c: Course) {
    val (text, color) = when (c.myStatus) {
        "pending" -> (if (c.myRequest?.freeRequest == true) "You asked for free access. The course opens if the admin agrees."
            else "We received your payment screenshot${c.myRequest?.txnRef?.let { " (ref $it)" } ?: ""}. The course unlocks as soon as the admin confirms your payment.") to LfaColors.Warning
        "rejected" -> "Your enrolment was not approved${c.myRequest?.adminNote?.let { ": $it" } ?: "."} You can send your payment details again." to LfaColors.Danger
        "expired" -> "Your access to this course has ended. Renew to open the lessons again." to LfaColors.Danger
        "active" -> (c.myExpiresAt?.let { "You are enrolled. Access until ${Dates.pretty(it)}." } ?: "You are enrolled with lifetime access.") to LfaColors.Success
        else -> return
    }
    Surface(color = color.copy(alpha = 0.12f), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun ChapterRow(n: Int, ch: CourseChapter, unlocked: Boolean) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.animateContentSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$n", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(28.dp))
            Text(ch.title, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (ch.videos.isNotEmpty()) { Icon(Icons.Default.PlayCircle, null, Modifier.size(16.dp)); Text(" ${ch.videos.size}  ", style = MaterialTheme.typography.labelMedium) }
            if (ch.materials.isNotEmpty()) { Icon(Icons.Default.Description, null, Modifier.size(16.dp)); Text(" ${ch.materials.size}", style = MaterialTheme.typography.labelMedium) }
            if (!unlocked) Icon(Icons.Default.Lock, "Locked", Modifier.padding(start = 8.dp).size(16.dp), tint = LfaColors.Warning)
        }
        if (open) Column(Modifier.padding(start = 28.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ch.videos.forEach { Text("▶  $it", style = MaterialTheme.typography.bodySmall) }
            ch.materials.forEach { Text("📄  $it", style = MaterialTheme.typography.bodySmall) }
            if (ch.videos.isEmpty() && ch.materials.isEmpty()) Text("Lessons coming soon", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AdminStudents(vm: CourseViewModel) {
    val s by vm.students.state.collectAsStateWithLifecycle()
    SectionHeader("Students")
    val list = s.data
    if (list == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); return }
    // One row per student: their latest request (pending first, then enrolled). Full history: Enrolments screen.
    val latest = list.distinctBy { it.studentId }.sortedBy { when (it.status) { "pending" -> 0; "active" -> 1; else -> 2 } }
    if (latest.isEmpty()) Text("No students yet. Enrol students who paid in person from the website admin panel.", style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    latest.forEachIndexed { i, e -> EnrollmentCard(e, i, showCourse = false, onApprove = vm::approve, onReject = vm::reject, onRevoke = vm::revoke) }
}

// ============================================================ dialogs
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnrolDialog(c: Course, teacher: Boolean, onDismiss: () -> Unit, onSend: (PaymentInput) -> Unit) {
    val form = rememberPaymentForm(c.myRequest?.takeIf { it.status == "pending" }, c.price)
    AlertDialog(onDismissRequest = onDismiss, title = { Text((if (teacher) "Get access to " else "Enrol in ") + c.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Course fee: ${rupees(c.price)} · ${c.accessLabel}", fontWeight = FontWeight.SemiBold)
                if (teacher) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!form.freeRequest, { form.freeRequest = false }, label = { Text("Pay the fee") })
                    FilterChip(form.freeRequest, { form.freeRequest = true }, label = { Text("Ask for free access") })
                }
                if (form.freeRequest) Text("The admin decides whether to give you this course for free. You can view it once approved, but only its teachers can change it.",
                    style = MaterialTheme.typography.bodyMedium)
                else PaymentFields(form, c.paymentInstructions, c.paymentAccounts)
                OutlinedTextField(form.note, { form.note = it.take(500) }, label = { Text(if (form.freeRequest) "Why do you need it? (optional)" else "Message (optional)") },
                    minLines = 2, modifier = Modifier.fillMaxWidth())
                if (!form.freeRequest) Text("The admin checks the screenshot and unlocks the course, usually within a few hours.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button({ onSend(form.input()) }, enabled = form.ready) { Text(if (form.proof == null && !form.freeRequest) "Add the screenshot first" else "Send for approval") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun CourseEditorDialog(c: Course?, lists: site.learnfastacademy.app.domain.model.Lookups?, onDismiss: () -> Unit, onDelete: (() -> Unit)?,
                       onSave: (name: String, price: Double, grade: String?, days: Int?, desc: String?, published: Boolean, archived: Boolean, extras: CourseExtras) -> Unit) {
    var typeId by rememberSaveable { mutableStateOf(c?.courseTypeId) }
    var categoryId by rememberSaveable { mutableStateOf(c?.categoryId) }
    var duration by rememberSaveable { mutableStateOf(c?.durationText.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(c?.name.orEmpty()) }
    var price by rememberSaveable { mutableStateOf(c?.price?.toLong()?.toString().orEmpty()) }
    var grade by rememberSaveable { mutableStateOf(c?.grade.orEmpty()) }
    var limited by rememberSaveable { mutableStateOf(c?.accessDays != null) }
    var days by rememberSaveable { mutableStateOf((c?.accessDays ?: 90).toString()) }
    var desc by rememberSaveable { mutableStateOf(c?.description.orEmpty()) }
    var pub by rememberSaveable { mutableStateOf(c?.isPublished ?: false) }
    var arch by rememberSaveable { mutableStateOf(c?.isArchived ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val ok = name.trim().length >= 2 && price.isNotBlank() && (!limited || (days.toIntOrNull() ?: 0) in 1..3650)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (c == null) "New course" else "Edit course") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(120) }, label = { Text("Course name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(price, { price = it.filter(Char::isDigit).take(8) }, label = { Text("Price (Rs) *") }, supportingText = { Text("0 = free") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(grade, { grade = it.take(40) }, label = { Text("Class") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!limited, { limited = false }, label = { Text("Lifetime access") })
                    FilterChip(limited, { limited = true }, label = { Text("Limited days") })
                }
                if (limited) OutlinedTextField(days, { days = it.filter(Char::isDigit).take(4) }, label = { Text("Days of access") }, supportingText = { Text("e.g. 30, 90 or 365. Students can renew.") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                LookupPicker("Course type", lists?.courseType.orEmpty(), typeId) { typeId = it }
                LookupPicker("Freelancing / professional category", lists?.freelanceCategory.orEmpty(), categoryId) { categoryId = it }
                OutlinedTextField(duration, { duration = it.take(60) }, label = { Text("Course duration (optional)") }, placeholder = { Text("e.g. 8 weeks") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it.take(5000) }, label = { Text("What students get") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(pub, { pub = it }); Spacer(Modifier.width(8.dp)); Text("Published (students can see it)") }
                if (c != null) Row(verticalAlignment = Alignment.CenterVertically) { Switch(arch, { arch = it }); Spacer(Modifier.width(8.dp)); Text("Archived") }
                if (onDelete != null) TextButton({ confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete course") }
            }
        },
        confirmButton = { Button({ onSave(name, price.toDoubleOrNull() ?: 0.0, grade.ifBlank { null }, if (limited) days.toIntOrNull() else null, desc.ifBlank { null }, pub, arch,
            CourseExtras(typeId, categoryId, duration.ifBlank { null })) }, enabled = ok) {
            Text(if (c == null) "Create" else "Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
    if (confirmDelete) ConfirmDialog("Delete this course?", "Its subjects, chapters, videos and notes are deleted too. Courses with enrolments can only be archived.",
        onConfirm = { confirmDelete = false; onDelete?.invoke() }, onDismiss = { confirmDelete = false })
}

/** v1.6 drop-down for an admin-managed list; null = none. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LookupPicker(label: String, items: List<site.learnfastacademy.app.domain.model.LookupItem>, selected: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(items.firstOrNull { it.id == selected }?.name ?: "— None —", {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable))
        ExposedDropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("— None —") }, { onPick(null); open = false })
            items.forEach { i -> DropdownMenuItem({ Text(i.name) }, { onPick(i.id); open = false }) }
        }
    }
}

// ============================================================ admin: enrolments
@Composable
fun EnrollmentsScreen(onBack: () -> Unit, vm: EnrollmentsViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val kind by vm.kind.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    Scaffold(topBar = { AppTopBar("Requests", "Class join requests and course payments", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(null to "Classes & courses", "class" to "Classes", "course" to "Courses")) { (k, l) ->
                    FilterChip(kind == k, { vm.setKind(k) }, label = { Text(l) })
                }
            }
            val requester by vm.requester.collectAsStateWithLifecycle()
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(null to "Everyone", "student" to "Students", "teacher" to "Teachers")) { (k, l) ->
                    FilterChip(requester == k, { vm.setRequester(k) }, label = { Text(l) })
                }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("pending" to "Waiting", "active" to "Approved", "expired" to "Access ended", "rejected" to "Rejected", null to "All")) { (k, l) ->
                    FilterChip(status == k, { vm.setStatus(k) }, label = { Text(l) })
                }
            }
            StateContent(s, vm.list::refresh, Modifier.weight(1f), emptyIcon = Icons.Default.School,
                emptyTitle = if (status == "pending") "No requests waiting" else "No requests",
                emptyMessage = "When students ask to join a class or enrol in a paid course, their requests appear here for you to approve.") { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(list, key = { _, e -> e.id }) { i, e -> EnrollmentCard(e, i, showCourse = true, onApprove = vm::approve, onReject = vm::reject, onRevoke = vm::revoke,
                        loadClass = vm::loadClass, onApproveClass = vm::approveClass) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnrollmentCard(e: Enrollment, index: Int, showCourse: Boolean, onApprove: (Enrollment, Int?) -> Unit, onReject: (Enrollment, String?) -> Unit, onRevoke: (Enrollment) -> Unit,
                   loadClass: (suspend (Long) -> site.learnfastacademy.app.core.network.Outcome<ClassInfo>)? = null,
                   onApproveClass: (Enrollment, Map<Long, Long?>) -> Unit = { _, _ -> }) {
    val ctx = LocalContext.current
    var approving by remember { mutableStateOf(false) }
    var rejecting by remember { mutableStateOf(false) }
    var revoking by remember { mutableStateOf(false) }
    SectionCard(Modifier.readableWidth(), index = index) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(if (e.isClass) Icons.Default.Groups else Icons.Default.School, when (e.status) { "pending" -> LfaGradients.Sunset; "active" -> LfaGradients.Mint; else -> LfaGradients.Royal }, size = 36.dp, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(e.studentName, e.rollNo).joinToString(" · "), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                        if (e.byTeacher) { Spacer(Modifier.width(6.dp)); Chip("Teacher", LfaColors.Info) }
                    }
                    Text(listOfNotNull(e.courseName?.takeIf { showCourse }?.let { (if (e.isClass) "Class: " else "Course: ") + it }, "asked ${Dates.pretty(e.requestedAt)}").joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                (if (e.isClass && e.status == "active") "In class" to LfaColors.Success else statusLabel(e.status) ?: ("Cancelled" to Color.Gray)).let { (l, c) -> Pill(l, c) }
            }
            listOfNotNull(e.amount?.let { "Paid: ${rupees(it)}" }, (if (e.isClass && e.method == null) "Will pay later" else e.methodLabel.ifBlank { null })?.let { "Method: $it" }, e.txnRef?.let { "Reference: $it" },
                e.note?.let { "Message: $it" }, e.studentPhone?.let { "Phone: $it" },
                if (e.status == "active" && !e.isClass) "Access until: ${e.expiresAt?.let { Dates.pretty(it) } ?: "Lifetime"}" else null, e.adminNote?.let { "Note: $it" })
                .forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (e.freeRequest) Text("Asks for free access", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = LfaColors.Warning)
            if (e.proofFileId != null || e.checks != null) ProofReview(e)
            FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                (e.studentWhatsapp ?: e.studentPhone)?.let { n ->
                    IconButton({ runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + n.filter(Char::isDigit).replaceFirst(Regex("^0"), "92")))) } }) {
                        Icon(Icons.AutoMirrored.Filled.Chat, "WhatsApp student")
                    }
                }
                if (e.status == "pending") TextButton({ rejecting = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Reject") }
                if (e.status == "active") TextButton({ revoking = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove access") }
                else Button({ approving = true }) { Text(if (e.status == "pending") "Approve" else "Give access") }
            }
        }
    }
    if (approving && e.isClass && loadClass != null) {
        ApproveClassDialog(e, loadClass, onDismiss = { approving = false }) { approving = false; onApproveClass(e, it) }
    } else if (approving) {
        var days by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { approving = false }, title = { Text("Approve ${e.studentName}?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (e.freeRequest) "${e.studentName} gets this course for free. Teachers can view it but not change it."
                    else "Check that ${e.amount?.let { rupees(it) } ?: "the payment"}${e.txnRef?.let { " (ref $it)" } ?: ""} reached your account. The course unlocks at once.")
                OutlinedTextField(days, { days = it.filter(Char::isDigit).take(4) }, label = { Text("Access days (optional)") },
                    supportingText = { Text("Empty = course setting. Renewals add to remaining time.") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            confirmButton = { Button({ approving = false; onApprove(e, days.toIntOrNull()) }) { Text("Approve & unlock") } },
            dismissButton = { TextButton({ approving = false }) { Text("Cancel") } })
    }
    if (rejecting) {
        var note by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { rejecting = false }, title = { Text("Reject ${e.studentName}'s request?") },
            text = { OutlinedTextField(note, { note = it.take(500) }, label = { Text("Reason shown to the student (optional)") }, minLines = 2) },
            confirmButton = { TextButton({ rejecting = false; onReject(e, note) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Reject") } },
            dismissButton = { TextButton({ rejecting = false }) { Text("Cancel") } })
    }
    if (revoking) ConfirmDialog("Remove ${e.studentName}'s access?", "The course locks for this student at once. You can give access again later.", "Remove access",
        onConfirm = { revoking = false; onRevoke(e) }, onDismiss = { revoking = false })
}


/** v2.5: the Activity behind a Compose context (Google Play's checkout needs it). */
private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
