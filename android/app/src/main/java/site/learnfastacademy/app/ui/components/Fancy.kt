package site.learnfastacademy.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.theme.LfaGradients
import site.learnfastacademy.app.ui.theme.LocalDarkTheme

/** Brand gradient for headers (a deeper variant in dark mode). */
@Composable
fun heroBrush(): Brush = if (LocalDarkTheme.current) LfaGradients.HeroDark else LfaGradients.Hero

/** Lists and forms stay a comfortable width on tablets and in landscape. */
fun Modifier.readableWidth(max: Dp = 760.dp): Modifier = this.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)

/** Fades and slides content up the first time it appears (staggered by [index]). */
fun Modifier.enterAnimation(index: Int = 0): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 420, delayMillis = (index.coerceAtMost(8)) * 55, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 36.dp.toPx()
    }
}

/** Gentle press feedback: the element shrinks a little while touched. */
@Composable
fun pressScale(pressed: Boolean): Float = animateFloatAsState(if (pressed) 0.96f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press").value

/**
 * Colourful header used at the top of every main tab: title, batch picker and the Sync button,
 * on the brand gradient with rounded bottom corners.
 */
@Composable
fun GradientHeader(
    title: String,
    app: AppViewModel?,
    subtitle: String? = null,
    showBatch: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .background(heroBrush()),
    ) {
        Box(Modifier.matchParentSize()) { DecorativeBubbles() } // decoration must not set the header's height
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).enterAnimation()) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 2) }
                if (showBatch && app != null) {
                    Spacer(Modifier.height(8.dp))
                    BatchSelector(app, onGradient = true)
                }
            }
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                actions()
                if (app != null) SyncButton(app)
            }
        }
    }
}

/** Soft translucent circles that make the gradient header feel alive. */
@Composable
private fun BoxScope.DecorativeBubbles() {
    val t = rememberInfiniteTransition(label = "bubbles")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    Box(
        Modifier.align(Alignment.TopEnd).offset(x = 40.dp, y = (-30).dp + (drift * 12).dp)
            .size(140.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
    )
    Box(
        Modifier.align(Alignment.BottomStart).offset(x = (-30).dp + (drift * 10).dp, y = 40.dp)
            .size(110.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)),
    )
}

/** Sync button: spins while syncing; the result appears in the shell's snackbar. */
@Composable
fun SyncButton(app: AppViewModel, tint: Color = LocalContentColor.current) {
    val status by app.syncStatus.collectAsStateWithLifecycle()
    val spin = rememberInfiniteTransition(label = "sync")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    IconButton(onClick = { app.syncNow() }, enabled = !status.syncing) {
        Icon(
            Icons.Default.Sync, contentDescription = if (status.syncing) "Syncing" else "Sync now",
            tint = tint, modifier = Modifier.rotate(if (status.syncing) angle else 0f),
        )
    }
}

data class TabSpec(val title: String, val icon: ImageVector? = null)

/**
 * Swipeable tabs with an animated pill indicator. Each page is composed lazily by [HorizontalPager].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LfaTabs(tabs: List<TabSpec>, modifier: Modifier = Modifier, initialPage: Int = 0, page: @Composable (Int) -> Unit) {
    val pager = rememberPagerState(initialPage = initialPage) { tabs.size }
    val scope = rememberCoroutineScope()
    Column(modifier) {
        PillTabRow(tabs, selected = pager.currentPage, onSelect = { scope.launch { pager.animateScrollToPage(it) } })
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0, key = { it }) { p -> page(p) }
    }
}

@Composable
fun PillTabRow(tabs: List<TabSpec>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        BoxWithConstraints(Modifier.padding(4.dp)) {
            val w = maxWidth / tabs.size
            val x by animateDpAsState(w * selected, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "pill")
            Box(
                Modifier.offset(x = x).width(w).height(44.dp)
                    .clip(RoundedCornerShape(50)).background(heroBrush()),
            )
            Row(Modifier.fillMaxWidth().height(44.dp)) {
                tabs.forEachIndexed { i, t ->
                    val active = i == selected
                    val color by animateColorAsState(if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, label = "tabColor")
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).clickable { onSelect(i) }.padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        t.icon?.let {
                            Icon(it, null, tint = color, modifier = Modifier.size(18.dp).scale(if (active) 1.1f else 1f))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(t.title, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Value text that shrinks to fit instead of wrapping or clipping (narrow phones, big fonts). */
@Composable
fun FitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val base = if (style.fontSize.isSpecified) style.fontSize else 24.sp
    var size by remember(text, base) { mutableStateOf(base) }
    var ready by remember(text, base) { mutableStateOf(false) }
    Text(
        text, modifier.drawWithContent { if (ready) drawContent() },
        style = style.copy(fontSize = size), color = color, maxLines = 1, softWrap = false,
        onTextLayout = { r ->
            if (r.didOverflowWidth && size.value > 11f) size = (size.value * 0.9f).sp else ready = true
        },
    )
}

/** Numbers like "42", "85%" or "#3" count up when they first appear. */
@Composable
fun animatedNumberText(value: String): String {
    val m = remember(value) { Regex("""^([#]?)(\d{1,6})(%?)$""").matchEntire(value) } ?: return value
    val target = m.groupValues[2].toInt()
    val anim = remember(value) { Animatable(0f) }
    LaunchedEffect(value) { anim.animateTo(target.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
    return m.groupValues[1] + anim.value.toInt() + m.groupValues[3]
}

/** Gradient statistic card with an icon bubble and a counting number. */
@Composable
fun GradientStat(label: String, value: String, icon: ImageVector, colors: List<Color>, modifier: Modifier = Modifier, index: Int = 0) {
    Box(
        modifier.enterAnimation(index).clip(MaterialTheme.shapes.large).background(Brush.linearGradient(colors)).padding(14.dp),
    ) {
        Column {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(10.dp))
            FitText(animatedNumberText(value), MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), Color.White)
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Row of stats that becomes a wrapped grid on narrow screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatGrid(modifier: Modifier = Modifier, minItemWidth: Dp = 104.dp, content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val perRow = (maxWidth / minItemWidth).toInt().coerceIn(1, 3)
        // A hair narrower than the exact share so rounding never pushes the last card to a new row.
        val itemWidth = (maxWidth - 10.dp * (perRow - 1)) / perRow - 1.dp
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content(Modifier.width(itemWidth))
        }
    }
}

/** Round gradient bubble behind an icon (menus, quick actions, list rows). */
@Composable
fun IconBubble(icon: ImageVector, colors: List<Color>, size: Dp = 40.dp, iconSize: Dp = 22.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(colors)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(iconSize))
    }
}

/** White rounded card that groups related rows. */
@Composable
fun SectionCard(modifier: Modifier = Modifier, index: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).enterAnimation(index),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) { Column(Modifier.padding(vertical = 6.dp), content = content) }
}

/** Animated app logo: a book with a lightning bolt that floats and glows. */
@Composable
fun AnimatedLogo(size: Dp = 96.dp) {
    val t = rememberInfiniteTransition(label = "logo")
    val float by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "float")
    val glow by t.animateFloat(0.9f, 1.15f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    Box(Modifier.size(size * 1.4f).graphicsLayer { translationY = float.dp.toPx() }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(size * 1.25f).scale(glow).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)))
        Box(
            Modifier.size(size).clip(RoundedCornerShape(30)).background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = Color(0xFF4F46E5), modifier = Modifier.size(size * 0.55f))
            Icon(
                Icons.Default.Bolt, null, tint = Color(0xFFF59E0B),
                modifier = Modifier.align(Alignment.TopEnd).padding(size * 0.08f).size(size * 0.32f),
            )
        }
    }
}

/** Placeholder rows with a moving shimmer while a list loads. */
@Composable
fun LoadingSkeleton(rows: Int = 6) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val a by t.animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(base.copy(alpha = a)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.7f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(base.copy(alpha = a)))
                    Box(Modifier.fillMaxWidth(0.45f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(base.copy(alpha = a * 0.8f)))
                }
            }
        }
    }
}
