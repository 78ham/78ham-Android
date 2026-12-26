package com.ham78.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.Surface
import com.ham78.app.ui.theme.SurfaceCard
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary
import java.io.ByteArrayOutputStream
import java.io.File

@Composable
fun hamFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrandPurple,
    unfocusedBorderColor = Color(0xFFCDBFD9),
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = BrandPurple,
    focusedLabelColor = BrandPurple,
    unfocusedLabelColor = TextSecondary
)

/** 有头像就显示，没有或加载失败用默认的人像。 */
@Composable
fun UserAvatar(
    url: String?,
    localFile: File?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    val model: Any? = when {
        localFile != null && localFile.exists() && localFile.length() > 0 -> localFile
        !url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("data:")) -> url
        else -> null
    }
    var failed by remember(model) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(SurfaceCard),
        contentAlignment = Alignment.Center
    ) {
        if (model != null && !failed) {
            AsyncImage(
                model = model,
                contentDescription = "头像",
                modifier = Modifier.size(size),
                contentScale = ContentScale.Crop,
                onError = { _ -> failed = true }
            )
        } else {
            Icon(
                Icons.Filled.Person,
                contentDescription = "默认头像",
                tint = BrandPurple,
                modifier = Modifier.size(size * 0.62f)
            )
        }
    }
}

fun avatarFile(context: Context): File = File(context.filesDir, "avatar.jpg")

/** 先仅解码尺寸，再选择不小于 1 的采样率。头像、执照和 SSTV 共用。 */
internal fun sampledBitmap(context: Context, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    require(longest > 0) { "无法读取图片" }
    var sample = 1
    while (longest / sample > 1280) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IllegalArgumentException("无法读取图片")
}

/** 压缩成功才写入，避免选择过大照片时误删现有头像。 */
fun compressJpeg(context: Context, uri: Uri, dest: File, maxBytes: Int = 512 * 1024): File {
    val bitmap = sampledBitmap(context, uri)
    try {
        val encoded = ByteArrayOutputStream()
        for (quality in 80 downTo 40 step 20) {
            encoded.reset()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, encoded) && encoded.size() <= maxBytes) {
                dest.parentFile?.mkdirs()
                dest.outputStream().use { encoded.writeTo(it) }
                return dest
            }
        }
        throw IllegalArgumentException("图片过大，请换一张")
    } finally {
        bitmap.recycle()
    }
}
