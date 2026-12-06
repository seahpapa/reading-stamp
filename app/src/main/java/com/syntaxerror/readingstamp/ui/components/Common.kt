package com.syntaxerror.readingstamp.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.view.View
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.exifinterface.media.ExifInterface
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.ui.theme.Amber
import com.syntaxerror.readingstamp.ui.theme.Coral
import com.syntaxerror.readingstamp.ui.theme.Teal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ------------------------------------------------------------------ 카드/레이아웃

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = color
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            content = content
        )
    }
}

@Composable
fun SectionTitle(
    title: String,
    subtitle: String? = null,
    emoji: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = buildString {
                    if (emoji != null) append("$emoji ")
                    append(title)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun StatColumn(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun Pill(
    text: String,
    color: Color,
    textColor: Color = Color.White,
    modifier: Modifier = Modifier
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
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun Dot() {
    Box(
        Modifier
            .padding(horizontal = 6.dp)
            .size(3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
    )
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
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ------------------------------------------------------------------ 카테고리

fun categoryColor(category: ReadingCategory): Color = when (category) {
    ReadingCategory.NEWS -> Teal
    ReadingCategory.BOOK -> Coral
    ReadingCategory.TEXTBOOK -> Amber
    ReadingCategory.ETC -> Color(0xFF8B7FD6)
}

@Composable
fun CategoryChip(
    category: ReadingCategory,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text("${category.emoji} ${category.label}", style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = categoryColor(category).copy(alpha = 0.18f),
            selectedLabelColor = MaterialTheme.colorScheme.onSurface
        )
    )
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
                tint = if (index <= rating) Amber else MaterialTheme.colorScheme.outline,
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
                tint = if (index < rating) Amber else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(starSize)
            )
        }
    }
}

@Composable
fun StickerPicker(
    selected: StickerType,
    enabled: Boolean,
    onSelect: (StickerType) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(StickerType.THUMBS_UP, StickerType.CLAP, StickerType.STAR).forEach { sticker ->
            FilterChip(
                selected = selected == sticker,
                enabled = enabled,
                onClick = {
                    onSelect(if (selected == sticker) StickerType.NONE else sticker)
                },
                label = {
                    Text(
                        "${sticker.emoji} ${sticker.label}",
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Amber.copy(alpha = 0.2f)
                )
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
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text("🖼️", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
