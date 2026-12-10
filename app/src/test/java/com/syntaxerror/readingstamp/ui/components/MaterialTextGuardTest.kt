package com.syntaxerror.readingstamp.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 화면의 글은 모두 [Text](ui.components)로 그려야 한글 낱말 안에서 줄이 바뀌지 않는다(1.3.4). 머티리얼 Text를 직접 가져오거나
 * 부르면 그 규칙에서 빠지고, 기본 SnackbarHost를 쓰면 스낵바 글도 빠진다. 소스 글을 훑어 그런 곳이 없는지 못 박는다.
 * 머티리얼 것을 쓰는 곳은 글 상자 파일 KoreanText.kt 하나뿐이다.
 * 화면 없이 JVM에서 돈다. Gradle은 이 모듈(app/) 폴더에서 시험을 돌려서 src/main/java가 바로 보인다.
 */
class MaterialTextGuardTest {

    /** 소스 한 파일의 글에서 머티리얼 Text나 기본 SnackbarHost를 직접 쓰는 곳을 찾아 어떤 것인지 적은 목록으로 돌려준다. */
    private fun violations(source: String): List<String> {
        val nameEnds = "(?![A-Za-z0-9_])" // 이름이 더 이어지지 않을 때만(TextButton, SnackbarHostState는 괜찮다)
        val nameStarts = "(?<![A-Za-z0-9_])" // 이름 앞에 다른 글자가 없을 때만(KoreanSnackbarHost는 괜찮다)
        val rules = listOf(
            "머티리얼 Text 가져오기" to Regex(Regex.escape("import androidx.compose.material3.Text") + nameEnds),
            "머티리얼 전체 가져오기" to Regex(Regex.escape("import androidx.compose.material3.*")),
            "머티리얼 Text 직접 호출" to Regex(Regex.escape("androidx.compose.material3.Text(")),
            "기본 SnackbarHost 가져오기" to Regex(Regex.escape("import androidx.compose.material3.SnackbarHost") + nameEnds),
            "기본 SnackbarHost 호출" to Regex(nameStarts + Regex.escape("SnackbarHost("))
        )
        return rules.filter { (_, regex) -> regex.containsMatchIn(source) }.map { (reason, _) -> reason }
    }

    private fun mainSourceDir(): File? =
        listOf("src/main/java", "app/src/main/java").map { File(it) }.firstOrNull { it.isDirectory }

    @Test
    fun `앱 소스 어디에도 머티리얼 Text나 기본 SnackbarHost를 직접 쓰는 곳이 없다`() {
        val root = mainSourceDir()
        // 폴더를 못 찾으면 아무것도 안 보고 통과하게 되므로 실패시킨다.
        assertNotNull("src/main/java를 찾지 못했다(작업 폴더: ${File(".").absoluteFile})", root)
        val files = root!!.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("소스 파일이 너무 적다(${files.size}개). 폴더를 잘못 잡았다", files.size >= 50)

        val wrapper = files.single { it.invariantSeparatorsPath.endsWith("/ui/components/KoreanText.kt") }
        // 훑는 방법이 글을 제대로 읽는지: 글 상자 파일은 머티리얼 Text를 직접 부른다.
        assertTrue(violations(wrapper.readText()).contains("머티리얼 Text 직접 호출"))

        val bad = files.filter { it != wrapper }.mapNotNull { file ->
            violations(file.readText()).takeIf { it.isNotEmpty() }?.let { "${file.invariantSeparatorsPath}: $it" }
        }
        assertTrue(
            "머티리얼 Text나 기본 SnackbarHost를 직접 쓰는 파일이 있다. ui.components.Text와 KoreanSnackbarHost를 쓸 것: " +
                bad.joinToString(" | "),
            bad.isEmpty()
        )
    }

    @Test
    fun `머티리얼 Text와 기본 SnackbarHost를 가져오거나 부르면 잡는다`() {
        assertEquals(listOf("머티리얼 Text 가져오기"), violations("import androidx.compose.material3.Text"))
        assertEquals(listOf("머티리얼 Text 가져오기"), violations("import androidx.compose.material3.Text as MaterialText"))
        assertEquals(listOf("머티리얼 전체 가져오기"), violations("import androidx.compose.material3.*"))
        assertEquals(listOf("머티리얼 Text 직접 호출"), violations("    androidx.compose.material3.Text(text = shown)"))
        assertEquals(listOf("기본 SnackbarHost 가져오기"), violations("import androidx.compose.material3.SnackbarHost"))
        assertEquals(listOf("기본 SnackbarHost 호출"), violations("snackbarHost = { SnackbarHost(state) }"))
    }

    @Test
    fun `이름이 비슷한 다른 것은 잡지 않는다`() {
        val fine = listOf(
            "import androidx.compose.material3.TextButton",
            "import androidx.compose.material3.TextField",
            "import androidx.compose.material3.SnackbarHostState",
            "snackbarHost = { KoreanSnackbarHost(state) }",
            "import com.syntaxerror.readingstamp.ui.components.Text",
            "Text(text = shown)",
            "TextButton(onClick = onDismiss) { Text(label) }"
        )
        for (source in fine) {
            assertEquals(source, emptyList<String>(), violations(source))
        }
    }
}
