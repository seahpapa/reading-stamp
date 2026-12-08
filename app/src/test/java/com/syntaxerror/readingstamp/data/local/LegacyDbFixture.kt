package com.syntaxerror.readingstamp.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * 시험용 v2(1.2) DB 파일을 만든다.
 *
 * 1.2가 내보낸 스키마(2.json)의 표·색인 정의와 setupQueries를 그대로 실행하므로, 1.2 앱이 쓰던 DB와 같은 모양이다.
 * 옛 행은 1.2의 Room이 저장하던 모양 그대로 넣는다(사진 이름 목록은 [Converters]의 JSON, 확인 여부는 0·1).
 */
object LegacyDbFixture {

    private const val SCHEMA_V2 = "schemas/com.syntaxerror.readingstamp.data.local.AppDatabase/2.json"

    fun create(context: Context, name: String, profiles: List<LegacyProfile>, sessions: List<LegacySession>) {
        val schema = Json.parseToJsonElement(File(SCHEMA_V2).readText()).jsonObject.getValue("database").jsonObject
        val createSql = schema.getValue("entities").jsonArray.flatMap { element ->
            val entity = element.jsonObject
            val table = entity.text("tableName")
            val indices = entity.getValue("indices").jsonArray.map { it.jsonObject.text("createSql") }
            (listOf(entity.text("createSql")) + indices).map { it.replace("\${TABLE_NAME}", table) }
        }
        val setupQueries = schema.getValue("setupQueries").jsonArray.map { it.jsonPrimitive.content }

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(DatabaseMigrations.VERSION_V2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    (createSql + setupQueries).forEach(db::execSQL)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).use { helper ->
            val db = helper.writableDatabase
            profiles.forEach { db.insert("child_profiles", SQLiteDatabase.CONFLICT_ABORT, it.toValues()) }
            sessions.forEach { db.insert("reading_sessions", SQLiteDatabase.CONFLICT_ABORT, it.toValues()) }
        }
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun LegacyProfile.toValues() = ContentValues().apply {
        put("id", id)
        put("name", name)
        put("dailyGoalMin", dailyGoalMin)
        put("weeklyGoalDays", weeklyGoalDays)
        put("createdAt", createdAt)
    }

    /** remoteId(null)와 syncState('NONE')는 넣지 않아 스키마 기본값을 쓴다. 1.2에서도 늘 그 값이었다. */
    private fun LegacySession.toValues() = ContentValues().apply {
        put("id", id)
        put("profileId", profileId)
        put("date", date)
        put("category", category)
        put("title", title)
        put("audioPath", audioPath)
        put("durationSec", durationSec)
        put("photoPaths", Converters().fromStringList(photoPaths))
        put("extractedText", extractedText)
        put("parentChecked", if (parentChecked) 1 else 0)
        put("stickerType", stickerType)
        put("parentNote", parentNote)
        put("checkedAt", checkedAt)
        put("selfRating", selfRating)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
    }
}
