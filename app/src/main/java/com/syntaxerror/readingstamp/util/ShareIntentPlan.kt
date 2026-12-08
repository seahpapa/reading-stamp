package com.syntaxerror.readingstamp.util

import java.io.File

/** 공유를 보내는 방식. 붙일 파일이 없으면 글만, 1개면 하나로(ACTION_SEND), 2개 이상이면 여러 개로(ACTION_SEND_MULTIPLE). */
enum class ShareKind { TEXT_ONLY, SINGLE, MULTIPLE }

/**
 * 기록을 공유할 때 무엇을 어떤 방식으로 보낼지 정한다(추가 설계 5.1·9.1).
 *
 * 붙이는 것은 요약 그림 카드 하나(1.3.1, [SummaryCard]), 녹음 하나(보통 .m4a, 담지 못하면 원래 .aac)와 그 기록의 줄인 사진들이고,
 * 요약 글은 어느 방식이든 함께 간다(Intent는 ShareHelper가 만든다). 카톡은 파일과 함께 온 글을 버려서 카드가 글을 대신한다.
 * 여러 개일 때는 카드, 녹음, 사진 차례이고 사진은 받은 차례 그대로다.
 */
object ShareIntentPlan {

    /** [kind] 방식으로 [files]를 차례대로 보낸다. [mimeType]은 Intent의 type이다. */
    data class Plan(val kind: ShareKind, val mimeType: String, val files: List<File>)

    private const val MIME_TEXT = "text/plain"
    private const val MIME_AUDIO = "audio/mp4"
    private const val MIME_AUDIO_ADTS = "audio/aac"
    private const val MIME_PHOTO = "image/jpeg"
    private const val MIME_CARD = "image/png"
    private const val MIME_ANY = "*/*"

    /**
     * 보낼 녹음 [audio](없으면 null), 사진 [photos], 요약 그림 카드 [card](없으면 null)로 공유 방식을 정한다.
     * 파일은 카드 → 녹음 → 사진 차례다. 파일이 하나뿐이면 그 파일의 형식(녹음은 오디오, 카드는 `image/png`, 사진은 `image/jpeg`)으로,
     * 여러 개면 종류가 섞이므로 모든 형식을 뜻하는 와일드카드 형식으로 보낸다. 카드를 넘기지 않으면 카드가 없던 때와 같다.
     */
    fun plan(audio: File?, photos: List<File>, card: File? = null): Plan {
        val files = listOfNotNull(card, audio) + photos
        return when {
            files.isEmpty() -> Plan(ShareKind.TEXT_ONLY, MIME_TEXT, emptyList())
            files.size == 1 -> Plan(ShareKind.SINGLE, singleMimeType(audio, card), files)
            else -> Plan(ShareKind.MULTIPLE, MIME_ANY, files)
        }
    }

    // 파일이 하나뿐일 때의 형식: 녹음이면 오디오, 카드면 PNG, 아니면 사진 한 장이다.
    private fun singleMimeType(audio: File?, card: File?): String = when {
        audio != null -> audioMimeType(audio)
        card != null -> MIME_CARD
        else -> MIME_PHOTO
    }

    // .m4a로 담지 못해 원래 녹음(ADTS .aac)을 보낼 때는 그 형식을 알린다.
    private fun audioMimeType(audio: File): String =
        if (audio.extension.equals("aac", ignoreCase = true)) MIME_AUDIO_ADTS else MIME_AUDIO
}
