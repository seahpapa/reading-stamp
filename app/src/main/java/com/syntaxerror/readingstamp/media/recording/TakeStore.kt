package com.syntaxerror.readingstamp.media.recording

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 녹음 묶음이 함께 들고 있는 오늘 읽기 초안. 녹음 중에 앱이 죽어도 제목·사진·본문을 되살릴 수 있게 take.json에 담는다.
 * [category]는 [com.syntaxerror.readingstamp.data.model.ReadingCategory.code]다.
 * [titleAuto]는 [title]을 사진의 제목 후보로 자동으로 넣었고 아이가 아직 손대지 않았다는 표시다. 없던 때의 take.json은
 * 아이가 친 제목(false)으로 읽어, 되살린 제목을 후보가 덮지 않는다.
 */
@Serializable
data class TakeDraft(
    val title: String = "",
    val titleAuto: Boolean = false,
    val category: String = "BOOK",
    val photoNames: List<String> = emptyList(),
    val extractedText: String? = null
)

/** 무엇을 위한 녹음인가: 새 기록(NEW_SESSION), 아니면 있는 기록의 다시 녹음(RERECORD). */
@Serializable
enum class TakePurpose { NEW_SESSION, RERECORD }

/** 묶음의 상태. STOPPED는 조각을 이은 take.aac가 완성되고 저장만 남았다는 뜻이다. */
@Serializable
enum class TakeStatus { RECORDING, PAUSED, STOPPED }

/**
 * 저장하기 전의 녹음 한 번. take.json에 이 모양으로 담긴다.
 *
 * 녹음 중에는 이어서 하거나 앱이 죽었다 돌아올 때마다 조각 파일([segments], 파일 이름)이 하나씩 늘고,
 * 멈추면 조각을 이은 take.aac 하나가 된다. [sessionId]는 다시 녹음(RERECORD)일 때 그 기록의 id다.
 * [committedAudio]는 저장하려고 녹음 보관 폴더(files/audio)에 둔 녹음의 파일 이름이다. 기록 행을 만든 뒤 묶음을 지우므로,
 * 그 사이 앱이 죽어도 녹음은 이 이름으로 묶음에 남는다.
 */
@Serializable
data class Take(
    val id: String,
    val purpose: TakePurpose,
    val sessionId: String? = null,
    val draft: TakeDraft = TakeDraft(),
    val segments: List<String> = emptyList(),
    val status: TakeStatus = TakeStatus.RECORDING,
    val createdAt: Long,
    val updatedAt: Long,
    val committedAudio: String? = null
)

/**
 * 저장하기 전의 녹음 묶음을 `<root>/<id>/` 폴더 하나씩으로 보관한다.
 *
 * - `seg_000.aac`, `seg_001.aac`…: ADTS 조각. 녹음기는 조각 하나에 이어서 쓰고, 새로 시작할 때마다 새 조각을 연다.
 * - `take.json`: [Take]. 조각 목록과 상태가 든다. 임시 파일에 쓴 뒤 이름을 바꿔 저장하므로, 쓰다가 죽어도 옛것이거나 새것이다.
 * - `take.aac`: [finalize]가 조각을 이은 결과.
 *
 * 앱이 죽으면 조각의 꼬리 프레임이 반만 남을 수 있지만 [AdtsAudio]가 온전한 프레임까지만 읽고 잇는다. 그래서 다시 켠 뒤
 * [load]한 목록으로 [finalize]하면 끊긴 곳까지의 소리가 남는다. 조각은 [newSegment]가 take.json에 적은 뒤에 파일을 내주므로,
 * 쓰기 시작한 조각은 언제나 목록에 있다.
 *
 * 녹음 서비스(상태·조각)와 화면(초안)이 같은 묶음을 함께 고친다. 그래서 만든 뒤의 바꿈은 모두 [update]로 한다. [update]는
 * 디스크에 있는 take.json을 읽어 바꾸고 쓰기까지를 한 번에(잠금 안에서) 하므로, 낡은 사본에서 고쳐도 다른 쪽이 적은 조각을
 * 잃지 않는다. 앱 안에서는 이 저장소를 하나만 둔다(잠금이 저장소마다 따로라서).
 *
 * 녹음을 저절로 지우지 않는다. 지우는 것은 [delete]뿐이고, 사용자가 저장하거나 버렸을 때만 부른다. 읽을 수 없는 take.json의
 * 폴더는 [all]에서만 빠지고 그대로 남는다. 지운 묶음은 고치지 않고 되살리지도 않는다.
 *
 * @param root 묶음 폴더들이 들어갈 곳(앱에서는 `files/takes`). 없으면 처음 저장할 때 만든다.
 * @param now 시계(ms). 묶음을 만들거나 [update]·[newSegment]·[finalize]로 바꿀 때 찍는다.
 */
class TakeStore(
    private val root: File,
    private val now: () -> Long = System::currentTimeMillis
) {

    /** 새 묶음을 만들어 폴더와 take.json까지 저장한다. 상태는 RECORDING, 조각은 아직 없다. */
    fun create(purpose: TakePurpose, sessionId: String?, draft: TakeDraft): Take {
        val time = now()
        val take = Take(
            id = UUID.randomUUID().toString(),
            purpose = purpose,
            sessionId = sessionId,
            draft = draft,
            createdAt = time,
            updatedAt = time
        )
        save(take)
        return take
    }

    /**
     * [take]를 그대로 take.json에 쓴다. 시각을 고치지 않고, 폴더가 없으면 만든다(지운 묶음에 저장하면 되살아난다).
     * 조각 목록까지 통째로 바뀌므로, 만든 뒤의 바꿈에는 이것 대신 [update]를 쓴다.
     * 여러 스레드(녹음 서비스와 화면)가 함께 불러도 임시 파일이 섞이지 않게 한 번에 하나씩 쓴다.
     */
    @Synchronized
    fun save(take: Take) {
        val dir = dirOf(take.id)
        dir.mkdirs()
        write(dir, take)
    }

    /**
     * 디스크에 있는 [id] 묶음을 읽어 [change]로 바꾸고, 바꾼 시각을 찍어 저장한 뒤 돌려준다. 읽기·바꾸기·쓰기를 잠금 안에서
     * 한 번에 하므로 다른 쪽이 그 사이에 적은 조각·상태·초안을 덮어쓰지 않는다. [change]는 디스크의 묶음을 받으니, 낡은
     * 사본의 값을 통째로 넣지 말고 바꿀 칸만 바꾼다. id는 바꾸지 못한다(바꿔도 이 묶음에 저장한다).
     *
     * 묶음이 없거나(지웠다) take.json을 읽을 수 없으면 아무것도 쓰지 않고 null이다. 지운 묶음을 되살리지 않고, 읽지 못한
     * take.json을 덮어쓰지 않는다. [change]는 잠금 안에서 돌므로 짧아야 하고 이 저장소를 다시 부르면 안 된다.
     */
    @Synchronized
    fun update(id: String, change: (Take) -> Take): Take? {
        val current = load(id) ?: return null
        val changed = change(current).copy(id = current.id, updatedAt = now())
        write(dirOf(current.id), changed)
        return changed
    }

    /** [id]의 묶음. take.json이 없거나 읽을 수 없으면 null이다(읽을 수 없어도 파일은 지우지 않는다). */
    fun load(id: String): Take? {
        if (!isPlainName(id)) return null
        val file = File(dirOf(id), TAKE_JSON)
        if (!file.isFile) return null
        return try {
            json.decodeFromString<Take>(file.readText())
        } catch (e: IllegalArgumentException) {
            // 깨진 JSON·모르는 값·빠진 칸. SerializationException도 여기에 든다.
            null
        } catch (e: IOException) {
            null
        }
    }

    /** 읽을 수 있는 묶음 전부를 만든 순서(같은 시각이면 id 순)로. take.json이 없거나 못 읽는 폴더는 건너뛴다. */
    fun all(): List<Take> =
        root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { load(it.name) }
            .sortedWith(compareBy<Take>({ it.createdAt }, { it.id }))

    /**
     * 새 조각 파일을 하나 열어 줄 준비를 한다. 조각 이름은 `seg_000.aac`부터 늘어난다. 조각을 적은 새 Take를 take.json에
     * 먼저 저장하고, 그 Take와 조각 파일(아직 만들어지지 않았다)을 돌려준다. 이미 목록에 있거나 파일이 있는 이름은 내주지 않는다.
     *
     * 조각 목록은 디스크에 적힌 것에 [take]의 것을 더한 것이다([update]). 그래서 [take]가 낡은 사본이어도 이미 적힌 조각을
     * 빼먹지 않는다. 묶음이 없거나 읽을 수 없으면 아무것도 쓰지 않고 null이다.
     * 소리가 늘어나므로 저장하려고 둔 녹음([Take.committedAudio])은 더 이상 이 묶음의 녹음이 아니다. 그 이름을 지운다.
     */
    fun newSegment(take: Take): Pair<Take, File>? {
        val dir = dirOf(take.id)
        val updated = update(take.id) { current ->
            val known = mergeSegments(current.segments, take.segments)
            var index = known.size
            while (segmentName(index) in known || File(dir, segmentName(index)).exists()) index++
            current.copy(segments = known + segmentName(index), committedAudio = null)
        } ?: return null
        return updated to File(dir, updated.segments.last())
    }

    /** 조각들의 길이를 더한 녹음 시간(ms). 꼬리가 잘린 조각은 온전한 프레임까지만, 없는 조각은 0으로 센다. */
    fun recordedMs(take: Take): Long {
        val dir = dirOf(take.id)
        return take.segments.sumOf { AdtsAudio.durationMs(AdtsAudio.scan(File(dir, it))) }
    }

    /**
     * 조각들을 이어 `<root>/<id>/take.aac`를 만들고, 상태를 STOPPED로 해서 저장한다. take.aac는 임시 파일에 다 쓴 뒤
     * 이름을 바꿔 놓고 그 뒤에 상태를 저장한다. 그래서 있는 take.aac는 언제나 완성본이고(다시 이어 붙이다 죽어도 앞의
     * 완성본이 남는다), STOPPED이면 take.aac가 완성돼 있다. 조각은 그대로 둔다. 몇 번을 불러도 같은 결과다.
     *
     * 잇는 조각은 디스크에 적힌 목록에 [take]의 것을 더한 것이다. 잇는 동안 잠금을 쥐어 다른 쪽이 조각을 더하거나 묶음을
     * 지우지 못하게 하고, 임시 파일 이름은 부를 때마다 새로 짓는다. 묶음이 없거나 읽을 수 없으면 아무것도 쓰지 않고 null이다.
     */
    @Synchronized
    fun finalize(take: Take): File? {
        val current = load(take.id) ?: return null
        val dir = dirOf(take.id)
        val segments = mergeSegments(current.segments, take.segments)
        val temp = File(dir, "$FINAL_NAME.${UUID.randomUUID()}$TEMP_SUFFIX")
        try {
            AdtsAudio.concat(segments.map { File(dir, it) }, temp)
            replace(temp, File(dir, FINAL_NAME))
        } finally {
            // 옮기기 전에 실패했으면 반쯤 쓴 임시 파일을 남기지 않는다(옮긴 뒤에는 이미 없다).
            temp.delete()
        }
        update(take.id) { it.copy(segments = segments, status = TakeStatus.STOPPED) } ?: return null
        return File(dir, FINAL_NAME)
    }

    /** 묶음을 폴더째 지운다. 없는 묶음이면 아무 일도 없다. [id]가 폴더 이름 하나가 아니면 아무것도 지우지 않고 던진다. */
    @Synchronized
    fun delete(id: String) {
        dirOf(id).deleteRecursively()
    }

    /** [id] 묶음의 폴더. 비었거나 경로처럼 생긴 [id]는 [root]나 그 밖을 가리킬 수 있어서 거부한다. */
    fun dirOf(id: String): File {
        require(isPlainName(id)) { "녹음 묶음 id가 폴더 이름 하나가 아니다: '$id'" }
        return File(root, id)
    }

    /**
     * 묶음 초안이 쓰는 사진 파일 이름 전부. 저장하기 전 사진이라 고아 파일 정리가 지우면 안 된다.
     * take.json이 있는데 읽을 수 없는 묶음이 하나라도 있으면, 그 묶음이 어떤 사진을 쓰는지 모르므로 null이다. 그때 부르는
     * 쪽은 사진을 하나도 지우지 않는다. take.json이 없는 폴더는 묶음이 아니라서 상관없다.
     */
    fun referencedPhotoNames(): Set<String>? = collectFromAll { it.draft.photoNames }

    /**
     * 묶음들이 저장하려고 녹음 보관 폴더에 둔 녹음([Take.committedAudio])의 이름 전부. 기록 행이 아직 가리키지 않아도 고아 파일
     * 정리가 지우면 안 된다. 읽을 수 없는 take.json이 하나라도 있으면 null이고, 그때 부르는 쪽은 녹음 파일을 하나도 지우지 않는다.
     */
    fun referencedAudioNames(): Set<String>? = collectFromAll { listOfNotNull(it.committedAudio) }

    // 읽을 수 있는 모든 묶음에서 [pick]한 이름을 모은다. take.json이 있는데 읽을 수 없는 묶음이 있으면 null이다.
    private fun collectFromAll(pick: (Take) -> Collection<String>): Set<String>? {
        val names = mutableSetOf<String>()
        for (dir in root.listFiles().orEmpty()) {
            if (!dir.isDirectory || !File(dir, TAKE_JSON).isFile) continue
            val take = load(dir.name) ?: return null
            names += pick(take)
        }
        return names
    }

    private fun isPlainName(id: String): Boolean =
        id.isNotBlank() && id != "." && id != ".." && '/' !in id && '\\' !in id

    // 디스크에 적힌 조각 목록을 앞에 두고, 사본에만 있는 조각을 뒤에 더한다. 적힌 조각은 하나도 빼지 않는다.
    private fun mergeSegments(onDisk: List<String>, fromCopy: List<String>): List<String> =
        onDisk + fromCopy.filterNot { it in onDisk }

    // 임시 파일에 다 쓴 뒤 이름을 바꿔 take.json 자리에 놓는다. 부르는 쪽이 잠금을 쥐고 있다.
    private fun write(dir: File, take: Take) {
        val temp = File(dir, TAKE_JSON_TEMP)
        temp.writeText(json.encodeToString(take))
        replace(temp, File(dir, TAKE_JSON))
    }

    // 임시 파일을 target 자리로 옮긴다. 이미 있는 파일을 덮어쓰고(Windows의 renameTo는 못 한다) 중간 상태 없이 바뀌어야 한다.
    private fun replace(temp: File, target: File) {
        try {
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    // padStart는 기기 언어와 상관없이 ASCII 숫자다(String.format은 언어에 따라 다른 숫자를 쓴다).
    private fun segmentName(index: Int): String = "seg_${index.toString().padStart(3, '0')}.aac"

    private companion object {
        const val TAKE_JSON = "take.json"
        const val TAKE_JSON_TEMP = "take.json.tmp"
        const val FINAL_NAME = "take.aac"
        const val TEMP_SUFFIX = ".tmp"

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
