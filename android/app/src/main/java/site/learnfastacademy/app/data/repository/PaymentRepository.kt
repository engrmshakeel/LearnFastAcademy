package site.learnfastacademy.app.data.repository

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.*
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** v1.5: what a student or teacher sends with a join / enrolment request. */
data class PaymentInput(
    val method: String? = null, val txnRef: String? = null, val amount: Double? = null, val note: String? = null,
    val proofFileId: Long? = null, val ocrText: String? = null, val freeRequest: Boolean = false,
) {
    fun json(): JsonObject = buildJsonObject {
        if (freeRequest) put("free_request", true)
        method?.let { put("method", it) }
        txnRef?.trim()?.ifBlank { null }?.let { put("txn_ref", it) }
        amount?.let { put("amount", it) }
        note?.trim()?.ifBlank { null }?.let { put("note", it) }
        proofFileId?.let { put("proof_file_id", it) }
        ocrText?.trim()?.ifBlank { null }?.let { put("ocr_text", it.take(6000)) }
    }
}

/** A payment screenshot after it was read on the phone and uploaded. */
data class ProofResult(val fileId: Long, val text: String?, val fields: ReceiptFields?)

/**
 * v1.5: payment screenshots. The text is read on the phone with ML Kit (free, offline once Play services has the model),
 * the server turns it into amount / transaction ID / date, and the image is uploaded privately for the admin.
 */
@Singleton
class PaymentRepository @Inject constructor(@ApplicationContext private val ctx: Context, private val api: LfaApi) {

    suspend fun prepare(uri: Uri): Outcome<ProofResult> = withContext(Dispatchers.IO) {
        val dir = Files.captureDir(ctx)
        val raw = File(dir, "proof_${System.currentTimeMillis()}")
        val small = File(dir, raw.name + ".jpg")
        try {
            Files.copyToFile(ctx.contentResolver, uri, raw)
            Files.compressImage(raw, small, maxSide = 2000, quality = 85)
            val text = readText(small)
            val fields = text?.takeIf { it.isNotBlank() }?.let { (safeCall { api.readReceipt(buildJsonObject { put("text", it.take(6000)) }) } as? Outcome.Success)?.value }
            safeCall {
                val part = MultipartBody.Part.createFormData("file", small.name, small.asRequestBody("image/jpeg".toMediaType()))
                val f = api.uploadFile("payment".toRequestBody("text/plain".toMediaType()), part)
                ProofResult(f.id, text, fields)
            }
        } catch (e: Exception) {
            Outcome.Failure(site.learnfastacademy.app.core.network.AppError.Unknown(e.message ?: "Could not open the picture."))
        } finally {
            raw.delete(); small.delete()
        }
    }

    /** On-device text reading; null when the reader is not available (the admin still sees the picture). */
    private suspend fun readText(file: File): String? = withTimeoutOrNull(20_000) {
        runCatching {
            val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try { client.process(InputImage.fromFilePath(ctx, Uri.fromFile(file))).await().text } finally { client.close() }
        }.getOrNull()
    }

    // ---- v1.5 teacher requests
    suspend fun teacherRequests(status: String? = null, kind: String? = null): Outcome<List<TeacherRequest>> = safeCall { api.teacherRequests(status, kind) }
    suspend fun askToTeach(batchId: Long, subjectId: Long, note: String?): Outcome<TeacherRequest> = request("teach_subject", batchId, subjectId, null, note)
    suspend fun askToAdd(batchId: Long, studentId: Long, note: String?): Outcome<TeacherRequest> = request("add_student", batchId, null, studentId, note)
    suspend fun askToRemove(batchId: Long, studentId: Long, note: String?): Outcome<TeacherRequest> = request("remove_student", batchId, null, studentId, note)
    private suspend fun request(kind: String, batchId: Long, subjectId: Long?, studentId: Long?, note: String?) = safeCall {
        api.createTeacherRequest(buildJsonObject {
            put("kind", kind); put("batch_id", batchId)
            subjectId?.let { put("subject_id", it) }; studentId?.let { put("student_id", it) }
            note?.trim()?.ifBlank { null }?.let { put("note", it) }
        })
    }
    suspend fun cancelRequest(id: Long): Outcome<TeacherRequest> = safeCall { api.cancelTeacherRequest(id) }
    suspend fun directory(batchId: Long, q: String?): Outcome<List<DirectoryStudent>> = safeCall { api.studentDirectory(batchId, q?.trim()?.ifBlank { null }) }
    suspend fun approve(id: Long, note: String?): Outcome<TeacherRequest> =
        safeCall { api.approveTeacherRequest(id, buildJsonObject { note?.trim()?.ifBlank { null }?.let { put("admin_note", it) } }) }
    suspend fun reject(id: Long, note: String?): Outcome<TeacherRequest> =
        safeCall { api.rejectTeacherRequest(id, buildJsonObject { note?.trim()?.ifBlank { null }?.let { put("admin_note", it) } }) }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWith(Result.failure(it)) }
    addOnCanceledListener { c.cancel() }
}
