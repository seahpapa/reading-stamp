package com.syntaxerror.readingstamp.ui.parent

import com.syntaxerror.readingstamp.data.model.UserRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 한 기기 모드에서 지금 아이 화면인지 부모 화면인지 정한다(설계 6.11).
 *
 * - 처음엔 늘 아이 화면([UserRole.CHILD])이다. 역할은 저장하지 않으므로 앱을 새로 켜면 아이 화면부터다.
 * - 부모 PIN이나 복구 코드를 확인한 뒤 [unlock]하면 부모 화면이다. [lock]하면 바로 아이 화면이다.
 * - 부모 화면에서 [idleLimitMs](5분) 동안 손대지 않으면 [checkIdle]이 아이 화면으로 돌려놓는다. 5분은 잠금을 푼 때나
 *   마지막으로 [touch]한 때부터 센다. 5분이 지난 뒤의 [touch]는 시간을 늘리지 않고 아이 화면으로 돌려놓는다.
 * - 시간은 [elapsedMs](부팅 뒤 시간, 잠자는 동안도 흐른다)로 잰다. 기기 시계를 바꿔도 늘거나 줄지 않는다.
 *
 * 앱에 하나만 두고(ReadingStampApp) 화면 스레드에서 부른다.
 */
class ParentModeController(
    private val elapsedMs: () -> Long,
    private val idleLimitMs: Long = 5 * 60_000L
) {

    private val _role = MutableStateFlow(UserRole.CHILD)

    /** 지금 보일 화면. 처음엔 [UserRole.CHILD]. */
    val role: StateFlow<UserRole> = _role.asStateFlow()

    /** 마지막으로 잠금을 풀었거나 화면을 만진 때(부팅 뒤 시간). */
    private var lastTouchMs = 0L

    /** 부모 화면을 연다. 5분은 지금부터 센다. */
    @Synchronized
    fun unlock() {
        lastTouchMs = elapsedMs()
        _role.value = UserRole.PARENT
    }

    /** 바로 아이 화면으로 돌아간다. */
    @Synchronized
    fun lock() {
        _role.value = UserRole.CHILD
    }

    /**
     * 화면을 만졌다. 5분을 다시 센다. 다만 부모 화면인데 5분이 이미 지났으면 늘리지 않고 아이 화면으로 돌려놓는다.
     * 그래야 주기적인 [checkIdle]보다 손길이 먼저 와도(예: 분할 화면에서 다시 초점을 받는 손길) 5분이 지켜진다.
     */
    @Synchronized
    fun touch() {
        if (checkIdle()) return
        lastTouchMs = elapsedMs()
    }

    /** 부모 화면인데 마지막으로 만진 뒤 [idleLimitMs]가 지났으면 [lock]하고 true. 아니면 아무것도 하지 않고 false. */
    @Synchronized
    fun checkIdle(): Boolean {
        if (_role.value != UserRole.PARENT) return false
        if (elapsedMs() - lastTouchMs < idleLimitMs) return false
        lock()
        return true
    }
}
