package site.learnfastacademy.app.data.repository

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.map
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.*
import javax.inject.Inject
import javax.inject.Singleton

/** v1.3: admin panel, sign-up approvals and the access-rule switches. */
@Singleton
class AdminRepository @Inject constructor(private val api: LfaApi) {
    suspend fun summary(): Outcome<AdminSummary> = safeCall { api.adminSummary() }
    suspend fun users(role: String?, status: String?, q: String?): Outcome<List<User>> =
        safeCall { api.adminUsers(role, status, q?.trim()?.ifBlank { null }) }
    suspend fun user(id: Long): Outcome<User> = safeCall { api.adminUser(id) }
    suspend fun permissions(id: Long): Outcome<site.learnfastacademy.app.domain.model.UserPermissions> = safeCall { api.userPermissions(id) }
    suspend fun setPermission(id: Long, key: String, on: Boolean): Outcome<site.learnfastacademy.app.domain.model.UserPermissions> =
        safeCall { api.saveUserPermissions(id, buildJsonObject { put(key, on) }) }
    suspend fun setActive(id: Long, active: Boolean): Outcome<User> =
        safeCall { api.adminUpdateUser(id, buildJsonObject { put("is_active", active) }) }
    // v2.1
    suspend fun setShowCredits(id: Long, on: Boolean): Outcome<User> = safeCall { api.adminUpdateUser(id, buildJsonObject { put("show_credits", on) }) }
    suspend fun resetLogin(id: Long) = safeCall {
        val r = api.adminResetPassword(id)
        site.learnfastacademy.app.domain.model.TempLogin(r["temporary_password"]!!.jsonPrimitive.content,
            r["username"]?.jsonPrimitive?.content, r["login_message"]?.jsonPrimitive?.content)
    }
    suspend fun setExtendedAccess(id: Long, on: Boolean): Outcome<User> =
        safeCall { api.adminUpdateUser(id, buildJsonObject { put("extended_access", on) }) }
    suspend fun leads(kind: String?, status: String?, q: String?): Outcome<List<Lead>> = safeCall { api.leads(kind, status, q?.trim()?.ifBlank { null }) }
    suspend fun updateLead(id: Long, status: String, note: String?): Outcome<Lead> =
        safeCall { api.updateLead(id, buildJsonObject { put("status", status); put("admin_note", note?.trim().orEmpty()) }) }
    suspend fun deleteLead(id: Long): Outcome<Unit> = safeCall { api.deleteLead(id) }
    suspend fun setRole(id: Long, role: String): Outcome<User> =
        safeCall { api.adminUpdateUser(id, buildJsonObject { put("role", role) }) }
    suspend fun resetPassword(id: Long): Outcome<String> =
        safeCall { api.adminResetPassword(id) }.map { it["temporary_password"]?.jsonPrimitive?.content.orEmpty() }
    suspend fun settings(): Outcome<AccessSettings> = safeCall { api.adminSettings() }
    suspend fun setSetting(key: String, on: Boolean): Outcome<AccessSettings> =
        safeCall { api.saveAdminSettings(buildJsonObject { put(key, JsonPrimitive(on)) }) }

    suspend fun approvals(): Outcome<List<User>> = safeCall { api.approvals() }
    suspend fun approve(id: Long): Outcome<User> = safeCall { api.approve(id) }
    suspend fun reject(id: Long): Outcome<User> = safeCall { api.reject(id) }
}

/** v1.3: per-batch discussion room. */
@Singleton
class DiscussionRepository @Inject constructor(private val api: LfaApi) {
    suspend fun page(batchId: Long, afterId: Long? = null, beforeId: Long? = null): Outcome<DiscussionPage> =
        safeCall { api.discussions(batchId, afterId, beforeId) }
    suspend fun post(batchId: Long, body: String, replyTo: Long?): Outcome<DiscussionMessage> = safeCall {
        api.postDiscussion(buildJsonObject {
            put("batch_id", batchId); put("body", body.trim())
            if (replyTo != null) put("reply_to", replyTo)
        })
    }
    suspend fun delete(id: Long): Outcome<Unit> = safeCall { api.deleteDiscussion(id) }
    suspend fun pin(id: Long): Outcome<DiscussionMessage> = safeCall { api.pinDiscussion(id) }
    // v2.5
    suspend fun report(id: Long, reason: String): Outcome<OkMessage> = safeCall { api.reportDiscussion(id, buildJsonObject { put("reason", reason) }) }
    suspend fun block(userId: Long): Outcome<Unit> = safeCall { api.blockUser(buildJsonObject { put("user_id", userId) }); Unit }
    suspend fun unblock(userId: Long): Outcome<Unit> = safeCall { api.unblockUser(userId) }
    suspend fun reports(status: String): Outcome<DiscussionReports> = safeCall { api.discussionReports(status) }
    suspend fun handle(id: Long, action: String): Outcome<Unit> = safeCall { api.handleReport(id, buildJsonObject { put("action", action) }); Unit }
}

/** v1.4: live online classes (Jitsi video rooms) and a student's teachers. */
@Singleton
class LiveClassRepository @Inject constructor(private val api: LfaApi) {
    suspend fun list(batchId: Long?, past: Boolean = false): Outcome<List<LiveClass>> =
        safeCall { api.liveClasses(batchId, if (past) "past" else "upcoming") }
    suspend fun get(id: Long): Outcome<LiveClass> = safeCall { api.liveClass(id) }
    /** startsAt: "yyyy-MM-dd HH:mm:ss" in the academy's local time, or null with startNow. */
    suspend fun create(batchId: Long, title: String, description: String?, startsAt: String?, durationMin: Int, startNow: Boolean, postNotice: Boolean): Outcome<LiveClass> =
        safeCall {
            api.createLiveClass(buildJsonObject {
                put("batch_id", batchId); put("title", title.trim()); put("duration_min", durationMin)
                put("start_now", startNow); put("post_notice", postNotice)
                description?.trim()?.ifBlank { null }?.let { put("description", it) }
                startsAt?.let { put("starts_at", it) }
            })
        }
    suspend fun update(id: Long, title: String, description: String?, startsAt: String?, durationMin: Int): Outcome<LiveClass> = safeCall {
        api.updateLiveClass(id, buildJsonObject {
            put("title", title.trim()); put("description", description?.trim().orEmpty()); put("duration_min", durationMin)
            startsAt?.let { put("starts_at", it) }
        })
    }
    suspend fun end(id: Long): Outcome<LiveClass> = safeCall { api.endLiveClass(id) }
    suspend fun delete(id: Long): Outcome<Unit> = safeCall { api.deleteLiveClass(id) }
    suspend fun join(id: Long): Outcome<LiveJoin> = safeCall { api.joinLiveClass(id) }
    suspend fun myTeachers(): Outcome<MyTeachers> = safeCall { api.myTeachers() }
}

/** v1.6 course type, freelancing / professional category and duration chosen in the course editor. */
data class CourseExtras(val typeId: Long?, val categoryId: Long?, val duration: String?)

/** v1.4: paid courses — catalog, enrolment requests and the admin's approvals. */
@Singleton
class CourseRepository @Inject constructor(private val api: LfaApi) {
    /** v1.6 admin-managed lists (course types, categories). */
    suspend fun lookups(): site.learnfastacademy.app.domain.model.Lookups? = (safeCall { api.lookups() } as? Outcome.Success)?.value
    suspend fun list(): Outcome<List<Course>> = safeCall { api.courses() }
    suspend fun get(id: Long): Outcome<Course> = safeCall { api.course(id) }
    suspend fun save(id: Long?, name: String, price: Double, grade: String?, accessDays: Int?, description: String?, published: Boolean, archived: Boolean?,
                     extras: CourseExtras? = null): Outcome<Course> {
        val body = buildJsonObject {
            put("name", name.trim()); put("price", price); put("is_published", published)
            put("grade", grade?.trim().orEmpty()); put("description", description?.trim().orEmpty())
            if (accessDays != null) put("access_days", accessDays) else put("access_days", "")
            archived?.let { put("is_archived", it) }
            extras?.let { x -> // v1.6 type, category, duration ("" clears)
                if (x.typeId != null) put("course_type_id", x.typeId) else put("course_type_id", "")
                if (x.categoryId != null) put("category_id", x.categoryId) else put("category_id", "")
                put("duration_text", x.duration?.trim().orEmpty())
            }
        }
        return safeCall { if (id == null) api.createCourse(body) else api.updateCourse(id, body) }
    }
    suspend fun setPublished(id: Long, on: Boolean): Outcome<Course> = safeCall { api.updateCourse(id, buildJsonObject { put("is_published", on) }) }
    suspend fun delete(id: Long): Outcome<Unit> = safeCall { api.deleteCourse(id) }
    /** v1.5: a paid course needs a payment screenshot; a teacher may ask for free access instead. */
    suspend fun enroll(id: Long, p: PaymentInput): Outcome<Course> = safeCall { api.enroll(id, p.json()) }
    suspend fun cancelRequest(id: Long): Outcome<Course> = safeCall { api.cancelEnrollRequest(id) }
    /** v2.5: tell the server about a Google Play purchase; the server checks it with Google before unlocking the course. */
    suspend fun playPurchase(productId: String, token: String): Outcome<PlayPurchaseResult> =
        safeCall { api.playPurchase(buildJsonObject { put("product_id", productId); put("purchase_token", token) }) }
    suspend fun enrollments(status: String?, courseId: Long? = null, q: String? = null, kind: String? = null, requester: String? = null): Outcome<List<Enrollment>> =
        safeCall { api.enrollments(status, courseId, q?.trim()?.ifBlank { null }, kind, requester) }
    /** teachers: subject id → teacher id (null = no teacher), only for class join requests. */
    suspend fun approve(id: Long, days: Int?, teachers: Map<Long, Long?>? = null): Outcome<Enrollment> = safeCall {
        api.approveEnrollment(id, buildJsonObject {
            days?.let { put("days", it) }
            teachers?.let { t -> put("teachers", teacherArray(t)) }
        })
    }
    suspend fun reject(id: Long, note: String?): Outcome<Enrollment> =
        safeCall { api.rejectEnrollment(id, buildJsonObject { note?.trim()?.ifBlank { null }?.let { put("admin_note", it) } }) }
    suspend fun revoke(id: Long): Outcome<Enrollment> = safeCall { api.revokeEnrollment(id) }
}

internal fun teacherArray(t: Map<Long, Long?>) = buildJsonArray {
    t.forEach { (subject, teacher) -> add(buildJsonObject { put("subject_id", subject); if (teacher != null) put("teacher_id", teacher) else put("teacher_id", JsonNull) }) }
}

/** v1.4 open sign-up: every class with join requests, and each student's subject teachers. */
@Singleton
class ClassRepository @Inject constructor(private val api: LfaApi) {
    suspend fun list(): Outcome<List<ClassInfo>> = safeCall { api.classes() }
    suspend fun get(id: Long): Outcome<ClassInfo> = safeCall { api.classInfo(id) }
    // v1.9: the admin archives (hides, keeps everything) or deletes a class for good (typing its name)
    suspend fun setArchived(id: Long, on: Boolean) = safeCall { api.updateBatch(id, kotlinx.serialization.json.buildJsonObject { put("is_archived", kotlinx.serialization.json.JsonPrimitive(on)) }) }
    suspend fun delete(id: Long, confirmName: String) = safeCall { api.deleteBatchConfirmed(id, confirmName) }
    /** v1.5: a class with a fee needs the payment screenshot; a free class only a note. */
    suspend fun join(id: Long, p: PaymentInput): Outcome<ClassInfo> = safeCall { api.joinClass(id, p.json()) }
    suspend fun cancel(id: Long): Outcome<ClassInfo> = safeCall { api.cancelJoin(id) }
    suspend fun teacherOptions(): Outcome<List<TeacherOption>> = safeCall { api.teacherOptions() }
    suspend fun studentTeachers(studentId: Long): Outcome<StudentTeachers> = safeCall { api.studentTeachers(studentId) }
    suspend fun saveStudentTeachers(studentId: Long, batchId: Long, teachers: Map<Long, Long?>): Outcome<StudentTeachers> = safeCall {
        api.saveStudentTeachers(studentId, buildJsonObject { put("batch_id", batchId); put("teachers", teacherArray(teachers)) })
    }
    suspend fun setSubjectTeacher(subjectId: Long, teacherId: Long?): Outcome<Subject> =
        safeCall { api.updateSubject(subjectId, buildJsonObject { put("teacher_id", teacherId ?: 0L) }) }
}
