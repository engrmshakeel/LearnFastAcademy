package site.learnfastacademy.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * v1.7: a header (title, stats, …) that slides away as the list below is scrolled up, so the list gets the whole
 * screen, and comes back as soon as the list is scrolled down to its top. Any scrollable inside [content] (LazyColumn,
 * verticalScroll) drives it through nested scrolling. A thin gradient strip stays behind the status bar.
 */
@Composable
fun CollapsingHeaderLayout(header: @Composable ColumnScope.() -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    var headerHeight by remember { mutableIntStateOf(0) }
    var offset by remember { mutableFloatStateOf(0f) } // 0 = fully shown, headerHeight = fully hidden
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy >= 0 || headerHeight == 0) return Offset.Zero // finger moving up = list scrolling up: hide the header first
                val next = (offset - dy).coerceAtMost(headerHeight.toFloat())
                val used = next - offset
                offset = next
                return Offset(0f, -used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy <= 0) return Offset.Zero // the list is at its top and the finger moves down: show the header again
                val next = (offset - dy).coerceAtLeast(0f)
                val used = offset - next
                offset = next
                return Offset(0f, used)
            }
        }
    }
    Column(modifier.fillMaxSize().nestedScroll(connection)) {
        // keeps the status bar readable once the header has slid away
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(heroBrush()))
        Box(
            Modifier.clipToBounds().layout { m, c ->
                val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val h = (p.height - offset.roundToInt()).coerceIn(0, p.height)
                layout(p.width, h) { p.placeRelative(0, h - p.height) }
            },
        ) {
            // the strip above already covers the status bar, so the header inside must not add it again
            Column(Modifier.consumeWindowInsets(WindowInsets.statusBars)
                .onSizeChanged { headerHeight = it.height; offset = offset.coerceAtMost(it.height.toFloat()) }, content = header)
        }
        content()
    }
}
