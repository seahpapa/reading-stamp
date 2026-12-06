package com.syntaxerror.readingstamp.ui.components

import com.syntaxerror.readingstamp.ui.theme.Dimens
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.exifinterface.media.ExifInterface
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.ui.theme.Amber
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.PhotoPlaceholder
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.SuccessBorder
import com.syntaxerror.readingstamp.ui.theme.SuccessSoft
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ------------------------------------------------------------------ 카드/레이아웃

/** 목업 카드: 흰색 · 20dp 모서리 · 옅은 테두리 · 그림자 없음. */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    color: Color = CardWhite,
    borderColor: Color = CardBorder,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(horizontal = Dimens.cardPaddingH, vertical = Dimens.cardPaddingV),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cardCorner),
        color = color,
        border = BorderStroke(Dimens.cardBorder, borderColor)
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionTitle(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextMain
            )
            if (subtitle != null) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSub
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun Pill(
    text: String,
    color: Color,
    textColor: Color = Color.White,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.SemiBold
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            fontWeight = fontWeight
        )
    }
}

/** 초록 '완료' 알약. */
@Composable
fun DonePill(text: String = "완료", modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = SuccessSoft,
        border = BorderStroke(1.dp, SuccessBorder)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Success,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** 회색 '대기' 알약. */
@Composable
fun WaitingPill(text: String = "확인 대기중", modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = BlueSoft
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Blue,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun EmptyState(
    emoji: String,
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = emoji, fontSize = 40.sp)
        Spacer(Modifier.height(8.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = TextSub,
            modifier = Modifier.padding(horizontal = 18.dp)
        )
    }
}

// ------------------------------------------------------------------ 카테고리

@Composable
fun CategoryChip(
    category: ReadingCategory,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) Blue else CardWhite,
        border = if (selected) null else BorderStroke(1.dp, CardBorder),
        modifier = Modifier.heightIn(min = Dimens.chipHeight)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = category.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) Color.White else TextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 날짜별 기록 카드에 붙는 작은 유형 표시. */
@Composable
fun CategoryTag(category: ReadingCategory, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = BlueSoft
    ) {
        Text(
            text = category.label,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Blue,
            fontWeight = FontWeight.Medium
        )
    }
}

// ------------------------------------------------------------------ 별점 / 스티커

@Composable
fun StarRatingSelector(
    rating: Int,
    onRatingChange: (Int) -> Unit,
    starSize: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        (1..3).forEach { index ->
            Icon(
                imageVector = if (index <= rating) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = "${index}점",
                tint = if (index <= rating) Amber else CardBorder,
                modifier = Modifier
                    .size(starSize)
                    .padding(horizontal = 4.dp)
                    .clickable { onRatingChange(if (rating == index) 0 else index) }
            )
        }
    }
}

@Composable
fun StarRatingDisplay(
    rating: Int,
    starSize: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    if (rating <= 0) return
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { index ->
            Icon(
                imageVector = if (index < rating) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = null,
                tint = if (index < rating) Amber else CardBorder,
                modifier = Modifier.size(starSize)
            )
        }
    }
}

/** 부모 칭찬 스티커. 목업처럼 글자만 있는 칩 3개. */
@Composable
fun StickerPicker(
    selected: StickerType,
    enabled: Boolean,
    onSelect: (StickerType) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(StickerType.THUMBS_UP, StickerType.CLAP, StickerType.STAR).forEach { sticker ->
            val isSelected = selected == sticker
            Surface(
                onClick = { onSelect(sticker) },
                enabled = enabled,
                shape = RoundedCornerShape(50),
                color = if (isSelected) SuccessSoft else CardWhite,
                border = BorderStroke(
                    if (isSelected) 1.5.dp else 1.dp,
                    if (isSelected) SuccessBorder else CardBorder
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = Dimens.touchMin)
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = sticker.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            !enabled -> TextSub.copy(alpha = 0.5f)
                            isSelected -> Success
                            else -> TextMain
                        }
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 목록 행

/**
 * 설정·부모 모드에서 반복되는 목록 행.
 * 오른쪽에 상태값과 스위치/화살표를 둘 수 있다.
 */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    status: String? = null,
    statusColor: Color = Blue,
    onClick: (() -> Unit)? = null,
    divider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMain
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            if (status != null) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                trailing()
            } else if (onClick != null) {
                Spacer(Modifier.width(2.dp))
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = TextSub.copy(alpha = 0.6f),
                    modifier = Modifier.size(Dimens.iconMd)
                )
            }
        }
        if (divider) {
            androidx.compose.material3.HorizontalDivider(
                color = CardBorder,
                thickness = Dimens.cardBorder
            )
        }
    }
}

// ------------------------------------------------------------------ 사진

/** 사진 파일을 화면 크기에 맞춰 축소 디코딩하고 EXIF 회전을 보정한다. */
@Composable
fun rememberPhotoBitmap(file: File?, maxSize: Int = 1080): ImageBitmap? {
    val path = file?.absolutePath
    val stamp = file?.lastModified() ?: 0L
    val state = produceState<ImageBitmap?>(initialValue = null, path, stamp) {
        value = if (file != null && file.exists()) {
            withContext(Dispatchers.IO) { decodePhoto(file, maxSize) }
        } else {
            null
        }
    }
    return state.value
}

@Composable
fun PhotoImage(
    file: File?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    maxSize: Int = 1080
) {
    val bitmap = rememberPhotoBitmap(file, maxSize)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "촬영한 책 페이지",
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        Box(
            modifier = modifier.background(PhotoPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            Text("🖼️", fontSize = 22.sp, color = TextSub)
        }
    }
}

@Composable
fun PhotoThumb(
    file: File?,
    modifier: Modifier = Modifier,
    corner: Dp = 14.dp
) {
    PhotoImage(
        file = file,
        modifier = modifier.clip(RoundedCornerShape(corner)),
        contentScale = ContentScale.Crop,
        maxSize = 480
    )
}

// ------------------------------------------------------------------ 유틸

/** 녹음 중 화면이 꺼지지 않게 한다. */
@Composable
fun KeepScreenOn(active: Boolean) {
    val view = LocalView.current
    androidx.compose.runtime.DisposableEffect(active, view) {
        view.keepScreenOn = active
        onDispose { view.keepScreenOn = false }
    }
}

fun View.setKeepScreenOnCompat(active: Boolean) {
    keepScreenOn = active
}

/** 102 -> "01:42" (목업 타이머 표기). */
fun formatTimer(totalSec: Int): String {
    val safe = totalSec.coerceAtLeast(0)
    return "%02d:%02d".format(safe / 60, safe % 60)
}

private fun decodePhoto(file: File, maxSize: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width <= 0 || height <= 0) return null

    var sample = 1
    while (width / (sample * 2) >= maxSize || height / (sample * 2) >= maxSize) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
    return applyExifRotation(file, bitmap).asImageBitmap()
}

private fun applyExifRotation(file: File, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }

        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

// 공통 여백
val ScreenPadding = 16.dp
val CardGap = 12.dp
