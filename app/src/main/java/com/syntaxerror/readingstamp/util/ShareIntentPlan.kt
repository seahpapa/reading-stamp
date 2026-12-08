package com.syntaxerror.readingstamp.util

import java.io.File

/** 공유를 보내는 방식. 붙일 파일이 없으면 글만, 1개면 하나로(ACTION_SEND), 2개 이상이면 여러 개로(ACTION_SEND_MULTIPLE). */
enum class ShareKind { TEXT_ONLY, SINGLE, MULTIPLE }

/**
 * 기록을 공유할 때 무엇을 어떤 방식으로 보낼지 정한다(추가 설계 5.1·9.1).
 *
 * 붙이는 것은 녹음 하나(보통 .m4a, 담지 못하면 원래 .aac)와 그 기록의 줄인 사진들이고, 요약 글은 어느 방식이든 함께 간다
 * (Intent는 ShareHelper가 만든다). 여러 개일 때는 녹음이 먼저이고 사진은 받은 차례 그대로다.
 */
object ShareIntentPlan {

    /** [kind] 방식으로 [files]를 차례대로 보낸다. [mimeType]은 Intent의 type이다. */
    data class Plan(val kind: ShareKind, val mimeType: String, val files: List<File>)

    private const val MIME_TEXT = "text/plain"
    private const val MIME_AUDIO = "audio/mp4"
    private const val MIME_AUDIO_ADTS = "audio/aac"
    private const val MIME_PHOTO = "image/jpeg"
    private const val MIME_ANY = "*/*"

    /** 보낼 녹음 [audio](없으면 null)와 사진 [photos]로 공유 방식을 정한다. */
    fun plan(audio: File?, photos: List<File>): Plan {
        val files = listOfNotNull(audio) + photos
        return when {
            files.isEmpty() -> Plan(ShareKind.TEXT_ONLY, MIME_TEXT, emptyList())
            files.size == 1 -> Plan(ShareKind.SINGLE, if (audio != null) audioMimeType(audio) else MIME_PHOTO, files)
            else -> Plan(ShareKind.MULTIPLE, MIME_ANY, files)
        }
    }

    // .m4a로 담지 못해 원래 녹음(ADTS .aac)을 보낼 때는 그 형식을 알린다.
    private fun audioMimeType(audio: File): String =
        if (audio.extension.equals("aac", ignoreCase = true)) MIME_AUDIO_ADTS else MIME_AUDIO
}
