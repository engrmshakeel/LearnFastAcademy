package site.learnfastacademy.app.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/*
 * Domain models for Learn Fast Academy v1.0.
 * Pure Kotlin (kotlinx.serialization annotations only) so they are shared by
 * the data layer (JSON from learnfastacademy.site, snake_case mapped globally)
 * and the UI layer without Android dependencies.
 */

enum class Role { admin, teacher, student }

@Serializable
data class User(
    val id: Long,
    val role: Role,
    val name: String,
    val email: String? = null,
    val phone: String? = null,
    val rollNo: String? = null,
    val handle: String? = null,
    val showFullName: Boolean = true,
    val avatarFileId: Long? = null,
    val batchIds: List<Long> = emptyList(),
    val isActive: Boolean = true,
    val guardianPhone: String? = null,
    val temporaryPassword: String? = null,
    // v1.3
    val whatsapp: String? = null,
    val approvalStatus: String = "approved",
    val isAdmin: Boolean = false,
    val createdAt: String? = null,
    val profile: UserProfile? = null,
    val settings: AccessSettings? = null,
    // v1.4: co-admin = teacher with extended admin access, granted by the main admin
    val isMainAdmin: Boolean = false,
    val extendedAccess: Boolean = false,
    // v1.6
    val username: String? = null,
    val studentCode: String? = null,        // Student ID, e.g. LFA-00042
    val permissions: Map<String, Boolean>? = null, // v1.6 stage 2 (from GET /me)
    // v2.1
    val mustChangePassword: Boolean = false,  // temporary password from the academy: choose your own first
    val showCredits: Boolean = true,          // the main admin can hide About & Credits for this person
    val loginMessage: String? = null,         // sign-in details to copy / send on WhatsApp (shown once)
    // v2.6
    val profileCompletion: ProfileCompletion? = null, // students: "Complete your profile" card (from GET /me)
) {
    /** v2.6: a teacher who signed up and waits for the academy's approval — can look around and take free courses. */
    val isPendingTeacher get() = role == Role.teacher && approvalStatus == "pending"
    /** v1.6 per-user permission; the server checks it too. Older servers send none = allowed. */
    fun can(perm: String) = permissions?.get(perm) != false
    val isCoAdmin get() = isAdmin && !mainAdmin
    /** Admins get every teacher feature ("all access") plus the admin panel. */
    val isTeacher get() = role != Role.student
    val admin get() = isAdmin || role == Role.admin
    val mainAdmin get() = isMainAdmin || role == Role.admin
    val roleLabel get() = when (role) {
        Role.admin -> "Admin"
        Role.teacher -> if (extendedAccess) "Teacher · Co-admin" else "Teacher"
        Role.student -> "Student"
    }
}

/** Sign-up details (v1.3). Students fill class/subjects/timing/parent; teachers qualification/experience/bio. */
@Serializable
data class UserProfile(
    val classLevel: String? = null,
    val subjects: String? = null,
    val preferredTiming: String? = null,
    val parentName: String? = null,
    val area: String? = null,
    val qualification: String? = null,
    val experienceYears: Int? = null,
    val bio: String? = null,
    // v1.6
    val fatherName: String? = null,
    val dob: String? = null,
    val gender: String? = null,
    val school: String? = null,
    val guardianWhatsapp: String? = null,
    val skills: String? = null,
    val otherSkills: String? = null,
    val skillInterests: String? = null, // v2.1 freelancing / professional courses the student wants
    // v2.6
    val freelanceInterest: Boolean? = null, // false = hide Freelancing Courses; null = never asked (shown)
    val quranInterests: String? = null,     // Arabic / Quran courses to learn (student) or teach (teacher)
)

/** v2.6 how complete a student's profile is; [missing] lists the details still to add (a reminder only). */
@Serializable
data class ProfileCompletion(val percent: Int = 100, val missing: List<MissingField> = emptyList())

@Serializable
data class MissingField(val field: String, val label: String)

// ---------------------------------------------------------------- v1.6 stage 3: invoices and fee payments
@Serializable
data class StudentInfo(val id: Long, val studentCode: String? = null, val name: String? = null, val rollNo: String? = null,
                       val phone: String? = null, val parentName: String? = null, val `class`: String? = null, val batch: String? = null)

@Serializable
data class Invoice(
    val id: Long, val invoiceNo: String? = null, val period: String, val batchId: Long = 0, val batchName: String? = null,
    val amount: Double = 0.0, val paidAmount: Double = 0.0, val balance: Double = 0.0, val status: String = "due",
    val dueDate: String? = null, val paidAt: String? = null, val pendingPayment: Boolean = false,
)

@Serializable
data class FeePaymentChecks(
    val amountMatches: Boolean? = null, val receiptAmountMatches: Boolean? = null, val accountMatches: Boolean? = null,
    val refOnReceipt: Boolean? = null, val duplicateRef: Boolean = false, val duplicateImage: Boolean = false,
)

@Serializable
data class FeePayment(
    val id: Long, val ref: String, val studentId: Long = 0, val studentName: String? = null, val rollNo: String? = null,
    val feeId: Long? = null, val invoiceNo: String? = null, val period: String? = null, val batchName: String? = null,
    val amount: Double = 0.0, val method: String = "", val methodLabel: String? = null, val txnRef: String = "", val paidOn: String? = null,
    val proofFileId: Long? = null, val note: String? = null, val status: String = "pending", val statusLabel: String? = null,
    val adminNote: String? = null, val decidedAt: String? = null, val receiptNo: String? = null, val createdAt: String? = null,
    val studentPhone: String? = null, val invoiceBalance: Double? = null, val checks: FeePaymentChecks? = null,
)

@Serializable
data class FeeOverview(val student: StudentInfo, val outstanding: Double = 0.0, val invoices: List<Invoice> = emptyList(),
                       val payments: List<FeePayment> = emptyList())

/** v1.6 stage 2: one permission as the admin's permission screen shows it. */
@Serializable
data class PermissionItem(val key: String, val group: String, val label: String, val hint: String? = null,
                          val default: Boolean = true, val allowed: Boolean = true, val customised: Boolean = false)

@Serializable
data class UserPermissions(val userId: Long, val editable: Boolean = false, val isCoAdmin: Boolean = false,
                           val permissions: List<PermissionItem> = emptyList())

/** v1.6 one item of an admin-managed list (class levels, subjects, course types, categories, skills). */
@Serializable
data class LookupItem(val id: Long, val kind: String, val name: String, val group: String? = null, val seq: Int = 0, val isActive: Boolean = true)

@Serializable
data class Lookups(
    val classLevel: List<LookupItem> = emptyList(),
    val subject: List<LookupItem> = emptyList(),
    val courseType: List<LookupItem> = emptyList(),
    val freelanceCategory: List<LookupItem> = emptyList(),
    val teacherSkill: List<LookupItem> = emptyList(),
)

/** v1.6 the academy's payment accounts (JazzCash, Bank Al Habib) shown with copy buttons. */
@Serializable
data class PaymentAccount(val method: String, val label: String, val title: String, val number: String, val bank: String? = null)

/** v1.6 public site settings used by the app. */
@Serializable
data class SiteConfig(
    val academyPhone: String? = null,
    val academyWhatsapp: String? = null,       // v1.8: set by the admin
    val academyWhatsappIntl: String? = null,
    val paymentAccounts: List<PaymentAccount> = emptyList(),
    val paymentInstructions: String? = null,
    val studentSignupEnabled: Boolean = true,
    val teacherSignupEnabled: Boolean = true,
)

/** v1.6 notification inbox. */
@Serializable
data class AppNotification(val id: Long, val kind: String, val title: String, val body: String? = null, val link: String? = null,
                           val read: Boolean = false, val createdAt: String? = null)

@Serializable
data class NotificationPage(val unread: Int = 0, val items: List<AppNotification> = emptyList())

@Serializable
data class UnreadCount(val unread: Int = 0)

/** Academy-wide on/off switches, managed in the admin panel. */
@Serializable
data class AccessSettings(
    val studentSignupEnabled: Boolean = true,
    val teacherSignupEnabled: Boolean = true,
    val studentApprovalRequired: Boolean = false,
    val teacherApprovalRequired: Boolean = true,
    val studentsAccessEnabled: Boolean = true,
    val discussionEnabled: Boolean = true,
    val discussionStudentsCanPost: Boolean = true,
    // v1.4
    val teacherContactVisible: Boolean = true,
    val liveClassesEnabled: Boolean = true,
    val leadFormsEnabled: Boolean = true,
    val coursesEnabled: Boolean = true,
    val notificationsRequired: Boolean = false, // v1.9: the app cannot be used until phone notifications are allowed
)

@Serializable
data class UsernameSuggestion(val username: String = "", val available: Boolean = true) // v2.6 GET /auth/username

/** auth/register answers either tokens (signed in) or pending=true (waiting for approval; since 2.6 teachers also get tokens). */
@Serializable
data class RegisterResult(
    val pending: Boolean = false,
    val message: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresIn: Long = 0,
    val user: User? = null,
)

@Serializable
data class AdminSummary(
    val students: Int = 0,
    val teachers: Int = 0,
    val pending: Int = 0,
    val inactive: Int = 0,
    val batches: Int = 0,
    val messagesToday: Int = 0,
    val coAdmins: Int = 0,
    val leadsNew: Int = 0,
    val liveNow: Int = 0,
    val eduPending: Int = 0, // v2.0 Education updates waiting for review
    val enrollmentsPending: Int = 0,
    val courses: Int = 0,
    val teacherRequestsPending: Int = 0,
    val settings: AccessSettings = AccessSettings(),
)

// ---------------------------------------------------------------- v1.4 live online classes
@Serializable
data class LiveClass(
    val id: Long,
    val batchId: Long,
    val batchName: String? = null,
    val title: String,
    val description: String? = null,
    val startsAt: String,
    val endsAt: String? = null,
    val durationMin: Int = 60,
    val status: String = "scheduled", // scheduled | live | ended | cancelled
    val startedAt: String? = null,
    val endedAt: String? = null,
    val teacherName: String? = null,
    val joinedCount: Int? = null,
    val iJoined: Boolean = false,
    val canJoin: Boolean = false,
    val canManage: Boolean = false,
    val attendees: List<LiveAttendee>? = null,
    val absent: List<LiveAbsent>? = null,
) {
    val isLive get() = status == "live"
    val isOpen get() = status == "scheduled" || status == "live"
}

@Serializable
data class LiveAttendee(val userId: Long, val name: String, val rollNo: String? = null, val role: String = "student",
                        val firstJoinedAt: String = "", val lastJoinedAt: String = "", val joins: Int = 1)

@Serializable
data class LiveAbsent(val userId: Long, val name: String, val rollNo: String? = null)

@Serializable
data class LiveJoin(val url: String, val appUrl: String, val room: String, val server: String, val displayName: String,
                    val isModerator: Boolean = false, val liveClass: LiveClass? = null, val embed: LiveEmbed? = null)

/** v1.5: JaaS room opened inside the app (null when the server has no JaaS keys: open [LiveJoin.url] in the browser). */
@Serializable
data class LiveEmbed(val provider: String = "jaas", val domain: String, val room: String, val jwt: String, val scriptUrl: String,
                     val displayName: String = "", val subject: String = "", val isModerator: Boolean = false, val url: String = "")

// ---------------------------------------------------------------- v1.4 teacher contacts (student home)
@Serializable
data class MyTeachers(val contactVisible: Boolean = false, val teachers: List<TeacherContact> = emptyList())

@Serializable
data class TeacherContact(
    val id: Long, val name: String, val isAdmin: Boolean = false, val batches: String? = null, val qualification: String? = null,
    val subjects: String? = null, val experienceYears: Int? = null, val phone: String? = null, val whatsapp: String? = null, val email: String? = null,
)

// ---------------------------------------------------------------- v1.4 paid courses
/** A paid course is a batch with a price; its lessons unlock after an approved enrolment. */
@Serializable
data class Course(
    val id: Long, val name: String, val grade: String? = null, val description: String? = null,
    val price: Double = 0.0, val accessDays: Int? = null, val isPublished: Boolean = false, val isArchived: Boolean = false,
    val teacherName: String? = null, val videoCount: Int = 0, val materialCount: Int = 0, val testCount: Int = 0, val chapterCount: Int = 0,
    val playProductId: String? = null, val playAccountTag: String? = null, // v2.5 Google Play Billing
    val studentCount: Int? = null, val pendingCount: Int? = null,
    val myStatus: String? = null,          // none | pending | active | rejected | expired | cancelled (students)
    val myExpiresAt: String? = null, val hasAccess: Boolean = false,
    val outline: List<CourseSubject>? = null, val paymentInstructions: String? = null, val myRequest: Enrollment? = null,
    val canEdit: Boolean = false,          // v1.5: teaches it (a teacher who only bought access can view, not edit)
    // v1.6
    val courseTypeId: Long? = null, val courseTypeName: String? = null,
    val categoryId: Long? = null, val categoryName: String? = null,
    val durationText: String? = null, val isProfessional: Boolean = false,
    val paymentAccounts: List<PaymentAccount> = emptyList(),
) {
    val isFree get() = price <= 0.0
    val accessLabel get() = accessDays?.let { "$it days access" } ?: "Lifetime access"
    val lessonCount get() = outline?.sumOf { it.chapters.size } ?: chapterCount
}

@Serializable
data class CourseSubject(val id: Long, val name: String, val chapters: List<CourseChapter> = emptyList())

@Serializable
data class CourseChapter(val id: Long, val title: String, val videos: List<String> = emptyList(), val materials: List<String> = emptyList())

@Serializable
data class Enrollment(
    val id: Long, val courseId: Long, val courseName: String? = null, val studentId: Long, val studentName: String? = null,
    val rollNo: String? = null, val studentPhone: String? = null, val studentWhatsapp: String? = null,
    val status: String, val amount: Double? = null, val method: String? = null, val txnRef: String? = null,
    val note: String? = null, val adminNote: String? = null, val requestedAt: String = "", val decidedAt: String? = null, val expiresAt: String? = null,
    val kind: String = "course",            // v1.4: course | class (join request for a tuition class)
    // v1.5 payment screenshot and teacher requests
    val requesterRole: String? = null, val freeRequest: Boolean = false, val proofFileId: Long? = null,
    val expectedAmount: Double? = null, val checks: PaymentChecks? = null,
) {
    val isClass get() = kind == "class"
    val byTeacher get() = requesterRole == "teacher"
    val methodLabel get() = when (method) {
        "jazzcash" -> "JazzCash"; "easypaisa" -> "Easypaisa"; "bank" -> "Bank transfer"; "cash" -> "Cash"
        "admin" -> "Enrolled by admin"; "free" -> "Free course"; "free_request" -> "Asks for free access"
        "teacher" -> "Added by a teacher"; else -> method ?: ""
    }
}

/** v1.5: what the server found on the payment screenshot, for the admin. */
@Serializable
data class PaymentChecks(
    val amountSeen: Double? = null, val amountMatches: Boolean? = null, val accountMatches: Boolean? = null,
    val refOnReceipt: Boolean? = null, val duplicateRef: Boolean = false, val duplicateImage: Boolean = false,
    val receipt: ReceiptFields? = null,
)

/** v1.5: fields read from receipt text (POST /payments/read). */
@Serializable
data class ReceiptFields(
    val method: String? = null, val amount: Double? = null, val txnRef: String? = null, val date: String? = null,
    val sender: String? = null, val receiver: String? = null, val account: String? = null, val looksLikeReceipt: Boolean = false,
)

/** v1.5: a teacher asks the admin to add / remove a student or to teach a subject. */
@Serializable
data class TeacherRequest(
    val id: Long, val kind: String, val status: String, val teacherId: Long, val teacherName: String? = null,
    val batchId: Long, val batchName: String? = null, val isCourse: Boolean = false,
    val subjectId: Long? = null, val subjectName: String? = null, val currentTeacherName: String? = null,
    val studentId: Long? = null, val studentName: String? = null, val rollNo: String? = null,
    val note: String? = null, val adminNote: String? = null, val requestedAt: String = "", val decidedAt: String? = null,
) {
    val title get() = when (kind) { "add_student" -> "Add student"; "remove_student" -> "Remove student"; else -> "Teach subject" }
    val what get() = when (kind) {
        "teach_subject" -> "Teach $subjectName in $batchName" + (currentTeacherName?.let { " (now: $it)" } ?: "")
        "add_student" -> "Add $studentName${rollNo?.let { " #$it" } ?: ""} to $batchName"
        else -> "Remove $studentName${rollNo?.let { " #$it" } ?: ""} from $batchName"
    }
}

/** v1.5: an academy student a teacher can ask to add to their class. */
@Serializable
data class DirectoryStudent(val id: Long, val name: String, val rollNo: String? = null, val classLevel: String? = null,
                            val area: String? = null, val requestPending: Boolean = false)

// ---------------------------------------------------------------- v1.4 open sign-up: classes and subject teachers
@Serializable
data class ClassInfo(
    val id: Long, val name: String, val grade: String? = null, val timeSlot: String? = null, val days: String? = null,
    val locationNote: String? = null, val monthlyFee: Double? = null, val isArchived: Boolean = false,
    val subjects: List<ClassSubject> = emptyList(), val studentCount: Int? = null, val pendingCount: Int? = null,
    val myStatus: String? = null,           // none | pending | active | rejected | cancelled (students)
    val hasAccess: Boolean = false, val paymentInstructions: String? = null, val myRequest: Enrollment? = null,
    val teacherOptions: List<TeacherOption>? = null,
    val iTeach: Boolean = false,            // v1.5: the signed-in teacher teaches in this class
    val paymentAccounts: List<PaymentAccount> = emptyList(), // v1.6
) {
    val timing get() = listOfNotNull(days, timeSlot).joinToString(" · ")
}

@Serializable
data class ClassSubject(
    val id: Long, val name: String, val colorHex: String? = null, val teacherId: Long? = null, val teacherName: String? = null,
    val myTeacherId: Long? = null, val myTeacherName: String? = null,
    val iTeach: Boolean = false, val myTeachRequest: String? = null, // v1.5 (teachers)
)

@Serializable
data class TeacherOption(val id: Long, val name: String, val isAdmin: Boolean = false)

@Serializable
data class StudentClass(val id: Long, val name: String, val isCourse: Boolean = false, val accessUntil: String? = null, val subjects: List<ClassSubject> = emptyList())

@Serializable
data class StudentTeachers(val classes: List<StudentClass> = emptyList(), val teacherOptions: List<TeacherOption> = emptyList())

// ---------------------------------------------------------------- v1.4 website ad leads (admin)
@Serializable
data class Lead(
    val id: Long, val kind: String, val name: String, val phone: String, val whatsapp: String? = null, val city: String? = null,
    val area: String? = null, val classLevel: String? = null, val subjects: String? = null, val mode: String? = null,
    val preferredTiming: String? = null, val budget: String? = null, val qualification: String? = null, val experienceYears: Int? = null,
    val message: String? = null, val status: String = "new", val adminNote: String? = null,
    val utmSource: String? = null, val utmCampaign: String? = null, val createdAt: String = "",
) {
    val kindLabel get() = if (kind == "become_tutor") "Become a tutor" else "Find a tutor"
}

@Serializable
data class DiscussionMessage(
    val id: Long,
    val batchId: Long,
    val authorId: Long,
    val authorName: String,
    val authorRole: String = "student",
    val body: String = "",
    val isDeleted: Boolean = false,
    val isPinned: Boolean = false,
    val isMine: Boolean = false,
    val replyTo: Long? = null,
    val replyPreview: String? = null,
    val replyAuthor: String? = null,
    val createdAt: String = "",
)

@Serializable
data class DiscussionPage(val canPost: Boolean = false, val messages: List<DiscussionMessage> = emptyList(), val blocked: List<NamedId> = emptyList() /* v2.5 */)

@Serializable
data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
    val user: User,
)

// ---------------------------------------------------------------- batches
@Serializable
data class Batch(
    val id: Long,
    val name: String,
    val grade: String? = null,
    val timeSlot: String? = null,
    val days: String? = null,
    val locationNote: String? = null,
    val monthlyFee: Double? = null,
    val isArchived: Boolean = false,
    val studentCount: Int = 0,
    val subjects: List<Subject> = emptyList(),
    val isCourse: Boolean = false,
)

@Serializable
data class Subject(
    val id: Long,
    val batchId: Long = 0,
    val name: String,
    val colorHex: String? = null,
    val seq: Int = 0,
    val chapterCount: Int = 0,
    val teacherId: Long? = null,            // v1.4 the subject's usual teacher
    val teacherName: String? = null,
)

@Serializable
data class Chapter(
    val id: Long,
    val subjectId: Long,
    val title: String,
    val seq: Int = 0,
    val tags: List<String> = emptyList(),
    val materialCount: Int = 0,
    val videoCount: Int = 0,
)

@Serializable
data class ClassSession(
    val id: Long,
    val batchId: Long,
    val sessionDate: String,
    val startTime: String? = null,
    val endTime: String? = null,
    val topic: String? = null,
    val notes: String? = null,
    val subjectId: Long? = null,
    val subjectName: String? = null,
    val chapterId: Long? = null,
    val presentCount: Int = 0,
    val markedCount: Int = 0,
)

@Serializable
data class AttendanceRow(
    val studentId: Long,
    val name: String,
    val rollNo: String? = null,
    val status: String? = null,
    val remark: String? = null,
)

@Serializable
data class MyAttendance(val attendancePercent: Double? = null, val sessions: List<MyAttendanceSession> = emptyList())

@Serializable
data class MyAttendanceSession(val sessionId: Long, val batchId: Long, val sessionDate: String, val topic: String? = null, val status: String? = null)

// ---------------------------------------------------------------- files & citations
@Serializable
data class RemoteFile(
    val id: Long,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val purpose: String? = null,
)

@Serializable
data class SignedUrl(val url: String, val expiresIn: Long, val mime: String, val sizeBytes: Long)

@Serializable
data class UploadSession(
    val uploadId: String,
    val status: String,
    val chunkBytes: Long,
    val totalChunks: Int,
    val missingChunks: List<Int>,
    val fileId: Long? = null,
)

/** "Book title, Author — Ch. X, p. 42 (@ 03:15)" — tap to open the PDF at that page. */
@Serializable
data class Citation(
    val id: Long? = null,
    val materialId: Long? = null,
    val bookTitle: String,
    val author: String? = null,
    val publisher: String? = null,
    val chapterLabel: String? = null,
    val page: Int? = null,
    val videoId: Long? = null,
    val timestampSec: Int? = null,
    val note: String? = null,
) {
    fun label(): String = buildString {
        append(bookTitle)
        author?.takeIf { it.isNotBlank() }?.let { append(", ").append(it) }
        chapterLabel?.takeIf { it.isNotBlank() }?.let { append(" — ").append(it) }
        page?.let { append(", p. ").append(it) }
        timestampSec?.let { append(" (@ ").append("%d:%02d".format(it / 60, it % 60)).append(")") }
    }
}

// ---------------------------------------------------------------- library
@Serializable
data class Material(
    val id: Long,
    val batchId: Long,
    val subjectId: Long? = null,
    val subjectName: String? = null,
    val chapterId: Long? = null,
    val chapterTitle: String? = null,
    val kind: String,
    val title: String,
    val author: String? = null,
    val publisher: String? = null,
    val edition: String? = null,
    val description: String? = null,
    val fileId: Long,
    val sizeBytes: Long = 0,
    val sha256: String? = null,
    val pageCount: Int? = null,
    val seq: Int = 0,
    val updatedAt: String? = null,
    val citations: List<Citation> = emptyList(),
)

// ---------------------------------------------------------------- videos
@Serializable
data class VideoMarker(val title: String, val positionSec: Int)

@Serializable
data class VideoLesson(
    val id: Long,
    val batchId: Long,
    val subjectId: Long? = null,
    val subjectName: String? = null,
    val chapterId: Long? = null,
    val chapterTitle: String? = null,
    val title: String,
    val description: String? = null,
    val fileId: Long,
    val mime: String = "video/mp4",
    val sizeBytes: Long = 0,
    val thumbnailFileId: Long? = null,
    val durationSec: Int? = null,
    val allowDownload: Boolean = true,
    val seq: Int = 0,
    val markers: List<VideoMarker> = emptyList(),
    val citations: List<Citation> = emptyList(),
    val myPositionSec: Int = 0,
    val myCompleted: Boolean = false,
    val createdAt: String? = null,
)

// ---------------------------------------------------------------- assignments
@Serializable
data class Assignment(
    val id: Long,
    val batchId: Long,
    val subjectId: Long? = null,
    val subjectName: String? = null,
    val chapterId: Long? = null,
    val chapterTitle: String? = null,
    val title: String,
    val instructions: String? = null,
    val promptFileId: Long? = null,
    val dueAt: String,
    val maxMarks: Double? = null,
    val allowLate: Boolean = true,
    val citations: List<Citation> = emptyList(),
    // student view
    val myStatus: String? = null,
    val mySubmissionId: Long? = null,
    val myMarks: Double? = null,
    // teacher view
    val studentCount: Int = 0,
    val submittedCount: Int = 0,
    val reviewedCount: Int = 0,
)

@Serializable
data class SubmissionStatusRow(
    val studentId: Long,
    val name: String,
    val rollNo: String? = null,
    val submissionId: Long? = null,
    val status: String,
    val submittedAt: String? = null,
    val marks: Double? = null,
    val grade: String? = null,
    val fileCount: Int = 0,
)

@Serializable
data class Submission(
    val id: Long,
    val assignmentId: Long,
    val assignmentTitle: String,
    val studentId: Long,
    val studentName: String,
    val note: String? = null,
    val status: String,
    val submittedAt: String,
    val marks: Double? = null,
    val maxMarks: Double? = null,
    val grade: String? = null,
    val feedback: String? = null,
    val reviewedAt: String? = null,
    val files: List<RemoteFile> = emptyList(),
)

// ---------------------------------------------------------------- tests
@Serializable
data class TestInfo(
    val id: Long,
    val batchId: Long,
    val subjectId: Long? = null,
    val subjectName: String? = null,
    val chapterId: Long? = null,
    val chapterTitle: String? = null,
    val title: String,
    val instructions: String? = null,
    val durationMin: Int = 30,
    val negativeMarking: Boolean = false,
    val negativeMarks: Double = 0.25,
    val passPercent: Double = 40.0,
    val availableFrom: String? = null,
    val availableUntil: String? = null,
    val shuffleQuestions: Boolean = false,
    val isPublished: Boolean = false,
    val showAnswersAfter: Boolean = true,
    val questionCount: Int = 0,
    val totalMarks: Double = 0.0,
    val attemptCount: Int = 0,
    val state: String = "draft",
    val myAttemptId: Long? = null,
    val myStatus: String? = null,
    val myPercent: Double? = null,
)

@Serializable
data class Question(
    val id: Long = 0,
    val qtype: String = "mcq",
    val body: String,
    val options: List<String> = emptyList(),
    val marks: Double = 1.0,
    val topicTag: String? = null,
    val seq: Int = 0,
    val chapterId: Long? = null,
    val correctIndex: Int? = null,
    val correctText: String? = null,
    val explanation: String? = null,
    val citations: List<Citation> = emptyList(),
)

@Serializable
data class SavedAnswer(
    val questionId: Long,
    val selectedIndex: Int? = null,
    val answerText: String? = null,
    val markedReview: Boolean = false,
)

@Serializable
data class AttemptSession(
    val attemptId: Long,
    val test: TestInfo,
    val serverTime: String,
    val deadlineAt: String,
    val remainingSec: Long,
    val questions: List<Question>,
    val savedAnswers: List<SavedAnswer> = emptyList(),
)

@Serializable
data class ReviewedQuestion(
    val id: Long,
    val qtype: String,
    val body: String,
    val options: List<String> = emptyList(),
    val marks: Double,
    val topicTag: String? = null,
    val selectedIndex: Int? = null,
    val answerText: String? = null,
    val isCorrect: Boolean? = null,
    val marksAwarded: Double = 0.0,
    val correctIndex: Int? = null,
    val correctText: String? = null,
    val explanation: String? = null,
    val citations: List<Citation> = emptyList(),
)

@Serializable
data class AttemptResult(
    val attemptId: Long,
    val testId: Long,
    val studentId: Long,
    val startedAt: String? = null,
    val submittedAt: String? = null,
    val timeTakenSec: Int = 0,
    val score: Double = 0.0,
    val maxScore: Double = 0.0,
    val percent: Double = 0.0,
    val passed: Boolean = false,
    val xp: Int = 0,
    val correct: Int = 0,
    val wrong: Int = 0,
    val skipped: Int = 0,
    val rankInTest: Int? = null,
    val autoSubmitted: Boolean = false,
    val testTitle: String? = null,
    val subjectName: String? = null,
    val name: String? = null,
    val rollNo: String? = null,
    val test: TestInfo? = null,
    val participants: Int = 0,
    val answersRevealed: Boolean = false,
    val questions: List<ReviewedQuestion> = emptyList(),
)

@Serializable
data class TestResults(
    val test: TestInfo,
    val attempts: List<AttemptResult>,
    val notAttempted: List<JsonObject> = emptyList(),
)

@Serializable
data class ImportReport(
    val validCount: Int,
    val errorCount: Int,
    val errors: List<ImportError> = emptyList(),
    val preview: List<Question> = emptyList(),
    val imported: Int = 0,
)

@Serializable
data class ImportError(val row: Int, val message: String)

// ---------------------------------------------------------------- stats
@Serializable
data class BatchRank(val batchId: Long, val batchName: String, val rank: Int, val of: Int)

@Serializable
data class RankPoint(val date: String, val testTitle: String, val rank: Int, val participants: Int, val percent: Double)

@Serializable
data class Scoreboard(
    val studentId: Long,
    val testsTaken: Int = 0,
    val avgPercent: Double? = null,
    val bestPercent: Double? = null,
    val totalXp: Int = 0,
    val accuracy: Double? = null,
    val passed: Int = 0,
    val failed: Int = 0,
    val batchRanks: List<BatchRank> = emptyList(),
    val rankTrend: List<RankPoint> = emptyList(),
)

@Serializable
data class LeaderboardEntry(
    val rank: Int,
    val studentId: Long,
    val displayName: String,
    val points: Int,
    val avgPercent: Double,
    val accuracy: Double? = null,
    val testsTaken: Int,
    val isMe: Boolean = false,
)

@Serializable
data class Leaderboard(val scope: String, val metric: String, val batchId: Long, val entries: List<LeaderboardEntry>)

@Serializable
data class ProgressPoint(val date: String, val percent: Double, val testTitle: String, val subject: String? = null)

@Serializable
data class AccuracyRow(
    val subjectId: Long? = null,
    val subject: String? = null,
    val chapterId: Long? = null,
    val chapter: String? = null,
    val answered: Int,
    val accuracy: Double,
)

@Serializable
data class StudyLink(val id: Long, val title: String, val fileId: Long? = null)

@Serializable
data class WeakTopic(
    val chapterId: Long,
    val chapter: String,
    val subject: String,
    val accuracy: Double,
    val materials: List<StudyLink> = emptyList(),
    val videos: List<StudyLink> = emptyList(),
    val citations: List<Citation> = emptyList(),
    val topics: List<String> = emptyList(),
)

@Serializable
data class Improvement(
    val progression: List<ProgressPoint> = emptyList(),
    val subjects: List<AccuracyRow> = emptyList(),
    val chapters: List<AccuracyRow> = emptyList(),
    val weakTopics: List<WeakTopic> = emptyList(),
)

@Serializable
data class StrugglingStudent(
    val studentId: Long,
    val name: String,
    val rollNo: String? = null,
    val avgPercent: Double,
    val declining: Boolean,
    val recent: List<Double> = emptyList(),
)

@Serializable
data class MissedQuestion(val questionId: Long, val body: String, val testTitle: String, val answered: Int, val wrong: Int, val wrongRate: Double)

@Serializable
data class LowChapter(val chapterId: Long, val chapter: String, val subject: String, val answered: Int, val accuracy: Double)

@Serializable
data class StudentAverage(val studentId: Long, val name: String, val tests: Int, val avgPercent: Double? = null)

@Serializable
data class BatchInsights(
    val overview: Map<String, Double?> = emptyMap(),
    val studentAverages: List<StudentAverage> = emptyList(),
    val strugglingStudents: List<StrugglingStudent> = emptyList(),
    val mostMissedQuestions: List<MissedQuestion> = emptyList(),
    val lowScoringChapters: List<LowChapter> = emptyList(),
)

// ---------------------------------------------------------------- notices, fees, doubts
@Serializable
data class Notice(
    val id: Long,
    val batchId: Long? = null,
    val batchName: String? = null,
    val category: String,
    val title: String,
    val body: String,
    val eventAt: String? = null,
    val isPinned: Boolean = false,
    val createdAt: String,
)

@Serializable
data class FeeRecord(
    val id: Long? = null,
    val batchId: Long? = null,
    val batchName: String? = null,
    val studentId: Long? = null,
    val name: String? = null,
    val rollNo: String? = null,
    val period: String? = null,
    val amount: Double? = null,
    val expectedAmount: Double? = null,
    val status: String? = null,
    val dueDate: String? = null,
    val paidAt: String? = null,
    val note: String? = null,
    val invoiceNo: String? = null,   // v1.8: WhatsApp the invoice to the parent
)

@Serializable
data class Doubt(
    val id: Long,
    val title: String,
    val body: String,
    val isResolved: Boolean = false,
    val createdAt: String,
    val authorName: String,
    val authorRole: String,
    val replyCount: Int = 0,
    val replies: List<DoubtReply> = emptyList(),
)

@Serializable
data class DoubtReply(val id: Long, val body: String, val createdAt: String, val authorName: String, val authorRole: String)

@Serializable
data class ChapterContent(
    val chapter: Chapter,
    val materials: List<StudyLink> = emptyList(),
    val videos: List<StudyLink> = emptyList(),
    val assignments: List<JsonObject> = emptyList(),
    val tests: List<JsonObject> = emptyList(),
)

@Serializable
data class AppVersionInfo(
    val app: String,
    val latestVersionName: String,
    val latestVersionCode: Int,
    val minSupportedVersionCode: Int,
    val domain: String,
    // v1.7 in-app update: the signed APK on learnfastacademy.site and its SHA-256 (checked before installing)
    val downloadUrl: String? = null,
    val apkSha256: String? = null,
    val apkSize: Long? = null,
    val releaseNotes: List<String> = emptyList(),
)

// ---------------------------------------------------------------- v1.8 integrations (API keys) and WhatsApp to parents
@Serializable
data class IntegrationList(val integrations: List<Integration> = emptyList(), val changed: List<String> = emptyList())

@Serializable
data class Integration(
    val name: String, val label: String, val hint: String = "", val configured: Boolean = false,
    val fields: List<IntegrationField> = emptyList(), val updatedAt: String? = null, val updatedByName: String? = null, val testable: Boolean = false,
)

/** A secret's value never comes back: only [masked] ("••••1234") and [isSet]. */
@Serializable
data class IntegrationField(
    val key: String, val label: String, val secret: Boolean = false, val multiline: Boolean = false, val placeholder: String = "",
    val isSet: Boolean = false, val source: String? = null, val value: String? = null, val masked: String? = null,
)

@Serializable
data class IntegrationTest(val ok: Boolean = false, val message: String = "")

/** The message the server prepared for a parent; the app opens WhatsApp with it (nothing is sent automatically). */
@Serializable
data class WhatsAppShare(
    val kind: String, val id: Long, val studentName: String? = null, val to: String? = null, val toLabel: String? = null,
    val message: String = "", val link: String = "", val waUrl: String = "", val appUrl: String = "",
)

// ---------------------------------------------------------------- v1.9 News, teacher accounts
@Serializable
data class NewsMedia(val fileId: Long, val kind: String = "image", val mime: String? = null, val name: String? = null, val size: Long? = null)

@Serializable
data class NewsPost(
    val id: Long, val title: String, val body: String = "", val summary: String = "", val videoUrl: String? = null, val youtubeId: String? = null,
    val media: List<NewsMedia> = emptyList(), val isPublished: Boolean = true, val isPinned: Boolean = false,
    val publishedAt: String? = null, val createdAt: String? = null, val authorName: String? = null,
)

@Serializable
data class TeacherAccount(
    val id: Long, val name: String, val phone: String? = null, val email: String? = null, val username: String? = null,
    val isActive: Boolean = true, val approvalStatus: String = "approved", val isCoAdmin: Boolean = false,
    val qualification: String? = null, val skills: String? = null, val subjects: String? = null,
    val classCount: Int = 0, val subjectCount: Int = 0, val classNames: String? = null, val createdAt: String? = null,
)

@Serializable
data class DeleteResult(val deleted: Boolean = false, val itemsMoved: Int = 0)

// ---------------------------------------------------------------- v2.0 Education updates (collected news, admin review)
@Serializable
data class EduCategory(val key: String, val label: String)

@Serializable
data class EduItem(
    val id: Long, val title: String, val summary: String? = null, val url: String, val imageUrl: String? = null,
    val sourceName: String? = null, val lang: String = "en", val category: String = "general", val categoryLabel: String = "",
    val status: String = "approved", val isPinned: Boolean = false, val publishedAt: String? = null, val createdAt: String? = null,
)

@Serializable
data class EduPage(val categories: List<EduCategory> = emptyList(), val items: List<EduItem> = emptyList(), val page: Int = 1, val hasMore: Boolean = false)

@Serializable
data class EduCounts(val pending: Int = 0, val approved: Int = 0, val rejected: Int = 0, val approvedPinned: Int = 0)

@Serializable
data class EduQueue(
    val categories: List<EduCategory> = emptyList(), val counts: EduCounts = EduCounts(), val items: List<EduItem> = emptyList(),
    // v2.3 automatic collection and clean-up
    val autoCheckMinutes: Int = 30, val lastCheckAt: String? = null, val keepApprovedDays: Int = 120,
)

@Serializable
data class EduCleared(val deleted: Int = 0, val status: String = "")

@Serializable
data class EduDecision(val approved: Int = 0, val rejected: Int = 0)

@Serializable
data class EduFetch(val sources: Int = 0, val new: Int = 0, val errors: List<String> = emptyList())

@Serializable
data class EduSource(
    val id: Long, val name: String, val url: String = "", val lang: String = "en", val category: String? = null,
    val educationOnly: Boolean = false, val isActive: Boolean = true, val isGoogle: Boolean = false,
    val lastFetchedAt: String? = null, val lastStatus: String? = null, val lastNew: Int = 0, val pending: Int = 0,
)

@Serializable
data class EduSources(
    val categories: List<EduCategory> = emptyList(), val blockedWords: String = "", val sources: List<EduSource> = emptyList(),
    val autoCheckMinutes: Int = 30, val lastCheckAt: String? = null, // v2.3
    val keepApprovedDays: Int = 120, val keepChoices: List<Int> = listOf(7, 15, 30, 60, 90, 120, 180, 365, 0),
)

@Serializable
data class EduSourceAdded(val source: EduSource, val new: Int = 0)

@Serializable
data class EduSettings(val blockedWords: String = "", val keepApprovedDays: Int = 120, val removed: Int = 0)

// ---------------------------------------------------------------- v2.1 students: sign-in details and delete preview
@Serializable
data class TempLogin(val temporaryPassword: String, val username: String? = null, val loginMessage: String? = null)

@Serializable
data class StudentDeleteCounts(
    val invoices: Int = 0, val payments: Int = 0, val testAttempts: Int = 0, val attendance: Int = 0,
    val homework: Int = 0, val classes: Int = 0, val files: Int = 0,
)

@Serializable
data class StudentDeletePreview(val id: Long, val name: String, val studentCode: String? = null, val willDelete: StudentDeleteCounts = StudentDeleteCounts())

// ============================================================ v2.4 admin content library
@Serializable
data class ContentItem(
    val type: String, val id: Long, val kind: String = "", val title: String, val description: String? = null, val author: String? = null,
    val batchId: Long = 0, val batchName: String? = null, val subjectName: String? = null, val chapterTitle: String? = null,
    val teacherId: Long = 0, val teacherName: String? = null, val createdAt: String? = null, val isArchived: Boolean = false,
    val fileId: Long = 0, val durationSec: Int? = null, val sizeBytes: Long = 0,
)

@Serializable
data class NamedId(val id: Long, val name: String)

@Serializable
data class ContentPage(
    val items: List<ContentItem> = emptyList(), val page: Int = 1, val hasMore: Boolean = false, val total: Int = 0,
    val totalBytes: Long = 0, val archived: Int = 0, val batches: List<NamedId> = emptyList(), val teachers: List<NamedId> = emptyList(),
)

// ============================================================ v2.5 discussion reports (Google Play user-content rules)
@Serializable
data class DiscussionReport(
    val id: Long, val messageId: Long, val body: String = "", val messageRemoved: Boolean = false, val batchId: Long = 0, val batchName: String = "",
    val authorId: Long = 0, val authorName: String = "", val reporterName: String = "", val reason: String? = null, val status: String = "open",
    val reportCount: Int = 1, val createdAt: String? = null, val messageAt: String? = null,
)

@Serializable
data class DiscussionReports(val open: Int = 0, val items: List<DiscussionReport> = emptyList())

@Serializable
data class OkMessage(val reported: Boolean = false, val message: String = "")

// ============================================================ v2.5 Google Play Billing (Play edition)
@Serializable
data class PlayPurchaseResult(val granted: Boolean = false, val pending: Boolean = false, val message: String? = null, val course: Course? = null)
