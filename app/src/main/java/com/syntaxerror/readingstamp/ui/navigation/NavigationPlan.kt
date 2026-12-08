package com.syntaxerror.readingstamp.ui.navigation

import com.syntaxerror.readingstamp.data.model.UserRole

/** 하단 탭 하나의 계획(화면 없이 값으로만 표현해 JVM 테스트로 검증한다). */
data class TabPlan(val route: String, val label: String)

/**
 * 역할별 화면 구성 규칙.
 *
 * - 부모 모드: 확인하기 · 캘린더 · 설정 (녹음 화면 없음)
 * - 아이 모드: 오늘 리딩 · 내 달력 (설정 숨김)
 * - 가족 화면: 오늘 리딩 · 달력 · 확인하기 · 설정 (아이 화면에 부모 화면의 확인하기·설정을 더한 한 화면. 부모 문이 꺼져 있으면 이것이다)
 *
 * ReadingStampRoot가 이 계획을 아이콘·배지와 함께 BottomTab으로 바꿔 그린다.
 */
object NavigationPlan {
    const val HOME = "home"
    const val REVIEW = "review"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val DETAIL_PATTERN = "detail/{sessionId}"

    /** 단어 찾기와 찾아본 단어. 탭이 아니고 아이·가족 홈의 '단어 찾기' 입구로만 연다. */
    const val WORDS = "words"

    fun detail(sessionId: String): String = "detail/$sessionId"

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

        UserRole.FAMILY -> listOf(
            TabPlan(HOME, "오늘 리딩"),
            TabPlan(CALENDAR, "달력"),
            TabPlan(REVIEW, "확인하기"),
            TabPlan(SETTINGS, "설정")
        )
    }

    fun startRouteFor(role: UserRole): String = when (role) {
        UserRole.PARENT -> REVIEW
        UserRole.CHILD -> HOME
        UserRole.FAMILY -> HOME
    }

    /**
     * 부모 모드는 읽기 전용 확인 중심이므로 녹음 화면(오늘 리딩)을 노출하지 않는다.
     * 아이 화면과 가족 화면은 녹음을 연다.
     */
    fun showsRecording(role: UserRole): Boolean = role == UserRole.CHILD || role == UserRole.FAMILY

    /**
     * 단어 찾기는 아이 화면과 가족 화면에 둔다(숙제용, 부모 PIN과 상관없다). 부모 화면에는 없다.
     * 부모 문을 켜도 단어 찾기 화면에서 부모 화면으로 가는 길은 없다.
     */
    fun showsWordSearch(role: UserRole): Boolean = role == UserRole.CHILD || role == UserRole.FAMILY

    /** 확인하기는 부모 화면과 가족 화면에 있다. 아이 화면에는 없다. */
    fun showsReview(role: UserRole): Boolean = role == UserRole.PARENT || role == UserRole.FAMILY

    /** 설정은 부모 화면과 가족 화면에 있다. 아이 화면에는 없다. */
    fun showsSettings(role: UserRole): Boolean = role == UserRole.PARENT || role == UserRole.FAMILY

    /**
     * 지금 화면의 역할. 부모 문이 꺼져 있으면([parentGate] = false) 컨트롤러 역할과 상관없이 가족 화면이고,
     * 켜져 있으면 컨트롤러가 정한 역할(1.3.0)을 따른다.
     */
    fun roleFor(parentGate: Boolean, controllerRole: UserRole): UserRole =
        if (parentGate) controllerRole else UserRole.FAMILY
}
