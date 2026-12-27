package site.learnfastacademy.app

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import site.learnfastacademy.app.di.NetworkModule
import site.learnfastacademy.app.domain.model.*

/**
 * Contract test: every JSON file under test/resources/api was captured from the real
 * PHP backend (see docs/TESTING.md). Each must decode into the model the app uses,
 * with the exact Json configuration used by Retrofit.
 */
class ApiContractTest {
    private val json = NetworkModule.json()

    private fun <T> decode(name: String, s: KSerializer<T>): T {
        val text = javaClass.classLoader!!.getResource("api/$name.json")!!.readText()
        return try { json.decodeFromString(s, text) } catch (e: Exception) { throw AssertionError("$name.json: ${e.message}", e) }
    }
    private fun <T> list(s: KSerializer<T>) = ListSerializer(s)

    /** v1.6: lists, public site settings (payment accounts), notification inbox, course type / category, Student ID. */
    @Test fun v16() {
        val l = decode("v16_lookups", Lookups.serializer())
        assertTrue(l.classLevel.first().name == "KG" && l.freelanceCategory.size >= 16 && l.subject.any { it.group == "Arabic and Quran Education" })
        val site = decode("v16_site_config", SiteConfig.serializer())
        assertTrue(site.paymentAccounts.any { it.method == "jazzcash" && it.number == "03004097608" })
        assertTrue(site.paymentAccounts.any { it.method == "bank" && it.bank == "Bank Al Habib" })
        decode("v16_notifications", NotificationPage.serializer())
        val c = decode("v16_course", Course.serializer())
        assertTrue(c.categoryName != null && c.paymentAccounts.isNotEmpty())
        val me = decode("v16_me_student", User.serializer())
        assertTrue(me.studentCode!!.startsWith("LFA-") && me.username != null && me.profile?.fatherName != null)
    }

    /** v1.6 stage 2: permission screen and the user's own permissions. */
    @Test fun v16Permissions() {
        val p = decode("v16_permissions", UserPermissions.serializer())
        assertTrue(p.isCoAdmin && p.permissions.size == 14)
        val me = decode("v16_me_coadmin", User.serializer())
        assertTrue(me.isCoAdmin && me.permissions != null && !me.can("leads.manage") && me.can("academics.manage"))
    }

    /** v1.6 stage 3: invoices and fee payments. */
    @Test fun v16Fees() {
        val o = decode("v16_me_fees", FeeOverview.serializer())
        assertTrue(o.invoices.isNotEmpty() && o.payments.isNotEmpty() && o.student.studentCode!!.startsWith("LFA-"))
        assertTrue(o.payments.any { it.status == "approved" && it.receiptNo != null })
        val l = decode("v16_payments_admin", list(FeePayment.serializer()))
        assertTrue(l.isNotEmpty() && l.all { it.ref.startsWith("PAY-") })
    }

    /** v1.7: the version check carries the signed APK's address, SHA-256, size and notes for the in-app updater. */
    @Test fun v17Version() {
        val v = decode("v17_version", AppVersionInfo.serializer())
        assertEquals(7, v.latestVersionCode)
        assertTrue(v.downloadUrl!!.startsWith("https://learnfastacademy.site/download/") && v.apkSha256!!.length == 64 && (v.apkSize ?: 0) > 0)
        assertTrue(v.releaseNotes.isNotEmpty())
    }

    /** v1.8: API keys (secrets come back masked only), editable academy WhatsApp number, WhatsApp to parents. */
    @Test fun v18() {
        val l = decode("v18_integrations", IntegrationList.serializer()).integrations
        assertEquals(listOf("jaas", "whatsapp_cloud", "zoom", "google", "smtp"), l.map { it.name })
        val wa = l.first { it.name == "whatsapp_cloud" }
        val token = wa.fields.first { it.key == "access_token" }
        assertTrue(wa.configured && token.secret && token.isSet && token.value == null && token.masked == "••••1234")
        assertTrue(l.first { it.name == "jaas" }.fields.first { it.key == "private_key" }.multiline)
        val site = decode("v18_site_config", SiteConfig.serializer())
        assertTrue(site.academyWhatsapp!!.isNotBlank() && site.academyWhatsappIntl!!.startsWith("92"))
        val s = decode("v18_whatsapp", WhatsAppShare.serializer())
        assertTrue(s.kind == "receipt" && s.to!!.startsWith("92") && s.waUrl.startsWith("https://wa.me/") && s.appUrl.startsWith("whatsapp://send?"))
        assertTrue(s.message.contains(s.link) && s.link.startsWith("https://learnfastacademy.site/share/"))
        val f = decode("v18_fees_batch", list(FeeRecord.serializer()))
        assertTrue(f.any { it.id != null && it.invoiceNo!!.startsWith("INV-") })
        val texts = NetworkModule.json().decodeFromString<Map<String, String>>(javaClass.classLoader!!.getResource("api/v18_site_settings.json")!!.readText())
        assertTrue(texts.containsKey("academy_whatsapp") && texts.containsKey("jazzcash_number"))
    }

    /** v1.9: News with pictures and a YouTube link, teacher accounts, the notifications switch. */
    @Test fun v19() {
        val n = decode("v19_news", list(NewsPost.serializer()))
        val p = n.first()
        assertTrue(p.isPinned && p.youtubeId == "dQw4w9WgXcQ" && p.media.first().kind == "image" && p.body.contains("https://"))
        val t = decode("v19_teachers", list(TeacherAccount.serializer()))
        assertTrue(t.any { it.qualification == "MSc" && it.isActive })
        val c = decode("v19_teacher_created", User.serializer())
        assertTrue(c.temporaryPassword!!.length >= 8 && c.role == Role.teacher)
        assertTrue(decode("v19_teacher_deleted", DeleteResult.serializer()).deleted)
        decode("v19_admin_settings", AccessSettings.serializer()).also { assertTrue(!it.notificationsRequired) }
    }

    /** v2.0: Education updates — public list, review queue, sources (English + Urdu), admin summary count. */
    @Test fun v20() {
        val pub = decode("v20_edu_news", EduPage.serializer())
        assertTrue(pub.categories.size == 8 && pub.items.isNotEmpty() && pub.items.all { it.status == "approved" && it.url.startsWith("http") })
        assertTrue(pub.items.any { it.lang == "ur" })
        val q = decode("v20_edu_queue", EduQueue.serializer())
        assertTrue(q.counts.pending > 0 && q.items.all { it.status == "pending" && it.categoryLabel.isNotBlank() })
        val src = decode("v20_edu_sources", EduSources.serializer())
        assertTrue(src.sources.size >= 13 && src.sources.any { it.lang == "ur" } && src.sources.any { it.isGoogle })
        assertTrue(decode("v20_admin_summary", AdminSummary.serializer()).eduPending >= 0)
    }

    /** v2.1: student login made by the admin, forced password change, delete preview, Home carousel data. */
    @Test fun v21() {
        val c = decode("v21_student_created", User.serializer())
        assertTrue(c.username!!.startsWith("fixture.student") && c.mustChangePassword && c.temporaryPassword!!.isNotBlank()
            && c.loginMessage!!.contains(c.username!!))
        val r = decode("v21_reset", TempLogin.serializer())
        assertTrue(r.temporaryPassword.length >= 8 && r.username == c.username && r.loginMessage!!.contains(r.temporaryPassword))
        decode("v21_me_must_change", User.serializer()).also { assertTrue(it.mustChangePassword && it.showCredits) }
        val p = decode("v21_delete_preview", StudentDeletePreview.serializer())
        assertTrue(p.name == "Fixture Student" && p.studentCode!!.startsWith("LFA-") && p.willDelete.classes == 0)
        assertTrue(decode("v21_edu_carousel", EduPage.serializer()).items.size <= 10)
    }

    /** v2.3: Education updates clean-up — schedule, keep period, delete all. */
    @Test fun v23() {
        val q = decode("v23_edu_queue", EduQueue.serializer())
        assertTrue(q.autoCheckMinutes == 30 && q.keepApprovedDays == 30 && q.counts.approvedPinned >= 1 && q.counts.approved >= q.counts.approvedPinned)
        val s = decode("v23_edu_sources", EduSources.serializer())
        assertTrue(s.autoCheckMinutes == 30 && 0 in s.keepChoices && s.keepChoices.size == 9)
        assertEquals(120, decode("v23_edu_settings", EduSettings.serializer()).keepApprovedDays)
        assertEquals("rejected", decode("v23_edu_cleared", EduCleared.serializer()).status)
    }

    /** v2.4: admin content library. */
    @Test fun v24() {
        val p = decode("v24_content", ContentPage.serializer())
        assertTrue(p.total >= 4 && p.items.any { it.type == "video" && (it.durationSec ?: 0) > 0 } && p.items.any { it.type == "material" } &&
            p.batches.isNotEmpty() && p.teachers.isNotEmpty() && p.totalBytes > 0)
        assertTrue(decode("v24_content_item", ContentItem.serializer()).isArchived)
    }

    /** v2.5: discussion report / block (Google Play user-content rules). */
    @Test fun v25() {
        val d = decode("v25_discussion", DiscussionPage.serializer())
        assertTrue(d.blocked.any { it.name == "Fixture Three" } && d.messages.none { it.authorName == "Fixture Three" })
        val r = decode("v25_reports", DiscussionReports.serializer())
        assertTrue(r.open >= 1 && r.items.isNotEmpty() && r.items.all { it.status == "open" && it.reporterName.isNotBlank() && it.reason != null })
        assertTrue(decode("v25_report_ok", OkMessage.serializer()).reported)
        // Google Play Billing (Play edition)
        val c = decode("v25_play_course", Course.serializer())
        assertTrue(c.playProductId == "course_fixture" && c.playAccountTag!!.length == 64 && !c.hasAccess)
        assertTrue(decode("v25_play_result", PlayPurchaseResult.serializer()).course?.playProductId == "course_fixture")
    }

    @Test fun authAndProfile() {
        val t = decode("login", AuthTokens.serializer())
        assertEquals(Role.teacher, t.user.role)
        decode("me", User.serializer())
        decode("students", list(User.serializer()))
        decode("version", AppVersionInfo.serializer()).also { assertEquals("1.0", it.latestVersionName) }
    }

    @Test fun academy() {
        decode("batches", list(Batch.serializer()))
        decode("subjects", list(Subject.serializer()))
        decode("chapters", list(Chapter.serializer()))
        decode("sessions", list(ClassSession.serializer()))
        decode("roster", list(AttendanceRow.serializer()))
        decode("my_attendance", MyAttendance.serializer())
        decode("content", ChapterContent.serializer())
    }

    @Test fun filesAndLibrary() {
        decode("file", RemoteFile.serializer())
        decode("file_url", SignedUrl.serializer())
        decode("upload", UploadSession.serializer())
        val m = decode("materials", list(Material.serializer()))
        assertTrue(m.first().citations.isNotEmpty())
        decode("s_material", Material.serializer())
        decode("videos", list(VideoLesson.serializer()))
        assertTrue(decode("video", VideoLesson.serializer()).markers.isNotEmpty())
    }

    @Test fun assignments() {
        decode("assignments", list(Assignment.serializer()))
        decode("s_assignments", list(Assignment.serializer()))
        decode("s_assignment", Assignment.serializer())
        decode("submissions", list(SubmissionStatusRow.serializer()))
        decode("submission", Submission.serializer())
    }

    @Test fun tests() {
        decode("tests", list(TestInfo.serializer()))
        decode("s_tests", list(TestInfo.serializer()))
        decode("test", TestInfo.serializer())
        assertEquals(3, decode("questions", list(Question.serializer())).size)
        decode("results", TestResults.serializer())
        val session = decode("attempt_session", AttemptSession.serializer())
        assertTrue("answer key must not reach students", session.questions.all { it.correctIndex == null && it.correctText == null })
        val review = decode("attempt", AttemptResult.serializer())
        assertTrue(review.questions.isNotEmpty())
        val imp = decode("import", ImportReport.serializer())
        assertEquals(1, imp.errorCount)
    }

    @Test fun stats() {
        decode("scoreboard", Scoreboard.serializer())
        decode("history", list(AttemptResult.serializer()))
        assertTrue(decode("improvement", Improvement.serializer()).weakTopics.isNotEmpty())
        assertTrue(decode("lb", Leaderboard.serializer()).entries.any { !it.isMe })
        assertTrue(decode("s_lb", Leaderboard.serializer()).entries.any { it.isMe })
        decode("insights", BatchInsights.serializer())
    }

    @Test fun noticesFeesDoubts() {
        decode("notices", list(Notice.serializer()))
        decode("fees_batch", list(FeeRecord.serializer()))
        decode("my_fees", list(FeeRecord.serializer()))
        decode("doubts", list(Doubt.serializer()))
        assertTrue(decode("doubt", Doubt.serializer()).replies.isNotEmpty())
    }

    @Test fun v13AdminApprovalsDiscussion() {
        val a = decode("v13_admin_login", AuthTokens.serializer())
        assertEquals(Role.admin, a.user.role)
        assertTrue(a.user.admin && a.user.isTeacher)
        val me = decode("v13_admin_me", User.serializer())
        assertTrue(me.isAdmin)
        assertTrue(me.settings != null)
        val pending = decode("v13_register_pending", RegisterResult.serializer())
        assertTrue(pending.pending && pending.accessToken == null && !pending.message.isNullOrBlank())
        val signed = decode("v13_register_signed_in", RegisterResult.serializer())
        assertTrue(!signed.pending && signed.accessToken != null && signed.user?.role == Role.student)
        val ap = decode("v13_approvals", list(User.serializer()))
        val kid = ap.first { it.name == "Contract Kid" }
        assertEquals("pending", kid.approvalStatus)
        assertEquals("10", kid.profile?.classLevel)
        assertEquals("Evening", kid.profile?.preferredTiming)
        assertTrue(kid.guardianPhone != null && kid.whatsapp != null)
        decode("v13_admin_summary", AdminSummary.serializer())
        decode("v13_admin_users", list(User.serializer()))
        assertTrue(decode("v13_admin_settings", AccessSettings.serializer()).studentApprovalRequired)
        val d = decode("v13_discussions", DiscussionPage.serializer())
        assertTrue(d.canPost)
    }

    @Test fun v14LiveCoAdminLeads() {
        val me = decode("v14_coadmin_me", User.serializer())
        assertTrue(me.admin && me.extendedAccess && !me.mainAdmin)
        assertEquals("Teacher · Co-admin", me.roleLabel)
        val sum = decode("v14_admin_summary", AdminSummary.serializer())
        assertEquals(1, sum.coAdmins)
        assertTrue(sum.settings.liveClassesEnabled && sum.settings.teacherContactVisible && sum.settings.leadFormsEnabled)
        decode("v14_admin_settings", AccessSettings.serializer())
        val past = decode("v14_live_classes", list(LiveClass.serializer()))
        assertTrue(past.first().canManage && !past.first().isOpen)
        decode("v14_live_class", LiveClass.serializer())
        val live = decode("v14_s_live_classes", list(LiveClass.serializer())).first()
        assertTrue(live.isLive && live.canJoin && !live.canManage)
        val j = decode("v14_join", LiveJoin.serializer())
        assertTrue(j.url.startsWith(j.appUrl) && !j.isModerator && j.liveClass?.id == live.id)
        val t = decode("v14_my_teachers", MyTeachers.serializer())
        assertTrue(t.contactVisible && t.teachers.first().whatsapp != null)
        val leads = decode("v14_leads", list(Lead.serializer()))
        assertTrue(leads.isNotEmpty() && leads.all { it.kind == "find_tutor" || it.kind == "become_tutor" })
    }

    @Test fun v14PaidCourses() {
        val cat = decode("v14_courses", list(Course.serializer()))
        val c = cat.first()
        assertTrue(c.hasAccess && c.myStatus == "active" && c.accessDays == 30 && c.price == 2500.0 && c.myExpiresAt != null)
        val d = decode("v14_course", Course.serializer())
        assertTrue(d.outline!!.first().chapters.first().videos.isNotEmpty() && d.paymentInstructions != null && d.myRequest?.status == "active")
        assertEquals(1, d.lessonCount)
        val admin = decode("v14_admin_courses", list(Course.serializer()))
        assertTrue(admin.all { it.myStatus == null && it.studentCount != null })
        val en = decode("v14_enrollments", list(Enrollment.serializer()))
        assertTrue(en.any { it.status == "active" && it.methodLabel == "JazzCash" })
        assertTrue(decode("v14_s_batches", list(Batch.serializer())).any { it.isCourse })
    }

    @Test fun v14OpenSignupClasses() {
        val mine = decode("v14_classes", list(ClassInfo.serializer())).first { it.name == "Class 10 Morning" }
        assertTrue(mine.hasAccess && mine.myStatus == "active" && mine.monthlyFee == 4000.0 && mine.subjects.all { it.teacherName == "Teacher T" })
        val admin = decode("v14_class_admin", ClassInfo.serializer())
        assertTrue(admin.teacherOptions!!.size >= 2 && admin.subjects.any { it.teacherName == "Teacher Two" } && admin.myStatus == null)
        val en = decode("v14_class_enrollments", list(Enrollment.serializer()))
        assertTrue(en.all { it.isClass } && en.first().txnRef == "JC-5550001")
        val st = decode("v14_student_teachers", StudentTeachers.serializer())
        assertTrue(st.classes.first().subjects.first { it.name == "Chemistry" }.let { it.myTeacherName == "Teacher T" && it.teacherName == "Teacher Two" })
        assertTrue(decode("v14_subjects", list(Subject.serializer())).all { it.teacherId != null })
    }

    @Test fun v15PaymentsAndTeacherRequests() {
        val en = decode("v15_enrollments", list(Enrollment.serializer()))
        assertTrue(en.any { it.byTeacher && it.freeRequest && it.methodLabel == "Asks for free access" })
        assertTrue(en.any { it.proofFileId != null && it.checks?.receipt != null })
        val rq = decode("v15_teacher_requests", list(TeacherRequest.serializer()))
        assertTrue(rq.map { it.kind }.toSet().containsAll(listOf("add_student", "remove_student", "teach_subject")))
        assertTrue(rq.first { it.kind == "add_student" }.what.startsWith("Add "))
        val cl = decode("v15_class_teacher2", ClassInfo.serializer())
        assertTrue(cl.iTeach && cl.subjects.any { it.iTeach } && cl.subjects.any { !it.iTeach })
        assertTrue(decode("v15_classes_teacher2", list(ClassInfo.serializer())).isNotEmpty())
        assertTrue(decode("v15_courses_teacher2", list(Course.serializer())).all { !it.canEdit })
        assertTrue(decode("v15_directory", list(DirectoryStudent.serializer())).isNotEmpty())
        val r = decode("v15_receipt", ReceiptFields.serializer())
        assertTrue(r.looksLikeReceipt && r.amount == 2500.0 && r.txnRef == "88231004567")
        assertTrue(decode("v15_summary", AdminSummary.serializer()).teacherRequestsPending >= 0)
        val j = decode("v15_live_join", LiveJoin.serializer())
        assertTrue(j.embed!!.domain == "8x8.vc" && j.embed!!.scriptUrl.startsWith("https://8x8.vc/") && j.embed!!.isModerator)
    }

    /** v2.6 short sign-up, waiting teachers signed in, profile completion and interests. */
    @Test fun v26ShortSignUpAndProfile() {
        val st = decode("v26_register_student", RegisterResult.serializer())
        assertTrue(!st.pending && st.accessToken != null && st.user?.username == "fixture.student" && st.user?.phone == null)
        val t = decode("v26_register_teacher_pending", RegisterResult.serializer())
        assertTrue(t.pending && t.accessToken != null && t.user?.isPendingTeacher == true && !t.message.isNullOrBlank())
        val me = decode("v26_me_student", User.serializer())
        val pc = me.profileCompletion!!
        assertTrue(pc.percent in 1..99 && pc.missing.any { it.field == "phone" })
        assertEquals(false, me.profile?.freelanceInterest)
        assertEquals("Tajweed", me.profile?.quranInterests)
        assertTrue(!me.isPendingTeacher)
        assertEquals("fixture.person", decode("v26_username", UsernameSuggestion.serializer()).username)
    }
}
