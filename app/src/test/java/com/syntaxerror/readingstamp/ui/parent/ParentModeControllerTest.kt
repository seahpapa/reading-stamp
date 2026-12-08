package com.syntaxerror.readingstamp.ui.parent

import com.syntaxerror.readingstamp.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 한 기기 모드의 아이 화면·부모 화면 바꾸기 시험. 가짜 시계(부팅 뒤 시간)를 손으로 돌린다. */
class ParentModeControllerTest {

    private var now = 50_000_000L
    private val controller = ParentModeController(elapsedMs = { now })

    private fun pass(minutes: Int, seconds: Int = 0) {
        now += minutes * 60_000L + seconds * 1_000L
    }

    @Test
    fun `처음엔 아이 화면이다`() {
        assertEquals(UserRole.CHILD, controller.role.value)

        // 아이 화면은 오래 두어도 바뀌지 않는다.
        pass(30)
        assertFalse(controller.checkIdle())
        assertEquals(UserRole.CHILD, controller.role.value)
    }

    @Test
    fun `잠금을 풀면 부모 화면`() {
        // 아이가 마지막으로 만지고 10분 뒤에 부모가 잠금을 푼다. 5분은 푼 때부터 센다.
        controller.touch()
        pass(10)
        controller.unlock()

        assertEquals(UserRole.PARENT, controller.role.value)
        assertFalse(controller.checkIdle())
        assertEquals(UserRole.PARENT, controller.role.value)
    }

    @Test
    fun `5분 손대지 않으면 아이 화면으로 돌아간다`() {
        controller.unlock()

        pass(4, 59)
        assertFalse(controller.checkIdle())
        assertEquals(UserRole.PARENT, controller.role.value)

        pass(0, 1)
        assertTrue(controller.checkIdle())
        assertEquals(UserRole.CHILD, controller.role.value)

        // 이미 아이 화면이면 돌려놓을 것이 없다.
        assertFalse(controller.checkIdle())
    }

    @Test
    fun `손대면 5분을 다시 센다`() {
        controller.unlock()
        pass(4)
        controller.touch()

        // 푼 지 8분이지만 마지막으로 만진 지는 4분이다.
        pass(4)
        assertFalse(controller.checkIdle())
        assertEquals(UserRole.PARENT, controller.role.value)

        // 마지막으로 만진 지 5분.
        pass(1)
        assertTrue(controller.checkIdle())
        assertEquals(UserRole.CHILD, controller.role.value)
    }

    @Test
    fun `5분이 지난 뒤의 손길은 부모 화면을 늘리지 않고 아이 화면으로 돌려놓는다`() {
        controller.unlock()
        pass(5)

        // 15초마다 보는 검사보다 손길이 먼저 왔다(분할 화면에서 다시 초점을 받는 손길도 같다).
        controller.touch()

        assertEquals(UserRole.CHILD, controller.role.value)
        // 그 뒤로 계속 만져도 아이 화면 그대로다.
        pass(0, 10)
        controller.touch()
        assertEquals(UserRole.CHILD, controller.role.value)
    }

    @Test
    fun `lock은 바로 아이 화면`() {
        controller.unlock()
        controller.lock()

        assertEquals(UserRole.CHILD, controller.role.value)
        // 다시 부모 화면이 되려면 잠금을 또 풀어야 한다.
        pass(6)
        assertFalse(controller.checkIdle())
        assertEquals(UserRole.CHILD, controller.role.value)
    }
}
