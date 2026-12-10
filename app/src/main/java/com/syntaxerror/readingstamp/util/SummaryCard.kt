package com.syntaxerror.readingstamp.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import androidx.compose.ui.graphics.toArgb
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.ui.components.KoreanWords
import com.syntaxerror.readingstamp.ui.theme.Amber
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueDeep
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.ceil

/**
 * 요약 그림 카드에 들어가는 글(1.3.1). 카톡은 파일과 함께 온 글을 버려서, 공유의 첫 장으로 이 카드를 붙인다.
 *
 * 메모와 아이 이름은 설계대로 넣지 않는다(공유로 나가는 그림에 그 글이 섞이지 않게).
 * [durationLine]은 녹음을 붙일 때만, [checkedLine]은 부모가 확인한 기록에만 있다.
 * [selfRating]은 아이가 스스로 남긴 별점이고 1~3이 아니면 0이다(별점 줄을 그리지 않는다).
 */
data class SummaryCardContent(
    val title: String,
    val categoryLabel: String,
    val dateLine: String,
    val durationLine: String?,
    val selfRating: Int,
    val checkedLine: String?
)

/**
 * 리딩 기록의 요약 그림 카드(1.3.1): 제목·종류·날짜·녹음 길이·스스로 별점·부모 확인 도장을 1080×720 PNG 한 장에 담는다.
 * 대화창에서 작게 보여도 읽히게 글씨를 크게 쓴다. 제목은 72px 굵은 글씨, 나머지는 모두 48px 이상이다.
 *
 * 위쪽 파란 띠(120px)에 "또박리딩 · 리딩 기록"을 쓰고, 그 아래에 제목(폭 960px, 최대 세 줄, 넘치면 끝을 `…`로 줄임)·
 * 종류와 날짜·녹음 길이·별점을 위에서부터 쌓는다. 부모가 확인한 기록은 맨 아래에 초록 알약으로 확인 줄을 쓴다.
 * 줄이 모자라거나 많아도 칸이 서로 겹치거나 그림 밖으로 나가지 않는다: 위에서부터 쌓고, 자리가 모자라면 간격을 줄이고, 그래도
 * 모자라면 제목을 한 줄씩 줄인다. 확인 줄의 이모지는 시스템 글꼴로 그린다.
 * 제목은 한글 낱말 안에서 줄이 바뀌지 않는다("정보/를"처럼 갈라지지 않는다. [KoreanWords]). 낱말이 통째로 다음 줄로 넘어가므로
 * 같은 제목이 한 줄 더 쓸 수 있고, 그래도 세 줄까지다.
 *
 * 그리는 일은 파일을 쓰므로 화면 스레드에서 부르지 않는다([render]).
 */
object SummaryCard {

    const val WIDTH = 1080
    const val HEIGHT = 720

    // 아래 크기·간격은 모두 그림의 px이다(화면 밀도와 상관없이 늘 1080×720에 그린다).
    private const val HEADER_HEIGHT = 120
    private const val MARGIN_X = 60
    private const val TEXT_WIDTH = WIDTH - 2 * MARGIN_X
    private const val HEADER_SIZE = 56f
    private const val TITLE_SIZE = 72f
    private const val BODY_SIZE = 48f
    private const val STAR_SIZE = 60
    private const val TITLE_MAX_LINES = 3
    private const val MAX_RATING = 3

    /** 띠 아래에서 제목까지, 맨 아래 칸에서 그림 끝까지의 여백. */
    private const val PAD_TOP = 20
    private const val PAD_BOTTOM = 24

    /** 칸 사이의 보통 간격. 자리가 모자라면 같은 비율로 줄이고, 0까지 줄여도 모자라면 제목 줄을 줄인다. */
    private const val GAP_TITLE = 16
    private const val GAP_LINE = 8
    private const val GAP_PILL = 16

    private const val PILL_PAD_X = 28
    private const val PILL_PAD_Y = 12

    private const val PNG_QUALITY = 100
    private const val PARTIAL_SUFFIX = ".part"

    private const val HEADER_TEXT = "또박리딩 · 리딩 기록"
    private const val EMPTY_TITLE = "리딩 기록"
    private const val CHECKED_TEXT = "부모 확인 완료"
    private const val RATING_LABEL = "스스로 "

    // 앱 색(ui/theme/Color.kt)을 그대로 쓴다.
    private val BACKGROUND = Color.WHITE
    private val HEADER_FILL = Blue.toArgb()
    private val HEADER_INK = Color.WHITE
    private val TITLE_INK = TextMain.toArgb()
    private val META_INK = BlueDeep.toArgb()
    private val BODY_INK = TextSub.toArgb()
    private val STAR_INK = Amber.toArgb()
    private val PILL_FILL = Success.toArgb()
    private val PILL_INK = Color.WHITE

    /**
     * [session]의 카드 내용. 녹음 줄은 [withRecording]일 때만 쓴다(녹음을 붙이지 못한 공유에 녹음 길이를 쓰지 않기 위해서다).
     * 메모와 아이 이름은 가져오지 않는다.
     */
    fun content(session: ReadingSession, withRecording: Boolean): SummaryCardContent = SummaryCardContent(
        title = session.title.trim().ifEmpty { EMPTY_TITLE },
        categoryLabel = session.category.label,
        dateLine = formatFriendlyDate(session.date),
        durationLine = if (withRecording) "녹음 ${formatDuration(session.durationSec)}" else null,
        selfRating = session.selfRating.takeIf { it in 1..MAX_RATING } ?: 0,
        checkedLine = if (session.parentChecked) checkedLine(session.stickerType) else null
    )

    private fun checkedLine(sticker: StickerType): String =
        if (sticker == StickerType.NONE) CHECKED_TEXT else "$CHECKED_TEXT ${sticker.emoji} ${sticker.label}"

    /**
     * [content]를 [WIDTH]×[HEIGHT] PNG로 [target]에 쓴다. 쓰면 true이고, 어떤 오류든(그리다 실패, 쓸 수 없는 곳, 메모리 부족) false다.
     * 예외는 밖으로 내지 않는다. 다른 이름으로 다 쓴 뒤 [target]으로 바꾸므로 false일 때 [target] 자리에 잘린 그림이 남지 않는다.
     * [target]의 폴더를 만들어 주지는 않는다. 파일을 쓰고 그림을 그리므로 화면 스레드에서 부르지 않는다.
     */
    fun render(content: SummaryCardContent, target: File): Boolean = runCatching {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap), arrange(content))
            write(bitmap, target)
        } finally {
            bitmap.recycle()
        }
    }.getOrDefault(false)

    private fun write(bitmap: Bitmap, target: File): Boolean {
        val partial = File(target.path + PARTIAL_SUFFIX)
        try {
            val written = partial.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
            if (!written) return false
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return true
        } finally {
            partial.delete()
        }
    }

    private fun draw(canvas: Canvas, slots: List<Slot>) {
        canvas.drawColor(BACKGROUND)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        for (slot in slots) {
            slot.fill?.let { color ->
                fill.color = color
                canvas.drawRoundRect(RectF(slot.rect), slot.radius, slot.radius, fill)
            }
            canvas.save()
            canvas.translate(slot.textLeft.toFloat(), slot.textTop.toFloat())
            slot.layout.draw(canvas)
            canvas.restore()
        }
    }

    // ---------------------------------------------------------------- 자리 잡기

    /** 카드를 이루는 칸의 이름. 위에서 아래로 [HEADER], [TITLE], [META], [DURATION], [STARS], [CHECK] 차례다. */
    internal enum class Part { HEADER, TITLE, META, DURATION, STARS, CHECK }

    /**
     * 카드의 한 칸. [rect]는 바탕을 포함한 칸 전체이고, 글([layout])은 [textLeft]·[textTop]에서 시작한다.
     * [fill]이 있으면 [rect]를 [radius]로 둥글린 바탕으로 칠한다(파란 띠, 초록 알약).
     */
    internal class Slot(
        val part: Part,
        val layout: StaticLayout,
        val rect: Rect,
        val textLeft: Int,
        val textTop: Int,
        val fill: Int? = null,
        val radius: Float = 0f
    )

    /**
     * [content]의 칸을 그림 안에 앉힌다. 칸은 서로 겹치지 않고 모두 그림 안에 든다.
     * 제목은 세 줄까지 쓰되, 간격을 0까지 줄여도 모든 칸이 들어가지 않으면(글꼴의 줄 높이가 아주 클 때)
     * 줄을 하나씩 줄여 다시 앉힌다.
     */
    internal fun arrange(content: SummaryCardContent): List<Slot> {
        val header = headerSlot()
        val meta = textLayout("${content.categoryLabel} · ${content.dateLine}", paint(BODY_SIZE, META_INK), TEXT_WIDTH)
        val duration = content.durationLine?.let { textLayout(it, paint(BODY_SIZE, BODY_INK), TEXT_WIDTH) }
        val stars = content.selfRating.takeIf { it in 1..MAX_RATING }
            ?.let { textLayout(ratingText(it), paint(BODY_SIZE, BODY_INK), TEXT_WIDTH) }
        val check = content.checkedLine
            ?.let { textLayout(it, paint(BODY_SIZE, PILL_INK, bold = true), TEXT_WIDTH - 2 * PILL_PAD_X) }
        // 제목만 줄이 여러 개가 된다. 안드로이드는 한글 글자 사이에서도 줄을 바꾸므로, 화면 글과 같은 규칙(KoreanWords)으로 한글 낱말
        // 안쪽에 눈에 보이지 않는 접착 문자를 끼운 글을 그린다. 이 글은 그리는 데만 쓰고 content.title은 그대로 둔다.
        val drawnTitle = KoreanWords.keepTogether(content.title)
        for (titleLines in TITLE_MAX_LINES downTo 1) {
            val title = textLayout(drawnTitle, paint(TITLE_SIZE, TITLE_INK, bold = true), TEXT_WIDTH, titleLines)
            stack(header, title, meta, duration, stars, check)?.let { return it }
        }
        error("카드의 칸이 그림에 들어가지 않는다")
    }

    /** 위에서부터 쌓는 칸과 맨 아래 알약의 자리를 정한다. 간격을 0까지 줄여도 모자라면 null. */
    private fun stack(
        header: Slot,
        title: StaticLayout,
        meta: StaticLayout,
        duration: StaticLayout?,
        stars: StaticLayout?,
        check: StaticLayout?
    ): List<Slot>? {
        val texts = listOfNotNull(
            Part.TITLE to title,
            Part.META to meta,
            duration?.let { Part.DURATION to it },
            stars?.let { Part.STARS to it }
        )
        val pillHeight = check?.let { it.height + 2 * PILL_PAD_Y }
        // 칸 사이의 보통 간격: 제목 아래, 줄과 줄 사이, 알약 앞.
        val gaps = buildList {
            add(GAP_TITLE)
            repeat(texts.size - 2) { add(GAP_LINE) }
            if (pillHeight != null) add(GAP_PILL)
        }
        // 칸 높이를 빼고 간격에 쓸 수 있는 자리. 음수면 간격이 0이어도 들어가지 않는다.
        val room = HEIGHT - HEADER_HEIGHT - PAD_TOP - PAD_BOTTOM - texts.sumOf { it.second.height } - (pillHeight ?: 0)
        if (room < 0) return null
        val squeeze = (room.toFloat() / gaps.sum()).coerceAtMost(1f)

        val slots = mutableListOf(header)
        var top = HEADER_HEIGHT + PAD_TOP
        texts.forEachIndexed { index, (part, layout) ->
            if (index > 0) top += (gaps[index - 1] * squeeze).toInt()
            slots += Slot(part, layout, Rect(MARGIN_X, top, MARGIN_X + layout.width, top + layout.height), MARGIN_X, top)
            top += layout.height
        }
        if (check != null && pillHeight != null) {
            // 남는 자리가 있어도 알약은 맨 아래에 붙인다. 위 칸과의 간격은 줄인 간격 이상이다.
            val pillTop = HEIGHT - PAD_BOTTOM - pillHeight
            val textWidth = ceil(check.getLineMax(0)).toInt().coerceAtMost(check.width)
            slots += Slot(
                part = Part.CHECK,
                layout = check,
                rect = Rect(MARGIN_X, pillTop, MARGIN_X + textWidth + 2 * PILL_PAD_X, pillTop + pillHeight),
                textLeft = MARGIN_X + PILL_PAD_X,
                textTop = pillTop + PILL_PAD_Y,
                fill = PILL_FILL,
                radius = pillHeight / 2f
            )
        }
        return slots
    }

    private fun headerSlot(): Slot {
        val layout = textLayout(HEADER_TEXT, paint(HEADER_SIZE, HEADER_INK, bold = true), TEXT_WIDTH)
        return Slot(
            part = Part.HEADER,
            layout = layout,
            rect = Rect(0, 0, WIDTH, HEADER_HEIGHT),
            textLeft = MARGIN_X,
            textTop = (HEADER_HEIGHT - layout.height) / 2,
            fill = HEADER_FILL
        )
    }

    /** "스스로 ★★☆": 글자는 본문 색, 별은 노란색에 조금 더 크게. 채운 별은 `★`, 나머지는 `☆`. */
    private fun ratingText(rating: Int): CharSequence = SpannableStringBuilder(RATING_LABEL).apply {
        val start = length
        append("★".repeat(rating)).append("☆".repeat(MAX_RATING - rating))
        setSpan(ForegroundColorSpan(STAR_INK), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(AbsoluteSizeSpan(STAR_SIZE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun paint(sizePx: Float, color: Int, bold: Boolean = false): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizePx
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    /** [width]px 안에 [maxLines]줄까지 쓰는 글(보통은 한 줄). 넘치면 마지막 줄 끝을 `…`로 줄인다. */
    private fun textLayout(text: CharSequence, paint: TextPaint, width: Int, maxLines: Int = 1): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setEllipsizedWidth(width)
            .build()
}
