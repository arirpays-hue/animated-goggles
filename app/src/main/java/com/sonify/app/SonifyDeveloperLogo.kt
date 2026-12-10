package com.sonify.app

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Embedded transparent-background brand logo for a.r. graphics.
 * Decoded once and cached in memory — zero external drawable XML dependencies.
 * In Liquid Glass mode, automatically recolors via a luminance-preserving ColorMatrix
 * to match the active Liquid Glass accent palette while keeping every lion detail & outline crisp.
 */
object ArGraphicsLogoAssets {
    @Volatile
    private var cachedBitmap: ImageBitmap? = null

    private val logoWebpBase64Chunks = listOf(
        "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",
        "zGm5up/rAFL0ipsxdRMV9Hqmu9J87AAZmzBNT1Py3SpaZU7CEh+EsNxcnDbdp1yLz1hO5RPKuqdCxzrEGCPw9Noq1OvCwhPg",
        "3S1UsEkjPEDpn6jQKUQSX+ZB9xArnirGH++F2xUePFlFDyjXJk/MB5j59B5Srn94ZcWZo85cQIU2bXBxrIl3ihf5K26JCXke",
        "Dq04X48m4a1Ve94SjV1FUbqrsNPiRYsWbw2i9OPATMDY1HF0q/XElmiurfHEV7m01Awc6JqGE+Plh0d8D0XotgqFYvStC5s+",
        "Ii7EUJ69QMnwLKhjGo7zTQLj59n3280dRKlT3d2VvhU2fSp7/PpkDJRrG7q4XA01PsPBp0YSkwfnrYxLMTb9K6CQ9fnYfTfl",
        "mR7EIHaRUtdOvDu+jbHp3yjM9QSjsxBaQErspV3j56NMNv0JJeH98kchV8heqUnOUcre/+FBhM2Hma7YVZmCek/FwSj3V64J",
        "IGxmVFo1Y+VxGKDC5kVTUB4GJYseV+yJA8JmyVw3WBM+PYyz2TLTyhGGbAHK5stcGz1+93aSCZs9s5zNnKEocv1/jAJWUDgg",
        "uDcAALCRAJ0BKqQBhAA+VSKORKOiIRcN/SQ4BUS2N34+TAlgD+ADQ0d7f3mT+K/p/7ZeyLYH8N/ef8B/svah0RdmeWF0F+hv",
        "bd/uvUt/X/9r/4/cE/Wv9iOsp5gP3O9XX/r/s37m/7p/rvy7+QD+qf5r//+1P/3P//7nH+S/8fsK/uz6yX/p/dn4NP7p/3v3",
        "s9rj//+wB/+fUA/+nEH/zf8LfdR3efYfyq85fxX5h+8f3b9qv7h7Uf+j4RPP/3DxT/cL9V/c/QT/Z+Dfw9/xfUC/I/6H/rPR",
        "N98/7Habap/kf+j6gXr19P/4f+U8W3+z/x/qL+f/2f/Y+4B/Lv6R/s/8B6//5v/JeJh9X/x//E/zHwA/yH+k/7P+/f5r9svp",
        "R/kv+3/hvzJ9pX5l/ef+z/lv9f+2v2CfyH+lf8L++/6X/7/6b////b7sf+t7hf2U/6vuT/q3/pfzpbAaS2pJbFl74p1C4mDT",
        "mK8M7uteEP3WWI0BVaQbYe0iohvIw0PbkF+2npo1GqfdxCQfaHmxTzkMGktpsfDSQ0c5Wf8pdrYq7lybEaKzVypGR1v8VhPN",
        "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",
        "BCgAAAAAAAAAAAAA"
    )

    fun loadImageBitmap(): ImageBitmap? {
        cachedBitmap?.let { return it }
        return synchronized(this) {
            cachedBitmap?.let { return it }
            val decoded = runCatching {
                val joined = buildString(logoWebpBase64Chunks.size * 96) {
                    logoWebpBase64Chunks.forEach { append(it) }
                }
                val bytes = Base64.decode(joined, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
            if (decoded != null) cachedBitmap = decoded
            decoded
        }
    }

    /**
     * Maps the logo's green-channel shading luminance onto [targetAccent] so black outlines
     * stay pure black and bright/mid/shadow highlights recolor smoothly to the active Liquid Glass theme.
     */
    fun buildAccentColorFilter(targetAccent: Color): ColorFilter {
        val scale = 1.48f
        val wR = 0.18f * scale
        val wG = 0.72f * scale
        val wB = 0.10f * scale
        val tr = targetAccent.red
        val tg = targetAccent.green
        val tb = targetAccent.blue
        val matrix = ColorMatrix(
            floatArrayOf(
                tr * wR, tr * wG, tr * wB, 0f, 0f,
                tg * wR, tg * wG, tg * wB, 0f, 0f,
                tb * wR, tb * wG, tb * wB, 0f, 0f,
                0f,      0f,      0f,      1f, 0f
            )
        )
        return ColorFilter.colorMatrix(matrix)
    }
}

@Composable
fun ArGraphicsBrandLogo(
    modifier: Modifier = Modifier,
    height: Dp = 74.dp
) {
    val imageBitmap = remember { ArGraphicsLogoAssets.loadImageBitmap() }
    val lg = LocalLiquidGlass.current
    val activeAccent = lgAccent()
    val logoFilter = remember(lg.isActive, activeAccent) {
        if (lg.isActive) ArGraphicsLogoAssets.buildAccentColorFilter(activeAccent) else null
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "a.r. graphics logo",
                contentScale = ContentScale.Fit,
                colorFilter = logoFilter,
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .height(height)
            )
        } else {
            Text(
                text = "A.R. graphics",
                color = activeAccent,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black
            )
        }
    }
}
