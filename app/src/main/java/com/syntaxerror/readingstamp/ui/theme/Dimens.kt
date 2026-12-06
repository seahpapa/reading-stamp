package com.syntaxerror.readingstamp.ui.theme

import androidx.compose.ui.unit.dp

/**
 * 화면에서 반복되는 간격·모서리·높이 토큰.
 * v1.1 목업 기준이며, 새 화면도 여기 값을 우선 쓴다.
 * (다음 단계의 아이/부모 모드 화면도 같은 값을 공유한다.)
 */
object Dimens {
    val screenPadding = 16.dp
    val screenTop = 14.dp
    val screenBottom = 28.dp
    val cardGap = 14.dp

    val cardCorner = 20.dp
    val cardBorder = 1.dp
    val cardPaddingH = 18.dp
    val cardPaddingV = 16.dp

    val fieldCorner = 14.dp
    val smallCorner = 12.dp
    val chipCorner = 50.dp
    val chipHeight = 42.dp
    val chipHeightSm = 38.dp
    val touchMin = 44.dp
    val buttonCorner = 14.dp
    val buttonHeight = 54.dp
    val bottomBarHeight = 58.dp

    val iconSm = 16.dp
    val iconMd = 18.dp
    val iconLg = 20.dp
}
