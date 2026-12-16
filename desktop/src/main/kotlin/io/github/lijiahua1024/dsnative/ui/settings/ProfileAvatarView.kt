package io.github.lijiahua1024.dsnative.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color

/**
 * 头像视图占位：Android 端 decodeAvatarBitmap 解码 data-url 位图；JVM 等价走 ImageIO，
 * 随 ProfileAvatarCodec 专项落地。本批先渲染灰色圆形兜底（与人像剪影默认头像同底），
 * avatarDataUrl 暂不解析。
 */
@Composable
fun ProfileAvatarView(avatarDataUrl: String?, modifier: Modifier = Modifier) {
    Canvas(modifier.clip(CircleShape)) {
        drawCircle(Color(0xFFE5E5E5))
    }
}
