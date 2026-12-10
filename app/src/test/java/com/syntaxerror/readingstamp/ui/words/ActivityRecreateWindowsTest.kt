package com.syntaxerror.readingstamp.ui.words

import android.app.Activity
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.media.recording.RecorderTestApp
import com.syntaxerror.readingstamp.ui.screens.home.NativeListeningSheet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 진짜 화면 다시 만들기(회전과 같다, 1.3.4): 액티비티를 저장하고 없앤 뒤 새 액티비티를 같은 저장 상태로 만든다. 화면의 저장 상태가
 * 안드로이드의 저장 길(Bundle)을 지나고, 위로 올라오는 시트와 단어 창이 새 액티비티에서 다시 열린다. 화면만 저장했다 다시 만드는
 * 시험([WordSheetRestoreTest])의 짝으로, 진짜 화면(단어 찾기, 원어민 먼저 듣기 시트)을 빈 액티비티([RecreateHostActivity])에 올려 본다.
 * 오늘 리딩 화면([com.syntaxerror.readingstamp.ui.screens.home.HomeScreen])은 앱(ReadingStampApp)이 있어야 그려져서 올리지 않는다.
 * 그 화면이 시트가 열렸는지를 쥐는 `rememberSaveable` 값은 [ListeningSheetHost]가 같은 꼴로 쥔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = RecorderTestApp::class)
class ActivityRecreateWindowsTest {

    // 액티비티는 시험이 직접 띄운다(띄우기 전에 올릴 화면을 정한다).
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var history: WordHistoryRepository
    private lateinit var settings: SettingsRepository
    private lateinit var tts: TtsNarrator
    private val translator = readyTranslator()
    private var scenario: ActivityScenario<RecreateHostActivity>? = null
    private var dismissed = 0

    @Before
    fun setUp() {
        val app: RecorderTestApp = ApplicationProvider.getApplicationContext()
        app.installRecorderHub()
        // 시험용 빈 액티비티는 매니페스트에 없다. 띄우기 전에 패키지 관리자에 알린다.
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, RecreateHostActivity::class.java))
        history = WordHistoryRepository(app)
        settings = SettingsRepository(app)
        tts = TtsNarrator(app)
    }

    @After
    fun tearDown() {
        scenario?.close()
        RecreateHostActivity.content = {}
    }

    // ---- 올릴 화면 ----

    @Composable
    private fun WordSearch() {
        WordSearchScreen(history = history, settings = settings, translator = translator, onBack = {})
    }

    /** [com.syntaxerror.readingstamp.ui.screens.home.HomeScreen]과 같은 꼴: 시트가 열렸는지를 저장되는 값으로 쥐고, 열려 있으면 시트를 그린다. */
    @Composable
    private fun ListeningSheetHost() {
        var showListeningSheet by rememberSaveable { mutableStateOf(true) }
        if (showListeningSheet) {
            NativeListeningSheet(
                sentences = listOf("Spider webs are strong."),
                scannedPhotos = 1,
                isExtracting = false,
                hasPhotos = true,
                speechRate = 1.0f,
                tts = tts,
                wordHistory = history,
                translator = translator,
                onRetry = {},
                onEdit = { _, _ -> },
                onRemove = {},
                onDismiss = {
                    dismissed++
                    showListeningSheet = false
                }
            )
        }
    }

    // ---- 도구 ----

    private fun showScreen(content: @Composable () -> Unit) {
        RecreateHostActivity.content = content
        scenario = ActivityScenario.launch(RecreateHostActivity::class.java)
        compose.waitForIdle()
    }

    private fun currentActivity(): Activity {
        var current: Activity? = null
        scenario!!.onActivity { current = it }
        return current!!
    }

    /** 액티비티를 저장하고 없앤 뒤 새로 만든다(회전과 같다). 정말 새 액티비티가 떴는지 확인한다. */
    private fun recreate() {
        val before = currentActivity()
        scenario!!.recreate()
        compose.waitForIdle()
        assertNotSame("액티비티가 새로 만들어져야 한다", before, currentActivity())
    }

    /** 단어 찾기에서 Spider를 치고 [찾기]를 눌러 단어 창을 연다. */
    private fun searchSpider() {
        compose.onNode(hasSetTextAction()).performTextInput("Spider")
        compose.onNodeWithText("찾기").performClick()
    }

    /**
     * 듣기 시트의 문장 첫 단어(Spider)를 눌러 단어 창을 연다. 단어마다 문장 글 밑에 누르는 곳(링크)이 하나씩 달려 있다.
     * Robolectric은 글자 모양을 제대로 재지 못해 그 누르는 곳이 크기가 0이라, 손가락 좌표 대신 누르기 동작을 바로 부른다.
     */
    private fun tapFirstWord() {
        compose.onNodeWithText("Spider webs are strong.", useUnmergedTree = true)
            .onChildren()
            .onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** 맨 위에 있는 창(나중에 열린 창)의 바깥 어두운 곳을 눌러 닫는다. 시트 바깥 막이 내놓는 누르기 동작을 부른다. */
    private fun closeTopWindow() {
        compose.onAllNodes(hasContentDescription("Close sheet")).onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // ---- 단어 찾기 ----

    @Test
    fun `단어 찾기에서 연 단어 창은 액티비티를 다시 만들어도 같은 단어로 열려 있다`() {
        showScreen { WordSearch() }
        searchSpider()
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()

        recreate()

        compose.onNodeWithText("발음 듣기").assertIsDisplayed()
        // 단어 창의 큰 글자와 찾아본 단어 줄, 둘에 같은 단어가 보인다. 다시 찾은 것이 아니므로 찾아본 횟수는 그대로다.
        compose.onAllNodesWithText("spider").assertCountEquals(2)
        assertEquals(1, history.words.value.single().count)
    }

    @Test
    fun `찾아본 단어 줄을 눌러 연 단어 창도 액티비티를 다시 만들어도 열려 있다`() {
        showScreen { WordSearch() }
        searchSpider()
        closeTopWindow()
        compose.onNodeWithText("발음 듣기").assertDoesNotExist()
        // 창이 닫힌 뒤 목록에는 한 줄만 있다. 그 줄을 눌러 다시 연다.
        compose.onNodeWithText("spider").performClick()
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()

        recreate()

        compose.onNodeWithText("발음 듣기").assertIsDisplayed()
        compose.onAllNodesWithText("spider").assertCountEquals(2)
    }

    @Test
    fun `단어 찾기의 단어 창을 닫으면 액티비티를 다시 만들어도 되살아나지 않는다`() {
        showScreen { WordSearch() }
        searchSpider()
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()
        closeTopWindow()
        compose.onNodeWithText("발음 듣기").assertDoesNotExist()

        recreate()

        compose.onNodeWithText("발음 듣기").assertDoesNotExist()
        // 화면의 다른 상태(친 글자)는 그대로 남아 있다.
        compose.onNodeWithText("Spider").assertIsDisplayed()
    }

    // ---- 원어민 먼저 듣기 시트 ----

    @Test
    fun `듣기 시트는 액티비티를 다시 만들어도 열려 있고, 닫으면 되살아나지 않는다`() {
        showScreen { ListeningSheetHost() }
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertIsDisplayed()

        recreate()
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertIsDisplayed()
        compose.onNodeWithText("발음 듣기").assertDoesNotExist()

        closeTopWindow()
        assertEquals(1, dismissed)
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertDoesNotExist()
        recreate()
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertDoesNotExist()
    }

    @Test
    fun `듣기 시트 안에서 연 단어 창은 액티비티를 다시 만들어도 시트와 함께 같은 단어로 열려 있다`() {
        showScreen { ListeningSheetHost() }
        tapFirstWord()
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()

        recreate()

        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertIsDisplayed()
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()
        compose.onNodeWithText("spider").assertIsDisplayed()
        compose.onNodeWithText("거미").assertIsDisplayed()
        assertEquals(1, history.words.value.single().count)

        // 한 번 더 다시 만들어도 같다.
        recreate()
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertIsDisplayed()
        compose.onNodeWithText("발음 듣기").assertIsDisplayed()
    }

    @Test
    fun `듣기 시트 안의 단어 창만 닫으면 액티비티를 다시 만들어도 듣기 시트만 열려 있다`() {
        showScreen { ListeningSheetHost() }
        tapFirstWord()
        closeTopWindow()
        compose.onNodeWithText("발음 듣기").assertDoesNotExist()
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertIsDisplayed()

        recreate()

        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertIsDisplayed()
        compose.onNodeWithText("발음 듣기").assertDoesNotExist()
        assertEquals(0, dismissed)
    }

    @Test
    fun `듣기 시트와 단어 창을 모두 닫으면 액티비티를 다시 만들어도 둘 다 되살아나지 않는다`() {
        showScreen { ListeningSheetHost() }
        tapFirstWord()
        closeTopWindow()
        closeTopWindow()
        assertEquals(1, dismissed)
        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertDoesNotExist()

        recreate()

        compose.onNodeWithText("🎧 원어민 먼저 듣기").assertDoesNotExist()
        compose.onNodeWithText("발음 듣기").assertDoesNotExist()
    }
}

/** 화면 다시 만들기 시험이 쓰는 빈 액티비티. 올릴 내용은 시험이 [content]에 넣어 둔다(액티비티가 다시 만들어져도 같은 내용을 올린다). */
class RecreateHostActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { content() }
    }

    companion object {
        var content: @Composable () -> Unit = {}
    }
}
