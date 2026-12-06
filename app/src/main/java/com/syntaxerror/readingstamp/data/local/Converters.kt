package com.syntaxerror.readingstamp.data.local

import androidx.room.TypeConverter
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.SyncState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Room 컬럼 <-> Kotlin 타입 변환. */
class Converters {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @TypeConverter
    fun fromStringList(value: List<String>?): String =
        json.encodeToString(value ?: emptyList<String>())

    @TypeConverter
    fun toStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(value) }
            .getOrDefault(emptyList())
    }

    @TypeConverter
    fun fromCategory(value: ReadingCategory?): String = (value ?: ReadingCategory.ETC).name

    @TypeConverter
    fun toCategory(value: String?): ReadingCategory =
        value?.let { runCatching { ReadingCategory.valueOf(it) }.getOrNull() } ?: ReadingCategory.ETC

    @TypeConverter
    fun fromSticker(value: StickerType?): String = (value ?: StickerType.NONE).name

    @TypeConverter
    fun toSticker(value: String?): StickerType =
        value?.let { runCatching { StickerType.valueOf(it) }.getOrNull() } ?: StickerType.NONE

    @TypeConverter
    fun fromSyncState(value: SyncState?): String = (value ?: SyncState.NONE).name

    @TypeConverter
    fun toSyncState(value: String?): SyncState = SyncState.fromStorage(value)
}
