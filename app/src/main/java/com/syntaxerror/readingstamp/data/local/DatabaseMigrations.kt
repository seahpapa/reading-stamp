package com.syntaxerror.readingstamp.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room 스키마 마이그레이션.
 *
 * v1(1.0/1.1) → v2(1.2, 역할 분리): 확인 시각·동기화 대비 컬럼만 추가한다.
 * 기존 기록(녹음·사진·확인 상태)은 그대로 보존한다. 파괴적 마이그레이션은 쓰지 않는다.
 */
object DatabaseMigrations {

    const val VERSION_V1 = 1
    const val VERSION_V2 = 2

    const val ADD_CHECKED_AT =
        "ALTER TABLE reading_sessions ADD COLUMN checkedAt INTEGER"
    const val ADD_REMOTE_ID =
        "ALTER TABLE reading_sessions ADD COLUMN remoteId TEXT"
    const val ADD_SYNC_STATE =
        "ALTER TABLE reading_sessions ADD COLUMN syncState TEXT NOT NULL DEFAULT 'NONE'"

    /** v1 → v2에서 실행하는 SQL 목록(테스트에서 컬럼 누락을 검사한다). */
    val SQL_V1_TO_V2: List<String> = listOf(ADD_CHECKED_AT, ADD_REMOTE_ID, ADD_SYNC_STATE)

    val MIGRATION_1_2: Migration = object : Migration(VERSION_V1, VERSION_V2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            SQL_V1_TO_V2.forEach(db::execSQL)
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
