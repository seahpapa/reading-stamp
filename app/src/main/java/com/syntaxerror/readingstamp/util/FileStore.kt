package com.syntaxerror.readingstamp.util

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import kotlin.random.Random

/**
 * 앱 내부 저장소의 녹음(.m4a)·사진(.jpg) 파일을 관리한다.
 *
 * DB에는 파일 이름만 저장하고, 실제 경로는 이 클래스가 만들어 준다.
 * 세션이 지워질 때 오디오·사진을 함께 지워 고아 파일이 남지 않게 한다.
 */
class FileStore(private val context: Context) {

    private val audioDirectory: File
        get() = File(context.filesDir, DIR_AUDIO).apply { if (!exists()) mkdirs() }

    private val photoDirectory: File
        get() = File(context.filesDir, DIR_PHOTOS).apply { if (!exists()) mkdirs() }

    private val cameraDirectory: File
        get() = File(context.cacheDir, DIR_CAMERA).apply { if (!exists()) mkdirs() }

    val audioDir: File get() = audioDirectory
    val photoDir: File get() = photoDirectory

    // ------------------------------------------------------------------ 생성

    fun newAudioFile(): File =
        File(audioDirectory, "reading_${System.currentTimeMillis()}.m4a")

    fun newCameraTempFile(): File =
        File(cameraDirectory, "capture_${System.currentTimeMillis()}.jpg")

    fun uniqueAudioName(preferred: String): String =
        uniqueName(audioDirectory, preferred, "audio")

    fun uniquePhotoName(preferred: String): String =
        uniqueName(photoDirectory, preferred, "photo")

    private fun uniqueName(dir: File, preferred: String, fallbackPrefix: String): String {
        val safe = preferred.substringAfterLast('/').ifBlank { "${fallbackPrefix}.m4a" }
        if (!File(dir, safe).exists()) return safe
        val base = safe.substringBeforeLast('.', safe)
        val ext = safe.substringAfterLast('.', "")
        val suffix = System.currentTimeMillis().toString().takeLast(6) + Random.nextInt(100, 999)
        return if (ext.isBlank()) "${base}_$suffix" else "${base}_$suffix.$ext"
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

    fun audioContentUri(file: File): Uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )

    fun cameraContentUri(file: File): Uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )

    // ------------------------------------------------------------------ 복사

    /** 카메라 임시 파일을 앱 보관 폴더로 옮기고 파일 이름을 돌려준다. */
    fun commitCameraPhoto(temp: File): String? {
        if (!temp.exists() || temp.length() == 0L) return null
        val name = uniquePhotoName("photo_${System.currentTimeMillis()}.jpg")
        val target = File(photoDirectory, name)
        return runCatching {
            temp.copyTo(target, overwrite = true)
            temp.delete()
            name
        }.getOrNull()
    }

    /** 포토 피커 등 외부 URI의 사진을 앱 보관 폴더로 복사한다. */
    fun importPhoto(uri: Uri): String? {
        val name = uniquePhotoName("photo_${System.currentTimeMillis()}.jpg")
        val target = File(photoDirectory, name)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (target.length() == 0L) {
                target.delete()
                null
            } else {
                name
            }
        }.getOrNull()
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

    /** 백업 ZIP에서 꺼낸 사진 바이트를 저장하고 파일 이름을 돌려준다. */
    fun importPhoto(input: java.io.InputStream, preferredName: String): String? {
        val name = uniquePhotoName(preferredName)
        val target = File(photoDirectory, name)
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

    /** 이미 없는 파일은 성공으로 본다. 예외가 나도 false만 돌려주고 밖으로 던지지 않는다. */
    private fun deleteFile(file: File): Boolean {
        if (!file.exists()) return true
        return runCatching { file.delete() || !file.exists() }.getOrDefault(false)
    }

    // ------------------------------------------------------------------ 용량

    fun audioUsageBytes(): Long = directorySize(audioDirectory)

    fun photoUsageBytes(): Long = directorySize(photoDirectory)

    fun usageBytes(): Long = audioUsageBytes() + photoUsageBytes()

    private fun directorySize(dir: File): Long =
        dir.listFiles()?.sumOf { it.length() } ?: 0L

    companion object {
        const val DIR_AUDIO = "audio"
        const val DIR_PHOTOS = "photos"
        const val DIR_CAMERA = "camera"

        fun formatBytes(bytes: Long): String = when {
            bytes <= 0L -> "0 B"
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
            else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        }
    }
}
