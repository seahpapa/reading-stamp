package com.syntaxerror.readingstamp.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * 지금 인터넷에 연결돼 있는지 본다. 번역 데이터를 받으러 나서도 되는지, 그리고 받는 동안 연결이 끊긴 채로 있는지 정하는 데만
 * 쓴다(연결 상태를 확인할 뿐 우리 코드가 인터넷으로 무엇을 보내지는 않는다).
 */
object NetworkCheck {

    /**
     * 시스템의 기본 망이 있고 그 망이 인터넷을 쓸 수 있다고 하면 true다. 비행기 모드처럼 기본 망이 없으면 false다.
     * 시스템에 물어보지 못하면(예외) 연결된 것으로 본다. 막지 말고 받아 보면 되기 때문이다.
     * 연결 상태를 읽는 권한(ACCESS_NETWORK_STATE)은 media3와 ML Kit의 매니페스트가 가져온다.
     */
    fun isOnline(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)
}
