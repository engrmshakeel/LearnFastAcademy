package site.learnfastacademy.app.data.repository

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.*
import javax.inject.Inject
import javax.inject.Singleton

/** Scoreboard, history, leaderboard, improvement analytics, notices, fees, doubts. */
@Singleton
class InsightsRepository @Inject constructor(private val api: LfaApi, private val cache: ResponseCache) {
    suspend fun scoreboard(studentId: Long) = cache.fetch("scoreboard:$studentId", Scoreboard.serializer()) { api.scoreboard(studentId) }
    suspend fun history(studentId: Long) = cache.fetch("history:$studentId", ListSerializer(AttemptResult.serializer())) { api.history(studentId) }
    suspend fun improvement(studentId: Long) = cache.fetch("improvement:$studentId", Improvement.serializer()) { api.improvement(studentId) }
    suspend fun insights(batchId: Long) = cache.fetch("insights:$batchId", BatchInsights.serializer()) { api.insights(batchId) }

    suspend fun leaderboard(scope: String, metric: String, batchId: Long?, subjectId: Long?, testId: Long?) =
        cache.fetch("lb:$scope:$metric:$batchId:$subjectId:$testId", Leaderboard.serializer()) {
            api.leaderboard(filters("scope" to scope, "metric" to metric, "batch_id" to batchId, "subject_id" to subjectId, "test_id" to testId))
        }

    // ---- notices & fees ---------------------------------------------------------
    suspend fun notices() = cache.fetch("notices", ListSerializer(Notice.serializer())) { api.notices() }
    suspend fun postNotice(batchId: Long?, category: String, title: String, body: String, eventAt: String?, pinned: Boolean) = safeCall {
        api.createNotice(buildJsonObject {
            put("batch_id", batchId); put("category", category); put("title", title); put("body", body)
            put("event_at", eventAt); put("is_pinned", pinned)
        })
    }
    suspend fun deleteNotice(id: Long) = safeCall { api.deleteNotice(id) }
    suspend fun myFees() = cache.fetch("fees", ListSerializer(FeeRecord.serializer())) { api.fees() }
    suspend fun batchFees(batchId: Long, period: String) = safeCall { api.fees(batchId, period) }
    suspend fun setFee(batchId: Long, studentId: Long, period: String, amount: Double, status: String) = safeCall {
        api.upsertFee(buildJsonObject {
            put("batch_id", batchId); put("student_id", studentId); put("period", period); put("amount", amount); put("status", status)
        })
    }

    // ---- doubt corner -------------------------------------------------------------
    suspend fun doubts(chapterId: Long) = safeCall { api.doubts(chapterId) }
    suspend fun doubt(id: Long) = safeCall { api.doubt(id) }
    suspend fun ask(chapterId: Long, title: String, body: String) = safeCall { api.askDoubt(chapterId, buildJsonObject { put("title", title); put("body", body) }) }
    suspend fun reply(id: Long, body: String) = safeCall { api.replyDoubt(id, buildJsonObject { put("body", body) }) }
    suspend fun resolve(id: Long, resolved: Boolean) = safeCall { api.resolveDoubt(id, buildJsonObject { put("is_resolved", resolved) }) }
}
