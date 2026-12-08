package com.syntaxerror.readingstamp.data.local

import com.syntaxerror.readingstamp.data.model.SyncState
import com.syntaxerror.readingstamp.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Room 마이그레이션 정의 확인.
 *
 *  - v1 → v2가 기존 기록을 지우는 파괴적 마이그레이션을 쓰지 않고 컬럼만 추가하는지
 *  - 내보낸 스키마(1.json/2.json/3.json)가 제 버전과 새 컬럼을 담았는지
 * 를 JVM에서 확인한다(기기 없이 돌릴 수 있는 범위). v2 → v3는 Migration2To3Test가 실제 DB 파일로 확인한다.
 */
class DatabaseMigrationsTest {

    @Test
    fun `migration goes from version 1 to version 2`() {
        assertEquals(1, DatabaseMigrations.MIGRATION_1_2.startVersion)
        assertEquals(2, DatabaseMigrations.MIGRATION_1_2.endVersion)
        assertEquals(2, DatabaseMigrations.ALL.size)
    }

    @Test
    fun `migration only adds the new columns`() {
        val sql = DatabaseMigrations.SQL_V1_TO_V2
        assertEquals(3, sql.size)
        sql.forEach { statement ->
            assertTrue(statement.startsWith("ALTER TABLE reading_sessions ADD COLUMN"))
            // DROP/DELETE로 기존 데이터를 지우지 않는다.
            assertFalse(statement.contains("DROP", ignoreCase = true))
            assertFalse(statement.contains("DELETE", ignoreCase = true))
        }
        assertTrue(sql.any { it.contains("checkedAt") })
        assertTrue(sql.any { it.contains("remoteId") })
        assertTrue(sql.any { it.contains("syncState") && it.contains("DEFAULT 'NONE'") })
    }

    @Test
    fun `exported schema v2 has the new session columns`() {
        val schema = File("schemas/com.syntaxerror.readingstamp.data.local.AppDatabase/2.json")
        assertTrue("스키마 2.json이 없습니다: ${schema.absolutePath}", schema.exists())
        val text = schema.readText()
        assertTrue(text.contains("\"version\": 2"))
        listOf("checkedAt", "remoteId", "syncState").forEach { column ->
            assertTrue("스키마에 $column 컬럼이 없습니다", text.contains("\"$column\""))
        }
        // 확인 취소를 표현하려면 checkedAt은 nullable이어야 한다.
        assertTrue(text.contains("\"columnName\": \"checkedAt\""))
        assertTrue(text.contains("\"notNull\": false"))
        // 마이그레이션 ALTER의 DEFAULT와 스키마 기대값이 같아야 Room 검증을 통과한다.
        assertTrue(text.contains("\"defaultValue\": \"'NONE'\""))
    }

    @Test
    fun `exported schema v3 is version 3`() {
        val schema = File("schemas/com.syntaxerror.readingstamp.data.local.AppDatabase/3.json")
        assertTrue("스키마 3.json이 없습니다: ${schema.absolutePath}", schema.exists())
        assertTrue(schema.readText().contains("\"version\": 3"))
    }

    @Test
    fun `exported schema v1 did not have the new columns`() {
        val old = File("schemas/com.syntaxerror.readingstamp.data.local.AppDatabase/1.json")
        assertTrue("스키마 1.json이 없습니다: ${old.absolutePath}", old.exists())
        val text = old.readText()
        assertFalse(text.contains("\"checkedAt\""))
        assertFalse(text.contains("\"remoteId\""))
    }

    @Test
    fun `stored role and sync state values survive round trip`() {
        assertEquals(UserRole.PARENT, UserRole.fromStorage("PARENT"))
        assertEquals(UserRole.CHILD, UserRole.fromStorage("CHILD"))
        assertEquals(UserRole.FAMILY, UserRole.fromStorage("FAMILY"))
        assertNull(UserRole.fromStorage(null))
        assertNull(UserRole.fromStorage("GUEST"))

        assertEquals(SyncState.NONE, SyncState.fromStorage(null))
        assertEquals(SyncState.PENDING, SyncState.fromStorage("PENDING"))
        assertEquals(SyncState.FAILED, SyncState.fromStorage("FAILED"))
    }
}
