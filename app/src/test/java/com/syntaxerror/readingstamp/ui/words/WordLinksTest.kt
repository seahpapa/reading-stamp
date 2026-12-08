package com.syntaxerror.readingstamp.ui.words

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 뜻 보기(네이버 영어사전)와 번역 보기(파파고) 주소, 그리고 여는 일(추가 설계 5.4·5.6). */
@RunWith(RobolectricTestRunner::class)
class WordLinksTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `사전 주소에 단어가 들어간다`() {
        assertEquals("https://en.dict.naver.com/#/search?query=spider", WordLinks.dictionaryUrl("spider"))
    }

    // 계획이 정한 시험 이름에 '%'가 있다. 메서드 이름일 뿐 파일 이름이 되지 않으므로 Windows 경고는 끈다.
    @Suppress("DANGEROUS_CHARACTERS")
    @Test
    fun `번역 주소는 공백을 %20으로 인코딩한다`() {
        assertEquals(
            WordLinks.Translation("https://papago.naver.com/?sk=en&tk=ko&st=I%20like%20cats.", false),
            WordLinks.translationUrl("I like cats.")
        )
    }

    @Test
    fun `긴 글은 문장 경계에서 앞부분만 보낸다`() {
        val translation = WordLinks.translationUrl("This is sentence number one. ".repeat(200))

        val sent = sentText(translation)
        assertTrue("보낸 글이 ${sent.length}자", sent.length <= WordLinks.PAPAGO_MAX_CHARS)
        assertTrue(sent.endsWith("."))
        assertTrue(translation.truncated)
    }

    @Test
    fun `첫 문장부터 넘으면 그 문장을 3000자에서 자른다`() {
        // 문장 끝이 맨 뒤에만 있는 3,500자 한 문장.
        val text = "abcdef ".repeat(500).trimEnd() + "."

        val translation = WordLinks.translationUrl(text)

        assertEquals(text.take(WordLinks.PAPAGO_MAX_CHARS), sentText(translation))
        assertTrue(translation.truncated)
    }

    @Test
    fun `열 앱이 없으면 false를 돌려준다`() {
        // 등록되지 않은 화면을 열면 실제 기기처럼 ActivityNotFoundException을 던지게 한다. 이 시험 기기에는 브라우저가 없다.
        shadowOf(context).checkActivities(true)

        assertFalse(WordLinks.open(context, WordLinks.dictionaryUrl("cat")))
    }

    @Test
    fun `열 앱이 있으면 그 주소를 VIEW로 연다`() {
        shadowOf(context).checkActivities(true)
        val browser = ComponentName("com.example.browser", "com.example.browser.Browser")
        shadowOf(context.packageManager).addActivityIfNotPresent(browser)
        shadowOf(context.packageManager).addIntentFilterForActivity(
            browser,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
            }
        )
        val url = WordLinks.translationUrl("I like cats.").url

        assertTrue(WordLinks.open(context, url))

        val started = shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(url, started.dataString)
        // 액티비티 밖(앱 context)에서 열었으므로 새 작업으로 연다.
        assertTrue((started.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    /** 파파고 주소의 `st`(보낸 글)를 디코딩한다. */
    private fun sentText(translation: WordLinks.Translation): String =
        URLDecoder.decode(translation.url.substringAfter("&st="), "UTF-8")
}
