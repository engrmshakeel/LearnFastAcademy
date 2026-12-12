package site.learnfastacademy.app.ui.notices

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.AppNotification
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.AppTopBar
import site.learnfastacademy.app.ui.components.Loader
import site.learnfastacademy.app.ui.components.StateContent
import site.learnfastacademy.app.ui.navigation.ClassRoute
import site.learnfastacademy.app.ui.navigation.ClassesRoute
import site.learnfastacademy.app.ui.navigation.CourseRoute
import site.learnfastacademy.app.ui.navigation.LiveClassesRoute
import site.learnfastacademy.app.ui.navigation.TeacherRequestsRoute
import javax.inject.Inject

/** v1.6 notification inbox: approvals, rejections (with the reason), live classes, requests and sign-ups. */
@HiltViewModel
class NotificationsViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val page = Loader(viewModelScope) { safeCall { api.notifications() } }
    fun markAll() = act("All marked as read", { safeCall { api.markNotificationsRead(buildJsonObject { }) } }) { page.refresh() }
    fun markRead(n: AppNotification) {
        if (n.read) return
        act(null, { safeCall { api.markNotificationsRead(buildJsonObject { put("ids", JsonArray(listOf(JsonPrimitive(n.id)))) }) } }) { page.refresh() }
    }
}

@Composable
fun NotificationsScreen(nav: NavHostController, vm: NotificationsViewModel = hiltViewModel()) {
    val s by vm.page.state.collectAsStateWithLifecycle()
    Scaffold(topBar = {
        AppTopBar("Notifications", "Approvals, classes and updates", onBack = { nav.popBackStack() }) {
            IconButton(vm::markAll) { Icon(Icons.Default.DoneAll, "Mark all read", tint = Color.White) }
        }
    }) { pad ->
        StateContent(s, vm.page::refresh, Modifier.padding(pad), isEmpty = { it.items.isEmpty() }, emptyIcon = Icons.Default.Notifications,
            emptyTitle = "No notifications yet", emptyMessage = "Approvals, live classes and other updates will appear here.") { p ->
            LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(p.items, key = { it.id }) { n ->
                    ListItem(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        leadingContent = { Icon(icon(n.kind), null, tint = if (n.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(n.title, fontWeight = if (n.read) FontWeight.Normal else FontWeight.SemiBold) },
                        supportingContent = { Text(listOfNotNull(n.body, Dates.pretty(n.createdAt)).joinToString("\n")) },
                        trailingContent = { if (!n.read) Badge { Text("New") } },
                        colors = ListItemDefaults.colors(),
                    )
                    TextButton({ vm.markRead(n); open(nav, n.link) }, Modifier.padding(start = 64.dp)) { Text(if (n.link != null) "Open" else "Mark read") }
                    HorizontalDivider()
                }
            }
        }
    }
}

private fun icon(kind: String) = when (kind) {
    "enrollment_approved", "teacher_request_approved", "account_approved" -> Icons.Default.CheckCircle
    "enrollment_rejected", "teacher_request_rejected" -> Icons.Default.Warning
    "live_class" -> Icons.Default.Videocam
    "enrollment_request", "class_join_request", "teacher_request" -> Icons.Default.PanTool
    "new_student", "new_teacher" -> Icons.Default.PersonAdd
    else -> Icons.Default.Notifications
}

/** Opens the screen a web link such as /app/courses/12 points to (unknown links just stay here). */
private fun open(nav: NavHostController, link: String?) {
    val parts = link?.removePrefix("/app/")?.split('/') ?: return
    val id = parts.getOrNull(1)?.toLongOrNull()
    when (parts.firstOrNull()) {
        "courses" -> id?.let { nav.navigate(CourseRoute(it)) }
        "classes" -> if (id != null) nav.navigate(ClassRoute(id)) else nav.navigate(ClassesRoute)
        "live" -> nav.navigate(LiveClassesRoute)
        "requests" -> nav.navigate(TeacherRequestsRoute)
    }
}
