package com.syntaxerror.readingstamp.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.syntaxerror.readingstamp.data.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 아래 탭([RoleBottomBar])으로 탭 사이를 오간다. RoleNavigation처럼 역할의 탭 화면을 NavHost에 두고 그 아래에 아래 탭을 그린다.
 * 작업 15 기기 확인 F2: 첫 탭이 아닌 탭에서 첫 탭(아이 '오늘 리딩', 부모 '확인하기')을 누르면 그대로 머물렀다.
 */
@RunWith(RobolectricTestRunner::class)
class RoleBottomBarTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var navController: NavHostController

    @Test
    fun `아이 화면 — 내 달력에서 오늘 리딩 탭을 누르면 오늘 리딩으로 돌아간다`() {
        showTabs(UserRole.CHILD)

        compose.onNodeWithText("내 달력").performClick()
        assertEquals(NavigationPlan.CALENDAR, currentRoute())

        compose.onNodeWithText("오늘 리딩").performClick()
        assertEquals(NavigationPlan.HOME, currentRoute())
        // 첫 탭으로 돌아오면 그 위에 쌓인 화면이 없다(뒤로 가기는 앱을 닫는다).
        assertEquals(null, compose.runOnIdle { navController.previousBackStackEntry?.destination?.route })
    }

    @Test
    fun `부모 화면 — 캘린더에서 확인하기로 돌아가고 설정과 캘린더 사이도 오간다`() {
        showTabs(UserRole.PARENT)

        compose.onNodeWithText("캘린더").performClick()
        assertEquals(NavigationPlan.CALENDAR, currentRoute())
        compose.onNodeWithText("확인하기").performClick()
        assertEquals(NavigationPlan.REVIEW, currentRoute())
        compose.onNodeWithText("설정").performClick()
        assertEquals(NavigationPlan.SETTINGS, currentRoute())
        compose.onNodeWithText("캘린더").performClick()
        assertEquals(NavigationPlan.CALENDAR, currentRoute())
        compose.onNodeWithText("확인하기").performClick()
        assertEquals(NavigationPlan.REVIEW, currentRoute())
    }

    @Test
    fun `가족 화면 — 달력·확인하기·설정 사이를 오가고 첫 탭 오늘 리딩으로 돌아온다`() {
        showTabs(UserRole.FAMILY)

        compose.onNodeWithText("달력").performClick()
        assertEquals(NavigationPlan.CALENDAR, currentRoute())
        compose.onNodeWithText("확인하기").performClick()
        assertEquals(NavigationPlan.REVIEW, currentRoute())
        compose.onNodeWithText("설정").performClick()
        assertEquals(NavigationPlan.SETTINGS, currentRoute())

        compose.onNodeWithText("오늘 리딩").performClick()
        assertEquals(NavigationPlan.HOME, currentRoute())
        // 첫 탭으로 돌아오면 그 위에 쌓인 화면이 없다(뒤로 가기는 앱을 닫는다).
        assertEquals(null, compose.runOnIdle { navController.previousBackStackEntry?.destination?.route })
    }

    /** [role]의 탭 화면을 NavHost에 두고 그 아래에 아래 탭을 그린다. 화면 글자는 탭 이름과 겹치지 않게 경로로 쓴다. */
    private fun showTabs(role: UserRole) {
        compose.setContent {
            navController = rememberNavController()
            val tabs = remember { buildTabs(role, pendingCount = 0) }
            Column {
                NavHost(
                    navController = navController,
                    startDestination = NavigationPlan.startRouteFor(role),
                    modifier = Modifier.weight(1f)
                ) {
                    for (tab in tabs) {
                        composable(tab.route) { Text("screen ${tab.route}") }
                    }
                }
                RoleBottomBar(navController = navController, tabs = tabs)
            }
        }
    }

    private fun currentRoute(): String? = compose.runOnIdle { navController.currentDestination?.route }
}
