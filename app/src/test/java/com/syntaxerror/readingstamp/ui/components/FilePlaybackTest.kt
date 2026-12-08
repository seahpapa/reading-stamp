package com.syntaxerror.readingstamp.ui.components

import androidx.compose.ui.test.junit4.createComposeRule
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 상세·미리 듣기의 재생 단추·시간·진행 막대가 쓰는 재생 상태([collectPlayback]). 재생기 값은 AudioPlayerManager처럼 StateFlow로 준다.
 * 재생을 누르기 전에 그린 화면이 재생이 시작된 뒤 다시 그려지는지를 본다(작업 15 기기 확인 F1: 소리는 나는데 "▶ 재생"·00:00 그대로).
 */
@RunWith(RobolectricTestRunner::class)
class FilePlaybackTest {

    @get:Rule
    val compose = createComposeRule()

    private val file = File("/data/user/0/com.syntaxerror.readingstamp/files/audio/reading_1.aac")
    private val currentPath = MutableStateFlow<String?>(null)
    private val isPlaying = MutableStateFlow(false)
    private val positionMs = MutableStateFlow(0L)
    private val durationMs = MutableStateFlow(0L)

    @Test
    fun `재생을 누르기 전에 그린 화면도 재생이 시작되면 단추·시간·막대 값을 다시 읽는다`() {
        val playback = show(file)
        assertEquals(FilePlayback(), playback())

        // AudioPlayerManager.play와 같은 차례: 파일을 넣고, 재생하고, 준비되면 길이, 그 뒤로 위치가 흐른다.
        currentPath.value = file.absolutePath
        isPlaying.value = true
        durationMs.value = 18_905
        positionMs.value = 1_200
        assertEquals(FilePlayback(isCurrent = true, isPlaying = true, positionMs = 1_200, durationMs = 18_905), playback())

        // [+5초]는 위치만 바꾼다.
        positionMs.value = 6_200
        assertEquals(6_200L, playback().positionMs)

        // 한 번 더 누르면 멈춘다.
        isPlaying.value = false
        assertFalse(playback().isPlaying)
    }

    @Test
    fun `재생기에 다른 파일이 들어 있으면 이 파일은 처음 값이다`() {
        val playback = show(file)

        currentPath.value = "/data/user/0/com.syntaxerror.readingstamp/files/audio/other.aac"
        isPlaying.value = true
        durationMs.value = 9_000
        positionMs.value = 3_000

        assertEquals(FilePlayback(), playback())
    }

    /** [file]의 재생 상태를 화면에 그리고, 화면이 다 그려진 뒤의 값을 돌려주는 함수를 준다. */
    private fun show(file: File?): () -> FilePlayback {
        var seen = FilePlayback()
        compose.setContent { seen = collectPlayback(file, currentPath, isPlaying, positionMs, durationMs) }
        return { compose.runOnIdle { seen } }
    }
}
