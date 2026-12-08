package com.syntaxerror.readingstamp.media.recording

import android.os.Looper
import org.robolectric.Shadows.shadowOf

/**
 * 다른 스레드(녹음 허브의 일꾼, IO)가 끝내기를 기다리는 시험 도우미. [probe]가 null이 아닌 값을 낼 때까지 다시 본다.
 * 녹음 허브·화면 ViewModel 시험이 함께 쓴다.
 */
fun <T : Any> awaitValue(timeoutMs: Long = 5_000, probe: () -> T?): T {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (true) {
        probe()?.let { return it }
        if (System.currentTimeMillis() > deadline) throw AssertionError("${timeoutMs}ms 안에 되지 않았다")
        Thread.sleep(10)
    }
}

/** 화면 스레드(메인 루퍼)에 올라간 일을 돌리며 [awaitValue]처럼 기다린다. ViewModel과 서비스는 메인 스레드에서 일한다. */
fun <T : Any> awaitValueOnMain(timeoutMs: Long = 10_000, probe: () -> T?): T =
    awaitValue(timeoutMs) {
        shadowOf(Looper.getMainLooper()).idle()
        probe()
    }
