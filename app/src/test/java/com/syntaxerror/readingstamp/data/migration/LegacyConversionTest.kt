package com.syntaxerror.readingstamp.data.migration

import com.syntaxerror.readingstamp.data.local.BookEntity
import com.syntaxerror.readingstamp.data.local.ChildEntity
import com.syntaxerror.readingstamp.data.local.PhotoEntity
import com.syntaxerror.readingstamp.data.local.RecordingEntity
import com.syntaxerror.readingstamp.data.local.ReviewEntity
import com.syntaxerror.readingstamp.data.local.SessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2 모양의 옛 기록을 v3 행으로 바꾸는 규칙 시험. 순수 JVM. */
class LegacyConversionTest {

    private val child1 = LegacyProfile(id = 1, name = "지우", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 1000)
    private val child2 = LegacyProfile(id = 2, name = "우리 아이", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 2000)
    private val profiles = listOf(child1, child2)

    /** 기록 a: 아이1이 읽고 부모가 별 스티커로 확인한 기록. */
    private val a = LegacySession(
        id = 1,
        profileId = 1,
        date = "2026-11-01",
        category = "BOOK",
        title = "The Little Fox",
        audioPath = "reading_1.m4a",
        durationSec = 120,
        photoPaths = listOf("photo_1.jpg", "photo_2.jpg"),
        extractedText = "Once upon a time",
        parentChecked = true,
        stickerType = "STAR",
        parentNote = "잘했어",
        checkedAt = 5000,
        selfRating = 2,
        createdAt = 3000,
        updatedAt = 5000
    )

    /**
     * 기록 b: a와 만든 때·날짜·제목·파일 이름이 같지만 확인 안 됨. 같은 ZIP을 두 번 불러와 생긴 사본이다.
     * a보다 나중에 고쳐졌어도(updatedAt 9000) 확인된 a가 먼저다.
     */
    private val b = a.copy(
        id = 2,
        parentChecked = false,
        stickerType = "NONE",
        parentNote = null,
        checkedAt = null,
        updatedAt = 9000
    )

    private val child1Id = LegacyIds.child(1000)
    private val child2Id = LegacyIds.child(2000)
    private val aId = LegacyIds.session(3000, "2026-11-01", "The Little Fox")
    private val bId = LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = 2)

    @Test
    fun `옛 기록 하나가 아이·책·기록·녹음 판 1·사진·확인으로 나뉜다`() {
        val rows = LegacyConversion.convert(profiles, listOf(a))

        assertEquals(
            listOf(
                ChildEntity(child1Id, "지우", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 1000, updatedAt = 1000),
                ChildEntity(child2Id, "우리 아이", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 2000, updatedAt = 2000)
            ),
            rows.children
        )

        val bookId = LegacyIds.book(child1Id, "thelittlefox")
        assertEquals(
            BookEntity(
                id = bookId,
                childId = child1Id,
                title = "The Little Fox",
                normalizedTitle = "thelittlefox",
                category = ReadingCategory.BOOK,
                createdAt = 3000,
                updatedAt = 3000
            ),
            rows.books.single()
        )

        assertEquals(
            SessionEntity(
                id = aId,
                childId = child1Id,
                bookId = bookId,
                date = "2026-11-01",
                category = ReadingCategory.BOOK,
                selfRating = 2,
                extractedText = "Once upon a time",
                createdAt = 3000,
                updatedAt = 5000
            ),
            rows.sessions.single()
        )

        val recordingId = LegacyIds.recording(aId)
        assertEquals(
            RecordingEntity(
                id = recordingId,
                sessionId = aId,
                version = 1,
                fileName = "reading_1.m4a",
                durationMs = 120_000L,
                sizeBytes = null,
                sha256 = null,
                createdAt = 3000,
                updatedAt = 5000
            ),
            rows.recordings.single()
        )

        assertEquals(
            listOf(
                PhotoEntity(LegacyIds.photo(aId, 0), aId, position = 0, fileName = "photo_1.jpg", originalFileName = null, createdAt = 3000, updatedAt = 5000),
                PhotoEntity(LegacyIds.photo(aId, 1), aId, position = 1, fileName = "photo_2.jpg", originalFileName = null, createdAt = 3000, updatedAt = 5000)
            ),
            rows.photos
        )

        assertEquals(
            ReviewEntity(
                id = LegacyIds.review(aId),
                sessionId = aId,
                recordingId = recordingId,
                sticker = StickerType.STAR,
                memo = "잘했어",
                reviewedAt = 5000,
                createdAt = 3000,
                updatedAt = 5000
            ),
            rows.reviews.single()
        )
    }

    @Test
    fun `같은 입력은 언제나 같은 id를 만든다`() {
        val first = LegacyConversion.convert(profiles, listOf(a))
        val second = LegacyConversion.convert(profiles, listOf(a))

        assertEquals(first, second)
        assertEquals(aId, first.sessions.single().id)
    }

    @Test
    fun `확인 안 된 기록은 확인 행을 만들지 않는다`() {
        // 확인 칸에 값이 남아 있어도 parentChecked가 false면 확인이 아니다(앱도 그렇게 읽는다).
        val rows = LegacyConversion.convert(profiles, listOf(a.copy(parentChecked = false)))

        assertEquals(1, rows.sessions.size)
        assertEquals(1, rows.recordings.size)
        assertTrue(rows.reviews.isEmpty())
    }

    @Test
    fun `녹음 파일이 없는 기록도 버리지 않는다`() {
        for (noAudio in listOf(null, "", "  ")) {
            val rows = LegacyConversion.convert(profiles, listOf(a.copy(audioPath = noAudio)))

            assertEquals(1, rows.sessions.size)
            assertTrue(rows.recordings.isEmpty())
            assertEquals(2, rows.photos.size)
        }
    }

    @Test
    fun `녹음이 없는 기록의 확인은 녹음 id 없이 남는다`() {
        val rows = LegacyConversion.convert(profiles, listOf(a.copy(audioPath = null)))

        assertNull(rows.reviews.single().recordingId)
    }

    @Test
    fun `두 번 불러와 생긴 같은 기록 둘은 둘 다 남는다`() {
        // 확인된 a가 1번, b가 2번 이름 기반 id를 받는다. b가 더 나중에 고쳐졌어도 그렇다.
        assertNotEquals(aId, bId)

        for (order in listOf(listOf(a, b), listOf(b, a))) {
            val rows = LegacyConversion.convert(profiles, order)

            assertEquals(2, rows.sessions.size)
            assertEquals(setOf(aId, bId), rows.sessions.map { it.id }.toSet())

            // 확인은 a에만 붙는다.
            assertEquals(aId, rows.reviews.single().sessionId)
            // b의 녹음·사진 id는 b의 id에서 나와 a의 것과 겹치지 않는다.
            assertEquals(2, rows.recordings.size)
            assertEquals(
                setOf(LegacyIds.recording(aId), LegacyIds.recording(bId)),
                rows.recordings.map { it.id }.toSet()
            )
            assertEquals(4, rows.photos.size)
            assertEquals(
                setOf(
                    LegacyIds.photo(aId, 0), LegacyIds.photo(aId, 1),
                    LegacyIds.photo(bId, 0), LegacyIds.photo(bId, 1)
                ),
                rows.photos.map { it.id }.toSet()
            )
            // 제목이 같으니 책은 하나다.
            assertEquals(1, rows.books.size)
            assertEquals(setOf(rows.books.single().id), rows.sessions.map { it.bookId }.toSet())
        }
    }

    @Test
    fun `때·날짜·제목 중 하나라도 다르면 같은 기록이 아니라서 모두 1번 id를 받는다`() {
        // 겹치지 않는 기록의 id는 순번이 생기기 전과 같아야 한다.
        val otherTitle = a.copy(id = 2, title = "The Big Fox", parentChecked = false)
        val otherDate = a.copy(id = 3, date = "2026-11-02", parentChecked = false)
        val otherTime = a.copy(id = 4, createdAt = 3001, parentChecked = false)

        val rows = LegacyConversion.convert(profiles, listOf(a, otherTitle, otherDate, otherTime))

        assertEquals(
            setOf(
                LegacyIds.session(3000, "2026-11-01", "The Little Fox"),
                LegacyIds.session(3000, "2026-11-01", "The Big Fox"),
                LegacyIds.session(3000, "2026-11-02", "The Little Fox"),
                LegacyIds.session(3001, "2026-11-01", "The Little Fox")
            ),
            rows.sessions.map { it.id }.toSet()
        )
    }

    @Test
    fun `같은 기록 쌍도 입력 순서와 상관없이 같은 id를 받는다`() {
        val ab = LegacyConversion.convert(profiles, listOf(a, b))
        val ba = LegacyConversion.convert(profiles, listOf(b, a))
        val again = LegacyConversion.convert(profiles, listOf(a, b)) // 같은 ZIP을 다시 불러온 셈

        // 표마다 id 모음이 같고, 행 모음 전체도 같다.
        assertEquals(idSets(ab), idSets(ba))
        assertEquals(ab, ba)
        assertEquals(ab, again)

        // 모든 id가 서로 다르고(아이 2 + 책 1 + 기록 2 + 녹음 2 + 사진 4 + 확인 1),
        // 전부 이름 기반(버전 3) UUID다. 무작위(버전 4)는 하나도 없다.
        val ids = allIds(ab)
        assertEquals(12, ids.size)
        assertEquals(12, ids.toSet().size)
        assertEquals(setOf(3), ids.map { UUID.fromString(it).version() }.toSet())
    }

    @Test
    fun `같은 기록이 여럿이면 확인됨, 나중에 고친 것, 녹음 이름, 사진 이름, 작은 id 순으로 순번을 받는다`() {
        // 확인된 기록이 먼저: 다른 쪽이 더 나중에 고쳐졌어도.
        assertOccurrenceOrder(
            a.copy(id = 1, extractedText = "확인됨", parentChecked = true, updatedAt = 5000),
            a.copy(id = 2, extractedText = "나중에 고침", parentChecked = false, updatedAt = 9000)
        )
        // 확인 상태가 같으면 나중에 고친 것이 먼저: id가 더 커도.
        assertOccurrenceOrder(
            a.copy(id = 9, extractedText = "나중에 고침", parentChecked = false, updatedAt = 8000),
            a.copy(id = 7, extractedText = "먼저 고침", parentChecked = false, updatedAt = 6000)
        )
        // 그것도 같으면 녹음 이름 오름차순: id가 더 커도. 녹음 이름이 없는 것은 맨 끝.
        assertOccurrenceOrder(
            a.copy(id = 5, extractedText = "녹음 a", parentChecked = false, audioPath = "a.m4a"),
            a.copy(id = 4, extractedText = "녹음 b", parentChecked = false, audioPath = "b.m4a"),
            a.copy(id = 2, extractedText = "녹음 없음", parentChecked = false, audioPath = null)
        )
        // 녹음 이름까지 같으면 사진 이름을 '|'로 이은 글자의 오름차순: 사진이 없는 것이 먼저.
        assertOccurrenceOrder(
            a.copy(id = 6, extractedText = "사진 없음", parentChecked = false, photoPaths = emptyList()),
            a.copy(id = 8, extractedText = "사진 p1 p2", parentChecked = false, photoPaths = listOf("p1.jpg", "p2.jpg")),
            a.copy(id = 3, extractedText = "사진 p1 p3", parentChecked = false, photoPaths = listOf("p1.jpg", "p3.jpg"))
        )
        // 모두 같으면 작은 id가 먼저(숫자 크기 순서: 4 < 10).
        assertOccurrenceOrder(
            a.copy(id = 3, extractedText = "id 3", parentChecked = false),
            a.copy(id = 4, extractedText = "id 4", parentChecked = false),
            a.copy(id = 10, extractedText = "id 10", parentChecked = false)
        )
    }

    @Test
    fun `주인 없는 기록은 가장 먼저 만든 아이에게 붙는다`() {
        val orphan = a.copy(profileId = 99)

        // 아이 목록이 어떤 순서로 와도 만든 때가 가장 이른 아이1이다.
        for (list in listOf(profiles, profiles.reversed())) {
            val rows = LegacyConversion.convert(list, listOf(orphan))

            assertEquals(child1Id, rows.sessions.single().childId)
            assertEquals(child1Id, rows.books.single().childId)
        }
    }

    @Test
    fun `아이가 하나도 없으면 '우리 아이'를 만든다`() {
        val older = a.copy(id = 2, title = "Old Book", createdAt = 2500, updatedAt = 2500)

        val rows = LegacyConversion.convert(emptyList(), listOf(a, older))

        val child = rows.children.single()
        assertEquals(
            ChildEntity(LegacyIds.child(2500), "우리 아이", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 2500, updatedAt = 2500),
            child
        )
        assertEquals(2, rows.sessions.size)
        assertEquals(setOf(child.id), rows.sessions.map { it.childId }.toSet())
        assertEquals(setOf(child.id), rows.books.map { it.childId }.toSet())

        // 아이·기록이 모두 없으면 빈 결과다.
        val empty = LegacyConversion.convert(emptyList(), emptyList())
        assertEquals(
            RowSet(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
            empty
        )
    }

    @Test
    fun `같은 아이의 같은 제목은 한 책으로 묶는다`() {
        // 아이1의 'the little fox'가 a보다 일찍 만들어졌다. 책의 제목·종류는 가장 이른 기록 것이다.
        val earlier = a.copy(
            id = 2,
            date = "2026-10-30",
            category = "NEWS",
            title = "the little fox",
            parentChecked = false,
            createdAt = 2500,
            updatedAt = 2500
        )
        // 아이2의 같은 제목은 다른 책이다.
        val other = a.copy(id = 3, profileId = 2, category = "TEXTBOOK", createdAt = 3500, updatedAt = 3500)

        val rows = LegacyConversion.convert(profiles, listOf(a, earlier, other))

        assertEquals(2, rows.books.size)
        val book1 = rows.books.single { it.childId == child1Id }
        assertEquals(LegacyIds.book(child1Id, "thelittlefox"), book1.id)
        assertEquals("the little fox", book1.title)
        assertEquals("thelittlefox", book1.normalizedTitle)
        assertEquals(ReadingCategory.NEWS, book1.category)
        assertEquals(2500L, book1.createdAt)

        val book2 = rows.books.single { it.childId == child2Id }
        assertNotEquals(book1.id, book2.id)
        assertEquals("The Little Fox", book2.title)
        assertEquals(ReadingCategory.TEXTBOOK, book2.category)

        // 기록은 자기 아이의 책을 가리키고, 자기 종류를 그대로 지닌다.
        val child1Sessions = rows.sessions.filter { it.childId == child1Id }
        assertEquals(setOf(book1.id), child1Sessions.map { it.bookId }.toSet())
        assertEquals(setOf(ReadingCategory.BOOK, ReadingCategory.NEWS), child1Sessions.map { it.category }.toSet())
        assertEquals(setOf(book2.id), rows.sessions.filter { it.childId == child2Id }.map { it.bookId }.toSet())
    }

    @Test
    fun `모르는 종류와 스티커는 기타·없음으로, 별점은 0~3으로 맞춘다`() {
        val odd = LegacyConversion.convert(
            profiles,
            listOf(a.copy(category = "MAGAZINE", stickerType = "RAINBOW", selfRating = 7))
        )
        assertEquals(ReadingCategory.ETC, odd.sessions.single().category)
        assertEquals(ReadingCategory.ETC, odd.books.single().category)
        assertEquals(StickerType.NONE, odd.reviews.single().sticker)
        assertEquals(3, odd.sessions.single().selfRating)

        val low = LegacyConversion.convert(profiles, listOf(a.copy(selfRating = -2)))
        assertEquals(0, low.sessions.single().selfRating)
    }

    @Test
    fun `확인 시각이 없던 옛 확인은 고친 시각을 확인 시각으로 쓴다`() {
        val rows = LegacyConversion.convert(profiles, listOf(a.copy(checkedAt = null, updatedAt = 4000)))

        assertEquals(4000L, rows.reviews.single().reviewedAt)
    }

    @Test
    fun `만든 때가 같은 아이가 여럿이면 이름 순, 같으면 옛 id 순으로 순번을 받는다`() {
        // 셋 다 만든 때가 1000. 이름 순으로 가온 → 나래(옛 id 3) → 나래(옛 id 9)가 1, 2, 3번이다.
        val gaon = LegacyProfile(id = 7, name = "가온", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 1000)
        val naraeLow = LegacyProfile(id = 3, name = "나래", dailyGoalMin = 20, weeklyGoalDays = 5, createdAt = 1000)
        val naraeHigh = LegacyProfile(id = 9, name = "나래", dailyGoalMin = 30, weeklyGoalDays = 5, createdAt = 1000)
        // 만든 때가 달라 기록 id가 겹치지 않는다. 마지막은 주인 없는 기록이다.
        val sessions = listOf(
            a.copy(id = 1, profileId = 7, createdAt = 3001),
            a.copy(id = 2, profileId = 3, createdAt = 3002),
            a.copy(id = 3, profileId = 9, createdAt = 3003),
            a.copy(id = 4, profileId = 99, createdAt = 3004)
        )
        val first = LegacyIds.child(1000)
        val second = LegacyIds.child(1000, occurrence = 2)
        val third = LegacyIds.child(1000, occurrence = 3)

        for (input in permutations(listOf(gaon, naraeLow, naraeHigh))) {
            val rows = LegacyConversion.convert(input, sessions)

            assertEquals(listOf(first, second, third), rows.children.map { it.id })
            assertEquals(listOf("가온", "나래", "나래"), rows.children.map { it.name })
            assertEquals(listOf(10, 20, 30), rows.children.map { it.dailyGoalMin })

            // 기록은 자기 아이를 따라가고, 주인 없는 기록은 맨 앞 아이에게 간다.
            assertEquals(first, rows.sessions.single { it.createdAt == 3001L }.childId)
            assertEquals(second, rows.sessions.single { it.createdAt == 3002L }.childId)
            assertEquals(third, rows.sessions.single { it.createdAt == 3003L }.childId)
            assertEquals(first, rows.sessions.single { it.createdAt == 3004L }.childId)
        }
    }

    @Test
    fun `이름 기반 id 규칙은 바뀌지 않는다`() {
        // 마이그레이션과 옛 ZIP 가져오기가 같은 id를 내는 약속이다.
        // 이 값이 달라지면 이미 옮긴 기록 위에 옛 ZIP을 불러올 때 같은 기록이 두 벌이 된다.
        val childId = "e2595bf7-2089-3f40-bd21-7d4fe26b3052"
        val sessionId = "16ec3a38-79d2-30a6-963f-daeeaf54e4d7"

        assertEquals(childId, LegacyIds.child(1000))
        assertEquals(sessionId, LegacyIds.session(3000, "2026-11-01", "The Little Fox"))
        assertEquals("dfd284e5-2b96-3b7c-994a-bc7a9677eb49", LegacyIds.recording(sessionId))
        assertEquals("408c842a-8780-32a3-862a-49795943e22f", LegacyIds.review(sessionId))
        assertEquals("31c97d58-52e0-3242-9924-f62339e98e6b", LegacyIds.photo(sessionId, 0))
        assertEquals("53ec63d8-224f-3f03-a83f-b2778d963e65", LegacyIds.photo(sessionId, 1))
        assertEquals("61c61d53-801f-374d-9863-a3d2e6edf0b1", LegacyIds.book(childId, "thelittlefox"))

        // 같은 키가 겹치면 2번부터 키 끝에 '|#순번'이 붙는다. 1번은 위의 옛 값 그대로다.
        assertEquals(childId, LegacyIds.child(1000, occurrence = 1))
        assertEquals("5a0307b5-d879-34f4-a1f4-788f98c4acfd", LegacyIds.child(1000, occurrence = 2))
        assertEquals(sessionId, LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = 1))
        assertEquals(
            "44981720-f5a1-30b2-b3c7-cc2d39209c5f",
            LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = 2)
        )
        assertEquals(
            "9088d76e-5988-3164-b5b7-94a4cf007d7a",
            LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = 3)
        )
    }

    @Test
    fun `순번은 1부터 센다`() {
        assertThrows(IllegalArgumentException::class.java) { LegacyIds.child(1000, occurrence = 0) }
        assertThrows(IllegalArgumentException::class.java) {
            LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = 0)
        }
    }

    /**
     * 같은 때·날짜·제목의 기록 여럿을 [inOrder]에 적힌 순서대로 1, 2, 3… 번을 받는지 본다
     * (extractedText가 이름표). 입력 순서를 모든 순열로 바꿔 넣어도 같아야 한다.
     */
    private fun assertOccurrenceOrder(vararg inOrder: LegacySession) {
        for (input in permutations(inOrder.toList())) {
            val rows = LegacyConversion.convert(profiles, input)

            assertEquals(inOrder.size, rows.sessions.size)
            assertEquals(inOrder.size, rows.sessions.map { it.id }.toSet().size)
            inOrder.forEachIndexed { index, legacy ->
                val id = LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = index + 1)
                assertEquals(
                    "순번 ${index + 1}, 입력 순서 ${input.map { it.id }}",
                    legacy.extractedText,
                    rows.sessions.single { it.id == id }.extractedText
                )
            }
        }
    }

    /** 여섯 표의 id 모음(표마다). */
    private fun idSets(rows: RowSet): List<Set<String>> = listOf(
        rows.children.map { it.id }.toSet(),
        rows.books.map { it.id }.toSet(),
        rows.sessions.map { it.id }.toSet(),
        rows.recordings.map { it.id }.toSet(),
        rows.photos.map { it.id }.toSet(),
        rows.reviews.map { it.id }.toSet()
    )

    /** 여섯 표의 모든 행 id(겹침을 알 수 있게 목록으로). */
    private fun allIds(rows: RowSet): List<String> =
        rows.children.map { it.id } + rows.books.map { it.id } + rows.sessions.map { it.id } +
            rows.recordings.map { it.id } + rows.photos.map { it.id } + rows.reviews.map { it.id }

    private fun <T> permutations(items: List<T>): List<List<T>> =
        if (items.size <= 1) {
            listOf(items)
        } else {
            items.flatMapIndexed { index, head ->
                permutations(items.filterIndexed { i, _ -> i != index }).map { listOf(head) + it }
            }
        }
}
