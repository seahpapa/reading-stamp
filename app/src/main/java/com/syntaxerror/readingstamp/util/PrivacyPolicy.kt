package com.syntaxerror.readingstamp.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 공개된 개인정보 처리방침 페이지의 주소(1.3.4). 코드에서 이 주소를 적은 곳은 여기 하나다. 설정 맨 아래의 "개인정보 처리방침 보기"
 * 줄이 [openPrivacyPolicy]로 연다. 앱이 밖으로 여는 주소는 이것 하나뿐이다(단어와 문장은 기기 밖으로 나가지 않는다, R9).
 */
const val PRIVACY_POLICY_URL = "https://seahpapa.github.io/reading-stamp/privacy.html"

/**
 * 기본 브라우저로 개인정보 처리방침 페이지를 연다. 열었으면 true다. 열 브라우저가 없는 기기에서는 던지지 않고 false를 돌려주니,
 * 부른 화면이 짧은 안내를 보이면 된다. 액티비티가 아닌 컨텍스트로 불러도 열리게, 그때는 새 작업으로 띄운다.
 */
fun openPrivacyPolicy(context: Context): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
