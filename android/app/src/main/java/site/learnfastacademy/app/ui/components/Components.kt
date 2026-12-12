package site.learnfastacademy.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.domain.model.Citation
import site.learnfastacademy.app.ui.theme.LfaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    // Same brand gradient as the main tabs, so every screen feels part of one app.
    Box(Modifier.fillMaxWidth().background(heroBrush())) {
        TopAppBar(
            title = {
                Column {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    subtitle?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            },
            navigationIcon = { onBack?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } } },
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
                titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
            ),
        )
    }
}

/**
 * Renders the standard loading / error / empty / content states for a [UiState],
 * with pull-to-refresh and an "offline copy" banner when data came from cache.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> StateContent(
    state: UiState<T>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    isEmpty: (T) -> Boolean = { (it as? Collection<*>)?.isEmpty() == true },
    emptyIcon: ImageVector = Icons.Default.Inbox,
    emptyTitle: String = "Nothing here yet",
    emptyMessage: String? = null,
    content: @Composable (T) -> Unit,
) {
    PullToRefreshBox(isRefreshing = state.loading && state.data != null, onRefresh = onRetry, modifier = modifier.fillMaxSize()) {
        val data = state.data
        when {
            data == null && state.loading -> LoadingSkeleton()
            data == null && state.error != null -> ErrorState(state.error, onRetry)
            data != null && isEmpty(data) -> EmptyState(emptyIcon, emptyTitle, emptyMessage, onRetry)
            data != null -> Column(Modifier.fillMaxSize().readableWidth(900.dp)) {
                state.stale?.let { StaleBanner(it) }
                state.error?.let { InlineError(it) }
                content(data)
            }
        }
    }
}

@Composable
fun StaleBanner(reason: AppError) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CloudOff, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Showing saved copy — ${reason.message}", style = MaterialTheme.typography.labelMedium, maxLines = 2)
        }
    }
}

@Composable
fun InlineError(e: AppError) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(e.message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

@Composable
fun ErrorState(error: AppError, onRetry: () -> Unit) {
    val icon = when (error) {
        AppError.NoInternet -> Icons.Default.WifiOff
        is AppError.Unauthorized, is AppError.Forbidden -> Icons.Default.Lock
        is AppError.NotFound -> Icons.Default.SearchOff
        else -> Icons.Default.ErrorOutline
    }
    CenteredMessage(icon, if (error == AppError.NoInternet) "You're offline" else "Couldn't load", error.message) {
        Button(onClick = onRetry) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Try again") }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String?, onRefresh: (() -> Unit)? = null) =
    CenteredMessage(icon, title, message) { onRefresh?.let { TextButton(onClick = it) { Text("Refresh") } } }

@Composable
fun CenteredMessage(icon: ImageVector, title: String, message: String?, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val t = rememberInfiniteTransition(label = "empty")
        val bob by t.animateFloat(-5f, 5f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
        Box(
            Modifier.size(96.dp).graphicsLayer { translationY = bob.dp.toPx() }.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        message?.let { Spacer(Modifier.height(6.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.height(16.dp))
        action()
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun StatusChip(status: String) {
    val (label, color) = when (status) {
        "pending" -> "Pending" to LfaColors.Warning
        "overdue" -> "Overdue" to LfaColors.Danger
        "submitted" -> "Submitted" to LfaColors.Info
        "late" -> "Late" to LfaColors.Danger
        "reviewed" -> "Reviewed" to LfaColors.Success
        "open" -> "Open" to LfaColors.Success
        "upcoming" -> "Upcoming" to LfaColors.Info
        "closed" -> "Closed" to Color.Gray
        "draft" -> "Draft" to Color.Gray
        "paid" -> "Paid" to LfaColors.Success
        "due" -> "Due" to LfaColors.Danger
        "waived" -> "Waived" to Color.Gray
        else -> status.replaceFirstChar { it.uppercase() } to MaterialTheme.colorScheme.primary
    }
    Surface(color = color.copy(alpha = 0.15f), shape = RoundedCornerShape(50)) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** Tappable book citation → opens the built-in PDF viewer at that page (or video at timestamp). */
@Composable
fun CitationChip(c: Citation, onOpen: (Citation) -> Unit) {
    AssistChip(
        onClick = { onOpen(c) },
        label = { Text(c.label(), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(if (c.timestampSec != null && c.materialId == null) Icons.Default.PlayCircle else Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(18.dp)) },
    )
}

@Composable
fun CitationList(citations: List<Citation>, onOpen: (Citation) -> Unit) {
    if (citations.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Book references", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        citations.forEach { CitationChip(it, onOpen) }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, icon: ImageVector? = null, accent: Color = MaterialTheme.colorScheme.primary) {
    Card(
        modifier.enterAnimation(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(1.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon?.let {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(it, null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            FitText(animatedNumberText(value), MaterialTheme.typography.headlineSmall, accent)
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String = "Delete", onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> DropdownField(label: String, options: List<T>, selected: T?, display: (T) -> String, onSelect: (T?) -> Unit, modifier: Modifier = Modifier, allowNone: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected?.let(display) ?: "—", onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (allowNone) DropdownMenuItem(text = { Text("—") }, onClick = { onSelect(null); open = false })
            options.forEach { o -> DropdownMenuItem(text = { Text(display(o)) }, onClick = { onSelect(o); open = false }) }
        }
    }
}

@Composable
fun ProgressRow(label: String, fraction: Float, trailing: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(trailing, style = MaterialTheme.typography.labelLarge) }
        Spacer(Modifier.height(4.dp))
        val color = when { fraction >= 0.75f -> LfaColors.Success; fraction >= 0.5f -> LfaColors.Warning; else -> LfaColors.Danger }
        LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, color = color, modifier = Modifier.fillMaxWidth().height(8.dp))
    }
}

/** One-shot snackbar messages from ViewModels. */
@Composable
fun MessageEffect(message: String?, snackbar: SnackbarHostState, onShown: () -> Unit) {
    LaunchedEffect(message) {
        if (message != null) { snackbar.showSnackbar(message); onShown() }
    }
}
