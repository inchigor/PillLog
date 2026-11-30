package com.pilllog.app.data

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime

enum class ExportStatus { TAKEN, SKIPPED, UNCONFIRMED, SCHEDULED }
data class ExportRow(val name: String, val planned: LocalDateTime, val actual: LocalDateTime?, val status: ExportStatus)

fun historyExportRows(
    data: BackupData, start: LocalDate, end: LocalDate, meds: Set<String>, now: Long,
): Sequence<ExportRow> {
    val first = start.toEpochDay()
    val last = end.toEpochDay()
    val schedules = data.schedules.filter { it.medicationId in meds && it.startDay <= last && (it.endDay ?: last) >= first }
    val marks = data.marks.filter { it.medicationId in meds && it.day in first..last }.groupBy { it.day }
    return (first..last).asSequence().flatMap { day ->
        entries(day, schedules, marks[day].orEmpty(), emptyMap()).asSequence().map { row ->
            val mark = row.mark
            val status = when (mark?.kind) {
                MarkKind.TAKEN -> ExportStatus.TAKEN
                MarkKind.SKIPPED -> ExportStatus.SKIPPED
                null -> if (row.event.timestamp() <= now) ExportStatus.UNCONFIRMED else ExportStatus.SCHEDULED
            }
            ExportRow(row.event.name, mark?.plannedAt?.let(::localDateTime) ?: row.event.dateTime,
                mark?.actualAt?.let(::localDateTime), status)
        }
    }
}

fun writeHistoryCsv(out: OutputStream, columns: List<String>, rows: Sequence<ExportRow>, status: (ExportStatus) -> String) {
    fun cell(value: String): String {
        val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
            value.firstOrNull() in listOf('\t', '\r', '\n')) "'$value" else value
        return "\"${safe.replace("\"", "\"\"")}\""
    }
    out.bufferedWriter(Charsets.UTF_8).use { writer ->
        writer.write("\uFEFF")
        writer.write(columns.joinToString(",", transform = ::cell) + "\r\n")
        rows.forEach {
            writer.write(listOf(it.name, it.planned.toString(), it.actual?.toString().orEmpty(), status(it.status))
                .joinToString(",", transform = ::cell) + "\r\n")
        }
    }
}

fun writeHistoryPdf(out: OutputStream, title: String, period: String, columns: List<String>,
                    rows: Sequence<ExportRow>, formatTime: (LocalDateTime) -> String = { it.toString().replace('T', ' ') },
                    status: (ExportStatus) -> String) {
    val document = PdfDocument()
    try {
        val text = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f }
        val heading = TextPaint(text).apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
        var number = 0
        fun page() = document.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create()).also {
            it.canvas.drawText(title, 38f, 48f, heading)
            it.canvas.drawText(period, 38f, 68f, text)
            it.canvas.drawText(number.toString(), 535f, 813f, text)
        }
        var page = page()
        var y = 87f
        rows.forEach { row ->
            val value = "${row.name}  ·  ${status(row.status)}\n${columns[1]}: ${formatTime(row.planned)}" +
                (row.actual?.let { "\n${columns[2]}: ${formatTime(it)}" }.orEmpty())
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, text, 519)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            if (y + layout.height > 793f) {
                document.finishPage(page)
                page = page()
                y = 87f
            }
            page.canvas.save()
            page.canvas.translate(38f, y)
            layout.draw(page.canvas)
            page.canvas.restore()
            y += layout.height + 12f
        }
        document.finishPage(page)
        document.writeTo(out)
    } finally {
        document.close()
    }
}
