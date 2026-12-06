package com.syntaxerror.readingstamp.ui.navigation

import com.syntaxerror.readingstamp.data.model.UserRole

/** 하단 탭 하나의 계획(화면 없이 값으로만 표현해 JVM 테스트로 검증한다). */
data class TabPlan(val route: String, val label: String)

/**
 * 역할별 화면 구성 규칙.
 *
 * - 부모 모드: 확인하기 · 캘린더 · 설정 (녹음 화면 없음)
 * - 아이 모드: 오늘 리딩 · 내 달력 (설정 숨김)
 *
 * ReadingStampRoot가 이 계획을 아이콘·배지와 함께 BottomTab으로 바꿔 그린다.
 */
object NavigationPlan {
    const val HOME = "home"
    const val REVIEW = "review"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val DETAIL_PATTERN = "detail/{sessionId}"

    fun detail(sessionId: Long): String = "detail/$sessionId"

    fun tabsFor(role: UserRole): List<TabPlan> = when (role) {
        UserRole.PARENT -> listOf(
            TabPlan(REVIEW, "확인하기"),
            TabPlan(CALENDAR, "캘린더"),
            TabPlan(SETTINGS, "설정")
        )

        UserRole.CHILD -> listOf(
            TabPlan(HOME, "오늘 리딩"),
            TabPlan(CALENDAR, "내 달력")
        )
    }

    fun startRouteFor(role: UserRole): String = when (role) {
        UserRole.PARENT -> REVIEW
        UserRole.CHILD -> HOME
    }

    /** 부모 모드는 읽기 전용 확인 중심이므로 녹음 화면(오늘 리딩)을 노출하지 않는다. */
    fun showsRecording(role: UserRole): Boolean = role == UserRole.CHILD

    /** 역할 전환에 부모 잠금 퀴즈가 필요한지(항상 필요). */
    fun requiresParentQuizForSwitch(): Boolean = true
}
