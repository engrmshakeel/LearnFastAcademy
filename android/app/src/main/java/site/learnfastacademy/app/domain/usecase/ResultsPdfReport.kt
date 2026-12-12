package site.learnfastacademy.app.domain.usecase

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.domain.model.TestResults
import javax.inject.Inject

/** Printable A4 summary of a test's results, generated on-device (no server load). */
class ResultsPdfReport @Inject constructor() {
    fun write(ctx: Context, results: TestResults, dest: Uri) {
        val doc = PdfDocument()
        val w = 595; val h = 842; val margin = 40f
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
        val head = Paint().apply { textSize = 10f; typeface = Typeface.DEFAULT_BOLD }
        val body = Paint().apply { textSize = 10f }
        val small = Paint().apply { textSize = 8f; color = 0xFF666666.toInt() }
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        val cols = floatArrayOf(margin, 80f, 260f, 330f, 390f, 450f, 510f)

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
            val c = page!!.canvas
            y = margin + 10
            c.drawText("${AppInfo.NAME} — Test Results", margin, y, title); y += 20
            c.drawText(results.test.title, margin, y, head); y += 14
            val t = results.test
            c.drawText("Questions: ${t.questionCount} · Total marks: ${t.totalMarks} · Pass: ${t.passPercent}% · Attempts: ${results.attempts.size}", margin, y, body)
            y += 22
            listOf("Rank", "Student", "Score", "%", "Correct", "Wrong", "Result").forEachIndexed { i, s -> c.drawText(s, cols[i], y, head) }
            y += 6; c.drawLine(margin, y, w - margin, y, body); y += 14
            c.drawText("${AppInfo.DOMAIN} · v${AppInfo.VERSION_NAME} · page $pageNo", margin, h - 20f, small)
        }
        newPage()
        for (a in results.attempts) {
            if (y > h - 50) newPage()
            val c = page!!.canvas
            val name = (a.name ?: "#${a.studentId}").let { if (it.length > 30) it.take(29) + "…" else it }
            listOf("${a.rankInTest ?: "-"}", name, "%.1f/%.0f".format(a.score, a.maxScore), "%.1f".format(a.percent),
                "${a.correct}", "${a.wrong}", if (a.passed) "PASS" else "FAIL").forEachIndexed { i, s -> c.drawText(s, cols[i], y, body) }
            y += 16
        }
        if (results.attempts.isNotEmpty()) {
            if (y > h - 70) newPage()
            val avg = results.attempts.map { it.percent }.average()
            val pass = results.attempts.count { it.passed } * 100.0 / results.attempts.size
            y += 10
            page!!.canvas.drawText("Class average: %.1f%%   ·   Pass rate: %.0f%%".format(avg, pass), margin, y, head)
        }
        doc.finishPage(page)
        ctx.contentResolver.openOutputStream(dest)!!.use { doc.writeTo(it) }
        doc.close()
    }
}
