package com.syntaxerror.readingstamp.ui.navigation

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.model.UserRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 역할(아이·부모)마다 따로 두는 ViewModel 저장소(작업 끝 검토 I11). 역할을 바꾸면 옛 역할 화면들의 ViewModel이
 * 모두 onCleared를 받아 녹음·글자 읽기를 붙잡거나 재생기·원어민 읽기를 쌓아 두지 않는다. 화면이 돌아갈 때는
 * 역할이 그대로라 지우지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
class RoleViewModelStoresTest {

    /** 지워졌는지(onCleared) 볼 수 있는 ViewModel. */
    class Probe : ViewModel() {
        var cleared = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private val probes = viewModelFactory { initializer { Probe() } }

    @Test
    fun `역할을 바꾸면 옛 역할의 ViewModel만 지우고 다시 오면 새로 만든다`() {
        val stores = RoleViewModelStores()
        val child = ViewModelProvider(stores.storeFor(UserRole.CHILD), probes)[Probe::class.java]
        val parent = ViewModelProvider(stores.storeFor(UserRole.PARENT), probes)[Probe::class.java]
        // 화면이 돌아가 같은 역할의 저장소를 다시 찾으면 같은 저장소다(ViewModel이 남는다).
        assertSame(child, ViewModelProvider(stores.storeFor(UserRole.CHILD), probes)[Probe::class.java])

        stores.clear(UserRole.CHILD)

        assertTrue(child.cleared)
        assertFalse(parent.cleared)
        // 아이 화면으로 다시 오면 새 저장소, 새 ViewModel이다.
        val again = ViewModelProvider(stores.storeFor(UserRole.CHILD), probes)[Probe::class.java]
        assertNotSame(child, again)
        assertFalse(again.cleared)
    }

    @Test
    fun `역할을 바꾸면 내비게이션 화면들의 ViewModel도 지운다`() {
        // NavHost는 받은 저장소(역할 저장소) 안에 화면마다의 저장소를 둔다. 탭을 옮겨 저장해 둔 화면도 같다.
        val stores = RoleViewModelStores()
        val navController = navController(stores.storeFor(UserRole.CHILD))
        val home = ViewModelProvider(navController.getBackStackEntry(NavigationPlan.HOME), probes)[Probe::class.java]
        navController.navigate(NavigationPlan.detail("session-1"))
        val detail = ViewModelProvider(navController.currentBackStackEntry!!, probes)[Probe::class.java]

        stores.clear(UserRole.CHILD)

        assertTrue(home.cleared)
        assertTrue(detail.cleared)
    }

    @Test
    fun `앱 화면이 끝나면 모든 역할의 ViewModel을 지운다`() {
        val activity = ViewModelStore()
        val stores = ViewModelProvider(activity, viewModelFactory { initializer { RoleViewModelStores() } })[
            RoleViewModelStores::class.java
        ]
        val child = ViewModelProvider(stores.storeFor(UserRole.CHILD), probes)[Probe::class.java]
        val parent = ViewModelProvider(stores.storeFor(UserRole.PARENT), probes)[Probe::class.java]

        activity.clear()

        assertTrue(child.cleared)
        assertTrue(parent.cleared)
    }

    /** 앱의 아이 화면 줄기처럼 아이 홈에서 시작하는 NavController. 화면은 그리지 않는다. */
    private fun navController(store: ViewModelStore): NavHostController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val host = object : LifecycleOwner {
            val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = registry
        }
        return NavHostController(context).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
            setLifecycleOwner(host)
            setViewModelStore(store)
            graph = createGraph(startDestination = NavigationPlan.HOME) {
                composable(NavigationPlan.HOME) {}
                composable(NavigationPlan.DETAIL_PATTERN) {}
            }
        }
    }
}
