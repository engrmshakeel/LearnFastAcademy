package site.learnfastacademy.app.ui.navigation

import kotlinx.serialization.Serializable

/* Type-safe navigation graph for Learn Fast Academy v1.4 (see docs/ARCHITECTURE.md §4). */

@Serializable object LoginRoute
@Serializable object RegisterRoute
@Serializable object MainRoute

// Library & video
@Serializable data class PdfViewerRoute(val materialId: Long, val page: Int = 0)
@Serializable data class VideoPlayerRoute(val videoId: Long, val startSec: Int = -1)
@Serializable data class MaterialEditorRoute(val id: Long = 0)
@Serializable object VideoUploadRoute
@Serializable object DownloadsRoute
@Serializable object UploadsRoute

// Academy structure
@Serializable data class BatchDetailRoute(val batchId: Long)
@Serializable data class ChapterRoute(val chapterId: Long, val title: String)
@Serializable data class SessionsRoute(val batchId: Long)
@Serializable data class AttendanceRoute(val sessionId: Long, val title: String)
@Serializable object StudentsRoute
@Serializable data class FeesRoute(val batchId: Long)
@Serializable object MyAttendanceRoute
@Serializable object MyFeesRoute

// Assignments
@Serializable data class AssignmentDetailRoute(val id: Long)
@Serializable data class AssignmentEditorRoute(val id: Long = 0)
@Serializable data class SubmissionsRoute(val assignmentId: Long, val title: String)
@Serializable data class SubmissionReviewRoute(val id: Long)
@Serializable data class CameraCaptureRoute(val assignmentId: Long)

// Tests
@Serializable data class TestEditorRoute(val id: Long = 0)
@Serializable data class ImportQuestionsRoute(val testId: Long)
@Serializable data class TestResultsRoute(val testId: Long)
@Serializable data class ExamRoute(val testId: Long)
@Serializable data class AttemptReviewRoute(val attemptId: Long)

// Progress
@Serializable data class ScoreboardRoute(val studentId: Long, val name: String = "")
@Serializable data class ImprovementRoute(val studentId: Long)
@Serializable data class LeaderboardRoute(val testId: Long = 0)
@Serializable data class InsightsRoute(val batchId: Long)

// Notices & doubts
@Serializable object NoticesRoute
@Serializable data class DoubtsRoute(val chapterId: Long, val title: String)
@Serializable data class DoubtThreadRoute(val id: Long)

// Misc
@Serializable object SettingsRoute
@Serializable object ProfileRoute // v2.6 My profile
@Serializable object CreditsRoute

// v1.3: admin panel, approvals, discussion room, change log
@Serializable data class AdminUserRoute(val userId: Long)
@Serializable object ApprovalsRoute
@Serializable object DiscussionRoute
@Serializable object ChangelogRoute

// v1.4: live online classes, website ad leads
@Serializable object LiveClassesRoute
@Serializable data class LiveClassRoute(val id: Long)
@Serializable object LeadsRoute
@Serializable object CoursesRoute
@Serializable data class CourseRoute(val courseId: Long)
@Serializable object EnrollmentsRoute
@Serializable object ClassesRoute
@Serializable data class ClassRoute(val classId: Long)
// v1.5
@Serializable object TeacherRequestsRoute
@Serializable data class MeetRoute(val liveClassId: Long)
// v1.6
@Serializable object FreelancingRoute
@Serializable object NotificationsRoute
@Serializable object AdminPaymentsRoute
// v1.8
@Serializable object IntegrationsRoute
@Serializable object AcademyContactRoute
// v1.9
@Serializable data class NewsRoute(val tab: String = "academy") // v2.0: "edu" opens Education updates
@Serializable object EduReviewRoute
@Serializable object EduSourcesRoute
@Serializable data class NewsPostRoute(val id: Long)
@Serializable data class NewsEditorRoute(val id: Long = 0)
@Serializable data class BrowserRoute(val url: String, val title: String = "") // v2.2 built-in browser for news links
@Serializable object TeachersRoute
@Serializable object ContentLibraryRoute // v2.4
@Serializable object DiscussionReportsRoute // v2.5
