package site.learnfastacademy.app.ui.library

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.repository.TransferRepository
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import javax.inject.Inject

@HiltViewModel
class MaterialEditorViewModel @Inject constructor(private val transfers: TransferRepository) : ActionViewModel() {
    fun upload(uri: Uri, scope: Scope, kind: String, title: String, author: String?, publisher: String?, edition: String?, pages: Int?, description: String?, done: () -> Unit) {
        val body = buildJsonObject {
            put("batch_id", scope.batch!!.id); put("subject_id", scope.subject?.id); put("chapter_id", scope.chapter?.id)
            put("kind", kind); put("title", title); put("author", author); put("publisher", publisher)
            put("edition", edition); put("page_count", pages); put("description", description)
        }
        act("Upload started — it continues in the background", { transfers.enqueueUpload(uri, "material", "materials", body) }) { done() }
    }
}

private fun pdfPageCount(ctx: Context, uri: Uri): Int? = runCatching {
    ctx.contentResolver.openFileDescriptor(uri, "r")?.use { fd: ParcelFileDescriptor -> PdfRenderer(fd).use { it.pageCount } }
}.getOrNull()

/** Teacher: upload a book / notes PDF to the hosting cloud with citation metadata. */
@Composable
fun MaterialEditorScreen(app: AppViewModel, onBack: () -> Unit, vm: MaterialEditorViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val batches by app.batches.collectAsStateWithLifecycle()
    val current by app.selectedBatch.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var uri by remember { mutableStateOf<Uri?>(null) }
    var info by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf<Int?>(null) }
    var scope by remember { mutableStateOf(Scope(batch = current)) }
    var kind by remember { mutableStateOf("book") }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var publisher by remember { mutableStateOf("") }
    var edition by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            uri = u
            val name = Files.displayName(ctx.contentResolver, u)
            val size = Files.size(ctx.contentResolver, u)
            pages = pdfPageCount(ctx, u)
            info = "$name · ${Files.humanBytes(size)}" + (pages?.let { " · $it pages" } ?: " · could not read pages (is it a valid PDF?)")
            if (title.isBlank()) title = name.substringBeforeLast('.')
        }
    }

    Scaffold(topBar = { AppTopBar("Upload book / notes", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedCard(onClick = { picker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                ListItem(headlineContent = { Text(if (uri == null) "Choose PDF" else "PDF selected") },
                    supportingContent = { Text(info.ifBlank { "Books, chapters, notes or worksheets (max 200 MB)" }) },
                    leadingContent = { Icon(Icons.Default.PictureAsPdf, null) })
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("book" to "Book", "note" to "Notes", "pdf" to "Other PDF").forEachIndexed { i, (k, l) ->
                    SegmentedButton(kind == k, { kind = k }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(l) }
                }
            }
            OutlinedTextField(title, { title = it }, label = { Text("Title *") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(author, { author = it }, label = { Text("Author") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(publisher, { publisher = it }, label = { Text("Publisher") }, modifier = Modifier.weight(1f))
                OutlinedTextField(edition, { edition = it }, label = { Text("Edition") }, modifier = Modifier.weight(1f))
            }
            ScopePicker(batches, scope, { scope = it })
            OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            Text("Tip: once uploaded you can cite exact pages of this book in videos, homework and test explanations.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                onClick = { vm.upload(uri!!, scope, kind, title.trim(), author.ifBlank { null }, publisher.ifBlank { null }, edition.ifBlank { null }, pages, desc.ifBlank { null }, onBack) },
                enabled = uri != null && title.isNotBlank() && scope.batch != null && pages != null,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Icon(Icons.Default.CloudUpload, null); Spacer(Modifier.width(8.dp)); Text("Upload to learnfastacademy.site") }
        }
    }
}
