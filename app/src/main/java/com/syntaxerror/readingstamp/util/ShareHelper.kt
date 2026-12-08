package com.syntaxerror.readingstamp.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.media.recording.M4aRemuxer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 카톡·문자·이메일로 리딩 기록을 공유한다(추가 설계 5.1).
 *
 * 한 번에 요약 그림 카드, 녹음, 그 기록의 줄인 사진 전부(`files/photos/`), 요약 글이 함께 간다. 사진은 기록 종류와 상관없이 보내고,
 * 사진 원본(`files/photos_orig/`)은 보내지 않는다.
 * 카드([SummaryCard])는 공유의 첫 장이다. 카톡은 파일과 함께 온 글을 버려서 카드가 글을 대신한다. 녹음을 붙일지 정한 뒤에 공유 폴더에
 * 그려 두고(이름은 [ShareFileNames.cardName]), 그리지 못하면 카드만 빼고 나머지는 그대로 보낸다.
 * 녹음은 아이폰에서도 열리게 .m4a로 보낸다. 최신 판 녹음을 받는 쪽에서 읽을 수 있는 이름([ShareFileNames])으로 공유 폴더
 * (`cache/share/`)에 담는다([M4aRemuxer]). 담지 못하면 원래 녹음 파일을 그대로 보낸다.
 * 붙일 파일은 하나씩 준비하고 준비하지 못한 파일만 뺀다. 녹음을 끝내 붙이지 못하면 요약 글에서 녹음 줄을 빼고, 부른 화면이
 * "녹음을 붙이지 못했어요"를 알리게 한다. 녹음이 없는 기록은 녹음 줄을 쓰지 않는다.
 * 무엇을 어떤 방식으로 보낼지는 [ShareIntentPlan]이 정하고, Intent는 [buildShareIntent] 한 곳에서 만든다. 받는 앱이 글이나
 * 일부 파일을 버리는 일이 실기기에서 보이면 거기만 고친다(추가 설계 9.1).
 */
object ShareHelper {

    private val remuxer = M4aRemuxer()

    /**
     * [session]을 공유 창으로 보낸다. 공유 폴더를 비우고 녹음을 .m4a로 담고 요약 그림 카드를 그리는 일은 백그라운드에서 한다.
     * 기록에 녹음이 있는데 붙이지 못했으면 true를 돌려준다(부른 화면이 알린다). 카드를 못 그린 것은 알리지 않는다.
     * 보낼 파일을 준비하다 뜻밖의 오류가 나면 요약 글만 보낸다(녹음 줄 없이, 카드도 없이).
     */
    suspend fun shareSession(
        context: Context,
        session: ReadingSession,
        files: FileStore,
        chooserTitle: String = "리딩 기록 공유"
    ): Boolean {
        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                runCatching { files.clearShareDir() }
                prepareShare(
                    session = session,
                    recording = files.resolveAudio(session.audioPath),
                    photos = files.resolvePhotos(session.photoPaths),
                    toM4a = { recording ->
                        File(files.shareDir, ShareFileNames.audioName(session.date, session.title))
                            .takeIf { remuxer.toM4a(recording, it) }
                    },
                    audioUri = files::audioContentUri,
                    photoUri = files::photoContentUri,
                    makeCard = { withRecording ->
                        File(files.shareDir, ShareFileNames.cardName(session.date, session.title))
                            .takeIf { SummaryCard.render(SummaryCard.content(session, withRecording), it) }
                    }
                )
            }.getOrElse { textOnly(session) }
        }
        val chooser = Intent.createChooser(prepared.intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
        return prepared.recordingDropped
    }

    /** 공유할 Intent와, 기록에 녹음이 있는데 붙이지 못했는지([recordingDropped]). */
    internal class PreparedShare(val intent: Intent, val recordingDropped: Boolean)

    /**
     * 보낼 것을 준비한다. 파일마다 따로 준비해 안 되는 파일만 뺀다.
     * - 녹음 [recording](기록의 최신 판, 없거나 찾지 못하면 null): [toM4a]로 만든 .m4a 사본을, 안 되면 원래 파일을 붙인다.
     *   주소([audioUri])를 만들지 못한 파일은 건너뛴다.
     * - 요약 그림 카드: 녹음을 붙일지 정한 뒤 [makeCard]를 부른다(녹음을 붙였으면 true를 넘긴다. 카드의 녹음 길이 줄이 붙는 녹음과
     *   맞아야 해서다). 만든 카드의 주소는 [photoUri]로 만든다. 카드를 못 만들었거나(null이나 예외) 주소를 못 만들면 카드만 뺀다.
     *   카드는 [PreparedShare.recordingDropped]에 영향을 주지 않는다.
     * - 사진 [photos]: 주소([photoUri])를 만든 사진만 붙인다.
     * 붙이는 차례는 카드, 녹음, 사진이다. 요약 글의 녹음 줄은 녹음을 붙였을 때만 쓴다. 파일을 읽고 쓸 수 있으므로 화면 스레드에서
     * 부르지 않는다.
     */
    internal fun prepareShare(
        session: ReadingSession,
        recording: File?,
        photos: List<File>,
        toM4a: (File) -> File?,
        audioUri: (File) -> Uri,
        photoUri: (File) -> Uri,
        makeCard: (withRecording: Boolean) -> File? = { null }
    ): PreparedShare {
        val audio = recording?.let { attachRecording(it, toM4a, audioUri) }
        // 카드는 녹음을 붙일지 정한 뒤에 만든다. 카드의 녹음 길이 줄이 실제로 가는 녹음과 맞아야 해서다.
        val card = attachCard(withRecording = audio != null, makeCard, photoUri)
        val attachedPhotos = photos.mapNotNull { photo -> runCatching { photo to photoUri(photo) }.getOrNull() }
        val plan = ShareIntentPlan.plan(audio?.first, attachedPhotos.map { it.first }, card?.first)
        val uris = listOfNotNull(card?.second, audio?.second) + attachedPhotos.map { it.second }
        val intent = buildShareIntent(plan, uris, subject(session), buildSummary(session, withRecording = audio != null))
        return PreparedShare(intent, recordingDropped = hasRecording(session) && audio == null)
    }

    /**
     * 요약 그림 카드를 붙인다. 녹음을 붙였는지([withRecording])를 [makeCard]에 넘겨 만들고, 주소는 사진과 같은 [photoUri]로 만든다.
     * 카드를 만들지 못했거나(null이나 예외) 주소를 못 만들면 null이고, 그때는 카드 하나만 빠진다.
     */
    private fun attachCard(
        withRecording: Boolean,
        makeCard: (withRecording: Boolean) -> File?,
        photoUri: (File) -> Uri
    ): Pair<File, Uri>? {
        val card = runCatching { makeCard(withRecording) }.getOrNull() ?: return null
        return runCatching { card to photoUri(card) }.getOrNull()
    }

    /** 녹음 하나를 붙인다. .m4a 사본이 먼저이고, 사본을 만들지 못했거나 주소를 못 만들면 원래 파일이다. 둘 다 안 되면 null. */
    private fun attachRecording(recording: File, toM4a: (File) -> File?, audioUri: (File) -> Uri): Pair<File, Uri>? {
        val copy = runCatching { toM4a(recording) }.getOrNull()
        return listOfNotNull(copy, recording).firstNotNullOfOrNull { file ->
            runCatching { file to audioUri(file) }.getOrNull()
        }
    }

    // 준비하다 뜻밖의 오류가 났다. 요약 글만 보낸다. 카드도 붙이지 않고, 녹음은 붙이지 못했으니 녹음 줄을 쓰지 않는다.
    private fun textOnly(session: ReadingSession): PreparedShare = PreparedShare(
        intent = buildShareIntent(
            ShareIntentPlan.plan(null, emptyList()),
            emptyList(),
            subject(session),
            buildSummary(session, withRecording = false)
        ),
        recordingDropped = hasRecording(session)
    )

    /** 기록에 녹음 파일 이름이 있다(파일이 실제로 있는지는 보지 않는다). */
    private fun hasRecording(session: ReadingSession): Boolean = !session.audioPath.isNullOrBlank()

    /**
     * 공유 Intent. 공유를 만드는 곳은 여기 하나다. [uris]는 [plan]의 파일과 같은 차례의 content URI다.
     *
     * 하나면 ACTION_SEND + EXTRA_STREAM, 여러 개면 ACTION_SEND_MULTIPLE + EXTRA_STREAM(ArrayList)이다. 어느 쪽이든 요약 글
     * [text]와 제목 [subject]를 넣는다. 파일이 있으면 모든 URI를 ClipData에 담고 읽기 권한을 준다. 그래야 공유 창을 거쳐도
     * 받는 앱이 모든 파일을 읽을 수 있다.
     */
    internal fun buildShareIntent(plan: ShareIntentPlan.Plan, uris: List<Uri>, subject: String, text: String): Intent {
        val intent = when (plan.kind) {
            ShareKind.TEXT_ONLY -> Intent(Intent.ACTION_SEND)
            ShareKind.SINGLE -> Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
            ShareKind.MULTIPLE -> Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = plan.mimeType
        intent.putExtra(Intent.EXTRA_SUBJECT, subject)
        intent.putExtra(Intent.EXTRA_TEXT, text)
        if (uris.isNotEmpty()) {
            intent.clipData = ClipData(null, arrayOf(plan.mimeType), ClipData.Item(uris.first())).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return intent
    }

    private fun subject(session: ReadingSession): String = "또박리딩 · ${session.title}"

    /**
     * 공유의 요약 글. 녹음 줄("녹음 m:ss")은 [withRecording]일 때만 쓴다. 따로 정하지 않으면 기록에 녹음이 있을 때다.
     * 녹음이 없는 기록이나 녹음을 붙이지 못한 공유에 "녹음 0:00"이나 가지 않은 녹음의 길이를 쓰지 않기 위해서다.
     */
    fun buildSummary(session: ReadingSession, withRecording: Boolean = hasRecording(session)): String = buildString {
        appendLine("📚 ${session.title}")
        appendLine("${session.category.label} · ${formatFriendlyDate(session.date)}")
        if (withRecording) appendLine("녹음 ${formatDuration(session.durationSec)}")
        if (session.parentChecked) {
            appendLine("부모 확인 완료 ${session.stickerType.emoji}".trim())
        }
        if (session.selfRating in 1..3) {
            appendLine("아이 스스로 ${"⭐".repeat(session.selfRating)}")
        }
        append("또박리딩 · 리딩 기록")
    }
}
