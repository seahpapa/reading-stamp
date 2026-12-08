package com.syntaxerror.readingstamp.security

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * commit() 결과를 정할 수 있고 edit()·commit() 횟수를 세는 SharedPreferences. 값은 진짜 저장소에 들어간다.
 *
 * [commitResult]가 false면 진짜 SharedPreferences가 디스크에 못 썼을 때처럼, 값은 메모리에 들어가는데 commit()만 false를 돌려준다.
 */
private class RecordingPrefs(
    private val real: SharedPreferences,
    var commitResult: Boolean = true
) : SharedPreferences by real {

    var editCalls = 0
    var commitCalls = 0

    override fun edit(): SharedPreferences.Editor {
        editCalls++
        return RecordingEditor(real.edit())
    }

    private inner class RecordingEditor(
        private val delegate: SharedPreferences.Editor
    ) : SharedPreferences.Editor by delegate {

        // 이어 부르는 putLong(..).commit()도 이 편집기의 commit()을 타도록 자기 자신을 돌려준다.
        override fun putString(key: String, value: String?): SharedPreferences.Editor {
            delegate.putString(key, value)
            return this
        }

        override fun putLong(key: String, value: Long): SharedPreferences.Editor {
            delegate.putLong(key, value)
            return this
        }

        override fun remove(key: String): SharedPreferences.Editor {
            delegate.remove(key)
            return this
        }

        override fun commit(): Boolean {
            commitCalls++
            delegate.commit()
            return commitResult
        }
    }
}

/** 진짜 SharedPreferences 저장소 시험(Robolectric). 파일 이름과, 다시 열어도 값이 남는지, 못 썼을 때 어떻게 되는지를 본다. */
@RunWith(RobolectricTestRunner::class)
class SharedPrefsParentLockStorageTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun realPrefs(): SharedPreferences =
        context.getSharedPreferences("parent_lock", Context.MODE_PRIVATE)

    @Test
    fun `문자열과 숫자는 저장소를 다시 열어도 읽힌다`() {
        val storage = SharedPrefsParentLockStorage(context)
        storage.putString("pin_hash", "AbC+/9==")
        storage.putLong("last_fail_wall", 1_700_000_000_123L)

        val reopened = SharedPrefsParentLockStorage(context)

        assertEquals("AbC+/9==", reopened.getString("pin_hash"))
        assertEquals(1_700_000_000_123L, reopened.getLong("last_fail_wall"))
    }

    @Test
    fun `없는 값은 문자열은 null, 숫자는 0이고 null을 넣으면 키가 지워진다`() {
        val storage = SharedPrefsParentLockStorage(context)
        assertNull(storage.getString("pin_salt"))
        assertEquals(0L, storage.getLong("fail_count"))

        storage.putString("pin_salt", "xyz")
        assertEquals("xyz", storage.getString("pin_salt"))
        storage.putString("pin_salt", null)
        assertNull(storage.getString("pin_salt"))
        assertFalse(context.getSharedPreferences("parent_lock", Context.MODE_PRIVATE).contains("pin_salt"))
    }

    @Test
    fun `값은 parent_lock 파일에 담긴다`() {
        SharedPrefsParentLockStorage(context).putString("pin_salt", "xyz")

        val prefs = context.getSharedPreferences("parent_lock", Context.MODE_PRIVATE)
        assertEquals("xyz", prefs.getString("pin_salt", null))
    }

    @Test
    fun `새로 연 저장소로도 PIN과 잠금이 이어진다`() {
        val clock = object : LockClock {
            var wall = 1_700_000_000_000L
            var elapsed = 10_000_000L
            override fun wallMs(): Long = wall
            override fun elapsedMs(): Long = elapsed
        }
        val first = ParentLock(SharedPrefsParentLockStorage(context), clock)
        first.createPin("1234")
        repeat(5) { first.verifyPin("9999") }

        // 앱을 다시 켠 것처럼 저장소도 ParentLock도 새로 만든다.
        val second = ParentLock(SharedPrefsParentLockStorage(context), clock)

        assertTrue(second.isPinSet())
        assertEquals(60_000L, second.lockRemainingMs())
        assertEquals(VerifyResult.Locked(60_000L), second.verifyPin("1234"))
        clock.wall += 60_000L
        clock.elapsed += 60_000L
        assertEquals(VerifyResult.Ok, second.verifyPin("1234"))
    }

    @Test
    fun `디스크에 못 쓰면 어떤 쓰기든 예외를 던진다`() {
        val storage = SharedPrefsParentLockStorage(RecordingPrefs(realPrefs(), commitResult = false))

        assertThrows(IOException::class.java) { storage.putString("pin_hash", "x") }
        assertThrows(IOException::class.java) { storage.putLong("fail_count", 3L) }
        assertThrows(IOException::class.java) {
            storage.putAll(
                strings = mapOf("pin_salt" to "s", "pin_hash" to "h"),
                longs = mapOf("fail_count" to 1L)
            )
        }
    }

    @Test
    fun `못 쓴 쓰기는 읽어 보면 아무것도 바뀌지 않은 채다`() {
        val prefs = RecordingPrefs(realPrefs())
        val storage = SharedPrefsParentLockStorage(prefs)
        storage.putAll(strings = mapOf("pin_hash" to "old"), longs = mapOf("fail_count" to 2L))

        prefs.commitResult = false
        assertThrows(IOException::class.java) {
            storage.putAll(
                strings = mapOf("pin_hash" to "new", "pin_salt" to "salt"),
                longs = mapOf("fail_count" to 3L, "last_fail_wall" to 9L)
            )
        }

        // commit()이 false여도 SharedPreferences는 메모리에 새 값을 남긴다. 저장소가 그걸 되돌려서
        // 던진 쓰기는 없던 일이 된다. 안 그러면 "만들었다고 안 했는데 PIN이 있는" 상태가 된다.
        assertEquals("old", storage.getString("pin_hash"))
        assertNull(storage.getString("pin_salt"))
        assertEquals(2L, storage.getLong("fail_count"))
        assertFalse(prefs.contains("last_fail_wall"))
    }

    @Test
    fun `여러 값은 편집 한 번 commit 한 번으로 쓰고 null은 키를 지운다`() {
        val prefs = RecordingPrefs(realPrefs())
        val storage = SharedPrefsParentLockStorage(prefs)
        storage.putString("pin_salt", "old")
        prefs.editCalls = 0
        prefs.commitCalls = 0

        storage.putAll(
            strings = mapOf("pin_salt" to null, "pin_hash" to "h", "recovery_hash" to "r"),
            longs = mapOf("fail_count" to 0L, "last_fail_wall" to 7L)
        )

        assertEquals(1, prefs.editCalls)
        assertEquals(1, prefs.commitCalls)
        assertNull(storage.getString("pin_salt"))
        assertEquals("h", storage.getString("pin_hash"))
        assertEquals("r", storage.getString("recovery_hash"))
        assertEquals(0L, storage.getLong("fail_count"))
        assertEquals(7L, storage.getLong("last_fail_wall"))
        // 다시 열어도 그대로다.
        val reopened = SharedPrefsParentLockStorage(context)
        assertEquals("h", reopened.getString("pin_hash"))
        assertEquals(7L, reopened.getLong("last_fail_wall"))
    }

    @Test
    fun `디스크에 못 쓰면 틀린 PIN도 틀렸다는 결과 대신 예외가 나간다`() {
        val prefs = RecordingPrefs(realPrefs())
        val clock = object : LockClock {
            override fun wallMs(): Long = 1_700_000_000_000L
            override fun elapsedMs(): Long = 10_000_000L
        }
        val lock = ParentLock(SharedPrefsParentLockStorage(prefs), clock)
        lock.createPin("1234")

        prefs.commitResult = false

        // 못 쓴 틀림이 Wrong(4)로 나가면 앱을 끄고 다시 해서 횟수를 되돌릴 수 있다. 결과가 나가지 않게 막는다.
        assertThrows(IOException::class.java) { lock.verifyPin("9999") }
        assertThrows(IOException::class.java) { lock.changePin("1234", "654321") }
    }
}
