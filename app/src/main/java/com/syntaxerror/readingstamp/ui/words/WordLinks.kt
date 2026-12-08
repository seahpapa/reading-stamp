package com.syntaxerror.readingstamp.ui.words

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

/**
 * 뜻 보기(네이버 영어사전)와 번역 보기(파파고)를 여는 곳(추가 설계 5.4·5.6). 단어나 문장은 아이가 누를 때만 네이버로 간다.
 * 나중에 앱 안 사전이나 기기 안 번역으로 바꿀 때는 여기만 고친다.
 */
object WordLinks {

    /** 파파고에 한 번에 보내는 글의 최대 길이(글자 수). 넘으면 앞부분만 보낸다. */
    const val PAPAGO_MAX_CHARS = 3000

    /** 네이버 영어사전에서 [word]를 찾는 주소. */
    fun dictionaryUrl(word: String): String = DICTIONARY_URL + encode(word)

    /** 파파고 주소와, 글이 길어 앞부분만 보냈는지. */
    data class Translation(val url: String, val truncated: Boolean)

    /**
     * [text]를 영어에서 한국어로 번역하는 파파고 주소.
     * 글이 [PAPAGO_MAX_CHARS]자를 넘으면 그 안에서 마지막 문장 끝(`. ! ?`, 바로 뒤의 닫는 따옴표·괄호까지)까지만 보내고
     * [Translation.truncated]가 true다. 그 안에 문장 끝이 없으면(첫 문장부터 넘는다) [PAPAGO_MAX_CHARS]자에서 자른다.
     */
    fun translationUrl(text: String): Translation {
        val clean = text.trim()
        if (clean.length <= PAPAGO_MAX_CHARS) return Translation(PAPAGO_URL + encode(clean), truncated = false)
        val end = SENTENCE_END.findAll(clean)
            .map { it.range.last + 1 }
            .takeWhile { it <= PAPAGO_MAX_CHARS }
            .lastOrNull()
            ?: PAPAGO_MAX_CHARS
        return Translation(PAPAGO_URL + encode(clean.substring(0, end)), truncated = true)
    }

    /**
     * [url]을 ACTION_VIEW로 연다. 네이버 사전·파파고 앱이 있으면 그 앱이, 없으면 브라우저가 연다. 열 앱이 없으면 false다.
     * 열 앱을 미리 찾지 않고 열어 본 뒤 실패를 받는다. 그래서 안드로이드 11부터의 앱 목록 제한과 상관없고 `<queries>`가 필요 없다.
     */
    fun open(context: Context, url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        // 액티비티가 아닌 곳(앱 context 같은)에서 열 때만 새 작업으로 연다.
        if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            // 받는 화면이 권한을 요구하는 드문 경우다. 앱이 죽지 않게 열지 못한 것으로 본다.
            false
        }
    }

    /** UTF-8 퍼센트 인코딩. 빈칸은 `+`가 아니라 `%20`이다(글 속의 `+`는 이미 `%2B`가 되어 있다). */
    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** 이 context가 감싼 액티비티. 바텀시트 안의 context는 액티비티를 감싼 것이다. */
    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    private const val DICTIONARY_URL = "https://en.dict.naver.com/#/search?query="
    private const val PAPAGO_URL = "https://papago.naver.com/?sk=en&tk=ko&st="

    /** 문장 끝: `. ! ?`(이어진 것도)와 바로 뒤의 닫는 따옴표·괄호. 뒤에 빈칸이 와야 한다(3.5, U.S.A 안의 점은 아니다). */
    private val SENTENCE_END = Regex("""[.!?]+["'”’)\]]*(?=\s)""")
}
