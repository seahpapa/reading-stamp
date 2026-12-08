package com.syntaxerror.readingstamp

import com.syntaxerror.readingstamp.data.repository.LookedUpWord
import com.syntaxerror.readingstamp.media.recording.Take
import com.syntaxerror.readingstamp.media.recording.TakeDraft
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.media.recording.TakeStatus
import com.syntaxerror.readingstamp.util.BackupBook
import com.syntaxerror.readingstamp.util.BackupChild
import com.syntaxerror.readingstamp.util.BackupHeader
import com.syntaxerror.readingstamp.util.BackupManifestV1
import com.syntaxerror.readingstamp.util.BackupManifestV2
import com.syntaxerror.readingstamp.util.BackupPhoto
import com.syntaxerror.readingstamp.util.BackupProfileV1
import com.syntaxerror.readingstamp.util.BackupRecording
import com.syntaxerror.readingstamp.util.BackupReview
import com.syntaxerror.readingstamp.util.BackupSession
import com.syntaxerror.readingstamp.util.BackupSessionV1
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 파일과 백업에 남는 JSON의 모양을 고정한다: 녹음 묶음의 take.json, 백업 ZIP의 manifest.json(v2와, 1.2까지 쓴 v1),
 * 찾아본 단어 목록. 앱은 모르는 칸을 건너뛰며 읽으므로(ignoreUnknownKeys) 소스에서 칸 이름을 바꾸면 이미 저장된 값이 오류
 * 없이 사라진다. 그래서 모든 칸을 적은 저장 모양을 두고, 읽으면 같은 값이 되고 쓰면 같은 모양이 되는지 본다. 칸을 바꿀 때는
 * 옛 파일을 어떻게 읽을지 먼저 정하고 이 시험을 고친다.
 *
 * 릴리스 빌드의 R8은 클래스와 필드의 이름을 바꾸지만 JSON 칸 이름은 직렬화기 속 글자라서 그대로 둔다. 이 시험이 잡는 것은
 * R8이 아니라 소스에서 바뀐 칸 이름이다.
 */
class StoredJsonFormatTest {

    // 모르는 칸을 거절해야 이름이 바뀐 칸이 읽기 실패로 드러난다. 기본값도 써야 모든 칸이 쓴 모양에 나온다.
    private val strict = Json { encodeDefaults = true }

    // 불러오기가 manifest에서 형식 번호만 먼저 읽을 때처럼 나머지 칸은 건너뛴다.
    private val lenient = Json { ignoreUnknownKeys = true }

    /** [stored]를 읽으면 [expected]이고, [expected]를 쓰면 [stored]와 같은 JSON이다(칸 순서와 빈칸은 따지지 않는다). */
    private inline fun <reified T> assertStoredAs(stored: String, expected: T) {
        assertEquals(expected, strict.decodeFromString<T>(stored))
        assertEquals(strict.parseToJsonElement(stored), strict.encodeToJsonElement(expected))
    }

    @Test
    fun `녹음 묶음 take json의 모양`() {
        assertStoredAs(
            """
            {
              "id": "take-1",
              "purpose": "RERECORD",
              "sessionId": "session-1",
              "draft": {
                "title": "Frog and Toad",
                "titleAuto": true,
                "category": "NEWS",
                "photoNames": ["photo_1.jpg", "photo_2.jpg"],
                "extractedText": "Frog ran to Toad's house."
              },
              "segments": ["seg_000.aac", "seg_001.aac"],
              "status": "STOPPED",
              "createdAt": 1001,
              "updatedAt": 1002,
              "committedAudio": "rec_1.m4a"
            }
            """,
            Take(
                id = "take-1",
                purpose = TakePurpose.RERECORD,
                sessionId = "session-1",
                draft = TakeDraft(
                    title = "Frog and Toad",
                    titleAuto = true,
                    category = "NEWS",
                    photoNames = listOf("photo_1.jpg", "photo_2.jpg"),
                    extractedText = "Frog ran to Toad's house."
                ),
                segments = listOf("seg_000.aac", "seg_001.aac"),
                status = TakeStatus.STOPPED,
                createdAt = 1001L,
                updatedAt = 1002L,
                committedAudio = "rec_1.m4a"
            )
        )
    }

    @Test
    fun `take json의 목적과 상태는 이름 그대로 남는다`() {
        // 저장하지 않은 녹음은 판을 올린 뒤에도 이 이름으로 되살린다.
        assertStoredAs("""["NEW_SESSION", "RERECORD"]""", TakePurpose.entries.toList())
        assertStoredAs("""["RECORDING", "PAUSED", "STOPPED"]""", TakeStatus.entries.toList())
    }

    @Test
    fun `백업 manifest v2의 모양`() {
        val stored = """
            {
              "schemaVersion": 2,
              "appVersion": "1.3.0",
              "exportedAt": 9000,
              "children": [
                {"id": "child-1", "name": "우리 아이", "dailyGoalMin": 15, "weeklyGoalDays": 4,
                 "createdAt": 1001, "updatedAt": 1002, "rev": 2, "deletedAt": null}
              ],
              "books": [
                {"id": "book-1", "childId": "child-1", "title": "Frog and Toad", "normalizedTitle": "frog and toad",
                 "category": "BOOK", "createdAt": 2001, "updatedAt": 2002, "rev": 3, "deletedAt": null}
              ],
              "sessions": [
                {"id": "session-1", "childId": "child-1", "bookId": "book-1", "date": "2026-12-07", "category": "BOOK",
                 "selfRating": 3, "extractedText": "Frog ran to Toad's house.", "createdAt": 3001, "updatedAt": 3002,
                 "rev": 4, "deletedAt": null}
              ],
              "recordings": [
                {"id": "recording-1", "sessionId": "session-1", "version": 2, "fileName": "rec_1.m4a",
                 "durationMs": 61000, "sizeBytes": 245760, "sha256": "9f86d081", "createdAt": 4001, "updatedAt": 4002,
                 "rev": 5, "deletedAt": null}
              ],
              "photos": [
                {"id": "photo-1", "sessionId": "session-1", "position": 1, "fileName": "photo_1.jpg",
                 "createdAt": 5001, "updatedAt": 5002, "rev": 6, "deletedAt": null}
              ],
              "reviews": [
                {"id": "review-1", "sessionId": "session-1", "recordingId": "recording-1", "sticker": "STAR",
                 "memo": "또박또박 잘 읽었어요", "reviewedAt": 6000, "createdAt": 6001, "updatedAt": 6002,
                 "rev": 7, "deletedAt": null}
              ]
            }
            """

        assertStoredAs(
            stored,
            BackupManifestV2(
                schemaVersion = 2,
                appVersion = "1.3.0",
                exportedAt = 9000L,
                children = listOf(
                    BackupChild(
                        id = "child-1",
                        name = "우리 아이",
                        dailyGoalMin = 15,
                        weeklyGoalDays = 4,
                        createdAt = 1001L,
                        updatedAt = 1002L,
                        rev = 2
                    )
                ),
                books = listOf(
                    BackupBook(
                        id = "book-1",
                        childId = "child-1",
                        title = "Frog and Toad",
                        normalizedTitle = "frog and toad",
                        category = "BOOK",
                        createdAt = 2001L,
                        updatedAt = 2002L,
                        rev = 3
                    )
                ),
                sessions = listOf(
                    BackupSession(
                        id = "session-1",
                        childId = "child-1",
                        bookId = "book-1",
                        date = "2026-12-07",
                        category = "BOOK",
                        selfRating = 3,
                        extractedText = "Frog ran to Toad's house.",
                        createdAt = 3001L,
                        updatedAt = 3002L,
                        rev = 4
                    )
                ),
                recordings = listOf(
                    BackupRecording(
                        id = "recording-1",
                        sessionId = "session-1",
                        version = 2,
                        fileName = "rec_1.m4a",
                        durationMs = 61000L,
                        sizeBytes = 245760L,
                        sha256 = "9f86d081",
                        createdAt = 4001L,
                        updatedAt = 4002L,
                        rev = 5
                    )
                ),
                photos = listOf(
                    BackupPhoto(
                        id = "photo-1",
                        sessionId = "session-1",
                        position = 1,
                        fileName = "photo_1.jpg",
                        createdAt = 5001L,
                        updatedAt = 5002L,
                        rev = 6
                    )
                ),
                reviews = listOf(
                    BackupReview(
                        id = "review-1",
                        sessionId = "session-1",
                        recordingId = "recording-1",
                        sticker = "STAR",
                        memo = "또박또박 잘 읽었어요",
                        reviewedAt = 6000L,
                        createdAt = 6001L,
                        updatedAt = 6002L,
                        rev = 7
                    )
                )
            )
        )
        // 불러오기는 형식 번호부터 읽는다.
        assertEquals(BackupHeader(schemaVersion = 2), lenient.decodeFromString<BackupHeader>(stored))
    }

    @Test
    fun `1_2가 내보낸 v1 manifest의 칸을 모두 읽는다`() {
        // 1.2는 모든 칸을 적어 내보냈다(encodeDefaults). v1은 이제 읽기만 한다.
        val stored = """
            {
              "schemaVersion": 1,
              "appVersion": "1.2.0",
              "exportedAt": 9000,
              "profiles": [
                {"id": 1, "name": "우리 아이", "dailyGoalMin": 10, "weeklyGoalDays": 5, "createdAt": 1001}
              ],
              "sessions": [
                {"profileId": 1, "date": "2026-11-30", "category": "NEWS", "title": "The Kids Times",
                 "audioFile": "audio_1.m4a", "durationSec": 95, "photoFiles": ["photo_1.jpg"],
                 "extractedText": "A new library opened.", "parentChecked": true, "stickerType": "CLAP",
                 "parentNote": "잘 읽었어요", "checkedAt": 2003, "selfRating": 2, "createdAt": 2001, "updatedAt": 2002}
              ]
            }
            """

        assertEquals(
            BackupManifestV1(
                schemaVersion = 1,
                appVersion = "1.2.0",
                exportedAt = 9000L,
                profiles = listOf(
                    BackupProfileV1(id = 1L, name = "우리 아이", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 1001L)
                ),
                sessions = listOf(
                    BackupSessionV1(
                        profileId = 1L,
                        date = "2026-11-30",
                        category = "NEWS",
                        title = "The Kids Times",
                        audioFile = "audio_1.m4a",
                        durationSec = 95,
                        photoFiles = listOf("photo_1.jpg"),
                        extractedText = "A new library opened.",
                        parentChecked = true,
                        stickerType = "CLAP",
                        parentNote = "잘 읽었어요",
                        checkedAt = 2003L,
                        selfRating = 2,
                        createdAt = 2001L,
                        updatedAt = 2002L
                    )
                )
            ),
            strict.decodeFromString<BackupManifestV1>(stored)
        )
        assertEquals(BackupHeader(schemaVersion = 1), lenient.decodeFromString<BackupHeader>(stored))
    }

    @Test
    fun `찾아본 단어 목록의 모양`() {
        // 1.3.2부터 단어마다 뜻(meaning)이 있다. 뜻을 아직 모르는 단어는 null이다.
        assertStoredAs(
            """[{"word": "frog", "lastAt": 1002, "count": 3, "meaning": "개구리"}, {"word": "toad", "lastAt": 1001, "count": 1, "meaning": null}]""",
            listOf(LookedUpWord("frog", 1002L, 3, "개구리"), LookedUpWord("toad", 1001L, 1))
        )
    }

    @Test
    fun `뜻 칸이 없는 1_3_1의 찾아본 단어 목록도 읽힌다`() {
        // 1.3.1이 남긴 모양(뜻 칸이 없다)을 새 앱이 그대로 읽는다. 모르는 칸을 거절하는 strict로도 읽혀야 한다.
        assertEquals(
            listOf(LookedUpWord("frog", 1002L, 3), LookedUpWord("toad", 1001L, 1)),
            strict.decodeFromString<List<LookedUpWord>>(
                """[{"word": "frog", "lastAt": 1002, "count": 3}, {"word": "toad", "lastAt": 1001, "count": 1}]"""
            )
        )
    }
}
