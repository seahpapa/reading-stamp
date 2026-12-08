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
    fun `word search is a child and family screen, never a parent screen, and not a tab`() {
        assertTrue(NavigationPlan.showsWordSearch(UserRole.CHILD))
        assertFalse(NavigationPlan.showsWordSearch(UserRole.PARENT))
        // 아이 홈의 '단어 찾기' 입구로만 연다.
        assertFalse(UserRole.entries.any { role -> NavigationPlan.tabsFor(role).any { it.route == NavigationPlan.WORDS } })
    }

    @Test
    fun `가족 화면은 오늘 리딩·달력·확인하기·설정 네 탭이고 오늘 리딩에서 시작한다`() {
        val tabs = NavigationPlan.tabsFor(UserRole.FAMILY)
        assertEquals(listOf("오늘 리딩", "달력", "확인하기", "설정"), tabs.map { it.label })
        assertEquals(
            listOf(NavigationPlan.HOME, NavigationPlan.CALENDAR, NavigationPlan.REVIEW, NavigationPlan.SETTINGS),
            tabs.map { it.route }
        )
        assertEquals(NavigationPlan.HOME, NavigationPlan.startRouteFor(UserRole.FAMILY))
    }

    @Test
    fun `가족 화면은 녹음·단어 찾기·확인하기·설정을 모두 연다`() {
        assertTrue(NavigationPlan.showsRecording(UserRole.FAMILY))
        assertTrue(NavigationPlan.showsWordSearch(UserRole.FAMILY))
        assertTrue(NavigationPlan.showsReview(UserRole.FAMILY))
        assertTrue(NavigationPlan.showsSettings(UserRole.FAMILY))
    }

    @Test
    fun `아이 화면은 확인하기와 설정을 열지 않고 부모 화면은 녹음을 열지 않는다`() {
        assertFalse(NavigationPlan.showsReview(UserRole.CHILD))
        assertFalse(NavigationPlan.showsSettings(UserRole.CHILD))
        assertFalse(NavigationPlan.showsRecording(UserRole.PARENT))
        assertFalse(NavigationPlan.showsWordSearch(UserRole.PARENT))
    }

    @Test
    fun `부모 화면은 확인하기와 설정을 연다`() {
        // 부모 문을 켜면(1.3.0) 부모 화면의 확인하기·설정이 그대로 열려야 한다.
        assertTrue(NavigationPlan.showsReview(UserRole.PARENT))
        assertTrue(NavigationPlan.showsSettings(UserRole.PARENT))
    }

    @Test
    fun `부모 문이 꺼져 있으면 컨트롤러 역할과 상관없이 가족 화면이다`() {
        assertEquals(UserRole.FAMILY, NavigationPlan.roleFor(parentGate = false, controllerRole = UserRole.PARENT))
        assertEquals(UserRole.FAMILY, NavigationPlan.roleFor(parentGate = false, controllerRole = UserRole.CHILD))
        assertEquals(UserRole.PARENT, NavigationPlan.roleFor(parentGate = true, controllerRole = UserRole.PARENT))
        assertEquals(UserRole.CHILD, NavigationPlan.roleFor(parentGate = true, controllerRole = UserRole.CHILD))
    }

    @Test
    fun `detail route carries the session id`() {
        assertEquals("detail/abc-1", NavigationPlan.detail("abc-1"))
    }
}
