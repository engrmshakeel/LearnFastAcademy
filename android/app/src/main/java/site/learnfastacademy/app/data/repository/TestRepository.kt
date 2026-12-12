package site.learnfastacademy.app.data.repository

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.local.ExamDraftDao
import site.learnfastacademy.app.data.local.ExamDraftEntity
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TestRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val api: LfaApi,
    private val cache: ResponseCache,
    private val drafts: ExamDraftDao,
    private val json: Json,
) {
    suspend fun list(batchId: Long?, subjectId: Long? = null) =
        cache.fetch("tests:$batchId:$subjectId", ListSerializer(TestInfo.serializer())) { api.tests(filters("batch_id" to batchId, "subject_id" to subjectId)) }
    suspend fun get(id: Long) = safeCall { api.test(id) }
    suspend fun save(id: Long?, body: JsonObject) = safeCall { if (id == null) api.createTest(body) else api.updateTest(id, body) }
    suspend fun delete(id: Long) = safeCall { api.deleteTest(id) }
    suspend fun setPublished(id: Long, published: Boolean) = safeCall { api.updateTest(id, buildJsonObject { put("is_published", published) }) }

    suspend fun questions(testId: Long) = safeCall { api.questions(testId) }
    suspend fun saveQuestion(testId: Long, q: Question) = safeCall {
        val body = buildJsonObject {
            put("qtype", q.qtype); put("type", q.qtype); put("body", q.body); put("marks", q.marks)
            put("options", JsonArray(q.options.map(::JsonPrimitive)))
            if (q.qtype == "mcq") put("correct", q.correctIndex) else put("correct", q.correctText)
            if (q.qtype == "mcq") put("correct_index", q.correctIndex) else put("correct_text", q.correctText)
            put("explanation", q.explanation); put("topic", q.topicTag); put("topic_tag", q.topicTag)
            // camelCase Kotlin properties become snake_case keys via the global naming strategy
            put("citations", json.encodeToJsonElement(ListSerializer(Citation.serializer()), q.citations))
        }
        if (q.id == 0L) api.addQuestion(testId, body) else api.updateQuestion(q.id, body)
    }
    suspend fun deleteQuestion(id: Long) = safeCall { api.deleteQuestion(id) }

    // ---- bulk import / export -------------------------------------------------
    /** Reads a CSV/JSON bank picked by the teacher. dryRun=true returns a validation preview only. */
    suspend fun importBank(testId: Long, uri: Uri, replace: Boolean, dryRun: Boolean): Outcome<ImportReport> {
        val text = withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull()
        } ?: return Outcome.Failure(site.learnfastacademy.app.core.network.AppError.Validation("Could not read the selected file.", emptyMap()))
        val format = if (text.trimStart().let { it.startsWith("[") || it.startsWith("{") }) "json" else "csv"
        return safeCall {
            api.importQuestions(testId, buildJsonObject {
                put("format", format); put("content", text)
                put("mode", if (replace) "replace" else "append"); put("dry_run", dryRun)
            })
        }
    }

    suspend fun exportQuestions(testId: Long, format: String, withAnswers: Boolean, dest: Uri) =
        save(dest) { api.exportQuestions(testId, format, if (withAnswers) 1 else 0) }

    suspend fun exportResultsCsv(testId: Long, dest: Uri) = save(dest) { api.exportResults(testId) }

    private suspend fun save(dest: Uri, call: suspend () -> ResponseBody): Outcome<Unit> = safeCall {
        val body = call()
        withContext(Dispatchers.IO) {
            ctx.contentResolver.openOutputStream(dest)!!.use { out -> body.byteStream().use { it.copyTo(out) } }
        }
    }

    suspend fun results(testId: Long) = safeCall { api.testResults(testId) }

    // ---- attempts ------------------------------------------------------------
    suspend fun start(testId: Long) = safeCall { api.startAttempt(testId) }

    suspend fun autosave(attemptId: Long, answers: List<SavedAnswer>): Outcome<JsonObject> {
        saveDraft(attemptId, answers)
        return safeCall { api.saveAnswers(attemptId, answersBody(answers, auto = false)) }
    }

    suspend fun submit(attemptId: Long, answers: List<SavedAnswer>, auto: Boolean): Outcome<AttemptResult> {
        saveDraft(attemptId, answers)
        val r = safeCall { api.submitAttempt(attemptId, answersBody(answers, auto)) }
        if (r is Outcome.Success) drafts.delete(attemptId)
        return r
    }

    suspend fun localDraft(attemptId: Long): List<SavedAnswer>? = drafts.get(attemptId)?.let {
        runCatching { json.decodeFromString(ListSerializer(SavedAnswer.serializer()), it.answersJson) }.getOrNull()
    }

    private suspend fun saveDraft(attemptId: Long, answers: List<SavedAnswer>) =
        drafts.save(ExamDraftEntity(attemptId, json.encodeToString(ListSerializer(SavedAnswer.serializer()), answers)))

    private fun answersBody(answers: List<SavedAnswer>, auto: Boolean) = JsonObject(mapOf(
        "answers" to json.encodeToJsonElement(ListSerializer(SavedAnswer.serializer()), answers),
        "auto" to JsonPrimitive(auto),
    ))

    suspend fun review(attemptId: Long) = cache.fetch("attempt:$attemptId", AttemptResult.serializer()) { api.attempt(attemptId) }
}
