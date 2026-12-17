package com.pico.quilt.app.content

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.quilt.app.core.ParallaxCore
import com.pico.quilt.app.core.VariantRegistry
import com.pico.quilt.app.net.AlbumItem
import com.pico.quilt.app.net.QuiltController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * QuiltUi — design-pass token + widget layer for the frame chrome (2026-12-16
 * design pass, skills/pico-quilt-design.md). 2D UI only: no parallax/render
 * semantics touched. All icons are hand-drawn vectors (uniform 2 dp stroke on
 * a 24-unit viewBox) because the Spatial SDK ships no icon library.
 *
 * NOTE: the Pico Spatial SDK repackages Compose (com.pico.spatial.ui:
 * ui-graphics 2.2.3): the drawscope `Stroke` factory takes (width, miter, cap,
 * join, …) positionally, so every Stroke call here uses NAMED arguments, and
 * Dp→px conversions happen outside Canvas lambdas (DrawScope.size shadows the
 * composable's `size: Dp` parameter inside the draw lambda).
 */

/** Design tokens (design skill §2). Single source for the frame chrome. */
internal object QuiltTokens {
    // spacing scale
    val s4 = 4.dp
    val s8 = 8.dp
    val s16 = 16.dp
    // radii
    val card = 20.dp
    val chip = 10.dp
    val thumb = 8.dp
    // type scale (sp)
    val title = 26f
    val name = 24f
    val rowName = 22f
    val meta = 16f
    val caption = 16f
    // hit targets
    val hit = 44.dp
    val icon = 24.dp
    // palette: accent only for active states; amber only for variant hint
    val accent = Color(0xFFFF2D55)
    val accentSoft = Color(0x14FF2D55)
    val amberFg = Color(0xFF9C5A00)
    val amberBg = Color(0x22FF9F0A)
    val line = Color.Black.copy(alpha = 0.10f)
    val stroke = Color.Black.copy(alpha = 0.08f)
    val pressTint = Color.Black.copy(alpha = 0.06f)
}

/** Secondary text color: theme label dimmed to [alpha] (meta lines, hints). */
@Composable
internal fun labelSecondary(alpha: Float = 0.66f): Color =
    PicoTheme.colorScheme.labelPrimary.copy(alpha = alpha)

// ── vector icons (24-unit viewBox, 2 dp stroke unless noted) ────────────────

/**
 * Draws polylines/fills given as flat viewBox coordinate lists.
 *
 * Why hand-rolled: the PICO Spatial SDK ships no icon library (design skill
 * §2 "icon"), so every glyph is a 24-unit viewBox polyline/fill with a
 * uniform 2 dp stroke — this function is the one drawing primitive behind
 * all icons. [width] is the stroke; 0 draws fills only.
 */
private fun DrawScope.vectorIcon(
    color: Color,
    width: Dp,
    polylines: List<List<Float>>,
    fills: List<List<Float>> = emptyList(),
) {
    val scale = size.minDimension / 24f
    val sw = width.toPx()
    polylines.forEach { pts ->
        val path = Path()
        path.moveTo(pts[0] * scale, pts[1] * scale)
        var i = 2
        while (i + 1 < pts.size) {
            path.lineTo(pts[i] * scale, pts[i + 1] * scale)
            i += 2
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
    fills.forEach { pts ->
        val path = Path()
        path.moveTo(pts[0] * scale, pts[1] * scale)
        var i = 2
        while (i + 1 < pts.size) {
            path.lineTo(pts[i] * scale, pts[i + 1] * scale)
            i += 2
        }
        path.close()
        drawPath(path = path, color = color)
    }
}

/** Chevron-left icon — transport bar ◁ (previous quilt). */
@Composable
fun IconChevronLeft(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 2.dp, listOf(listOf(15f, 4f, 9f, 12f, 15f, 20f)))
    }
}

/** Chevron-right icon — transport bar ▷ (next quilt). */
@Composable
fun IconChevronRight(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 2.dp, listOf(listOf(9f, 4f, 15f, 12f, 9f, 20f)))
    }
}

/** Chevron-up icon — dropdown footer scroll-up + name-pill "open" indicator. */
@Composable
fun IconChevronUp(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 2.dp, listOf(listOf(4f, 15f, 12f, 9f, 20f, 15f)))
    }
}

/** Chevron-down icon — dropdown footer scroll-down + name-pill "closed" indicator. */
@Composable
fun IconChevronDown(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 2.dp, listOf(listOf(4f, 9f, 12f, 15f, 20f, 9f)))
    }
}

/** X-mark icon — dropdown header close button (replaced the old "✕ close" row). */
@Composable
fun IconXMark(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 2.dp, listOf(listOf(6f, 6f, 18f, 18f), listOf(18f, 6f, 6f, 18f)))
    }
}

/** Check icon — current-row accent ✓, received-feedback ✓, debug-HUD on. */
@Composable
fun IconCheck(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 2.2.dp, listOf(listOf(5f, 13f, 10f, 18f, 19f, 7f)))
    }
}

/**
 * Shuffle icon — two crossing strands with arrowheads (Apple-Music shuffle
 * semantics); accent-colored only while SHUFFLE mode is active (design §3.1-1).
 */
@Composable
fun IconShuffle(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    // two crossing strands with arrowheads (Apple-Music shuffle semantics)
    Canvas(modifier.size(size)) {
        vectorIcon(
            color, 2.dp,
            listOf(
                listOf(3f, 7f, 8f, 7f, 14f, 17f, 19.5f, 17f),
                listOf(17.5f, 14f, 20f, 17f, 17.5f, 20f),
                listOf(3f, 17f, 8f, 17f, 14f, 7f, 19.5f, 7f),
                listOf(17.5f, 4f, 20f, 7f, 17.5f, 10f),
            ),
        )
    }
}

/** Play triangle (filled) — settings "Auto-play off" state (tap to start). */
@Composable
fun IconPlay(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(color, 0.dp, emptyList(), listOf(listOf(8f, 5f, 19f, 12f, 8f, 19f)))
    }
}

/** Pause bars (filled) — settings "Auto-play on" state (tap to stop). */
@Composable
fun IconPause(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(
            color, 0.dp, emptyList(),
            listOf(
                listOf(7f, 5f, 10f, 5f, 10f, 19f, 7f, 19f),
                listOf(14f, 5f, 17f, 5f, 17f, 19f, 14f, 19f),
            ),
        )
    }
}

/** Three-dot "more" icon — (…) menu opening the settings sheet. */
@Composable
fun IconMore(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    val sPx = with(LocalDensity.current) { size.toPx() }
    Canvas(modifier.size(size)) {
        val r = 1.7f * sPx / 24f
        listOf(5f, 12f, 19f).forEach { x ->
            drawCircle(color, r, Offset(x * sPx / 24f, sPx / 2f))
        }
    }
}

/**
 * Full-space toggle icon — four corner brackets ("expand to immersive"), the
 * Shared↔Full Space switch affordance on the transport bar (D1 dual-mode,
 * HMD_EYE_DESIGN.md §2; placed near the name/playlist pill per user request).
 */
@Composable
fun IconFullspace(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(
            color, 2.dp,
            listOf(
                listOf(4f, 4f, 4f, 10f), listOf(4f, 4f, 10f, 4f), // top-left
                listOf(20f, 4f, 20f, 10f), listOf(20f, 4f, 14f, 4f), // top-right
                listOf(4f, 20f, 4f, 14f), listOf(4f, 20f, 10f, 20f), // bottom-left
                listOf(20f, 20f, 20f, 14f), listOf(20f, 20f, 14f, 20f), // bottom-right
            ),
        )
    }
}

/** Retry icon (arc + arrowhead) — error-state affordance (kept for parity). */
@Composable
fun IconRetry(modifier: Modifier = Modifier, size: Dp = QuiltTokens.icon, color: Color = PicoTheme.colorScheme.labelPrimary) {
    val density = LocalDensity.current
    val sPx = with(density) { size.toPx() }
    val strokePx = with(density) { 2.dp.toPx() }
    Canvas(modifier.size(size)) {
        val inset = strokePx / 2 + 1f
        drawArc(
            color = color,
            startAngle = -50f,
            sweepAngle = 300f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(sPx - inset * 2, sPx - inset * 2),
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
        // arrowhead at the arc start (top-right)
        vectorIcon(color, 2.dp, listOf(listOf(14.5f, 1.5f, 18f, 4.5f, 14f, 7.5f)))
    }
}

/** Image-placeholder glyph — empty-album hint + not-yet-decoded thumbnail rows. */
@Composable
fun IconImagePlaceholder(modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = labelSecondary()) {
    val density = LocalDensity.current
    val sPx = with(density) { size.toPx() }
    val strokePx = with(density) { 1.8.dp.toPx() }
    Canvas(modifier.size(size)) {
        val inset = strokePx / 2 + 1f
        val r = 3f * sPx / 24f
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(sPx - inset * 2, sPx - inset * 2),
            cornerRadius = CornerRadius(r),
            style = Stroke(width = strokePx),
        )
        drawCircle(color, 1.8f * sPx / 24f, Offset(9f * sPx / 24f, 9.5f * sPx / 24f))
        vectorIcon(
            color, 1.8.dp,
            listOf(listOf(5.5f, 17f, 10f, 12.5f, 13f, 15.5f, 16.5f, 11.5f, 19f, 16f)),
        )
    }
}

/** Warning triangle — offline/amber state marker on the transport bar. */
@Composable
fun IconWarning(modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = QuiltTokens.amberFg) {
    val sPx = with(LocalDensity.current) { size.toPx() }
    Canvas(modifier.size(size)) {
        vectorIcon(
            color, 2.dp,
            listOf(
                listOf(12f, 3.5f, 21.5f, 19.5f, 2.5f, 19.5f, 12f, 3.5f),
                listOf(12f, 10f, 12f, 14.5f),
            ),
        )
        val r = 1.3f * sPx / 24f
        drawCircle(color, r, Offset(sPx / 2f, 17.2f * sPx / 24f))
    }
}

/** Rotating arc spinner (no material dependency); ~22 fps step rotation. */
/** Rotating arc spinner (no material dependency); ~22 fps step rotation. */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color = PicoTheme.colorScheme.labelPrimary) {
    var angle by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            angle = (angle + 36f) % 360f
            delay(45)
        }
    }
    val density = LocalDensity.current
    val sPx = with(density) { size.toPx() }
    val strokePx = with(density) { 2.dp.toPx() }
    Canvas(
        modifier.size(size).graphicsLayer { rotationZ = angle },
    ) {
        val inset = strokePx / 2 + 0.5f
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 280f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(sPx - inset * 2, sPx - inset * 2),
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}

/**
 * Transfer progress ring (switch-speedup §1-5, user 2026-12-17 13:5x "专门
 * icon 显示传输进度"): the accent arc sweep = received/total fraction over a
 * faint full-circle track — a REAL percentage ring (the old fixed Spinner
 * implied progress it didn't have). Accent = active state per design token
 * discipline (§2: accent only while transferring). Indeterminate states keep
 * using [Spinner] (e.g. the dropdown's album fetch).
 */
@Composable
fun ProgressRing(
    modifier: Modifier = Modifier,
    fraction: Float,
    size: Dp = 18.dp,
    color: Color = QuiltTokens.accent,
) {
    val f = fraction.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val sPx = with(density) { size.toPx() }
    val strokePx = with(density) { 2.dp.toPx() }
    Canvas(modifier.size(size)) {
        val inset = strokePx / 2 + 0.5f
        val arcSize = Size(sPx - inset * 2, sPx - inset * 2)
        // track: full circle at low alpha (the "remaining" part)
        drawCircle(
            color = color.copy(alpha = 0.18f),
            radius = (sPx - strokePx) / 2f,
            center = center,
            style = Stroke(width = strokePx),
        )
        // progress: from 12 o'clock, clockwise, sweep = fraction of 360°
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 360f * f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}

/**
 * Queue icon (switch-speedup §1-5, last-tap-wins state): three stacked bars =
 * "waiting in line for the single transfer stream". Shown DIMMED (caller
 * passes labelSecondary) — the active state is the [ProgressRing]. Hand-rolled
 * per the vectorIcon convention (SDK ships no icon library).
 */
@Composable
fun IconQueue(modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color = PicoTheme.colorScheme.labelPrimary) {
    Canvas(modifier.size(size)) {
        vectorIcon(
            color,
            2.2.dp,
            listOf(
                listOf(4f, 7f, 20f, 7f),
                listOf(4f, 12f, 20f, 12f),
                listOf(4f, 17f, 14f, 17f), // short bottom bar = "pending" accent-free hint
            ),
        )
    }
}

// ── press feedback + icon button ────────────────────────────────────────────

/** Box with pressed feedback (scale 0.94 + 6% tint), no material ripple dep. */
@Composable
fun PressableBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = modifier
            .graphicsLayer {
                if (pressed && enabled) {
                    scaleX = 0.94f
                    scaleY = 0.94f
                } else {
                    scaleX = 1f
                    scaleY = 1f
                }
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .then(
                if (pressed && enabled) Modifier.background(QuiltTokens.pressTint, shape)
                else Modifier
            ),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/** 44 dp icon hit target with optional dim/enabled states (icon last so a
 *  trailing lambda binds to it). */
@Composable
fun IconPressable(
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = QuiltTokens.hit,
    icon: @Composable () -> Unit,
) {
    PressableBox(
        onClick = onClick,
        modifier = modifier.size(size),
        enabled = enabled,
    ) {
        Box(Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.4f }) {
            icon()
        }
    }
}

// ── variant chip ─────────────────────────────────────────────────────────────

/**
 * Variant chip — capsule badge next to a dropdown row name (design §3.3-5):
 * rev180 amber (direction hint), colflip/topfirst neutral gray, unregistered
 * "?"; CANONICAL renders nothing (no badge = the common case, less noise).
 */
@Composable
fun VariantChip(variant: VariantRegistry.Variant?, modifier: Modifier = Modifier) {
    val fg: Color
    val bg: Color
    val label: String
    when (variant) {
        VariantRegistry.Variant.REVERSED180 -> {
            fg = QuiltTokens.amberFg; bg = QuiltTokens.amberBg; label = "rev180"
        }
        VariantRegistry.Variant.COLFLIP -> {
            fg = labelSecondary(); bg = Color.Black.copy(alpha = 0.08f); label = "colflip"
        }
        VariantRegistry.Variant.TOPFIRST -> {
            fg = labelSecondary(); bg = Color.Black.copy(alpha = 0.08f); label = "topfirst"
        }
        // canonical shows no chip (design §3.3-5)
        VariantRegistry.Variant.CANONICAL -> return
        null -> {
            fg = labelSecondary(); bg = Color.Black.copy(alpha = 0.08f); label = "?"
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            color = fg,
            style = PicoTheme.typography.bodyMedium.copy(fontSize = 13.sp),
        )
    }
}

// ── row thumbnails (design §3.3-3: biggest scanability win) ─────────────────

/**
 * Async thumbnail cache: centre-view tile of each CACHED quilt, decoded off the
 * main thread and scaled to 96 px. Values may be null (not cached / decode
 * failed) → row shows a placeholder glyph. Survives dropdown open/close so
 * reopening is instant.
 */
object QuiltThumbnails {
    const val THUMB_PX = 96
    val cache = mutableStateMapOf<String, Bitmap?>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensure(items: List<AlbumItem>) {
        items.forEach { item ->
            if (cache.containsKey(item.name)) return@forEach
            cache[item.name] = null
            scope.launch { cache[item.name] = decodeCentreTile(item) }
        }
    }

    private fun decodeCentreTile(item: AlbumItem): Bitmap? = runCatching {
        val file = QuiltController.cachedFile(item.name) ?: return null
        val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false) ?: return null
        try {
            val flips = VariantRegistry.flipsForName(item.name, QuiltController.variants)
            val n = (ParallaxCore.nMax(item.cols, item.rows) / 2).toDouble()
            val vr = ParallaxCore.viewNumberToRaster(n, item.cols, item.rows, flips)
            val rect = Rect(
                vr.rc * item.tileWidth, vr.rr * item.tileHeight,
                (vr.rc + 1) * item.tileWidth, (vr.rr + 1) * item.tileHeight,
            )
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = decoder.decodeRegion(rect, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(raw, THUMB_PX, THUMB_PX, true)
            if (scaled !== raw) raw.recycle()
            scaled
        } finally {
            runCatching { decoder.recycle() }
        }
    }.getOrNull()
}

/** 44 dp rounded thumbnail or placeholder glyph. */
@Composable
fun RowThumbnail(name: String, modifier: Modifier = Modifier) {
    val bmp = QuiltThumbnails.cache[name]
    Box(modifier.size(QuiltTokens.hit), contentAlignment = Alignment.Center) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(QuiltTokens.hit)
                    .clip(RoundedCornerShape(QuiltTokens.thumb)),
            )
        } else {
            Box(
                Modifier
                    .size(QuiltTokens.hit)
                    .clip(RoundedCornerShape(QuiltTokens.thumb))
                    .background(Color.Black.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                IconImagePlaceholder(size = 20.dp)
            }
        }
    }
}
