<?php
declare(strict_types=1);

namespace LFA;

use LFA\Controllers as C;

final class App
{
    public static function routes(): Router
    {
        $r = new Router();

        // ---- meta ---------------------------------------------------------
        $r->get('/health', [C\MetaController::class, 'health'], null);
        $r->get('/app/version', [C\MetaController::class, 'version'], null);

        // ---- auth ---------------------------------------------------------
        $r->post('/auth/register', [C\AuthController::class, 'register'], null);
        $r->get('/auth/username', [C\AuthController::class, 'suggestUsername'], null); // v2.6 username shown while signing up
        $r->post('/auth/login', [C\AuthController::class, 'login'], null);
        $r->post('/auth/refresh', [C\AuthController::class, 'refresh'], null);
        $r->post('/auth/logout', [C\AuthController::class, 'logout'], null);
        $r->get('/me', [C\AuthController::class, 'me']);
        $r->patch('/me', [C\AuthController::class, 'updateMe']);
        $r->post('/me/password', [C\AuthController::class, 'changePassword']);
        $r->get('/me/teachers', [C\AuthController::class, 'myTeachers']);

        // ---- website: public ad forms (v1.4) ------------------------------
        $r->get('/site/config', [C\AdminController::class, 'siteConfig'], null);
        $r->post('/leads', [C\LeadController::class, 'create'], null);
        $r->get('/admin/leads', [C\LeadController::class, 'index'], 'admin:leads.manage');
        $r->get('/admin/leads/export', [C\LeadController::class, 'export'], 'admin:leads.manage');
        $r->patch('/admin/leads/{id}', [C\LeadController::class, 'update'], 'admin:leads.manage');
        $r->delete('/admin/leads/{id}', [C\LeadController::class, 'delete'], 'admin:leads.manage');
        $r->get('/admin/site-settings', [C\AdminController::class, 'siteSettings'], 'admin:settings.manage');
        $r->put('/admin/site-settings', [C\AdminController::class, 'saveSiteSettings'], 'admin:settings.manage');

        // v1.6 managed lists, notification inbox, audit log
        $r->get('/lookups', [C\LookupController::class, 'index'], null);
        $r->get('/admin/lookups', [C\LookupController::class, 'all'], 'admin:settings.manage');
        $r->post('/admin/lookups', [C\LookupController::class, 'create'], 'admin:settings.manage');
        $r->patch('/admin/lookups/{id}', [C\LookupController::class, 'update'], 'admin:settings.manage');
        $r->delete('/admin/lookups/{id}', [C\LookupController::class, 'delete'], 'admin:settings.manage');
        $r->get('/notifications', [C\NotificationController::class, 'index']);
        $r->post('/notifications/read', [C\NotificationController::class, 'markRead']);
        $r->get('/admin/audit', [C\NotificationController::class, 'audit'], 'admin:audit.view');

        // ---- live online classes (v1.4) -----------------------------------
        $r->get('/live-classes', [C\LiveClassController::class, 'index']);
        $r->post('/live-classes', [C\LiveClassController::class, 'create'], 'teacher:teacher.live_classes');
        $r->get('/live-classes/{id}', [C\LiveClassController::class, 'show']);
        $r->patch('/live-classes/{id}', [C\LiveClassController::class, 'update'], 'teacher');
        $r->delete('/live-classes/{id}', [C\LiveClassController::class, 'delete'], 'teacher');
        $r->post('/live-classes/{id}/start', [C\LiveClassController::class, 'start'], 'teacher');
        $r->post('/live-classes/{id}/end', [C\LiveClassController::class, 'end'], 'teacher');
        $r->post('/live-classes/{id}/join', [C\LiveClassController::class, 'join']);
        // v1.4 paid courses
        $r->get('/courses', [C\CourseController::class, 'index']);
        $r->post('/courses', [C\CourseController::class, 'create'], 'admin:courses.manage');
        $r->get('/courses/{id}', [C\CourseController::class, 'show']);
        $r->patch('/courses/{id}', [C\CourseController::class, 'update'], 'admin:courses.manage');
        $r->delete('/courses/{id}', [C\CourseController::class, 'delete'], 'admin:courses.manage');
        $r->post('/courses/{id}/enroll', [C\CourseController::class, 'enroll']);          // v1.5: students and teachers
        $r->delete('/courses/{id}/enroll', [C\CourseController::class, 'cancelRequest']);
        $r->post('/play/purchases', [C\CourseController::class, 'playPurchase']); // v2.5 Google Play Billing (Play edition)
        $r->post('/courses/{id}/students', [C\CourseController::class, 'addStudent'], 'admin:enrollments.approve');
        // v1.4 open sign-up: class catalog and join requests (approved on the same screen as courses)
        $r->get('/classes', [C\ClassController::class, 'index']);
        $r->get('/classes/{id}', [C\ClassController::class, 'show']);
        $r->post('/classes/{id}/join', [C\ClassController::class, 'join'], 'student');
        $r->delete('/classes/{id}/join', [C\ClassController::class, 'cancel'], 'student');
        $r->get('/admin/teachers', [C\ClassController::class, 'teachers'], 'admin');
        $r->get('/admin/users/{id}/teachers', [C\ClassController::class, 'studentTeachers'], 'admin');
        $r->put('/admin/users/{id}/teachers', [C\ClassController::class, 'saveStudentTeachers'], 'admin:assign.teachers');
        $r->get('/admin/enrollments', [C\CourseController::class, 'enrollments'], 'admin');
        $r->post('/admin/enrollments/{id}/approve', [C\CourseController::class, 'approve'], 'admin');
        $r->post('/admin/enrollments/{id}/reject', [C\CourseController::class, 'reject'], 'admin');
        $r->post('/admin/enrollments/{id}/revoke', [C\CourseController::class, 'revoke'], 'admin');
        // v1.5 payment screenshots: fields read from the receipt text the app / browser extracted
        $r->post('/payments/read', [C\ClassController::class, 'readReceipt']);
        // v1.6 stage 3: invoices and fee payments (approve / reject also check "fees.manage" inside)
        $r->get('/me/fees', [C\FeeController::class, 'mine'], 'student');
        $r->post('/payments', [C\FeeController::class, 'submit'], 'student');
        $r->get('/payments', [C\FeeController::class, 'index']);
        $r->get('/payments/{id}', [C\FeeController::class, 'show']);
        $r->get('/invoices/{id}', [C\FeeController::class, 'showInvoice']);
        $r->post('/admin/payments/{id}/approve', [C\FeeController::class, 'approve'], 'admin:fees.manage');
        $r->post('/admin/payments/{id}/reject', [C\FeeController::class, 'reject'], 'admin:fees.manage');
        $r->post('/admin/invoices/generate', [C\FeeController::class, 'generate'], 'admin:fees.manage');
        // v1.8 WhatsApp to parents (free, one tap) and public share links for invoices / receipts / reports
        $r->post('/admin/whatsapp/prepare', [C\WhatsAppController::class, 'prepare'], 'admin');
        $r->get('/admin/whatsapp/log', [C\WhatsAppController::class, 'log'], 'admin');
        $r->get('/share/{kind}/{id}', [C\WhatsAppController::class, 'shared'], null);
        // v1.9 News (everyone reads, admins with news.manage write) and teacher management
        $r->get('/news', [C\NewsController::class, 'index']);
        $r->get('/news/{id}', [C\NewsController::class, 'show']);
        $r->post('/news', [C\NewsController::class, 'create'], 'admin');
        $r->patch('/news/{id}', [C\NewsController::class, 'update'], 'admin');
        $r->delete('/news/{id}', [C\NewsController::class, 'delete'], 'admin');
        $r->get('/admin/teacher-accounts', [C\TeacherController::class, 'index'], 'admin');
        $r->post('/admin/teacher-accounts', [C\TeacherController::class, 'create'], 'admin');
        $r->delete('/admin/teacher-accounts/{id}', [C\TeacherController::class, 'delete'], 'admin');
        // v2.0 Education updates (collected news; admin review is mandatory)
        $r->get('/edu-news', [C\EduNewsController::class, 'index']);
        $r->get('/admin/edu-news', [C\EduNewsController::class, 'queue'], 'admin');
        $r->post('/admin/edu-news/decide', [C\EduNewsController::class, 'decide'], 'admin');
        $r->post('/admin/edu-news/clear', [C\EduNewsController::class, 'clear'], 'admin'); // v2.3
        $r->patch('/admin/edu-news/{id}', [C\EduNewsController::class, 'update'], 'admin');
        $r->get('/admin/edu-sources', [C\EduNewsController::class, 'sources'], 'admin');
        $r->post('/admin/edu-sources', [C\EduNewsController::class, 'createSource'], 'admin');
        $r->patch('/admin/edu-sources/{id}', [C\EduNewsController::class, 'updateSource'], 'admin');
        $r->delete('/admin/edu-sources/{id}', [C\EduNewsController::class, 'deleteSource'], 'admin');
        $r->post('/admin/edu-fetch', [C\EduNewsController::class, 'fetchNow'], 'admin');
        $r->put('/admin/edu-settings', [C\EduNewsController::class, 'saveSettings'], 'admin');
        // v1.8 third-party API keys (main admin only, checked inside)
        $r->get('/admin/integrations', [C\IntegrationController::class, 'index'], 'admin');
        $r->put('/admin/integrations/{name}', [C\IntegrationController::class, 'save'], 'admin');
        $r->delete('/admin/integrations/{name}', [C\IntegrationController::class, 'clear'], 'admin');
        $r->post('/admin/integrations/{name}/test', [C\IntegrationController::class, 'test'], 'admin');
        // v1.5 teacher requests: add / remove a student, teach a subject (approved by the admin)
        $r->get('/teacher-requests', [C\TeacherRequestController::class, 'index'], 'teacher');
        $r->post('/teacher-requests', [C\TeacherRequestController::class, 'create'], 'teacher');
        $r->delete('/teacher-requests/{id}', [C\TeacherRequestController::class, 'cancel'], 'teacher');
        $r->get('/teacher/student-directory', [C\TeacherRequestController::class, 'directory'], 'teacher');
        $r->post('/admin/teacher-requests/{id}/approve', [C\TeacherRequestController::class, 'approve'], 'admin:teacher_requests.approve');
        $r->post('/admin/teacher-requests/{id}/reject', [C\TeacherRequestController::class, 'reject'], 'admin:teacher_requests.approve');

        // ---- admin panel & approvals (v1.3) -------------------------------
        $r->get('/admin/summary', [C\AdminController::class, 'summary'], 'admin');
        $r->get('/admin/users', [C\AdminController::class, 'users'], 'admin');
        $r->get('/admin/users/{id}', [C\AdminController::class, 'user'], 'admin');
        $r->get('/admin/users/{id}/permissions', [C\AdminController::class, 'permissions'], 'admin');      // v1.6
        $r->put('/admin/users/{id}/permissions', [C\AdminController::class, 'savePermissions'], 'admin'); // main admin only (checked inside)
        $r->patch('/admin/users/{id}', [C\AdminController::class, 'update'], 'admin:users.manage');
        $r->post('/admin/users/{id}/reset-password', [C\AdminController::class, 'resetPassword'], 'admin:users.manage');
        $r->get('/admin/settings', [C\AdminController::class, 'settings'], 'admin');
        $r->put('/admin/settings', [C\AdminController::class, 'saveSettings'], 'admin:settings.manage');
        $r->get('/approvals', [C\AdminController::class, 'approvals'], 'teacher');
        $r->post('/approvals/{id}/approve', [C\AdminController::class, 'approve'], 'teacher');
        $r->post('/approvals/{id}/reject', [C\AdminController::class, 'reject'], 'teacher');

        // ---- students' discussion room (v1.3) -----------------------------
        $r->get('/discussions', [C\DiscussionController::class, 'index']);
        $r->post('/discussions', [C\DiscussionController::class, 'create']);
        $r->delete('/discussions/{id}', [C\DiscussionController::class, 'delete']);
        $r->post('/discussions/{id}/pin', [C\DiscussionController::class, 'pin'], 'teacher');
        // v2.5 Google Play readiness: reports, blocks, account deletion
        $r->get('/discussions/reports', [C\DiscussionController::class, 'reports'], 'teacher');
        $r->post('/discussions/reports/{id}', [C\DiscussionController::class, 'handleReport'], 'teacher');
        $r->post('/discussions/block', [C\DiscussionController::class, 'block']);
        $r->delete('/discussions/block/{id}', [C\DiscussionController::class, 'unblock']);
        $r->post('/discussions/{id}/report', [C\DiscussionController::class, 'report']);
        $r->post('/me/delete', [C\AccountController::class, 'deleteSelf']);
        $r->post('/account-deletion-requests', [C\AccountController::class, 'request'], null);
        $r->get('/admin/deletion-requests', [C\AccountController::class, 'requests'], 'admin');
        $r->patch('/admin/deletion-requests/{id}', [C\AccountController::class, 'handle'], 'admin');

        // ---- students (teacher) -------------------------------------------
        $r->get('/students', [C\UserController::class, 'index'], 'teacher');
        $r->post('/students', [C\UserController::class, 'create'], 'teacher');
        $r->patch('/students/{id}', [C\UserController::class, 'update'], 'teacher');
        $r->delete('/students/{id}', [C\UserController::class, 'deactivate'], 'teacher');
        $r->post('/students/{id}/reset-password', [C\UserController::class, 'resetPassword'], 'teacher');
        $r->get('/admin/students/{id}/delete-preview', [C\UserController::class, 'deletePreview'], 'admin:users.manage'); // v2.1
        $r->delete('/admin/students/{id}', [C\UserController::class, 'deleteStudent'], 'admin:users.manage');

        // ---- batches / subjects / chapters / tags -------------------------
        $r->get('/batches', [C\BatchController::class, 'index']);
        $r->post('/batches', [C\BatchController::class, 'create'], 'teacher');
        $r->get('/batches/{id}', [C\BatchController::class, 'show']);
        $r->patch('/batches/{id}', [C\BatchController::class, 'update'], 'teacher');
        $r->delete('/batches/{id}', [C\BatchController::class, 'delete'], 'teacher');
        $r->get('/batches/{id}/students', [C\BatchController::class, 'students'], 'teacher');
        $r->post('/batches/{id}/students', [C\BatchController::class, 'addStudents'], 'teacher');
        $r->delete('/batches/{id}/students/{studentId}', [C\BatchController::class, 'removeStudent'], 'teacher');
        $r->get('/batches/{id}/subjects', [C\BatchController::class, 'subjects']);
        $r->post('/batches/{id}/subjects', [C\BatchController::class, 'createSubject'], 'teacher');
        $r->patch('/subjects/{id}', [C\BatchController::class, 'updateSubject'], 'teacher');
        $r->delete('/subjects/{id}', [C\BatchController::class, 'deleteSubject'], 'teacher');
        $r->get('/subjects/{id}/chapters', [C\BatchController::class, 'chapters']);
        $r->post('/subjects/{id}/chapters', [C\BatchController::class, 'createChapter'], 'teacher');
        $r->patch('/chapters/{id}', [C\BatchController::class, 'updateChapter'], 'teacher');
        $r->delete('/chapters/{id}', [C\BatchController::class, 'deleteChapter'], 'teacher');
        $r->get('/chapters/{id}/content', [C\BatchController::class, 'chapterContent']);

        // ---- in-person sessions & attendance ------------------------------
        $r->get('/batches/{id}/sessions', [C\SessionController::class, 'index']);
        $r->post('/batches/{id}/sessions', [C\SessionController::class, 'create'], 'teacher');
        $r->patch('/sessions/{id}', [C\SessionController::class, 'update'], 'teacher');
        $r->delete('/sessions/{id}', [C\SessionController::class, 'delete'], 'teacher');
        $r->get('/sessions/{id}/attendance', [C\SessionController::class, 'attendance'], 'teacher');
        $r->put('/sessions/{id}/attendance', [C\SessionController::class, 'saveAttendance'], 'teacher');
        $r->get('/me/attendance', [C\SessionController::class, 'myAttendance'], 'student');

        // ---- files: upload (single + chunked), signed URL, download/stream -
        $r->post('/files', [C\FileController::class, 'upload']);
        $r->post('/uploads', [C\FileController::class, 'initChunked']);
        $r->get('/uploads/{id}', [C\FileController::class, 'chunkStatus']);
        $r->put('/uploads/{id}/chunks/{index}', [C\FileController::class, 'putChunk']);
        $r->post('/uploads/{id}/complete', [C\FileController::class, 'completeChunked']);
        $r->delete('/uploads/{id}', [C\FileController::class, 'abortChunked']);
        $r->get('/files/{id}', [C\FileController::class, 'meta']);
        $r->get('/files/{id}/url', [C\FileController::class, 'signedUrl']);
        $r->get('/files/{id}/content', [C\FileController::class, 'content'], null); // bearer OR ?st=

        // ---- books / notes / PDFs ------------------------------------------
        // ---- v2.4 admin content library (study material across all classes)
        $r->get('/admin/content', [C\ContentController::class, 'index'], 'admin');
        $r->patch('/admin/content/{type}/{id}', [C\ContentController::class, 'update'], 'admin');
        $r->delete('/admin/content/{type}/{id}', [C\ContentController::class, 'delete'], 'admin');
        $r->get('/materials', [C\MaterialController::class, 'index']);
        $r->post('/materials', [C\MaterialController::class, 'create'], 'teacher');
        $r->get('/materials/{id}', [C\MaterialController::class, 'show']);
        $r->patch('/materials/{id}', [C\MaterialController::class, 'update'], 'teacher');
        $r->delete('/materials/{id}', [C\MaterialController::class, 'delete'], 'teacher');

        // ---- video lessons --------------------------------------------------
        $r->get('/videos', [C\VideoController::class, 'index']);
        $r->post('/videos', [C\VideoController::class, 'create'], 'teacher');
        $r->get('/videos/{id}', [C\VideoController::class, 'show']);
        $r->patch('/videos/{id}', [C\VideoController::class, 'update'], 'teacher');
        $r->delete('/videos/{id}', [C\VideoController::class, 'delete'], 'teacher');
        $r->put('/videos/{id}/progress', [C\VideoController::class, 'saveProgress']);

        // ---- assignments & submissions ------------------------------------
        $r->get('/assignments', [C\AssignmentController::class, 'index']);
        $r->post('/assignments', [C\AssignmentController::class, 'create'], 'teacher');
        $r->get('/assignments/{id}', [C\AssignmentController::class, 'show']);
        $r->patch('/assignments/{id}', [C\AssignmentController::class, 'update'], 'teacher');
        $r->delete('/assignments/{id}', [C\AssignmentController::class, 'delete'], 'teacher');
        $r->get('/assignments/{id}/submissions', [C\AssignmentController::class, 'submissions'], 'teacher');
        $r->put('/assignments/{id}/submission', [C\AssignmentController::class, 'submit'], 'student');
        $r->get('/submissions/{id}', [C\AssignmentController::class, 'submission']);
        $r->post('/submissions/{id}/review', [C\AssignmentController::class, 'review'], 'teacher');

        // ---- tests / MCQs / import-export / attempts -----------------------
        $r->get('/tests', [C\TestController::class, 'index']);
        $r->post('/tests', [C\TestController::class, 'create'], 'teacher');
        $r->get('/tests/{id}', [C\TestController::class, 'show']);
        $r->patch('/tests/{id}', [C\TestController::class, 'update'], 'teacher');
        $r->delete('/tests/{id}', [C\TestController::class, 'delete'], 'teacher');
        $r->get('/tests/{id}/questions', [C\TestController::class, 'questions'], 'teacher');
        $r->post('/tests/{id}/questions', [C\TestController::class, 'addQuestion'], 'teacher');
        $r->patch('/questions/{id}', [C\TestController::class, 'updateQuestion'], 'teacher');
        $r->delete('/questions/{id}', [C\TestController::class, 'deleteQuestion'], 'teacher');
        $r->post('/tests/{id}/import', [C\ImportExportController::class, 'import'], 'teacher');
        $r->get('/tests/{id}/export', [C\ImportExportController::class, 'exportQuestions'], 'teacher');
        $r->get('/tests/{id}/results/export', [C\ImportExportController::class, 'exportResults'], 'teacher');
        $r->get('/tests/{id}/results', [C\TestController::class, 'results'], 'teacher');
        $r->post('/tests/{id}/attempts', [C\AttemptController::class, 'start'], 'student');
        $r->put('/attempts/{id}/answers', [C\AttemptController::class, 'saveAnswers'], 'student');
        $r->post('/attempts/{id}/submit', [C\AttemptController::class, 'submit'], 'student');
        $r->get('/attempts/{id}', [C\AttemptController::class, 'review']);

        // ---- scoreboard / history / leaderboard / improvement -------------
        $r->get('/students/{id}/scoreboard', [C\StatsController::class, 'scoreboard']);
        $r->get('/students/{id}/history', [C\StatsController::class, 'history']);
        $r->get('/students/{id}/improvement', [C\StatsController::class, 'improvement']);
        $r->get('/leaderboard', [C\StatsController::class, 'leaderboard']);
        $r->get('/batches/{id}/insights', [C\StatsController::class, 'insights'], 'teacher');

        // ---- notices & fees -------------------------------------------------
        $r->get('/notices', [C\NoticeController::class, 'index']);
        $r->post('/notices', [C\NoticeController::class, 'create'], 'teacher');
        $r->patch('/notices/{id}', [C\NoticeController::class, 'update'], 'teacher');
        $r->delete('/notices/{id}', [C\NoticeController::class, 'delete'], 'teacher');
        $r->get('/fees', [C\NoticeController::class, 'fees']);
        $r->put('/fees', [C\NoticeController::class, 'upsertFee'], 'teacher');

        // ---- doubt corner ---------------------------------------------------
        $r->get('/chapters/{id}/doubts', [C\DoubtController::class, 'index']);
        $r->post('/chapters/{id}/doubts', [C\DoubtController::class, 'create']);
        $r->get('/doubts/{id}', [C\DoubtController::class, 'show']);
        $r->post('/doubts/{id}/replies', [C\DoubtController::class, 'reply']);
        $r->patch('/doubts/{id}', [C\DoubtController::class, 'resolve']);
        $r->delete('/doubts/{id}', [C\DoubtController::class, 'delete']);

        return $r;
    }

    public static function run(): void
    {
        header('X-App: Learn Fast Academy/1.0');
        self::cors();
        if (($_SERVER['REQUEST_METHOD'] ?? '') === 'OPTIONS') { http_response_code(204); return; }
        try {
            self::routes()->dispatch(Request::fromGlobals());
        } catch (HttpError $e) {
            Response::error($e);
        } catch (\PDOException $e) {
            error_log('[LFA] DB ' . $e->getMessage());
            // duplicate key → 409 so the app can show a friendly message
            $code = $e->errorInfo[1] ?? 0;
            if ($code === 1062) Response::error(new HttpError(409, 'conflict', 'This record already exists.'));
            elseif ($code === 1451) Response::error(new HttpError(409, 'in_use', 'This item is still in use and cannot be deleted.'));
            else Response::error(new HttpError(500, 'server_error', 'Something went wrong on learnfastacademy.site. Please try again.'));
        } catch (\Throwable $e) {
            error_log('[LFA] ' . $e);
            Response::error(new HttpError(500, 'server_error', 'Something went wrong on learnfastacademy.site. Please try again.'));
        }
    }

    private static function cors(): void
    {
        $origin = $_SERVER['HTTP_ORIGIN'] ?? '';
        try {
            $allowed = Config::get('cors_origins', []);
        } catch (\Throwable) {
            $allowed = [];
        }
        if ($origin && in_array($origin, $allowed, true)) {
            header("Access-Control-Allow-Origin: $origin");
            header('Access-Control-Allow-Headers: Authorization, Content-Type, Range');
            header('Access-Control-Allow-Methods: GET, POST, PUT, PATCH, DELETE, OPTIONS');
            header('Vary: Origin');
        }
    }
}
