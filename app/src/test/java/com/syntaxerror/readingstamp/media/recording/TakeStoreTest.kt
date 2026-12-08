package com.syntaxerror.readingstamp.media.recording

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 녹음 묶음 시험. 묶음은 `<root>/<id>/` 폴더 하나로, 조각 파일(seg_000.aac…)과 take.json을 담는다.
 * 앱이 죽어도 take.json과 조각 파일만으로 녹음을 되살릴 수 있어야 한다.
 */
class TakeStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // 시험이 직접 돌리는 시계. 묶음을 만들거나 바꿀 때 이 값이 찍힌다.
    private var clock = 1_000L

    private lateinit var root: File
    private lateinit var store: TakeStore

    @Before
    fun setUp() {
        clock = 1_000L
        // 아직 없는 폴더에서 시작한다. 앱을 처음 켰을 때처럼.
        root = File(tmp.root, "takes")
        store = TakeStore(root, now = { clock })
    }

    private fun newTake(
        purpose: TakePurpose = TakePurpose.NEW_SESSION,
        sessionId: String? = null,
        draft: TakeDraft = TakeDraft()
    ): Take = store.create(purpose, sessionId, draft)

    private fun takeJson(take: Take): File = File(store.dirOf(take.id), "take.json")

    @Test
    fun `만들고 저장하고 다시 읽으면 같다`() {
        val draft = TakeDraft(
            title = "Charlotte's Web — 1장",
            category = "BOOK",
            photoNames = listOf("photo_1.jpg", "photo_2.jpg"),
            extractedText = "Where's Papa going with that ax?"
        )
        val created = newTake(TakePurpose.RERECORD, sessionId = "session-1", draft = draft)

        assertEquals(TakePurpose.RERECORD, created.purpose)
        assertEquals("session-1", created.sessionId)
        assertEquals(draft, created.draft)
        assertEquals(TakeStatus.RECORDING, created.status)
        assertEquals(emptyList<String>(), created.segments)
        assertEquals(1_000L, created.createdAt)
        assertEquals(1_000L, created.updatedAt)
        // 만들자마자 디스크에 있다.
        assertEquals(created, store.load(created.id))

        val changed = created.copy(
            draft = draft.copy(title = "바뀐 제목", extractedText = null),
            segments = listOf("seg_000.aac"),
            status = TakeStatus.PAUSED,
            updatedAt = 2_000L
        )
        store.save(changed)

        assertEquals(changed, store.load(created.id))
    }

    @Test
    fun `저장을 거듭해도 take json 하나만 남고 마지막 것이 이긴다`() {
        val take = newTake()

        repeat(5) { round -> store.save(take.copy(draft = TakeDraft(title = "제목 $round"))) }

        assertEquals("제목 4", store.load(take.id)?.draft?.title)
        // 임시 파일이 남지 않는다(이름 바꾸기로 덮어썼다).
        assertEquals(listOf("take.json"), store.dirOf(take.id).list()!!.toList())
    }

    @Test
    fun `take json에 모르는 칸이 있어도 읽고 빠진 칸은 기본값이다`() {
        val id = "from-another-version"
        File(root, id).mkdirs()
        File(root, "$id/take.json").writeText(
            """{"id":"$id","purpose":"NEW_SESSION","createdAt":5,"updatedAt":6,"somethingNew":{"a":1}}"""
        )

        val take = store.load(id)

        assertEquals(
            Take(id = id, purpose = TakePurpose.NEW_SESSION, createdAt = 5L, updatedAt = 6L),
            take
        )
    }

    @Test
    fun `조각 이름은 seg_000부터 늘어난다`() {
        val take = newTake()
        val dir = store.dirOf(take.id)

        clock = 1_500L
        val (afterFirst, first) = store.newSegment(take)!!
        val (afterSecond, second) = store.newSegment(afterFirst)!!
        val (afterThird, third) = store.newSegment(afterSecond)!!

        assertEquals(File(dir, "seg_000.aac"), first)
        assertEquals(File(dir, "seg_001.aac"), second)
        assertEquals(File(dir, "seg_002.aac"), third)
        assertEquals(listOf("seg_000.aac"), afterFirst.segments)
        assertEquals(listOf("seg_000.aac", "seg_001.aac", "seg_002.aac"), afterThird.segments)
        assertEquals(1_500L, afterThird.updatedAt)
        assertEquals(1_000L, afterThird.createdAt)
        // 돌려준 Take는 이미 저장돼 있다. 조각에 쓰기 시작한 뒤 앱이 죽어도 조각 목록이 남는다.
        assertEquals(afterThird, store.load(take.id))
    }

    @Test
    fun `새 조각 이름은 이미 있는 조각의 이름을 내주지 않는다`() {
        val take = newTake()
        val (_, first) = store.newSegment(take)!!
        first.writeBytes(adtsFrames(10))

        // 조각 목록이 낡은 Take(첫 조각을 모른다)로 다시 불러도, 써 둔 조각 파일을 덮어쓰지 않는다.
        val (_, again) = store.newSegment(take)!!
        assertEquals("seg_001.aac", again.name)
        assertArrayEquals(adtsFrames(10), first.readBytes())

        // 목록에 이미 있는 이름도 내주지 않는다. 조각이 가운데 빠진 목록(0, 2)이어도 겹치지 않는다.
        val gap = take.copy(segments = listOf("seg_000.aac", "seg_002.aac"))
        assertEquals("seg_003.aac", store.newSegment(gap)!!.second.name)
    }

    @Test
    fun `끝이 잘린 조각도 마지막 온전한 프레임까지 살린다`() {
        val take = newTake(draft = TakeDraft(title = "강제로 끝난 녹음"))
        val (afterFirst, first) = store.newSegment(take)!!
        first.writeBytes(adtsFrames(50))
        // 둘째 조각은 쓰는 도중에 앱이 죽어 마지막 프레임이 반만 있다.
        val (afterSecond, second) = store.newSegment(afterFirst)!!
        second.writeBytes(adtsFrames(30) + adtsFrame(100).copyOf(60))

        // 앱이 다시 켜졌다. 메모리의 Take는 잊고 디스크에서 읽는다.
        val recovered = store.load(take.id)!!
        assertEquals(afterSecond.segments, recovered.segments)
        val merged = store.finalize(recovered)!!

        val scan = AdtsAudio.scan(merged)
        assertEquals(80, scan.frames)
        assertEquals((adtsFrames(50).size + adtsFrames(30).size).toLong(), scan.validBytes)
        assertEquals(scan.validBytes, merged.length())
        assertArrayEquals(adtsFrames(50) + adtsFrames(30), merged.readBytes())
    }

    @Test
    fun `finalize는 take aac를 만들고 STOPPED로 저장한다`() {
        val take = newTake()
        val (withSegment, segment) = store.newSegment(take)!!
        segment.writeBytes(adtsFrames(20))

        clock = 9_000L
        val merged = store.finalize(withSegment)!!

        assertEquals(File(store.dirOf(take.id), "take.aac"), merged)
        assertEquals(20, AdtsAudio.scan(merged).frames)
        val saved = store.load(take.id)!!
        assertEquals(TakeStatus.STOPPED, saved.status)
        assertEquals(9_000L, saved.updatedAt)
        assertEquals(withSegment.segments, saved.segments)
        // 조각은 그대로 둔다. 지우는 것은 사용자가 저장하거나 버린 뒤의 일이다.
        assertTrue(segment.exists())

        // 한 번 더 해도 같은 결과이고, 임시 파일은 남지 않는다(이름 바꾸기로 덮어썼다).
        assertArrayEquals(merged.readBytes(), store.finalize(saved)!!.readBytes())
        assertEquals(
            listOf("seg_000.aac", "take.aac", "take.json"),
            store.dirOf(take.id).list()!!.sorted()
        )
    }

    @Test
    fun `조각이 하나도 없는 묶음도 finalize는 빈 take aac를 돌려준다`() {
        val take = newTake()

        val merged = store.finalize(take)!!

        assertTrue(merged.isFile)
        assertEquals(0L, merged.length())
        assertEquals(0, AdtsAudio.scan(merged).frames)
        assertEquals(TakeStatus.STOPPED, store.load(take.id)?.status)
    }

    @Test
    fun `녹음한 시간은 조각마다의 길이를 더한 것이다`() {
        val take = newTake()
        val (afterFirst, first) = store.newSegment(take)!!
        first.writeBytes(adtsFrames(50))
        val (afterSecond, second) = store.newSegment(afterFirst)!!
        // 꼬리가 잘린 조각은 온전한 30프레임만 센다.
        second.writeBytes(adtsFrames(30) + adtsFrame(100).copyOf(10))
        // 목록에는 있는데 파일이 없는 조각(만들기 전에 앱이 죽었다)은 0이다.
        val (afterThird, _) = store.newSegment(afterSecond)!!

        // 50프레임 = 1160ms, 30프레임 = 696ms (각각 소수는 버린다)
        assertEquals(1_856L, store.recordedMs(afterThird))
        assertEquals(0L, store.recordedMs(take))
    }

    @Test
    fun `묶음은 만든 순서대로 나온다`() {
        clock = 3_000L
        val third = newTake()
        clock = 1_000L
        val first = newTake()
        clock = 2_000L
        val second = newTake()
        // 같은 시각에 만든 것끼리는 id 순이라 읽을 때마다 같은 순서다.
        clock = 2_500L
        val tied = listOf(newTake(), newTake()).sortedBy { it.id }

        assertEquals(
            listOf(first.id, second.id) + tied.map { it.id } + third.id,
            store.all().map { it.id }
        )
    }

    @Test
    fun `묶음이 하나도 없으면 목록이 비어 있다`() {
        assertFalse(root.exists())
        assertEquals(emptyList<Take>(), store.all())
        assertNull(store.load("없는-묶음"))
    }

    @Test
    fun `take json 없는 폴더는 목록에 없다`() {
        val kept = newTake()
        // 조각 파일만 남은 폴더와 폴더가 아닌 파일은 목록에서 빠진다.
        val orphanDir = File(root, "no-take-json").apply { mkdirs() }
        File(orphanDir, "seg_000.aac").writeBytes(adtsFrames(5))
        File(root, "stray.txt").writeText("x")

        assertEquals(listOf(kept), store.all())
        assertNull(store.load("no-take-json"))
        // 목록에서 빠질 뿐 지우지는 않는다.
        assertTrue(File(orphanDir, "seg_000.aac").exists())
    }

    @Test
    fun `읽을 수 없는 take json은 목록에서 빼되 폴더를 지우지 않는다`() {
        val good = newTake()
        val garbled = newTake()
        val badEnum = newTake()
        val wrongShape = newTake()
        val (_, segment) = store.newSegment(garbled)!!
        segment.writeBytes(adtsFrames(10))
        takeJson(garbled).writeText("{ 이건 JSON이 아니다")
        takeJson(badEnum).writeText("""{"id":"${badEnum.id}","purpose":"NOPE","createdAt":1,"updatedAt":1}""")
        takeJson(wrongShape).writeText("""{"id":5}""")

        assertEquals(listOf(good), store.all())
        assertNull(store.load(garbled.id))
        assertNull(store.load(badEnum.id))
        assertNull(store.load(wrongShape.id))
        // 아무것도 지우지 않았다. 사람이 나중에 건져 볼 수 있다.
        assertTrue(takeJson(garbled).exists())
        assertTrue(segment.exists())
        assertTrue(store.dirOf(badEnum.id).isDirectory)
        assertTrue(store.dirOf(wrongShape.id).isDirectory)
    }

    @Test
    fun `녹음 묶음이 쓰는 사진 이름을 모은다`() {
        newTake(draft = TakeDraft(photoNames = listOf("a.jpg", "b.jpg")))
        newTake(TakePurpose.RERECORD, "session-1", TakeDraft(photoNames = listOf("b.jpg", "c.jpg")))
        newTake(draft = TakeDraft())
        // 이미 멈춘 묶음(저장 전)이 쓰는 사진도 아직 쓰는 사진이다.
        val stopped = newTake(draft = TakeDraft(photoNames = listOf("d.jpg")))
        store.finalize(stopped)

        assertEquals(setOf("a.jpg", "b.jpg", "c.jpg", "d.jpg"), store.referencedPhotoNames())
    }

    @Test
    fun `묶음이 없으면 쓰는 사진도 없다`() {
        assertEquals(emptySet<String>(), store.referencedPhotoNames())
    }

    @Test
    fun `지우면 폴더째 사라진다`() {
        val doomed = newTake(draft = TakeDraft(photoNames = listOf("a.jpg")))
        val survivor = newTake()
        val (withSegment, segment) = store.newSegment(doomed)!!
        segment.writeBytes(adtsFrames(10))
        val merged = store.finalize(withSegment)!!
        assertTrue(store.dirOf(doomed.id).isDirectory)

        store.delete(doomed.id)

        assertFalse(store.dirOf(doomed.id).exists())
        assertFalse(segment.exists())
        assertFalse(merged.exists())
        assertNull(store.load(doomed.id))
        // 다른 묶음은 그대로다.
        assertEquals(listOf(survivor), store.all())
        assertEquals(emptySet<String>(), store.referencedPhotoNames())
        // 없는 묶음을 지워도 탈이 없다.
        store.delete(doomed.id)
    }

    @Test
    fun `비었거나 경로처럼 생긴 id로는 아무것도 지우지 않는다`() {
        val take = newTake()
        val (withSegment, segment) = store.newSegment(take)!!
        segment.writeBytes(adtsFrames(10))

        // File(root, "")는 root 자신이라서, 막지 않으면 모든 녹음이 한꺼번에 지워진다.
        for (bad in listOf("", "  ", ".", "..", "a/b", "..\\other", "../takes")) {
            assertThrows("id '$bad'", IllegalArgumentException::class.java) { store.delete(bad) }
            assertThrows("id '$bad'", IllegalArgumentException::class.java) { store.dirOf(bad) }
            // 읽기는 던지지 않고 없다고만 답한다.
            assertNull("id '$bad'", store.load(bad))
        }

        assertEquals(listOf(withSegment), store.all())
        assertTrue(segment.exists())
    }

    @Test
    fun `서로 다른 스레드가 동시에 저장해도 take json이 깨지지 않는다`() {
        // 녹음 서비스는 상태를, 화면은 초안을 같은 묶음에 저장한다. 임시 파일에 섞여 쓰면 깨진 take.json이 남는다.
        val take = newTake()
        val threads = 8
        val rounds = 40
        val pool = Executors.newFixedThreadPool(threads)
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        try {
            val results = (0 until threads).map { worker ->
                pool.submit<Throwable?> {
                    ready.countDown()
                    go.await()
                    try {
                        repeat(rounds) { round ->
                            store.save(take.copy(draft = TakeDraft(title = "스레드 $worker 번 $round 번째 ${"가".repeat(2_000)}")))
                        }
                        null
                    } catch (t: Throwable) {
                        t
                    }
                }
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            go.countDown()
            results.forEach { future ->
                future.get(60, TimeUnit.SECONDS)?.let { throw AssertionError("저장하다 예외가 났다", it) }
            }
        } finally {
            pool.shutdownNow()
        }

        val saved = store.load(take.id)
        assertNotNull("저장이 끝난 뒤에도 읽혀야 한다", saved)
        assertTrue(saved!!.draft.title.startsWith("스레드 "))
        assertEquals(listOf("take.json"), store.dirOf(take.id).list()!!.toList())
    }

    @Test
    fun `고치기는 디스크에 있는 묶음을 바꿔 저장하고 시각을 찍는다`() {
        val take = newTake(draft = TakeDraft(title = "처음"))

        clock = 4_000L
        val changed = store.update(take.id) {
            it.copy(status = TakeStatus.PAUSED, draft = it.draft.copy(title = "바뀐 제목"))
        }

        assertEquals(
            take.copy(status = TakeStatus.PAUSED, draft = TakeDraft(title = "바뀐 제목"), updatedAt = 4_000L),
            changed
        )
        assertEquals(changed, store.load(take.id))
        // 고치는 쪽이 id를 바꿔도 이 묶음에 그대로 저장한다. 다른 폴더가 생기지 않는다.
        assertEquals(take.id, store.update(take.id) { it.copy(id = "other") }?.id)
        assertFalse(File(root, "other").exists())
        assertEquals(take.id, store.load(take.id)?.id)
    }

    @Test
    fun `낡은 사본으로 초안을 고쳐도 조각을 잃지 않는다`() {
        // 화면은 녹음을 시작할 때의 사본을 들고 있고, 그 사이 서비스가 조각을 열었다.
        val screenCopy = newTake(draft = TakeDraft(title = "처음"))
        val (_, first) = store.newSegment(screenCopy)!!
        first.writeBytes(adtsFrames(10))

        store.update(screenCopy.id) { it.copy(draft = screenCopy.draft.copy(title = "바뀐 제목")) }
        // 서비스도 낡은 사본으로 다음 조각을 열었다.
        val (_, second) = store.newSegment(screenCopy)!!
        second.writeBytes(adtsFrames(5))

        val saved = store.load(screenCopy.id)!!
        assertEquals(listOf("seg_000.aac", "seg_001.aac"), saved.segments)
        assertEquals("바뀐 제목", saved.draft.title)
        // 낡은 사본으로 이어 붙여도 디스크에 적힌 조각을 모두 잇는다.
        assertEquals(15, AdtsAudio.scan(store.finalize(screenCopy)!!).frames)
    }

    @Test
    fun `서비스와 화면이 함께 써도 조각을 하나도 잃지 않는다`() {
        // 서비스는 조각을 열고 화면은 초안을 고친다. 둘 다 처음 받은 사본만 들고 있다.
        val take = newTake()
        val rounds = 40
        val pool = Executors.newFixedThreadPool(2)
        val go = CountDownLatch(1)
        try {
            val service = pool.submit<List<String>> {
                go.await()
                (0 until rounds).map { store.newSegment(take)!!.second.name }
            }
            val screen = pool.submit<Unit> {
                go.await()
                repeat(rounds) { round ->
                    store.update(take.id) { it.copy(draft = TakeDraft(title = "제목 $round")) }
                }
            }
            go.countDown()
            val handedOut = service.get(60, TimeUnit.SECONDS)
            screen.get(60, TimeUnit.SECONDS)

            val saved = store.load(take.id)!!
            assertEquals(rounds, handedOut.toSet().size)
            assertEquals(handedOut, saved.segments)
            assertEquals("제목 ${rounds - 1}", saved.draft.title)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `지운 묶음은 고치지도 되살리지도 않는다`() {
        val take = newTake(draft = TakeDraft(photoNames = listOf("a.jpg")))
        val (withSegment, segment) = store.newSegment(take)!!
        segment.writeBytes(adtsFrames(10))
        store.delete(take.id)

        assertNull(store.update(take.id) { it.copy(status = TakeStatus.PAUSED) })
        assertNull(store.newSegment(withSegment))
        assertNull(store.finalize(withSegment))

        assertFalse(store.dirOf(take.id).exists())
        assertEquals(emptyList<Take>(), store.all())
        assertEquals(emptySet<String>(), store.referencedPhotoNames())
    }

    @Test
    fun `읽을 수 없는 take json은 고치지 않고 그대로 둔다`() {
        val take = newTake()
        val (_, segment) = store.newSegment(take)!!
        segment.writeBytes(adtsFrames(10))
        takeJson(take).writeText("{ 이건 JSON이 아니다")

        assertNull(store.update(take.id) { it.copy(status = TakeStatus.PAUSED) })
        assertNull(store.newSegment(take))
        assertNull(store.finalize(take))

        // 사람이 건져 볼 수 있게 아무것도 덮어쓰거나 지우지 않았다.
        assertEquals("{ 이건 JSON이 아니다", takeJson(take).readText())
        assertEquals(listOf("seg_000.aac", "take.json"), store.dirOf(take.id).list()!!.sorted())
    }

    @Test
    fun `읽을 수 없는 묶음이 있으면 쓰는 사진을 다 모른다고 답한다`() {
        newTake(draft = TakeDraft(photoNames = listOf("a.jpg")))
        // take.json이 없는 폴더는 묶음이 아니라서 상관없다.
        File(root, "no-take-json").mkdirs()
        assertEquals(setOf("a.jpg"), store.referencedPhotoNames())

        val broken = newTake(draft = TakeDraft(photoNames = listOf("b.jpg")))
        takeJson(broken).writeText("{ 깨진 take json")

        // b.jpg를 쓰는지 알 수 없으니 null. 부르는 쪽은 사진을 지우면 안 된다.
        assertNull(store.referencedPhotoNames())
    }

    @Test
    fun `저장해 둔 녹음 이름은 take json에 남고 새 조각을 열면 지운다`() {
        val take = newTake()
        val (withSegment, segment) = store.newSegment(take)!!
        segment.writeBytes(adtsFrames(10))
        store.finalize(withSegment)

        // 저장하려고 녹음 보관 폴더에 둔 녹음의 이름을 적는다(기록을 만들기 전).
        assertEquals("reading_1.aac", store.update(take.id) { it.copy(committedAudio = "reading_1.aac") }?.committedAudio)
        assertEquals("reading_1.aac", store.load(take.id)?.committedAudio)

        // 그 뒤 이어서 녹음하면 소리가 늘어 두었던 녹음은 더 이상 이 묶음의 녹음이 아니다.
        val (afterResume, _) = store.newSegment(store.load(take.id)!!)!!

        assertNull(afterResume.committedAudio)
        assertNull(store.load(take.id)?.committedAudio)
    }

    @Test
    fun `묶음들이 저장해 둔 녹음 이름을 모으고 읽을 수 없는 묶음이 있으면 모른다고 답한다`() {
        assertEquals(emptySet<String>(), store.referencedAudioNames())
        val committed = newTake()
        store.update(committed.id) { it.copy(committedAudio = "reading_1.aac") }
        newTake()
        // take.json이 없는 폴더는 묶음이 아니라서 상관없다.
        File(root, "no-take-json").mkdirs()

        assertEquals(setOf("reading_1.aac"), store.referencedAudioNames())

        val broken = newTake()
        takeJson(broken).writeText("{ 깨진 take json")

        // 그 묶음이 어떤 녹음을 저장해 두었는지 모르니 null. 부르는 쪽은 녹음 파일을 지우면 안 된다.
        assertNull(store.referencedAudioNames())
    }

    @Test
    fun `finalize를 여러 스레드가 함께 불러도 take aac는 온전하고 임시 파일이 남지 않는다`() {
        val take = newTake()
        val (afterFirst, first) = store.newSegment(take)!!
        first.writeBytes(adtsFrames(30))
        val (afterSecond, second) = store.newSegment(afterFirst)!!
        second.writeBytes(adtsFrames(20, payload = 300))
        val expected = adtsFrames(30) + adtsFrames(20, payload = 300)

        val threads = 4
        val pool = Executors.newFixedThreadPool(threads)
        val go = CountDownLatch(1)
        try {
            val results = (0 until threads).map {
                pool.submit<Throwable?> {
                    go.await()
                    try {
                        repeat(10) {
                            val merged = store.finalize(afterSecond)!!
                            assertEquals(50, AdtsAudio.scan(merged).frames)
                        }
                        null
                    } catch (t: Throwable) {
                        t
                    }
                }
            }
            go.countDown()
            results.forEach { future ->
                future.get(60, TimeUnit.SECONDS)?.let { throw AssertionError("이어 붙이다 예외가 났다", it) }
            }
        } finally {
            pool.shutdownNow()
        }

        assertArrayEquals(expected, File(store.dirOf(take.id), "take.aac").readBytes())
        assertEquals(TakeStatus.STOPPED, store.load(take.id)?.status)
        assertEquals(
            listOf("seg_000.aac", "seg_001.aac", "take.aac", "take.json"),
            store.dirOf(take.id).list()!!.sorted()
        )
    }
}
