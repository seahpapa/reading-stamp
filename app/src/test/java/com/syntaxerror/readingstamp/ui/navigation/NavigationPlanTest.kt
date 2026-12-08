package com.syntaxerror.readingstamp.ui.navigation

import com.syntaxerror.readingstamp.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 역할별 화면 구성 규칙 테스트. */
class NavigationPlanTest {

    @Test
    fun `parent mode has review, calendar and settings tabs`() {
        val tabs = NavigationPlan.tabsFor(UserRole.PARENT)
        assertEquals(listOf("확인하기", "캘린더", "설정"), tabs.map { it.label })
        assertEquals(
            listOf(NavigationPlan.REVIEW, NavigationPlan.CALENDAR, NavigationPlan.SETTINGS),
            tabs.map { it.route }
        )
    }

    @Test
    fun `child mode has today reading and my calendar only`() {
        val tabs = NavigationPlan.tabsFor(UserRole.CHILD)
        assertEquals(listOf("오늘 리딩", "내 달력"), tabs.map { it.label })
        assertEquals(listOf(NavigationPlan.HOME, NavigationPlan.CALENDAR), tabs.map { it.route })
        // 설정 탭은 아이 모드에서 숨긴다.
        assertFalse(tabs.any { it.route == NavigationPlan.SETTINGS })
    }

    @Test
    fun `start destination follows the role`() {
        assertEquals(NavigationPlan.REVIEW, NavigationPlan.startRouteFor(UserRole.PARENT))
        assertEquals(NavigationPlan.HOME, NavigationPlan.startRouteFor(UserRole.CHILD))
    }

    @Test
    fun `parent mode never exposes the recording screen`() {
        assertFalse(NavigationPlan.showsRecording(UserRole.PARENT))
        assertTrue(NavigationPlan.showsRecording(UserRole.CHILD))
    }

    @Test
    fun `word search is a child screen only and not a tab`() {
        assertTrue(NavigationPlan.showsWordSearch(UserRole.CHILD))
        assertFalse(NavigationPlan.showsWordSearch(UserRole.PARENT))
        // 아이 홈의 '단어 찾기' 입구로만 연다.
        assertFalse(UserRole.entries.any { role -> NavigationPlan.tabsFor(role).any { it.route == NavigationPlan.WORDS } })
    }

    @Test
    fun `detail route carries the session id`() {
        assertEquals("detail/abc-1", NavigationPlan.detail("abc-1"))
    }
}
