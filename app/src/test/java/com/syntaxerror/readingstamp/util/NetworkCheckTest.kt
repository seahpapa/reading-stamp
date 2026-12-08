package com.syntaxerror.readingstamp.util

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

/** 번역 데이터를 받으러 나서도 되는지 보는 연결 확인. 시스템의 기본 망이 인터넷을 쓸 수 있는지만 본다. */
@RunWith(RobolectricTestRunner::class)
class NetworkCheckTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val manager: ConnectivityManager = context.getSystemService(ConnectivityManager::class.java)

    @Test
    fun `기본 망이 인터넷을 쓸 수 있으면 연결된 것이다`() {
        val network = manager.activeNetwork
        assertNotNull(network)
        shadowOf(manager).setNetworkCapabilities(network, capabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET))

        assertTrue(NetworkCheck.isOnline(context))
    }

    @Test
    fun `기본 망이 인터넷을 쓸 수 없다고 하면 연결이 없는 것이다`() {
        val network = manager.activeNetwork
        shadowOf(manager).setNetworkCapabilities(network, capabilities(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))

        assertFalse(NetworkCheck.isOnline(context))
    }

    @Test
    fun `기본 망이 없으면 비행기 모드처럼 연결이 없는 것이다`() {
        shadowOf(manager).setActiveNetworkInfo(null)

        assertFalse(NetworkCheck.isOnline(context))
    }

    private fun capabilities(vararg wanted: Int): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        for (capability in wanted) shadowOf(capabilities).addCapability(capability)
        return capabilities
    }
}
