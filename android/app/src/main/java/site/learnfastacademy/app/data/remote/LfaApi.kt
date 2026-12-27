package site.learnfastacademy.app.data.remote

import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap
import retrofit2.http.Streaming
import retrofit2.http.Url
import site.learnfastacademy.app.domain.model.*

/** REST contract for https://learnfastacademy.site/api (see docs/API.md). */
interface LfaApi {
    // ---- meta / auth -----------------------------------------------------
    @GET("app/version") suspend fun version(): AppVersionInfo
    @POST("auth/login") suspend fun login(@Body body: Map<String, String>): AuthTokens
    @POST("auth/register") suspend fun register(@Body body: JsonObject): RegisterResult
    @GET("auth/username") suspend fun suggestUsername(@retrofit2.http.Query("name") name: String): site.learnfastacademy.app.domain.model.UsernameSuggestion // v2.6
    @POST("auth/logout") suspend fun logout(@Body body: Map<String, String>)
    @GET("me") suspend fun me(): User
    @PATCH("me") suspend fun updateMe(@Body body: JsonObject): User
    @POST("me/password") suspend fun changePassword(@Body body: Map<String, String>)
    @POST("me/password") suspend fun setOwnPassword(@Body body: Map<String, String>): JsonObject // v2.1 after a temporary password

    // ---- v1.6 lists, site settings, notification inbox --------------------------
    @GET("lookups") suspend fun lookups(): Lookups
    // v1.6 stage 3: invoices and fee payments
    @GET("me/fees") suspend fun myFeeOverview(): FeeOverview
    @POST("payments") suspend fun submitPayment(@Body body: JsonObject): FeePayment
    @GET("payments") suspend fun feePayments(@Query("status") status: String? = null, @Query("q") q: String? = null): List<FeePayment>
    @POST("admin/payments/{id}/approve") suspend fun approvePayment(@Path("id") id: Long, @Body body: JsonObject): FeePayment
    @POST("admin/payments/{id}/reject") suspend fun rejectPayment(@Path("id") id: Long, @Body body: JsonObject): FeePayment
    @GET("site/config") suspend fun siteConfig(): SiteConfig
    // v1.8 academy contact / payment accounts, API keys and WhatsApp to parents
    @GET("admin/site-settings") suspend fun siteSettings(): Map<String, String>
    @PUT("admin/site-settings") suspend fun saveSiteSettings(@Body body: JsonObject): Map<String, String>
    @GET("admin/integrations") suspend fun integrations(): IntegrationList
    @PUT("admin/integrations/{name}") suspend fun saveIntegration(@Path("name") name: String, @Body body: JsonObject): IntegrationList
    @DELETE("admin/integrations/{name}") suspend fun clearIntegration(@Path("name") name: String): IntegrationList
    @POST("admin/integrations/{name}/test") suspend fun testIntegration(@Path("name") name: String): IntegrationTest
    @POST("admin/whatsapp/prepare") suspend fun prepareWhatsApp(@Body body: JsonObject): WhatsAppShare
    // v2.0 Education updates
    @GET("edu-news") suspend fun eduNews(@Query("category") category: String? = null, @Query("lang") lang: String? = null,
                                         @Query("q") q: String? = null, @Query("page") page: Int = 1, @Query("limit") limit: Int? = null): EduPage
    @GET("admin/edu-news") suspend fun eduQueue(@Query("status") status: String, @Query("lang") lang: String? = null): EduQueue
    @POST("admin/edu-news/decide") suspend fun eduDecide(@Body body: JsonObject): EduDecision
    @POST("admin/edu-news/clear") suspend fun eduClear(@Body body: JsonObject): EduCleared // v2.3
    @PATCH("admin/edu-news/{id}") suspend fun eduUpdate(@Path("id") id: Long, @Body body: JsonObject): EduItem
    @GET("admin/edu-sources") suspend fun eduSources(): EduSources
    @POST("admin/edu-sources") suspend fun eduAddSource(@Body body: JsonObject): EduSourceAdded
    @PATCH("admin/edu-sources/{id}") suspend fun eduUpdateSource(@Path("id") id: Long, @Body body: JsonObject): EduSource
    @DELETE("admin/edu-sources/{id}") suspend fun eduDeleteSource(@Path("id") id: Long)
    @POST("admin/edu-fetch") suspend fun eduFetch(@Body body: JsonObject): EduFetch
    @PUT("admin/edu-settings") suspend fun eduSaveSettings(@Body body: JsonObject): EduSettings
    // v1.9 News and teacher accounts
    @GET("news") suspend fun news(@Query("all") all: Int? = null, @Query("limit") limit: Int = 30): List<NewsPost>
    @GET("news/{id}") suspend fun newsPost(@Path("id") id: Long): NewsPost
    @POST("news") suspend fun createNews(@Body body: JsonObject): NewsPost
    @PATCH("news/{id}") suspend fun updateNews(@Path("id") id: Long, @Body body: JsonObject): NewsPost
    @DELETE("news/{id}") suspend fun deleteNews(@Path("id") id: Long)
    @GET("admin/teacher-accounts") suspend fun teacherAccounts(@Query("q") q: String? = null, @Query("status") status: String? = null): List<TeacherAccount>
    @POST("admin/teacher-accounts") suspend fun createTeacher(@Body body: JsonObject): User
    @DELETE("admin/teacher-accounts/{id}") suspend fun deleteTeacher(@Path("id") id: Long, @Query("confirm_name") confirmName: String): DeleteResult
    @DELETE("batches/{id}") suspend fun deleteBatchConfirmed(@Path("id") id: Long, @Query("confirm_name") confirmName: String)
    @GET("notifications") suspend fun notifications(@Query("limit") limit: Int = 100): NotificationPage
    @POST("notifications/read") suspend fun markNotificationsRead(@Body body: JsonObject): UnreadCount

    // ---- admin panel & approvals (v1.3) ---------------------------------
    @GET("admin/summary") suspend fun adminSummary(): AdminSummary
    @GET("admin/users") suspend fun adminUsers(@Query("role") role: String? = null, @Query("status") status: String? = null, @Query("q") q: String? = null): List<User>
    @GET("admin/users/{id}") suspend fun adminUser(@Path("id") id: Long): User
    @GET("admin/users/{id}/permissions") suspend fun userPermissions(@Path("id") id: Long): UserPermissions      // v1.6
    @PUT("admin/users/{id}/permissions") suspend fun saveUserPermissions(@Path("id") id: Long, @Body body: JsonObject): UserPermissions
    @PATCH("admin/users/{id}") suspend fun adminUpdateUser(@Path("id") id: Long, @Body body: JsonObject): User
    @POST("admin/users/{id}/reset-password") suspend fun adminResetPassword(@Path("id") id: Long): JsonObject
    @GET("admin/settings") suspend fun adminSettings(): AccessSettings
    @PUT("admin/settings") suspend fun saveAdminSettings(@Body body: JsonObject): AccessSettings
    @GET("approvals") suspend fun approvals(): List<User>
    @POST("approvals/{id}/approve") suspend fun approve(@Path("id") id: Long): User
    @POST("approvals/{id}/reject") suspend fun reject(@Path("id") id: Long): User
    @GET("admin/leads") suspend fun leads(@Query("kind") kind: String? = null, @Query("status") status: String? = null, @Query("q") q: String? = null): List<Lead>
    @PATCH("admin/leads/{id}") suspend fun updateLead(@Path("id") id: Long, @Body body: JsonObject): Lead
    @DELETE("admin/leads/{id}") suspend fun deleteLead(@Path("id") id: Long)

    // v1.4 paid courses
    @GET("courses") suspend fun courses(): List<Course>
    @GET("courses/{id}") suspend fun course(@Path("id") id: Long): Course
    @POST("courses") suspend fun createCourse(@Body body: JsonObject): Course
    @PATCH("courses/{id}") suspend fun updateCourse(@Path("id") id: Long, @Body body: JsonObject): Course
    @DELETE("courses/{id}") suspend fun deleteCourse(@Path("id") id: Long)
    @POST("courses/{id}/enroll") suspend fun enroll(@Path("id") id: Long, @Body body: JsonObject): Course
    @DELETE("courses/{id}/enroll") suspend fun cancelEnrollRequest(@Path("id") id: Long): Course
    @GET("admin/enrollments") suspend fun enrollments(@Query("status") status: String? = null, @Query("course_id") courseId: Long? = null, @Query("q") q: String? = null, @Query("kind") kind: String? = null, @Query("requester") requester: String? = null): List<Enrollment>
    // v1.5 payment screenshots and teacher requests
    @POST("payments/read") suspend fun readReceipt(@Body body: JsonObject): ReceiptFields
    @GET("teacher-requests") suspend fun teacherRequests(@Query("status") status: String? = null, @Query("kind") kind: String? = null): List<TeacherRequest>
    @POST("teacher-requests") suspend fun createTeacherRequest(@Body body: JsonObject): TeacherRequest
    @DELETE("teacher-requests/{id}") suspend fun cancelTeacherRequest(@Path("id") id: Long): TeacherRequest
    @GET("teacher/student-directory") suspend fun studentDirectory(@Query("batch_id") batchId: Long, @Query("q") q: String? = null): List<DirectoryStudent>
    @POST("admin/teacher-requests/{id}/approve") suspend fun approveTeacherRequest(@Path("id") id: Long, @Body body: JsonObject = JsonObject(emptyMap())): TeacherRequest
    @POST("admin/teacher-requests/{id}/reject") suspend fun rejectTeacherRequest(@Path("id") id: Long, @Body body: JsonObject = JsonObject(emptyMap())): TeacherRequest
    // v1.4 open sign-up: classes catalog, join requests and subject teachers
    @GET("classes") suspend fun classes(): List<ClassInfo>
    @GET("classes/{id}") suspend fun classInfo(@Path("id") id: Long): ClassInfo
    @POST("classes/{id}/join") suspend fun joinClass(@Path("id") id: Long, @Body body: JsonObject): ClassInfo
    @DELETE("classes/{id}/join") suspend fun cancelJoin(@Path("id") id: Long): ClassInfo
    @GET("admin/teachers") suspend fun teacherOptions(): List<TeacherOption>
    @GET("admin/users/{id}/teachers") suspend fun studentTeachers(@Path("id") id: Long): StudentTeachers
    @PUT("admin/users/{id}/teachers") suspend fun saveStudentTeachers(@Path("id") id: Long, @Body body: JsonObject): StudentTeachers
    @PATCH("subjects/{id}") suspend fun updateSubject(@Path("id") id: Long, @Body body: JsonObject): Subject
    @POST("admin/enrollments/{id}/approve") suspend fun approveEnrollment(@Path("id") id: Long, @Body body: JsonObject): Enrollment
    @POST("admin/enrollments/{id}/reject") suspend fun rejectEnrollment(@Path("id") id: Long, @Body body: JsonObject): Enrollment
    @POST("admin/enrollments/{id}/revoke") suspend fun revokeEnrollment(@Path("id") id: Long, @Body body: JsonObject = JsonObject(emptyMap())): Enrollment

    // ---- v1.4 live classes & teacher contacts ------------------------------
    @GET("live-classes") suspend fun liveClasses(@Query("batch_id") batchId: Long?, @Query("scope") scope: String = "upcoming"): List<LiveClass>
    @GET("live-classes/{id}") suspend fun liveClass(@Path("id") id: Long): LiveClass
    @POST("live-classes") suspend fun createLiveClass(@Body body: JsonObject): LiveClass
    @PATCH("live-classes/{id}") suspend fun updateLiveClass(@Path("id") id: Long, @Body body: JsonObject): LiveClass
    @DELETE("live-classes/{id}") suspend fun deleteLiveClass(@Path("id") id: Long)
    @POST("live-classes/{id}/end") suspend fun endLiveClass(@Path("id") id: Long): LiveClass
    @POST("live-classes/{id}/join") suspend fun joinLiveClass(@Path("id") id: Long): LiveJoin
    @GET("me/teachers") suspend fun myTeachers(): MyTeachers

    // ---- discussion room (v1.3) -------------------------------------------
    @GET("discussions") suspend fun discussions(@Query("batch_id") batchId: Long, @Query("after_id") afterId: Long? = null, @Query("before_id") beforeId: Long? = null): DiscussionPage
    @POST("discussions") suspend fun postDiscussion(@Body body: JsonObject): DiscussionMessage
    @DELETE("discussions/{id}") suspend fun deleteDiscussion(@Path("id") id: Long)
    @POST("discussions/{id}/pin") suspend fun pinDiscussion(@Path("id") id: Long): DiscussionMessage
    // v2.5 Google Play readiness
    @POST("discussions/{id}/report") suspend fun reportDiscussion(@Path("id") id: Long, @Body body: JsonObject): OkMessage
    @POST("discussions/block") suspend fun blockUser(@Body body: JsonObject): JsonObject
    @DELETE("discussions/block/{id}") suspend fun unblockUser(@Path("id") id: Long)
    @GET("discussions/reports") suspend fun discussionReports(@Query("status") status: String): DiscussionReports
    @POST("discussions/reports/{id}") suspend fun handleReport(@Path("id") id: Long, @Body body: JsonObject): JsonObject
    @POST("me/delete") suspend fun deleteMe(@Body body: JsonObject): JsonObject
    @POST("play/purchases") suspend fun playPurchase(@Body body: JsonObject): PlayPurchaseResult // v2.5 Google Play Billing

    // ---- students (teacher) ---------------------------------------------
    @GET("students") suspend fun students(@Query("q") q: String? = null): List<User>
    @POST("students") suspend fun createStudent(@Body body: JsonObject): User
    @PATCH("students/{id}") suspend fun updateStudent(@Path("id") id: Long, @Body body: JsonObject): User
    @DELETE("students/{id}") suspend fun deactivateStudent(@Path("id") id: Long)
    @POST("students/{id}/reset-password") suspend fun resetPassword(@Path("id") id: Long): JsonObject
    @GET("admin/students/{id}/delete-preview") suspend fun studentDeletePreview(@Path("id") id: Long): StudentDeletePreview // v2.1
    @DELETE("admin/students/{id}") suspend fun deleteStudent(@Path("id") id: Long, @Query("confirm_name") confirmName: String): JsonObject

    // ---- batches / subjects / chapters ---------------------------------
    @GET("batches") suspend fun batches(): List<Batch>
    @GET("batches/{id}") suspend fun batch(@Path("id") id: Long): Batch
    @POST("batches") suspend fun createBatch(@Body body: JsonObject): Batch
    @PATCH("batches/{id}") suspend fun updateBatch(@Path("id") id: Long, @Body body: JsonObject): Batch
    @DELETE("batches/{id}") suspend fun deleteBatch(@Path("id") id: Long)
    @GET("batches/{id}/students") suspend fun batchStudents(@Path("id") id: Long): List<User>
    @POST("batches/{id}/students") suspend fun addBatchStudents(@Path("id") id: Long, @Body body: JsonObject): List<User>
    @DELETE("batches/{id}/students/{sid}") suspend fun removeBatchStudent(@Path("id") id: Long, @Path("sid") studentId: Long)
    @GET("batches/{id}/subjects") suspend fun subjects(@Path("id") batchId: Long): List<Subject>
    @POST("batches/{id}/subjects") suspend fun createSubject(@Path("id") batchId: Long, @Body body: JsonObject): Subject
    @DELETE("subjects/{id}") suspend fun deleteSubject(@Path("id") id: Long)
    @GET("subjects/{id}/chapters") suspend fun chapters(@Path("id") subjectId: Long): List<Chapter>
    @POST("subjects/{id}/chapters") suspend fun createChapter(@Path("id") subjectId: Long, @Body body: JsonObject): Chapter
    @DELETE("chapters/{id}") suspend fun deleteChapter(@Path("id") id: Long)
    @GET("chapters/{id}/content") suspend fun chapterContent(@Path("id") id: Long): ChapterContent

    // ---- sessions & attendance -----------------------------------------
    @GET("batches/{id}/sessions") suspend fun sessions(@Path("id") batchId: Long): List<ClassSession>
    @POST("batches/{id}/sessions") suspend fun createSession(@Path("id") batchId: Long, @Body body: JsonObject): ClassSession
    @GET("sessions/{id}/attendance") suspend fun attendance(@Path("id") sessionId: Long): List<AttendanceRow>
    @PUT("sessions/{id}/attendance") suspend fun saveAttendance(@Path("id") sessionId: Long, @Body body: JsonObject): List<AttendanceRow>
    @GET("me/attendance") suspend fun myAttendance(): MyAttendance

    // ---- files (hosting cloud) -----------------------------------------
    @Multipart @POST("files")
    suspend fun uploadFile(@Part("purpose") purpose: RequestBody, @Part file: MultipartBody.Part): RemoteFile
    @POST("uploads") suspend fun initUpload(@Body body: JsonObject): UploadSession
    @GET("uploads/{id}") suspend fun uploadStatus(@Path("id") id: String): UploadSession
    @PUT("uploads/{id}/chunks/{index}") suspend fun putChunk(@Path("id") id: String, @Path("index") index: Int, @Body chunk: RequestBody): UploadSession
    @POST("uploads/{id}/complete") suspend fun completeUpload(@Path("id") id: String): RemoteFile
    @DELETE("uploads/{id}") suspend fun abortUpload(@Path("id") id: String)
    @GET("files/{id}/url") suspend fun signedUrl(@Path("id") fileId: Long): SignedUrl
    @Streaming @GET("files/{id}/content") suspend fun download(@Path("id") fileId: Long): ResponseBody

    /** Used by the upload worker to create the video/material record once the file is on the server. */
    @POST suspend fun postJson(@Url relativeUrl: String, @Body body: JsonObject): JsonObject

    // ---- materials ------------------------------------------------------
    // v2.4 admin content library
    @GET("admin/content") suspend fun adminContent(@Query("type") type: String? = null, @Query("status") status: String? = null,
                                                   @Query("batch_id") batchId: Long? = null, @Query("teacher_id") teacherId: Long? = null,
                                                   @Query("q") q: String? = null, @Query("page") page: Int = 1): ContentPage
    @PATCH("admin/content/{type}/{id}") suspend fun updateContent(@Path("type") type: String, @Path("id") id: Long, @Body body: JsonObject): ContentItem
    @DELETE("admin/content/{type}/{id}") suspend fun deleteContent(@Path("type") type: String, @Path("id") id: Long, @Query("confirm_title") confirmTitle: String): JsonObject
    @GET("materials") suspend fun materials(@QueryMap filters: Map<String, String>): List<Material>
    @GET("materials/{id}") suspend fun material(@Path("id") id: Long): Material
    @POST("materials") suspend fun createMaterial(@Body body: JsonObject): Material
    @PATCH("materials/{id}") suspend fun updateMaterial(@Path("id") id: Long, @Body body: JsonObject): Material
    @DELETE("materials/{id}") suspend fun deleteMaterial(@Path("id") id: Long)

    // ---- videos -----------------------------------------------------------
    @GET("videos") suspend fun videos(@QueryMap filters: Map<String, String>): List<VideoLesson>
    @GET("videos/{id}") suspend fun video(@Path("id") id: Long): VideoLesson
    @POST("videos") suspend fun createVideo(@Body body: JsonObject): VideoLesson
    @PATCH("videos/{id}") suspend fun updateVideo(@Path("id") id: Long, @Body body: JsonObject): VideoLesson
    @DELETE("videos/{id}") suspend fun deleteVideo(@Path("id") id: Long)
    @PUT("videos/{id}/progress") suspend fun saveVideoProgress(@Path("id") id: Long, @Body body: JsonObject): JsonObject

    // ---- assignments --------------------------------------------------------
    @GET("assignments") suspend fun assignments(@QueryMap filters: Map<String, String>): List<Assignment>
    @GET("assignments/{id}") suspend fun assignment(@Path("id") id: Long): Assignment
    @POST("assignments") suspend fun createAssignment(@Body body: JsonObject): Assignment
    @PATCH("assignments/{id}") suspend fun updateAssignment(@Path("id") id: Long, @Body body: JsonObject): Assignment
    @DELETE("assignments/{id}") suspend fun deleteAssignment(@Path("id") id: Long)
    @GET("assignments/{id}/submissions") suspend fun submissions(@Path("id") id: Long): List<SubmissionStatusRow>
    @PUT("assignments/{id}/submission") suspend fun submit(@Path("id") id: Long, @Body body: JsonObject): Submission
    @GET("submissions/{id}") suspend fun submission(@Path("id") id: Long): Submission
    @POST("submissions/{id}/review") suspend fun review(@Path("id") id: Long, @Body body: JsonObject): Submission

    // ---- tests --------------------------------------------------------------
    @GET("tests") suspend fun tests(@QueryMap filters: Map<String, String>): List<TestInfo>
    @GET("tests/{id}") suspend fun test(@Path("id") id: Long): TestInfo
    @POST("tests") suspend fun createTest(@Body body: JsonObject): TestInfo
    @PATCH("tests/{id}") suspend fun updateTest(@Path("id") id: Long, @Body body: JsonObject): TestInfo
    @DELETE("tests/{id}") suspend fun deleteTest(@Path("id") id: Long)
    @GET("tests/{id}/questions") suspend fun questions(@Path("id") id: Long): List<Question>
    @POST("tests/{id}/questions") suspend fun addQuestion(@Path("id") id: Long, @Body body: JsonObject): Question
    @PATCH("questions/{id}") suspend fun updateQuestion(@Path("id") id: Long, @Body body: JsonObject): Question
    @DELETE("questions/{id}") suspend fun deleteQuestion(@Path("id") id: Long)
    @POST("tests/{id}/import") suspend fun importQuestions(@Path("id") id: Long, @Body body: JsonObject): ImportReport
    @Streaming @GET("tests/{id}/export") suspend fun exportQuestions(@Path("id") id: Long, @Query("format") format: String, @Query("answers") answers: Int): ResponseBody
    @Streaming @GET("tests/{id}/results/export") suspend fun exportResults(@Path("id") id: Long): ResponseBody
    @GET("tests/{id}/results") suspend fun testResults(@Path("id") id: Long): TestResults
    @POST("tests/{id}/attempts") suspend fun startAttempt(@Path("id") testId: Long): AttemptSession
    @PUT("attempts/{id}/answers") suspend fun saveAnswers(@Path("id") attemptId: Long, @Body body: JsonObject): JsonObject
    @POST("attempts/{id}/submit") suspend fun submitAttempt(@Path("id") attemptId: Long, @Body body: JsonObject): AttemptResult
    @GET("attempts/{id}") suspend fun attempt(@Path("id") attemptId: Long): AttemptResult

    // ---- stats --------------------------------------------------------------
    @GET("students/{id}/scoreboard") suspend fun scoreboard(@Path("id") studentId: Long): Scoreboard
    @GET("students/{id}/history") suspend fun history(@Path("id") studentId: Long): List<AttemptResult>
    @GET("students/{id}/improvement") suspend fun improvement(@Path("id") studentId: Long): Improvement
    @GET("leaderboard") suspend fun leaderboard(@QueryMap params: Map<String, String>): Leaderboard
    @GET("batches/{id}/insights") suspend fun insights(@Path("id") batchId: Long): BatchInsights

    // ---- notices / fees / doubts --------------------------------------------
    @GET("notices") suspend fun notices(@Query("since") since: String? = null): List<Notice>
    @POST("notices") suspend fun createNotice(@Body body: JsonObject): Notice
    @DELETE("notices/{id}") suspend fun deleteNotice(@Path("id") id: Long)
    @GET("fees") suspend fun fees(@Query("batch_id") batchId: Long? = null, @Query("period") period: String? = null): List<FeeRecord>
    @PUT("fees") suspend fun upsertFee(@Body body: JsonObject): FeeRecord
    @GET("chapters/{id}/doubts") suspend fun doubts(@Path("id") chapterId: Long): List<Doubt>
    @POST("chapters/{id}/doubts") suspend fun askDoubt(@Path("id") chapterId: Long, @Body body: JsonObject): Doubt
    @GET("doubts/{id}") suspend fun doubt(@Path("id") id: Long): Doubt
    @POST("doubts/{id}/replies") suspend fun replyDoubt(@Path("id") id: Long, @Body body: JsonObject): Doubt
    @PATCH("doubts/{id}") suspend fun resolveDoubt(@Path("id") id: Long, @Body body: JsonObject): Doubt
}
