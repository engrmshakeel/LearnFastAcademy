package site.learnfastacademy.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Groups
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import site.learnfastacademy.app.ui.AppViewModel

/** Switch between tuition batches (e.g. "Grade 9 – Evening", "O-Level Physics"). */
@Composable
fun BatchSelector(app: AppViewModel, modifier: Modifier = Modifier, onGradient: Boolean = false) {
    val batches by app.batches.collectAsStateWithLifecycle()
    val selected by app.selectedBatch.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        val label = selected?.name ?: if (batches.isEmpty()) "No batch yet" else "Choose batch"
        if (onGradient) {
            Surface(onClick = { open = true }, shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.2f), contentColor = Color.White) {
                Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Groups, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                    Icon(Icons.Default.ArrowDropDown, null)
                }
            }
        } else {
            AssistChip(
                onClick = { open = true },
                label = { Text(label) },
                leadingIcon = { Icon(Icons.Default.Groups, null, Modifier.size(18.dp)) },
                trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
            )
        }
        DropdownMenu(open, { open = false }) {
            batches.forEach { b ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(b.name, fontWeight = if (b.id == selected?.id) FontWeight.Bold else FontWeight.Normal)
                            Text(listOfNotNull(b.timeSlot, b.days).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    leadingIcon = { if (b.id == selected?.id) Icon(Icons.Default.Check, null) },
                    onClick = { app.selectBatch(b.id); open = false },
                )
            }
        }
    }
}

/** Header of every main tab: gradient banner with title, batch picker, actions and the Sync button. */
@Composable
fun TabHeader(title: String, app: AppViewModel, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) =
    GradientHeader(title, app, subtitle = subtitle, actions = actions)
