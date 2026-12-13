package site.learnfastacademy.app.data.repository

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.*
import javax.inject.Inject
import javax.inject.Singleton

/** Tuition batches, subjects, chapters, students, in-person sessions & attendance. */
@Singleton
class AcademyRepository @Inject constructor(private val api: LfaApi, private val cache: ResponseCache) {

    suspend fun batches() = cache.fetch("batches", ListSerializer(Batch.serializer())) { api.batches() }
    suspend fun subjects(batchId: Long) = cache.fetch("subjects:$batchId", ListSerializer(Subject.serializer())) { api.subjects(batchId) }
    suspend fun chapters(subjectId: Long) = cache.fetch("chapters:$subjectId", ListSerializer(Chapter.serializer())) { api.chapters(subjectId) }
    suspend fun chapterContent(chapterId: Long) = cache.fetch("chapter:$chapterId", ChapterContent.serializer()) { api.chapterContent(chapterId) }

    suspend fun createBatch(name: String, grade: String?, timeSlot: String?, days: String?, fee: Double?, location: String?) = safeCall {
        api.createBatch(buildJsonObject {
            put("name", name); put("grade", grade); put("time_slot", timeSlot); put("days", days)
            put("monthly_fee", fee); put("location_note", location)
        })
    }
    suspend fun deleteBatch(id: Long) = safeCall { api.deleteBatch(id) }
    suspend fun createSubject(batchId: Long, name: String, colorHex: String?) =
        safeCall { api.createSubject(batchId, buildJsonObject { put("name", name); put("color_hex", colorHex) }) }
    suspend fun deleteSubject(id: Long) = safeCall { api.deleteSubject(id) }
    suspend fun createChapter(subjectId: Long, title: String, tags: List<String>) = safeCall {
        api.createChapter(subjectId, buildJsonObject {
            put("title", title)
            put("tags", JsonArray(tags.map(::JsonPrimitive)))
        })
    }
    suspend fun deleteChapter(id: Long) = safeCall { api.deleteChapter(id) }

    // ---- students ----------------------------------------------------------
    suspend fun students(query: String? = null) = safeCall { api.students(query) }
    suspend fun batchStudents(batchId: Long) = safeCall { api.batchStudents(batchId) }
    suspend fun createStudent(name: String, phone: String?, email: String?, rollNo: String?, guardianPhone: String?, batchIds: List<Long>) = safeCall {
        api.createStudent(buildJsonObject {
            put("name", name); put("phone", phone?.ifBlank { null }); put("email", email?.ifBlank { null })
            put("roll_no", rollNo?.ifBlank { null }); put("guardian_phone", guardianPhone?.ifBlank { null })
            put("batch_ids", JsonArray(batchIds.map(::JsonPrimitive)))
        })
    }
    suspend fun addToBatch(batchId: Long, studentIds: List<Long>) =
        safeCall { api.addBatchStudents(batchId, buildJsonObject { put("student_ids", JsonArray(studentIds.map(::JsonPrimitive))) }) }
    suspend fun removeFromBatch(batchId: Long, studentId: Long) = safeCall { api.removeBatchStudent(batchId, studentId) }
    suspend fun resetPassword(studentId: Long): Outcome<String> = when (val r = safeCall { api.resetPassword(studentId) }) {
        is Outcome.Success -> Outcome.Success((r.value["temporary_password"] as? JsonPrimitive)?.content.orEmpty())
        is Outcome.Failure -> r
    }

    // ---- v2.1: full student form, sign-in details, delete ----------------------
    private fun formJson(f: site.learnfastacademy.app.ui.academy.StudentForm, create: Boolean) = buildJsonObject {
        put("name", f.name.trim())
        fun opt(k: String, v: String) { if (v.isNotBlank()) put(k, v.trim()) else if (!create) put(k, JsonPrimitive(null as String?)) }
        if (f.phone.isNotBlank()) put("phone", f.phone.trim())
        if (f.email.isNotBlank()) put("email", f.email.trim())
        if (f.username.isNotBlank()) put("username", f.username.trim())
        if (f.guardianPhone.isNotBlank()) put("guardian_phone", f.guardianPhone.trim())
        if (f.guardianWhatsapp.isNotBlank()) put("guardian_whatsapp", f.guardianWhatsapp.trim())
        opt("roll_no", f.rollNo); opt("class_level", f.classLevel); opt("subjects", f.subjects)
        opt("skill_interests", f.skillInterests); opt("parent_name", f.parentName)
        if (create) put("batch_ids", JsonArray(f.batchIds.map(::JsonPrimitive))) else put("is_active", f.active)
    }
    suspend fun createStudent(f: site.learnfastacademy.app.ui.academy.StudentForm) = safeCall { api.createStudent(formJson(f, true)) }
    suspend fun updateStudent(id: Long, f: site.learnfastacademy.app.ui.academy.StudentForm) = safeCall { api.updateStudent(id, formJson(f, false)) }
    suspend fun resetLogin(studentId: Long) = safeCall {
        val r = api.resetPassword(studentId)
        site.learnfastacademy.app.domain.model.TempLogin((r["temporary_password"] as JsonPrimitive).content,
            (r["username"] as? JsonPrimitive)?.content, (r["login_message"] as? JsonPrimitive)?.content)
    }
    suspend fun deletePreview(id: Long) = safeCall { api.studentDeletePreview(id) }
    suspend fun deleteStudent(id: Long, typed: String) = safeCall { api.deleteStudent(id, typed) }

    // ---- sessions & attendance ---------------------------------------------
    suspend fun sessions(batchId: Long) = cache.fetch("sessions:$batchId", ListSerializer(ClassSession.serializer())) { api.sessions(batchId) }
    suspend fun createSession(batchId: Long, date: String, start: String?, end: String?, topic: String?, notes: String?, subjectId: Long?) = safeCall {
        api.createSession(batchId, buildJsonObject {
            put("session_date", date); put("start_time", start); put("end_time", end)
            put("topic", topic); put("notes", notes); put("subject_id", subjectId)
        })
    }
    suspend fun attendance(sessionId: Long) = safeCall { api.attendance(sessionId) }
    suspend fun saveAttendance(sessionId: Long, records: Map<Long, String>) = safeCall {
        api.saveAttendance(sessionId, JsonObject(mapOf("records" to JsonArray(records.map { (sid, st) ->
            buildJsonObject { put("student_id", sid); put("status", st) }
        }))))
    }
    suspend fun myAttendance() = cache.fetch("my-attendance", MyAttendance.serializer()) { api.myAttendance() }
}
