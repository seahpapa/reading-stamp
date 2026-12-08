package com.syntaxerror.readingstamp.util

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import com.syntaxerror.readingstamp.media.photo.PhotoScaler
import java.io.File
import java.io.InputStream
import kotlin.random.Random

/**
 * 앱 내부 저장소의 녹음(.aac, 1.2까지 만든 것은 .m4a)·사진 파일을 관리한다.
 *
 * DB에는 파일 이름만 저장하고, 실제 경로는 이 클래스가 만들어 준다.
 * 세션이 지워질 때 오디오·사진을 함께 지워 고아 파일이 남지 않게 한다.
 * 저장하기 전의 녹음 묶음은 [takesDir]에 따로 있고, 녹음 묶음 저장소(TakeStore)가 맡는다.
 *
 * 사진은 두 벌이다. 줄인 사진(`files/photos/<바탕>.jpg`, [PhotoScaler])은 화면·백업·공유에 쓰고, 찍거나 고른 원본
 * (`files/photos_orig/<바탕>.<확장자>`)은 이 기기에만 두어 글자 인식에 쓴다. 둘은 이름의 바탕이 같다([photoBaseName]).
 * 원본은 백업에 넣지 않고 90일 뒤 지운다(ReadingRepository.deleteOldOriginals).
 *
 * 공유할 때 만든 파일(녹음 사본 .m4a, 요약 그림 카드 PNG)은 캐시의 공유 폴더(`cache/share/`, [shareDir])에 둔다. 다음 공유 때 비우고,
 * 앱을 켤 때는 1시간이 지난 것만 지운다.
 */
class FileStore(private val context: Context) {

    private val audioDirectory: File
        get() = File(context.filesDir, DIR_AUDIO).apply { if (!exists()) mkdirs() }

    private val photoDirectory: File
        get() = File(context.filesDir, DIR_PHOTOS).apply { if (!exists()) mkdirs() }

    private val originalPhotoDirectory: File
        get() = File(context.filesDir, DIR_PHOTOS_ORIGINAL).apply { if (!exists()) mkdirs() }

    private val cameraDirectory: File
        get() = File(context.cacheDir, DIR_CAMERA).apply { if (!exists()) mkdirs() }

    private val shareDirectory: File
        get() = File(context.cacheDir, DIR_SHARE).apply { if (!exists()) mkdirs() }

    val audioDir: File get() = audioDirectory
    val photoDir: File get() = photoDirectory

    /** 이 기기에만 두는 원본 사진. FileProvider로 내보내지 않고 백업에도 넣지 않는다. */
    val originalPhotoDir: File get() = originalPhotoDirectory

    /** 저장하기 전 녹음 묶음(`files/takes/<id>/`)이 들어가는 곳. 고아 파일 정리는 이 폴더를 건드리지 않는다. */
    val takesDir: File get() = File(context.filesDir, DIR_TAKES)

    /**
     * 공유하려고 만든 파일(녹음 사본 .m4a, 요약 그림 카드 PNG)을 두는 곳(`cache/share/`). 다음 공유 때 비우고([clearShareDir]),
     * 앱을 켤 때는 1시간이 지난 것만 지운다([deleteOldShareFiles]).
     */
    val shareDir: File get() = shareDirectory

    // ------------------------------------------------------------------ 생성

    /** 새 녹음(ADTS AAC)을 둘 자리. 이름은 `reading_<ms>.aac`이고 이미 있는 파일과 겹치지 않는다. */
    fun newAudioFile(): File =
        File(audioDirectory, uniqueAudioName("reading_${System.currentTimeMillis()}.aac"))

    fun newCameraTempFile(): File =
        File(cameraDirectory, "capture_${System.currentTimeMillis()}.jpg")

    fun uniqueAudioName(preferred: String): String =
        uniqueName(audioDirectory, preferred, "audio")

    fun uniquePhotoName(preferred: String): String =
        uniqueName(photoDirectory, preferred, "photo")

    /**
     * [dir]에 아직 없는 파일 이름. [preferred] 이름의 파일이 없으면 그 이름이고, 있으면 뒤에 숫자를 붙인 새 이름이다.
     * 붙인 이름도 이미 있으면 다시 만든다. 그래서 이 이름으로 쓰면 있던 파일을 덮어쓰지 않는다.
     */
    private fun uniqueName(dir: File, preferred: String, fallbackPrefix: String): String {
        val safe = preferred.substringAfterLast('/').ifBlank { "${fallbackPrefix}.m4a" }
        if (!File(dir, safe).exists()) return safe
        val base = safe.substringBeforeLast('.', safe)
        val ext = safe.substringAfterLast('.', "")
        while (true) {
            val suffix = System.currentTimeMillis().toString().takeLast(6) + Random.nextInt(100, 999)
            val candidate = if (ext.isBlank()) "${base}_$suffix" else "${base}_$suffix.$ext"
            if (!File(dir, candidate).exists()) return candidate
        }
    }

    // ------------------------------------------------------------------ 조회

    fun resolveAudio(name: String?): File? {
        if (name.isNullOrBlank()) return null
        val file = File(audioDirectory, name)
        return file.takeIf { it.exists() && it.length() > 0 }
    }

    fun resolvePhoto(name: String?): File? {
        if (name.isNullOrBlank()) return null
        val file = File(photoDirectory, name)
        return file.takeIf { it.exists() }
    }

    fun resolvePhotos(names: List<String>): List<File> =
        names.mapNotNull { resolvePhoto(it) }

    /**
     * 줄인 사진 [photoName]의 원본(원본 폴더에서 바탕이 같은 파일). 원본이 없으면(백업에서 온 사진, 1.2 때 사진,
     * 90일이 지나 지운 원본) null.
     */
    fun findOriginal(photoName: String): File? {
        if (photoName.isBlank()) return null
        return originalWithBase(photoBaseName(photoName))
    }

    private fun originalWithBase(base: String): File? =
        ORIGINAL_EXTENSIONS.asSequence()
            .map { extension -> File(originalPhotoDirectory, "$base.$extension") }
            .firstOrNull { it.isFile }

    /** 녹음 파일(녹음 폴더나 공유 폴더의 사본)을 다른 앱에 넘길 content URI. */
    fun audioContentUri(file: File): Uri = contentUri(file)

    /** 줄인 사진을 다른 앱에 넘길 content URI. 원본 폴더는 FileProvider가 내보내지 않으므로 원본으로는 만들 수 없다. */
    fun photoContentUri(file: File): Uri = contentUri(file)

    fun cameraContentUri(file: File): Uri = contentUri(file)

    /** FileProvider의 URI. [file]은 file_paths.xml이 내보내는 폴더 안에 있어야 하고, 아니면 IllegalArgumentException이다. */
    private fun contentUri(file: File): Uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )

    // ------------------------------------------------------------------ 복사

    /**
     * 카메라 임시 파일을 새 사진으로 둔다([storeNewPhoto]). 줄인 사진의 이름을 돌려주고 임시 파일은 지운다.
     * 사진으로 읽을 수 없거나 두지 못하면 null이다. 사진을 줄이므로 화면 스레드에서 부르지 않는다.
     */
    fun commitCameraPhoto(temp: File): String? {
        if (!temp.exists() || temp.length() == 0L) return null
        return storeNewPhoto(temp)?.also { temp.delete() }
    }

    /**
     * 포토 피커 등 외부 URI의 사진을 새 사진으로 둔다([storeNewPhoto]). 줄인 사진의 이름을 돌려준다.
     * 읽지 못하거나 사진이 아니면 null이다. 사진을 줄이므로 화면 스레드에서 부르지 않는다.
     */
    fun importPhoto(uri: Uri): String? {
        val staged = newStagingFile() ?: return null
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source -> staged.outputStream().use { output -> source.copyTo(output) } }
            if (staged.length() == 0L) null else storeNewPhoto(staged)
        } catch (e: Exception) {
            null
        } finally {
            staged.delete()
        }
    }

    /** 백업 ZIP에서 꺼낸 오디오 바이트를 저장하고 파일 이름을 돌려준다. */
    fun importAudio(input: java.io.InputStream, preferredName: String): String? {
        val name = uniqueAudioName(preferredName)
        val target = File(audioDirectory, name)
        return runCatching {
            target.outputStream().use { output -> input.copyTo(output) }
            if (target.length() == 0L) {
                target.delete()
                null
            } else {
                name
            }
        }.getOrNull()
    }

    /**
     * 백업 ZIP에서 꺼낸 사진으로 줄인 사진만 만들고 그 이름을 돌려준다([PhotoScaler]). 백업에는 원본이 없으므로 원본은 두지 않는다.
     * 사진으로 읽을 수 없는 파일이면 받은 그대로 둔다. 백업에 든 것을 버리지 않기 위해서다. 쓰지 못하면 null.
     */
    fun importPhoto(input: InputStream, preferredName: String): String? {
        val staged = newStagingFile() ?: return null
        return try {
            staged.outputStream().use { output -> input.copyTo(output) }
            if (staged.length() == 0L) return null
            val name = uniquePhotoName(preferredName)
            val target = File(photoDirectory, name)
            if (!PhotoScaler.scaleToJpeg(staged, target)) staged.copyTo(target)
            name
        } catch (e: Exception) {
            null
        } finally {
            staged.delete()
        }
    }

    /**
     * [source] 사진을 새 사진으로 둔다. 원본 폴더에 `<바탕>.<확장자>`로 복사하고, 사진 폴더에 줄인 사진 `<바탕>.jpg`를 만든 뒤
     * 그 이름을 돌려준다. 바탕은 두 폴더 어디에도 아직 없는 것이고, 확장자는 사진 형식으로 정한다([originalExtension]).
     * 사진으로 읽을 수 없거나 쓰지 못하면 아무것도 남기지 않고 null이다. [source]는 건드리지 않는다.
     */
    private fun storeNewPhoto(source: File): String? {
        val base = newPhotoBase()
        val original = File(originalPhotoDirectory, "$base.${originalExtension(source)}")
        val scaled = File(photoDirectory, "$base.$SCALED_EXTENSION")
        val stored = runCatching {
            source.copyTo(original)
            PhotoScaler.scaleToJpeg(original, scaled)
        }.getOrDefault(false)
        if (stored) return scaled.name
        deleteFile(original)
        return null
    }

    /** 줄인 사진(`<바탕>.jpg`)도 원본(`<바탕>.<확장자>`)도 아직 없는 새 사진의 바탕. */
    private fun newPhotoBase(): String {
        var base = "photo_${System.currentTimeMillis()}"
        while (File(photoDirectory, "$base.$SCALED_EXTENSION").exists() || originalWithBase(base) != null) {
            base = "photo_${System.currentTimeMillis()}_${Random.nextInt(100, 999)}"
        }
        return base
    }

    /** 원본의 확장자. BitmapFactory가 알아본 사진 형식으로 정하고, 모르는 형식이면 bin이다. */
    private fun originalExtension(file: File): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.path, bounds) }
        return when (bounds.outMimeType) {
            "image/jpeg" -> "jpg"
            "image/heif", "image/heic" -> "heic"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "bin"
        }
    }

    /** 받은 바이트를 먼저 받아 둘 캐시의 임시 파일. 만들지 못하면 null. */
    private fun newStagingFile(): File? =
        runCatching { File.createTempFile("photo_", ".tmp", context.cacheDir) }.getOrNull()

    // ------------------------------------------------------------------ 삭제

    /**
     * 녹음 파일을 지운다.
     * 지우지 못했으면(잠김·권한 등) false를 돌려주어 호출한 쪽이 실패를 알 수 있게 한다.
     */
    fun deleteAudio(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        return deleteFile(File(audioDirectory, name))
    }

    /** 사진 파일을 지운다. 지우지 못했으면 false. */
    fun deletePhoto(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        return deleteFile(File(photoDirectory, name))
    }

    /** 사진 여러 장을 지운다. 한 장이라도 못 지우면 false. */
    fun deletePhotos(names: List<String>): Boolean {
        var allRemoved = true
        names.forEach { name ->
            if (!deletePhoto(name)) allRemoved = false
        }
        return allRemoved
    }

    /** 줄인 사진 [photoName]의 원본을 지운다. 원본이 없으면 성공이다. 지우지 못했으면 false. */
    fun deleteOriginal(photoName: String): Boolean = findOriginal(photoName)?.let(::deleteFile) ?: true

    /** 원본 폴더에서 이름이 [originalName]인 파일(사진 행의 originalFileName)을 지운다. 이미 없으면 성공이다. */
    fun deleteOriginalFile(originalName: String): Boolean {
        if (originalName.isBlank()) return true
        return deleteFile(File(originalPhotoDirectory, originalName))
    }

    /** 공유 폴더([shareDir])를 비운다. 지우지 못한 파일은 남기고 밖으로 던지지 않는다. */
    fun clearShareDir() {
        shareDirectory.listFiles()?.forEach { file -> runCatching { file.deleteRecursively() } }
    }

    /**
     * 공유 폴더(녹음 사본·요약 카드)에서 [nowMs] 기준으로 1시간([SHARE_FILE_MAX_AGE_MS])이 지난 파일만 지운다. 앱을 켤 때 쓴다.
     * 방금 한 공유의 파일은 남긴다. 받는 앱(카톡 등)이 파일을 읽기 전에 시스템이 이 앱을 끝내면, 그 앱이 파일을 읽으려 할 때
     * 이 앱이 다시 켜진다. 그때 폴더를 다 비우면 공유에서 녹음 사본이나 요약 카드가 빠진다. 지우지 못한 파일은 남기고 밖으로
     * 던지지 않는다.
     */
    fun deleteOldShareFiles(nowMs: Long = System.currentTimeMillis()) {
        shareDirectory.listFiles()?.forEach { file ->
            runCatching { if (nowMs - file.lastModified() > SHARE_FILE_MAX_AGE_MS) file.deleteRecursively() }
        }
    }

    /** 이미 없는 파일은 성공으로 본다. 예외가 나도 false만 돌려주고 밖으로 던지지 않는다. */
    private fun deleteFile(file: File): Boolean {
        if (!file.exists()) return true
        return runCatching { file.delete() || !file.exists() }.getOrDefault(false)
    }

    // ------------------------------------------------------------------ 용량

    fun audioUsageBytes(): Long = directorySize(audioDirectory)

    /** 사진이 쓰는 용량. 줄인 사진과 이 기기에만 둔 원본을 함께 센다. */
    fun photoUsageBytes(): Long = directorySize(photoDirectory) + directorySize(originalPhotoDirectory)

    fun usageBytes(): Long = audioUsageBytes() + photoUsageBytes()

    private fun directorySize(dir: File): Long =
        dir.listFiles()?.sumOf { it.length() } ?: 0L

    companion object {
        const val DIR_AUDIO = "audio"
        const val DIR_PHOTOS = "photos"
        const val DIR_PHOTOS_ORIGINAL = "photos_orig"
        const val DIR_CAMERA = "camera"
        const val DIR_TAKES = "takes"
        const val DIR_SHARE = "share"

        /** 줄인 사진의 확장자. */
        private const val SCALED_EXTENSION = "jpg"

        /** 앱을 켤 때 공유 사본을 남겨 두는 시간. 이보다 오래된 사본만 지운다([deleteOldShareFiles]). */
        private const val SHARE_FILE_MAX_AGE_MS = 60 * 60 * 1000L

        /** 원본이 가질 수 있는 확장자([originalExtension]). [findOriginal]은 이 차례로 찾는다. */
        private val ORIGINAL_EXTENSIONS = listOf("jpg", "heic", "png", "webp", "bin")

        /** 사진 이름의 바탕(마지막 '.' 앞). 줄인 사진 `<바탕>.jpg`와 그 원본 `<바탕>.<확장자>`는 바탕이 같다. */
        fun photoBaseName(name: String): String = name.substringBeforeLast('.')

        fun formatBytes(bytes: Long): String = when {
            bytes <= 0L -> "0 B"
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
            else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        }
    }
}
