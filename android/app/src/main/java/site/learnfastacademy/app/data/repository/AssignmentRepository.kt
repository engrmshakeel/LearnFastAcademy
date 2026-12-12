package site.learnfastacademy.app.data.repository

import android.net.Uri
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.Assignment
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AssignmentRepository @Inject constructor(
    private val api: LfaApi,
    private val cache: ResponseCache,
    private val transfers: TransferRepository,
) {
    suspend fun list(batchId: Long?, subjectId: Long? = null) =
        cache.fetch("assignments:$batchId:$subjectId", ListSerializer(Assignment.serializer())) {
            api.assignments(filters("batch_id" to batchId, "subject_id" to subjectId))
        }

    suspend fun get(id: Long) = cache.fetch("assignment:$id", Assignment.serializer()) { api.assignment(id) }
    suspend fun save(id: Long?, body: JsonObject) = safeCall { if (id == null) api.createAssignment(body) else api.updateAssignment(id, body) }
    suspend fun delete(id: Long) = safeCall { api.deleteAssignment(id) }
    suspend fun statusTable(id: Long) = safeCall { api.submissions(id) }
    suspend fun submission(id: Long) = safeCall { api.submission(id) }
    suspend fun review(submissionId: Long, marks: Double?, grade: String?, feedback: String?) = safeCall {
        api.review(submissionId, buildJsonObject { put("marks", marks); put("grade", grade); put("feedback", feedback) })
    }

    /** Queued, offline-safe submission (camera photos and/or gallery files, in page order). */
    suspend fun submit(assignment: Assignment, note: String?, pages: List<Pair<Uri, String>>) =
        transfers.queueSubmission(assignment.id, assignment.title, note?.ifBlank { null }, pages)

    fun pendingFor(assignmentId: Long) = transfers.observeSubmissionFor(assignmentId)
    fun retry(localId: Long) = transfers.startSubmissionWork(localId)
    suspend fun discard(localId: Long) = transfers.discardSubmission(localId)
}
