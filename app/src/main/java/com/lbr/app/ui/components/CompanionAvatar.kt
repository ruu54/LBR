package com.lbr.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.data.local.media.AvatarImageStorage
import com.lbr.app.ui.theme.LocalLbrPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CompanionAvatar(
    companionName: String,
    avatarPath: String?,
    avatarUpdatedAt: Long,
    size: Dp = 44.dp,
    borderColor: Color = LocalLbrPalette.current.accent,
    onClick: (() -> Unit)? = null
) {
    val palette = LocalLbrPalette.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, avatarPath, avatarUpdatedAt) {
        value = withContext(Dispatchers.IO) {
            AvatarImageStorage.loadAvatarBitmap(avatarPath)?.asImageBitmap()
        }
    }

    val initial = companionName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    val baseModifier = Modifier
        .size(size)
        .clip(CircleShape)
        .border(2.dp, borderColor, CircleShape)
        .background(borderColor.copy(alpha = 0.22f))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Box(modifier = baseModifier, contentAlignment = Alignment.Center) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = "$companionName avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape)
            )
        } else {
            Text(
                text = initial,
                color = if (palette.isDark) Color.White else borderColor,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
