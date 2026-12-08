package com.syntaxerror.readingstamp.media.recording

/** 녹음 시간이 한도에 얼마나 다가왔는가. */
enum class LimitSignal {
    /** 아직 여유가 있다. */
    NONE,

    /** 9분이 지났다. "1분 남았어요"를 알린다. */
    ONE_MINUTE_LEFT,

    /** 10분이 됐다. 녹음을 멈추고 저장 전 상태로 둔다. */
    LIMIT_REACHED
}

/** 한 번 녹음은 최대 10분, 9분에 "1분 남았어요", 10분이면 저장 전 상태로 멈춘다. */
object RecordingLimits {
    const val MAX_MS = 600_000L
    const val WARN_AT_MS = 540_000L

    /** 지금까지 녹음한 시간 [elapsedMs]에 맞는 신호. 한도를 넘겨 불려도 [LimitSignal.LIMIT_REACHED]다. */
    fun signal(elapsedMs: Long): LimitSignal = when {
        elapsedMs >= MAX_MS -> LimitSignal.LIMIT_REACHED
        elapsedMs >= WARN_AT_MS -> LimitSignal.ONE_MINUTE_LEFT
        else -> LimitSignal.NONE
    }
}
