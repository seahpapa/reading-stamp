package com.syntaxerror.readingstamp.util

import android.content.Context
import android.content.Intent
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate

/**
 * 카톡·문자·이메일로 리딩 기록을 공유한다.
 *
 * 저작권 보호를 위해 교재/신문 사진은 절대 함께 보내지 않는다.
 * 오디오(.m4a)와 책 제목·시간 요약 텍스트만 나간다.
 */
object ShareHelper {

    fun shareSession(
        context: Context,
        session: ReadingSessionEntity,
        files: FileStore,
        chooserTitle: String = "리딩 기록 공유"
    ) {
        val audioFile = files.resolveAudio(session.audioPath)
        val summary = buildSummary(session)

        val intent = Intent(Intent.ACTION_SEND).apply {
            if (audioFile != null) {
                type = "audio/mp4"
                val uri = files.audioContentUri(audioFile)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
            }
            putExtra(Intent.EXTRA_SUBJECT, "ReadingStamp · ${session.title}")
            putExtra(Intent.EXTRA_TEXT, summary)
        }

        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    fun buildSummary(session: ReadingSessionEntity): String = buildString {
        appendLine("📚 ${session.title}")
        appendLine("${session.category.label} · ${formatFriendlyDate(session.date)}")
        appendLine("녹음 ${formatDuration(session.durationSec)}")
        if (session.parentChecked) {
            appendLine("부모 확인 완료 ${session.stickerType.emoji}".trim())
        }
        if (session.selfRating in 1..3) {
            appendLine("아이 스스로 ${"⭐".repeat(session.selfRating)}")
        }
        append("ReadingStamp · 리딩스탬프")
    }
}
