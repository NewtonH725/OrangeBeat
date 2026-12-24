package com.example.crossreel

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crossreel.ui.theme.*
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================================
// KIT HARDWARE ANALOGICO SKEUOMORFICO — ZERO ALLOCAZIONI IN DRAWSCOPE
// ============================================================================

/**
 * Micro-texture procedurale di alluminio spazzolato anodizzato (128x64, ~32 KB totali),
 * condivisa come ShaderBrush ripetibile su tutta l'app.
 */
private object BrushedMetalTexture {
    val shaderBrush: ShaderBrush by lazy {
        val w = 128
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rng = java.util.Random(42L)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val isLightStreak = (y % 2 == 0)
            val baseAlpha = 3 + rng.nextInt(10) // 3..12
            val baseLum = if (isLightStreak) 255 else 0
            for (x in 0 until w) {
                val microVar = (baseAlpha + (rng.nextInt(5) - 2)).coerceIn(1, 14)
                pixels[y * w + x] = android.graphics.Color.argb(microVar, baseLum, baseLum, baseLum)
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        ShaderBrush(BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }
}

private val KNOB_RADIAL_COS: FloatArray = FloatArray(21) { i ->
    val deg = -225f + (i / 20f) * 270f
    cos(Math.toRadians(deg.toDouble())).toFloat()
}
private val KNOB_RADIAL_SIN: FloatArray = FloatArray(21) { i ->
    val deg = -225f + (i / 20f) * 270f
    sin(Math.toRadians(deg.toDouble())).toFloat()
}
private val KNOB_KNURL_COS: FloatArray = FloatArray(36) { k ->
    cos(Math.toRadians((k * 10.0))).toFloat()
}
private val KNOB_KNURL_SIN: FloatArray = FloatArray(36) { k ->
    sin(Math.toRadians((k * 10.0))).toFloat()
}

private class ScrewDrawCache(
    val center: Offset,
    val radiusPx: Float,
    val slotAngleDeg: Float,
    val headBrush: Brush
)

private val SCREW_RECESS_STROKE = Stroke(width = 1.2f)

private fun buildScrewCache(center: Offset, radiusPx: Float, slotAngleDeg: Float): ScrewDrawCache =
    ScrewDrawCache(
        center = center,
        radiusPx = radiusPx,
        slotAngleDeg = slotAngleDeg,
        headBrush = Brush.radialGradient(
            colors = listOf(Color(0xFF423E3A), Color(0xFF1A1816), Color(0xFF0A0909)),
            center = Offset(center.x - radiusPx * 0.28f, center.y - radiusPx * 0.28f),
            radius = radiusPx * 1.35f
        )
    )

/**
 * Disegna una vite nera anodizzata 3D svasata usando risorse pre-allocate in `drawWithCache` (zero allocazioni in DrawScope).
 */
private fun DrawScope.draw3DScrewCached(cache: ScrewDrawCache) {
    val center = cache.center
    val radiusPx = cache.radiusPx

    // 1. Sede incassata scura + labbro inferiore chiaro
    drawCircle(
        color = Color(0xFF070606),
        radius = radiusPx * 1.18f,
        center = center
    )
    drawArc(
        color = Color.White.copy(alpha = 0.14f),
        startAngle = 15f,
        sweepAngle = 150f,
        useCenter = false,
        topLeft = Offset(center.x - radiusPx * 1.16f, center.y - radiusPx * 1.16f),
        size = Size(radiusPx * 2.32f, radiusPx * 2.32f),
        style = SCREW_RECESS_STROKE
    )

    // 2. Testa bombata metallica scura con riflesso radiale disassato
    drawCircle(brush = cache.headBrush, radius = radiusPx, center = center)

    // 3. Fessura a taglio inclinata con ombra + bordo lucido
    rotate(degrees = cache.slotAngleDeg, pivot = center) {
        val halfLen = radiusPx * 0.68f
        drawLine(
            color = Color(0xFF040404),
            start = Offset(center.x - halfLen, center.y),
            end = Offset(center.x + halfLen, center.y),
            strokeWidth = (radiusPx * 0.34f).coerceAtLeast(2f),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = 0.16f),
            start = Offset(center.x - halfLen * 0.9f, center.y + radiusPx * 0.18f),
            end = Offset(center.x + halfLen * 0.9f, center.y + radiusPx * 0.18f),
            strokeWidth = 1f,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Vite singola standalone con caching DrawScope (zero allocazioni).
 */
@Composable
fun HardwareScrewIcon(
    slotAngleDeg: Float = 35f,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val rPx = minOf(size.width, size.height) * 0.43f
            val screw = buildScrewCache(Offset(size.width / 2f, size.height / 2f), rPx, slotAngleDeg)
            onDrawBehind {
                draw3DScrewCached(screw)
            }
        }
    )
}

/**
 * Scocca hardware in alluminio spazzolato anodizzato con bisello fresato 3D e 4 viti agli angoli.
 */
@Composable
fun AnalogRackPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    showScrews: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val metalBrush = BrushedMetalTexture.shaderBrush

    Box(
        modifier = modifier
            .shadow(10.dp, shape)
            .clip(shape)
            .drawWithCache {
                val rPx = cornerRadius.toPx()
                val cr = CornerRadius(rPx, rPx)
                val baseGrad = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF282624),
                        Color(0xFF1C1B19),
                        Color(0xFF141312)
                    )
                )
                val bevelGrad = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.17f),
                        Color.White.copy(alpha = 0.03f),
                        Color.Black.copy(alpha = 0.65f)
                    )
                )
                val outerBorderColor = Color(0xFF070606)
                val insetPx = 1.5.dp.toPx()
                val bevelStroke = Stroke(width = 1.1.dp.toPx())
                val outerStroke = Stroke(width = 1.6.dp.toPx())
                val screwInset = 13.dp.toPx()
                val screwRadius = 4.6.dp.toPx()
                val screws = if (showScrews) {
                    arrayOf(
                        buildScrewCache(Offset(screwInset, screwInset), screwRadius, 35f),
                        buildScrewCache(Offset(size.width - screwInset, screwInset), screwRadius, -28f),
                        buildScrewCache(Offset(screwInset, size.height - screwInset), screwRadius, -42f),
                        buildScrewCache(Offset(size.width - screwInset, size.height - screwInset), screwRadius, 22f)
                    )
                } else null

                onDrawBehind {
                    // Base + venature alluminio spazzolato
                    drawRoundRect(brush = baseGrad, cornerRadius = cr)
                    drawRoundRect(brush = metalBrush, cornerRadius = cr)

                    // Bisello interno fresato 3D
                    drawRoundRect(
                        brush = bevelGrad,
                        topLeft = Offset(insetPx, insetPx),
                        size = Size(size.width - insetPx * 2f, size.height - insetPx * 2f),
                        cornerRadius = CornerRadius((rPx - insetPx).coerceAtLeast(1f)),
                        style = bevelStroke
                    )

                    // Bordo nero d'incasso esterno
                    drawRoundRect(
                        color = outerBorderColor,
                        cornerRadius = cr,
                        style = outerStroke
                    )

                    // 4 viti 3D anodizzate agli angoli (zero allocazioni)
                    if (screws != null) {
                        for (i in screws.indices) {
                            draw3DScrewCached(screws[i])
                        }
                    }
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * Doppia linea orizzontale fresata nel metallo (ombra superiore + micro-riflesso inferiore).
 */
@Composable
fun EngravedHardwareDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .drawWithCache {
                val topShadow = Color.Black.copy(alpha = 0.72f)
                val bottomHighlight = Color.White.copy(alpha = 0.08f)
                onDrawBehind {
                    drawLine(topShadow, Offset(0f, 0.5f), Offset(size.width, 0.5f), strokeWidth = 1f)
                    drawLine(bottomHighlight, Offset(0f, 1.5f), Offset(size.width, 1.5f), strokeWidth = 1f)
                }
            }
    )
}

/**
 * Vano scavato nella scocca con ombra interna superiore (Inner Shadow) e labbro inferiore illuminato.
 */
@Composable
fun RecessedHardwareWell(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Box(
        modifier = modifier
            .clip(shape)
            .drawWithCache {
                val rPx = cornerRadius.toPx()
                val cr = CornerRadius(rPx, rPx)
                val bgGrad = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A0908), Color(0xFF11100F))
                )
                val innerShadowH = 9.dp.toPx().coerceAtMost(size.height * 0.45f)
                val topInnerShadow = Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent),
                    startY = 0f,
                    endY = innerShadowH
                )
                val lipGrad = Brush.verticalGradient(
                    colors = listOf(Color(0xFF040404), Color.White.copy(alpha = 0.13f))
                )
                val lipStroke = Stroke(width = 1.dp.toPx())

                onDrawBehind {
                    drawRoundRect(brush = bgGrad, cornerRadius = cr)
                    drawRoundRect(
                        brush = topInnerShadow,
                        size = Size(size.width, innerShadowH),
                        cornerRadius = cr
                    )
                    drawRoundRect(brush = lipGrad, cornerRadius = cr, style = lipStroke)
                }
            }
            .padding(contentPadding),
        content = content
    )
}

/**
 * Display digitale incassato sotto vetro scuro con matrice VFD ambra e riflesso obliquo.
 */
@Composable
fun AmberGlassDisplay(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Box(
        modifier = modifier
            .clip(shape)
            .then(clickMod)
            .drawWithCache {
                val rPx = cornerRadius.toPx()
                val cr = CornerRadius(rPx, rPx)
                val bgGrad = Brush.verticalGradient(
                    colors = listOf(Color(0xFF150D05), Color(0xFF0A0602))
                )
                val warmCore = Brush.radialGradient(
                    colors = listOf(Color(0xFF472100).copy(alpha = 0.42f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.55f),
                    radius = size.maxDimension * 0.65f
                )
                val dotColor = WarmAmber.copy(alpha = 0.045f)
                val dotStep = 6.dp.toPx()
                val glarePath = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width * 0.68f, 0f)
                    lineTo(size.width * 0.34f, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                val glareBrush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.085f), Color.Transparent),
                    start = Offset(0f, 0f),
                    end = Offset(size.width * 0.45f, size.height * 0.85f)
                )
                val borderGrad = Brush.verticalGradient(
                    colors = listOf(Color(0xFF040404), Color.White.copy(alpha = 0.14f))
                )
                val borderStroke = Stroke(width = 1.2.dp.toPx())

                onDrawBehind {
                    drawRoundRect(brush = bgGrad, cornerRadius = cr)
                    drawRoundRect(brush = warmCore, cornerRadius = cr)

                    // Micro-griglia VFD
                    var y = dotStep
                    while (y < size.height) {
                        var x = dotStep
                        while (x < size.width) {
                            drawCircle(color = dotColor, radius = 0.9f, center = Offset(x, y))
                            x += dotStep
                        }
                        y += dotStep
                    }

                    // Riflesso obliquo sul vetro
                    drawPath(path = glarePath, brush = glareBrush)
                    drawRoundRect(brush = borderGrad, cornerRadius = cr, style = borderStroke)
                }
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Micro-LED fisico hardware con ghiera d'incasso, alone radiale (bloom) e nucleo caldo.
 */
@Composable
fun HardwareGlowLed(
    isOn: Boolean,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val isOnState = rememberUpdatedState(isOn)
    val housingColor = remember { Color(0xFF070606) }
    val offBodyColor = remember { Color(0xFF2B2724) }
    val offSpecularColor = remember { Color.White.copy(alpha = 0.22f) }

    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                val housingR = minOf(this.size.width, this.size.height) * 0.28f
                val bloomR = minOf(this.size.width, this.size.height) * 0.5f
                val bloomBrush = Brush.radialGradient(
                    colors = listOf(
                        FlameOrange.copy(alpha = 0.65f),
                        FlameOrange.copy(alpha = 0.22f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = bloomR
                )
                val litBrush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFE0B2), FlameOrange, Color(0xFFB33E00)),
                    center = Offset(c.x - housingR * 0.22f, c.y - housingR * 0.22f),
                    radius = housingR * 1.2f
                )
                val specularCenter = Offset(c.x - housingR * 0.3f, c.y - housingR * 0.3f)

                onDrawBehind {
                    val lit = isOnState.value
                    if (lit) {
                        drawCircle(brush = bloomBrush, radius = bloomR, center = c)
                    }

                    // Ghiera nera d'incasso
                    drawCircle(color = housingColor, radius = housingR * 1.2f, center = c)

                    if (lit) {
                        drawCircle(brush = litBrush, radius = housingR, center = c)
                    } else {
                        drawCircle(color = offBodyColor, radius = housingR, center = c)
                        drawCircle(color = offSpecularColor, radius = housingR * 0.26f, center = specularCenter)
                    }
                }
            }
    )
}

/**
 * Tasto fisico 3D con fessura scavata, spessore inferiore (skirt), animazione meccanica alla pressione
 * e micro-LED opzionale nell'angolo superiore destro.
 */
@Composable
fun TactileHardwareButton(
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    cornerRadius: Dp = 11.dp,
    isAccent: Boolean = false,
    ledState: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressOffsetY = if (isPressed && enabled) 2.dp else 0.dp
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 44.dp)
            .height(height)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .drawWithCache {
                val rPx = cornerRadius.toPx()
                val cr = CornerRadius(rPx, rPx)
                val slotColor = Color(0xFF070606)
                val padPx = 2.dp.toPx()
                val skirtPx = if (isPressed && enabled) 1.dp.toPx() else 3.dp.toPx()
                val yOffset = if (isPressed && enabled) 2.dp.toPx() else 0f

                val capBrush = if (isAccent) {
                    Brush.verticalGradient(
                        colors = if (enabled) {
                            listOf(Color(0xFFFF7E29), FlameOrange, Color(0xFFC24400))
                        } else {
                            listOf(Color(0xFF3A3531), Color(0xFF282421))
                        }
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF34312E), Color(0xFF242220), Color(0xFF1A1816))
                    )
                }
                val topSpecular = if (isAccent && enabled) {
                    Color(0xFFFFC79E).copy(alpha = 0.72f)
                } else {
                    Color.White.copy(alpha = if (enabled) 0.18f else 0.06f)
                }
                val skirtColor = if (isAccent && enabled) Color(0xFF702400) else Color(0xFF0E0D0C)
                val capRadius = CornerRadius((rPx - padPx).coerceAtLeast(2f))
                val capW = (size.width - padPx * 2f).coerceAtLeast(2f)
                val capH = (size.height - padPx * 2f - skirtPx).coerceAtLeast(2f)
                val specularStrokeW = 1.2.dp.toPx()

                onDrawBehind {
                    // Fessura d'incasso
                    drawRoundRect(color = slotColor, cornerRadius = cr)

                    // Parete inferiore 3D (skirt)
                    drawRoundRect(
                        color = skirtColor,
                        topLeft = Offset(padPx, padPx + yOffset + 2f),
                        size = Size(capW, (size.height - padPx * 2f - yOffset).coerceAtLeast(2f)),
                        cornerRadius = capRadius
                    )

                    // Faccia superiore del tasto
                    drawRoundRect(
                        brush = capBrush,
                        topLeft = Offset(padPx, padPx + yOffset),
                        size = Size(capW, capH),
                        cornerRadius = capRadius
                    )

                    // Filetto speculare superiore colpito dalla luce
                    drawLine(
                        color = topSpecular,
                        start = Offset(padPx + rPx * 0.45f, padPx + yOffset + 1f),
                        end = Offset(size.width - padPx - rPx * 0.45f, padPx + yOffset + 1f),
                        strokeWidth = specularStrokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
    ) {
        if (ledState != null) {
            HardwareGlowLed(
                isOn = ledState,
                size = 16.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp + pressOffsetY, end = 6.dp)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .height(height)
                .offset { IntOffset(0, pressOffsetY.roundToPx()) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content
        )
    }
}

/**
 * Manopola potenziometro tornita in alluminio anodizzato con riflesso conico anisotropico (SweepGradient)
 * e corona di 21 tacche retroilluminate.
 */
@Composable
fun AnisotropicRotaryKnob(
    value: Float,
    enabled: Boolean,
    size: Dp = 98.dp,
    onGestureStart: () -> Unit = {},
    onValueChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var lastIntPct by remember { mutableIntStateOf((value * 100f).roundToInt()) }
    val currentValueState = rememberUpdatedState(value)
    val currentValue by currentValueState
    val currentEnabledState = rememberUpdatedState(enabled)
    val currentOnGestureStart by rememberUpdatedState(onGestureStart)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val activeArcColor = remember { FlameOrange }
    val activeBloomColor = remember { FlameOrange.copy(alpha = 0.35f) }
    val indBloomColor = remember { FlameOrange.copy(alpha = 0.45f) }
    val indActiveColor = remember { Color(0xFFFF8F3F) }
    val inactiveTickColor = remember { Color(0xFF4B4641) }
    val knurlRingColor = remember { Color(0xFF141312) }
    val knurlTickColor = remember { Color(0xFF2D2A27) }
    val faceRimColor = remember { Color.White.copy(alpha = 0.14f) }

    Box(
        modifier = Modifier
            .size(size)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dx = offset.x - cx
                    val dy = offset.y - cy
                    val dist = hypot(dx, dy)
                    if (dist >= minOf(this.size.width, this.size.height) * 0.18f) {
                        val rawDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                        val normDeg = if (rawDeg > 180f) rawDeg - 360f else rawDeg
                        if (normDeg in -145f..145f) {
                            val newVal = ((normDeg.coerceIn(-135f, 135f) + 135f) / 270f).coerceIn(0f, 1f)
                            currentOnGestureStart()
                            currentOnValueChange(newVal)
                        }
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var workingValue = 0f
                var prevAngleDeg: Float? = null
                val fullDragPx = 150.dp.toPx()

                detectDragGestures(
                    onDragStart = { startOffset ->
                        currentOnGestureStart()
                        workingValue = currentValue.coerceIn(0f, 1f)
                        val dx = startOffset.x - this.size.width / 2f
                        val dy = startOffset.y - this.size.height / 2f
                        prevAngleDeg = if (hypot(dx, dy) >= minOf(this.size.width, this.size.height) * 0.18f) {
                            Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        } else null
                    },
                    onDragEnd = { prevAngleDeg = null },
                    onDragCancel = { prevAngleDeg = null }
                ) { change, dragAmount ->
                    change.consume()
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dx = change.position.x - cx
                    val dy = change.position.y - cy
                    val dist = hypot(dx, dy)

                    var angularStep = 0f
                    if (dist >= minOf(this.size.width, this.size.height) * 0.20f) {
                        val curAngle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        val prev = prevAngleDeg
                        if (prev != null) {
                            var delta = curAngle - prev
                            while (delta > 180f) delta -= 360f
                            while (delta < -180f) delta += 360f
                            if (abs(delta) < 75f) {
                                angularStep = delta / 270f
                            }
                        }
                        prevAngleDeg = curAngle
                    } else {
                        prevAngleDeg = null
                    }

                    val linearStep = (-dragAmount.y + dragAmount.x * 0.45f) / fullDragPx
                    val step = if (abs(angularStep) > abs(linearStep)) angularStep else linearStep
                    workingValue = (workingValue + step).coerceIn(0f, 1f)

                    val pct = (workingValue * 100f).roundToInt()
                    if (abs(pct - lastIntPct) >= 3) {
                        lastIntPct = pct
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    currentOnValueChange(workingValue)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val c = Offset(this.size.width / 2f, this.size.height / 2f)
                    val outerR = minOf(this.size.width, this.size.height) / 2f - 4f
                    val bodyR = outerR - 13f
                    val faceR = bodyR - 4.5f
                    val shadowCenter = Offset(c.x, c.y + 5f)
                    val shadowRadius = bodyR * 1.24f
                    val shadowBrush = Brush.radialGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent),
                        center = shadowCenter,
                        radius = shadowRadius
                    )
                    val anisotropicBrush = Brush.sweepGradient(
                        0.00f to Color(0xFF1D1B1A),
                        0.15f to Color(0xFF4F4B47),
                        0.30f to Color(0xFF191716),
                        0.50f to Color(0xFF282523),
                        0.65f to Color(0xFF4C4844),
                        0.82f to Color(0xFF181615),
                        1.00f to Color(0xFF1D1B1A),
                        center = c
                    )
                    val faceRimStroke = Stroke(width = 1.2f)
                    val tickInnerR = outerR - 7.5f
                    val knurlInnerR = bodyR - 4f
                    val tickStarts = Array(21) { i ->
                        Offset(c.x + tickInnerR * KNOB_RADIAL_COS[i], c.y + tickInnerR * KNOB_RADIAL_SIN[i])
                    }
                    val tickEnds = Array(21) { i ->
                        Offset(c.x + outerR * KNOB_RADIAL_COS[i], c.y + outerR * KNOB_RADIAL_SIN[i])
                    }
                    val knurlStarts = Array(36) { k ->
                        Offset(c.x + knurlInnerR * KNOB_KNURL_COS[k], c.y + knurlInnerR * KNOB_KNURL_SIN[k])
                    }
                    val knurlEnds = Array(36) { k ->
                        Offset(c.x + bodyR * KNOB_KNURL_COS[k], c.y + bodyR * KNOB_KNURL_SIN[k])
                    }

                    onDrawBehind {
                        val curVal = currentValueState.value.coerceIn(0f, 1f)
                        val isEnabled = currentEnabledState.value

                        // 1. Corona di 21 tacche radiali (con bloom arancione sulle attive)
                        for (i in 0..20) {
                            val tFrac = i.toFloat() / 20f
                            val isLit = isEnabled && tFrac <= curVal + 0.01f
                            val p1 = tickStarts[i]
                            val p2 = tickEnds[i]
                            if (isLit) {
                                drawLine(
                                    color = activeBloomColor,
                                    start = p1,
                                    end = p2,
                                    strokeWidth = 6f,
                                    cap = StrokeCap.Round
                                )
                            }
                            drawLine(
                                color = if (isLit) activeArcColor else inactiveTickColor,
                                start = p1,
                                end = p2,
                                strokeWidth = 2.8f,
                                cap = StrokeCap.Round
                            )
                        }

                        // 2. Ombra portata morbida sotto il cilindro della manopola
                        drawCircle(brush = shadowBrush, radius = shadowRadius, center = shadowCenter)

                        // 3. Anello esterno zigrinato in alluminio anodizzato nero (ruota con la manopola)
                        drawCircle(color = knurlRingColor, radius = bodyR, center = c)
                        rotate(degrees = (curVal * 270f) - 135f, pivot = c) {
                            for (k in 0 until 36) {
                                drawLine(
                                    color = knurlTickColor,
                                    start = knurlStarts[k],
                                    end = knurlEnds[k],
                                    strokeWidth = 1.6f
                                )
                            }
                        }

                        // 4. Faccia superiore tornita con SweepGradient anisotropico a 4 quadranti
                        drawCircle(brush = anisotropicBrush, radius = faceR, center = c)
                        drawCircle(color = faceRimColor, radius = faceR, center = c, style = faceRimStroke)

                        // 5. Tacca indicatrice arancione luminosa con bloom
                        val valDeg = -225f + curVal * 270f
                        val valRad = Math.toRadians(valDeg.toDouble())
                        val cosV = cos(valRad).toFloat()
                        val sinV = sin(valRad).toFloat()
                        val indStart = Offset(c.x + (faceR * 0.34f) * cosV, c.y + (faceR * 0.34f) * sinV)
                        val indEnd = Offset(c.x + (faceR - 3.5f) * cosV, c.y + (faceR - 3.5f) * sinV)
                        if (isEnabled) {
                            drawLine(
                                color = indBloomColor,
                                start = indStart,
                                end = indEnd,
                                strokeWidth = 8f,
                                cap = StrokeCap.Round
                            )
                        }
                        drawLine(
                            color = if (isEnabled) indActiveColor else TextMuted,
                            start = indStart,
                            end = indEnd,
                            strokeWidth = 3.8f,
                            cap = StrokeCap.Round
                        )
                    }
                }
        )
    }
}

/**
 * Fader orizzontale calibrato da banco mixer con scanalatura a capsula incassata, 13 tacche
 * calibrate e cap 3D largo a 6 nervature con intarsio centrale arancione incandescente.
 */
@Composable
fun CalibratedAnalogFader(
    fraction: Float,
    tickCount: Int = 12,
    majorEvery: Int = 4,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    onGestureStart: () -> Unit = {},
    onFractionChange: (Float) -> Unit
) {
    val density = LocalDensity.current
    val currentOnGestureStart by rememberUpdatedState(onGestureStart)
    val currentOnFractionChange by rememberUpdatedState(onFractionChange)
    val faderCapBrush = remember {
        Brush.horizontalGradient(
            0.00f to Color(0xFF4F4B48),
            0.18f to Color(0xFF2D2B29),
            0.50f to Color(0xFF1A1918),
            0.82f to Color(0xFF2D2B29),
            1.00f to Color(0xFF4A4643)
        )
    }
    val activeTickColor = remember { FlameOrange }
    val inactiveTickColor = remember { Color(0xFF56514C) }
    val gripFractions = remember { floatArrayOf(0.13f, 0.24f, 0.35f, 0.65f, 0.76f, 0.87f) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val thumbW = 44.dp
        val thumbPx = with(density) { thumbW.toPx() }
        val usable = (widthPx - thumbPx).coerceAtLeast(1f)
        val clampedFrac = fraction.coerceIn(0f, 1f)
        val thumbOffset = clampedFrac * usable

        // Scanalatura a capsula scavata intorno al binario
        RecessedHardwareWell(
            cornerRadius = 7.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .align(Alignment.TopCenter)
                .offset(y = 11.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.Center)
            )
        }

        // Tacche calibrate inferiori + traccia luminosa attiva nella fessura
        Canvas(modifier = Modifier.fillMaxSize()) {
            val slotCenterY = with(density) { 18.dp.toPx() }
            val tickTop = with(density) { 40.dp.toPx() }
            for (i in 0..tickCount) {
                val tFrac = i.toFloat() / tickCount.toFloat()
                val x = (thumbPx / 2f) + tFrac * usable
                val isMajor = (i % majorEvery == 0)
                val isLit = enabled && tFrac <= clampedFrac + 0.01f
                drawLine(
                    color = if (isLit) activeTickColor else inactiveTickColor,
                    start = Offset(x, tickTop),
                    end = Offset(x, tickTop + if (isMajor) 11f else 6f),
                    strokeWidth = if (isMajor) 3f else 1.5f,
                    cap = StrokeCap.Round
                )
            }
            // Binario incassato & scia arancione
            drawLine(
                color = Color.Black,
                start = Offset(thumbPx / 2f, slotCenterY),
                end = Offset(widthPx - thumbPx / 2f, slotCenterY),
                strokeWidth = 6f,
                cap = StrokeCap.Round
            )
            if (enabled) {
                drawLine(
                    color = activeTickColor.copy(alpha = 0.78f),
                    start = Offset(thumbPx / 2f, slotCenterY),
                    end = Offset(thumbPx / 2f + thumbOffset, slotCenterY),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
        }

        // Cap 3D concavo largo a 6 nervature con intarsio centrale arancione
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToInt(), 0) }
                .align(Alignment.TopStart)
                .padding(top = 1.dp)
                .width(thumbW)
                .height(34.dp)
                .shadow(8.dp, RoundedCornerShape(5.dp))
                .clip(RoundedCornerShape(5.dp))
                .drawWithCache {
                    val cr = CornerRadius(5.dp.toPx())
                    val borderStroke = Stroke(width = 1.2.dp.toPx())
                    val coreGrad = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFD39B), FlameOrange, Color(0xFFD64B00))
                    )
                    val topBevel = Color.White.copy(alpha = 0.24f)
                    val ribHighlight = Color.White.copy(alpha = 0.10f)
                    val ribShadow = Color(0xFF0A0908)
                    val glowCoreColor = FlameOrange.copy(alpha = 0.45f)
                    onDrawBehind {
                        drawRoundRect(brush = faderCapBrush, cornerRadius = cr)
                        drawLine(
                            color = topBevel,
                            start = Offset(3f, 1.5f),
                            end = Offset(size.width - 3f, 1.5f),
                            strokeWidth = 1.5f
                        )
                        drawRoundRect(color = Color(0xFF070606), cornerRadius = cr, style = borderStroke)
                        // 6 nervature 3D (3 sinistra + 3 destra)
                        for (idx in gripFractions.indices) {
                            val gx = size.width * gripFractions[idx]
                            drawLine(
                                color = ribShadow,
                                start = Offset(gx, size.height * 0.14f),
                                end = Offset(gx, size.height * 0.86f),
                                strokeWidth = 2.2f
                            )
                            drawLine(
                                color = ribHighlight,
                                start = Offset(gx + 1.8f, size.height * 0.14f),
                                end = Offset(gx + 1.8f, size.height * 0.86f),
                                strokeWidth = 1f
                            )
                        }
                        // Intarsio arancione centrale incandescente
                        val coreW = 4.5.dp.toPx()
                        val coreX = (size.width - coreW) / 2f
                        drawRoundRect(
                            color = glowCoreColor,
                            topLeft = Offset(coreX - 2.5f, size.height * 0.08f),
                            size = Size(coreW + 5f, size.height * 0.84f),
                            cornerRadius = CornerRadius(3f)
                        )
                        drawRoundRect(
                            brush = coreGrad,
                            topLeft = Offset(coreX, size.height * 0.10f),
                            size = Size(coreW, size.height * 0.80f),
                            cornerRadius = CornerRadius(2f)
                        )
                    }
                }
        )

        if (enabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            currentOnGestureStart()
                            val f = ((offset.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                            currentOnFractionChange(f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                currentOnGestureStart()
                                val f = ((offset.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                                currentOnFractionChange(f)
                            }
                        ) { change, _ ->
                            change.consume()
                            val f = ((change.position.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                            currentOnFractionChange(f)
                        }
                    }
            )
        }
    }
}

// ============================================================================
// COMPONENTI SPECIFICI v4.3.0 (SWITCH PILLOLA, DISPLAY 7-SEGMENTI, DOT-MATRIX, TRASPORTO 3+1)
// ============================================================================

/**
 * Switch ibrido incassato a capsula continua (stile Slide 01):
 * - Il lato inattivo mostra testo inciso direttamente sul fondo scavato.
 * - Il lato attivo è una pillola sporgente arancione incandescente (#FC6000).
 */
@Composable
fun HybridPillSwitch(
    isRightSelected: Boolean,
    rightHasDraftLed: Boolean,
    leftLabel: String,
    rightLabel: String,
    onSelectRight: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePillBrush = remember {
        Brush.verticalGradient(
            colors = listOf(Color(0xFFFF8822), Color(0xFFFC6000), Color(0xFFD64B00))
        )
    }
    val inactivePillColor = remember { Color(0xFF8C8680) }

    RecessedHardwareWell(
        cornerRadius = 50.dp,
        modifier = modifier.height(46.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Lato sinistro (AUTO)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .then(
                        if (!isRightSelected) {
                            Modifier
                                .shadow(6.dp, RoundedCornerShape(50))
                                .drawWithCache {
                                    val cr = CornerRadius(size.height / 2f)
                                    val topHi = Color.White.copy(alpha = 0.25f)
                                    val border = Stroke(1.dp.toPx())
                                    onDrawBehind {
                                        drawRoundRect(brush = activePillBrush, cornerRadius = cr)
                                        drawLine(
                                            color = topHi,
                                            start = Offset(size.height * 0.45f, 1.5f),
                                            end = Offset(size.width - size.height * 0.45f, 1.5f),
                                            strokeWidth = 1.5f
                                        )
                                        drawRoundRect(color = Color(0xFF1A0900), cornerRadius = cr, style = border)
                                    }
                                }
                        } else Modifier
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelectRight(false) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = leftLabel,
                    color = if (!isRightSelected) Color(0xFFFFF8F2) else inactivePillColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp
                )
            }

            // Lato destro (STUDIO DECK)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .then(
                        if (isRightSelected) {
                            Modifier
                                .shadow(8.dp, RoundedCornerShape(50))
                                .drawWithCache {
                                    val cr = CornerRadius(size.height / 2f)
                                    val topHi = Color.White.copy(alpha = 0.28f)
                                    val border = Stroke(1.dp.toPx())
                                    onDrawBehind {
                                        drawRoundRect(brush = activePillBrush, cornerRadius = cr)
                                        drawLine(
                                            color = topHi,
                                            start = Offset(size.height * 0.45f, 1.5f),
                                            end = Offset(size.width - size.height * 0.45f, 1.5f),
                                            strokeWidth = 1.5f
                                        )
                                        drawRoundRect(color = Color(0xFF1A0900), cornerRadius = cr, style = border)
                                    }
                                }
                        } else Modifier
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelectRight(true) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (rightHasDraftLed && !isRightSelected) {
                        HardwareGlowLed(isOn = true, size = 6.dp)
                    }
                    Text(
                        text = rightLabel,
                        color = if (isRightSelected) Color(0xFFFFF8F2) else inactivePillColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}

private val SEVEN_SEG_MASK = intArrayOf(
    0b1111110, // 0
    0b0110000, // 1
    0b1101101, // 2
    0b1111001, // 3
    0b0110011, // 4
    0b1011011, // 5
    0b1011111, // 6
    0b1110000, // 7
    0b1111111, // 8
    0b1111011  // 9
)

private fun sevenSegMaskForChar(c: Char): Int = when (c) {
    in '0'..'9' -> SEVEN_SEG_MASK[c - '0']
    '-' -> 0b0000001
    else -> 0
}

/**
 * Display LED ambra a 7 segmenti inclinati (zero-allocazioni in DrawScope) con segmenti fantasma
 * "88:88.88 / 88:88.88" in #331D08 e cifre accese in #FFA733 + alone #FF7A00.
 */
@Composable
fun SevenSegmentTimecodeDisplay(
    timecodeText: String,
    sectionLabel: String,
    isSectionLedOn: Boolean,
    modifier: Modifier = Modifier
) {
    val ghostColor = remember { Color(0xFF331D08) }
    val litColor = remember { Color(0xFFFFA733) }
    val glowColor = remember { Color(0x66FF7A00) }
    val sepColor = remember { Color(0xFFCC7618) }

    AmberGlassDisplay(
        cornerRadius = 10.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            ) {
                val pattern = "88:88.88 / 88:88.88"
                val text = timecodeText.padEnd(pattern.length, ' ').take(pattern.length)
                val totalSlots = pattern.length
                val slotW = (size.width / totalSlots).coerceAtMost(size.height * 0.72f)
                val startX = (size.width - slotW * totalSlots) / 2f
                val h = size.height * 0.88f
                val topY = (size.height - h) / 2f
                val slant = h * 0.11f
                val segT = (slotW * 0.19f).coerceIn(2.2f, 4.2f)
                val padX = slotW * 0.16f

                for (i in 0 until totalSlots) {
                    val pChar = pattern[i]
                    val c = text[i]
                    val x0 = startX + i * slotW

                    when (pChar) {
                        ':' -> {
                            val cx = x0 + slotW * 0.5f
                            val isLit = c == ':'
                            val col = if (isLit) litColor else ghostColor
                            if (isLit) {
                                drawCircle(glowColor, radius = segT * 1.15f, center = Offset(cx + slant * 0.3f, topY + h * 0.32f))
                                drawCircle(glowColor, radius = segT * 1.15f, center = Offset(cx - slant * 0.3f, topY + h * 0.68f))
                            }
                            drawCircle(col, radius = segT * 0.62f, center = Offset(cx + slant * 0.3f, topY + h * 0.32f))
                            drawCircle(col, radius = segT * 0.62f, center = Offset(cx - slant * 0.3f, topY + h * 0.68f))
                        }
                        '.' -> {
                            val cx = x0 + slotW * 0.44f - slant * 0.45f
                            val cy = topY + h - segT * 0.6f
                            val isLit = c == '.'
                            if (isLit) {
                                drawCircle(glowColor, radius = segT * 1.2f, center = Offset(cx, cy))
                            }
                            drawCircle(if (isLit) litColor else ghostColor, radius = segT * 0.65f, center = Offset(cx, cy))
                        }
                        '/' -> {
                            val isLit = c == '/'
                            if (isLit) {
                                drawLine(
                                    color = glowColor,
                                    start = Offset(x0 + slotW * 0.72f, topY + h * 0.12f),
                                    end = Offset(x0 + slotW * 0.28f, topY + h * 0.88f),
                                    strokeWidth = segT * 1.7f,
                                    cap = StrokeCap.Round
                                )
                            }
                            drawLine(
                                color = if (isLit) sepColor else ghostColor,
                                start = Offset(x0 + slotW * 0.72f, topY + h * 0.12f),
                                end = Offset(x0 + slotW * 0.28f, topY + h * 0.88f),
                                strokeWidth = segT * 0.75f,
                                cap = StrokeCap.Round
                            )
                        }
                        ' ' -> Unit
                        else -> {
                            val mask = sevenSegMaskForChar(c)
                            val w = slotW - padX * 2f
                            val midY = topY + h * 0.5f
                            val xTopL = x0 + padX + slant
                            val xTopR = xTopL + w
                            val xMidL = x0 + padX + slant * 0.5f
                            val xMidR = xMidL + w
                            val xBotL = x0 + padX
                            val xBotR = xBotL + w

                            // Disegna prima tutti e 7 i segmenti fantasma, poi quelli accesi
                            for (pass in 0..1) {
                                val isLitPass = pass == 1
                                for (seg in 0..6) {
                                    val bit = 1 shl (6 - seg)
                                    val lit = (mask and bit) != 0
                                    if (isLitPass != lit) continue

                                    val s = when (seg) {
                                        0 -> Offset(xTopL + segT * 0.4f, topY) to Offset(xTopR - segT * 0.4f, topY)
                                        1 -> Offset(xTopR, topY + segT * 0.45f) to Offset(xMidR, midY - segT * 0.45f)
                                        2 -> Offset(xMidR, midY + segT * 0.45f) to Offset(xBotR, topY + h - segT * 0.45f)
                                        3 -> Offset(xBotL + segT * 0.4f, topY + h) to Offset(xBotR - segT * 0.4f, topY + h)
                                        4 -> Offset(xMidL, midY + segT * 0.45f) to Offset(xBotL, topY + h - segT * 0.45f)
                                        5 -> Offset(xTopL, topY + segT * 0.45f) to Offset(xMidL, midY - segT * 0.45f)
                                        else -> Offset(xMidL + segT * 0.4f, midY) to Offset(xMidR - segT * 0.4f, midY)
                                    }
                                    if (isLitPass) {
                                        drawLine(
                                            color = glowColor,
                                            start = s.first,
                                            end = s.second,
                                            strokeWidth = segT * 1.9f,
                                            cap = StrokeCap.Round
                                        )
                                    }
                                    drawLine(
                                        color = if (isLitPass) litColor else ghostColor,
                                        start = s.first,
                                        end = s.second,
                                        strokeWidth = segT,
                                        cap = StrokeCap.Round
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HardwareGlowLed(isOn = isSectionLedOn, size = 7.dp)
                Text(
                    text = sectionLabel,
                    color = litColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )
            }
        }
    }
}

private class DotMatrixGlyph(
    val cols: Int,
    val rows: IntArray
)

private val DOT_MATRIX_FONT_5X7: Map<Char, DotMatrixGlyph> = mapOf(
    'A' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001)),
    'B' to DotMatrixGlyph(5, intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110)),
    'C' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10000, 0b10000, 0b10000, 0b10001, 0b01110)),
    'D' to DotMatrixGlyph(5, intArrayOf(0b11100, 0b10010, 0b10001, 0b10001, 0b10001, 0b10010, 0b11100)),
    'E' to DotMatrixGlyph(5, intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111)),
    'F' to DotMatrixGlyph(5, intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000)),
    'G' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10000, 0b10111, 0b10001, 0b10001, 0b01110)),
    'H' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001)),
    'I' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110)),
    'J' to DotMatrixGlyph(5, intArrayOf(0b00111, 0b00010, 0b00010, 0b00010, 0b10010, 0b10010, 0b01100)),
    'K' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001)),
    'L' to DotMatrixGlyph(5, intArrayOf(0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111)),
    'M' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001)),
    'N' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001)),
    'O' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110)),
    'P' to DotMatrixGlyph(5, intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000)),
    'Q' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10101, 0b10010, 0b01101)),
    'R' to DotMatrixGlyph(5, intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001)),
    'S' to DotMatrixGlyph(5, intArrayOf(0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110)),
    'T' to DotMatrixGlyph(5, intArrayOf(0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100)),
    'U' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110)),
    'V' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01010, 0b00100)),
    'W' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001)),
    'X' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b01010, 0b10001, 0b10001)),
    'Y' to DotMatrixGlyph(5, intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100)),
    'Z' to DotMatrixGlyph(5, intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b10000, 0b11111)),
    '0' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110)),
    '1' to DotMatrixGlyph(5, intArrayOf(0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110)),
    '2' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111)),
    '3' to DotMatrixGlyph(5, intArrayOf(0b11110, 0b00001, 0b00001, 0b01110, 0b00001, 0b00001, 0b11110)),
    '4' to DotMatrixGlyph(5, intArrayOf(0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010)),
    '5' to DotMatrixGlyph(5, intArrayOf(0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110)),
    '6' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10000, 0b10000, 0b11110, 0b10001, 0b10001, 0b01110)),
    '7' to DotMatrixGlyph(5, intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000)),
    '8' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110)),
    '9' to DotMatrixGlyph(5, intArrayOf(0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00001, 0b01110)),
    '%' to DotMatrixGlyph(5, intArrayOf(0b11001, 0b11010, 0b00010, 0b00100, 0b01000, 0b01011, 0b10011)),
    '/' to DotMatrixGlyph(5, intArrayOf(0b00001, 0b00010, 0b00100, 0b00100, 0b00100, 0b01000, 0b10000)),
    '-' to DotMatrixGlyph(5, intArrayOf(0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000)),
    '+' to DotMatrixGlyph(5, intArrayOf(0b00000, 0b00100, 0b00100, 0b11111, 0b00100, 0b00100, 0b00000)),
    '*' to DotMatrixGlyph(5, intArrayOf(0b00100, 0b10101, 0b01110, 0b11111, 0b01110, 0b10101, 0b00100)),
    '(' to DotMatrixGlyph(5, intArrayOf(0b00010, 0b00100, 0b01000, 0b01000, 0b01000, 0b00100, 0b00010)),
    ')' to DotMatrixGlyph(5, intArrayOf(0b01000, 0b00100, 0b00010, 0b00010, 0b00010, 0b00100, 0b01000)),
    '●' to DotMatrixGlyph(5, intArrayOf(0b00000, 0b01110, 0b11111, 0b11111, 0b11111, 0b01110, 0b00000)),
    ':' to DotMatrixGlyph(3, intArrayOf(0b000, 0b010, 0b010, 0b000, 0b010, 0b010, 0b000)),
    '.' to DotMatrixGlyph(3, intArrayOf(0b000, 0b000, 0b000, 0b000, 0b000, 0b010, 0b010)),
    ' ' to DotMatrixGlyph(3, intArrayOf(0b000, 0b000, 0b000, 0b000, 0b000, 0b000, 0b000))
)
private val DOT_MATRIX_SPACE = DotMatrixGlyph(3, intArrayOf(0, 0, 0, 0, 0, 0, 0))

private fun normalizeDotMatrixText(raw: String): String {
    if (raw.isEmpty()) return ""
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        val mapped = when (ch.uppercaseChar()) {
            'À', 'Á', 'Â', 'Ã', 'Ä', 'Å' -> 'A'
            'È', 'É', 'Ê', 'Ë' -> 'E'
            'Ì', 'Í', 'Î', 'Ï' -> 'I'
            'Ò', 'Ó', 'Ô', 'Õ', 'Ö' -> 'O'
            'Ù', 'Ú', 'Û', 'Ü' -> 'U'
            '×' -> 'X'
            '•' -> '●'
            else -> ch.uppercaseChar()
        }
        sb.append(mapped)
    }
    return sb.toString()
}

private fun measureDotMatrixCols(text: String): Int {
    if (text.isEmpty()) return 0
    var cols = 0
    for (i in text.indices) {
        val glyph = DOT_MATRIX_FONT_5X7[text[i]] ?: DOT_MATRIX_SPACE
        cols += glyph.cols
        if (i < text.lastIndex) cols += 1
    }
    return cols
}

/**
 * Display LED ambra a matrice di punti 5×7 (stile Slide 04 "MUSICA / 75%"),
 * con cornice a doppia smussatura e zero allocazioni in DrawScope.
 */
@Composable
fun DotMatrixAmberDisplay(
    topText: String,
    bottomText: String,
    onClick: (() -> Unit)? = null,
    textScale: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    val dimDot = remember { Color(0xFF261808) }
    val litDot = remember { Color(0xFFFFB74D) }
    val glowDot = remember { Color(0x55FF7A00) }
    val normTop = remember(topText) { normalizeDotMatrixText(topText) }
    val normBottom = remember(bottomText) { normalizeDotMatrixText(bottomText) }
    val topCols = remember(normTop) { measureDotMatrixCols(normTop) }
    val bottomCols = remember(normBottom) { measureDotMatrixCols(normBottom) }
    val requiredCols = remember(topCols, bottomCols) {
        maxOf(46, topCols + 2, bottomCols + 2)
    }

    RecessedHardwareWell(
        cornerRadius = 10.dp,
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                } else Modifier
            )
    ) {
        AmberGlassDisplay(
            cornerRadius = 8.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                val rowHeight = size.height / 2f
                val baseStep = (rowHeight / 8.5f).coerceAtMost(size.width / requiredCols.toFloat())
                val step = baseStep * textScale.coerceIn(0.5f, 1.5f)
                val dotR = (step * 0.36f).coerceAtLeast(0.95f)

                for (lineIdx in 0..1) {
                    val str = if (lineIdx == 0) normTop else normBottom
                    val lineCols = if (lineIdx == 0) topCols else bottomCols
                    if (lineCols <= 0) continue
                    val totalW = ((lineCols - 1) * step).coerceAtLeast(1f)
                    val startX = (size.width - totalW) / 2f
                    val startY = lineIdx * rowHeight + (rowHeight - step * 6.5f) / 2f

                    var colCursor = 0
                    for (chIdx in str.indices) {
                        val glyph = DOT_MATRIX_FONT_5X7[str[chIdx]] ?: DOT_MATRIX_SPACE
                        val gx = startX + colCursor * step
                        val gCols = glyph.cols
                        for (r in 0..6) {
                            val rowBits = glyph.rows[r]
                            val cy = startY + r * step
                            for (c in 0 until gCols) {
                                val lit = ((rowBits shr (gCols - 1 - c)) and 1) == 1
                                val cx = gx + c * step
                                if (lit) {
                                    drawCircle(glowDot, radius = dotR * 1.9f, center = Offset(cx, cy))
                                    drawCircle(litDot, radius = dotR, center = Offset(cx, cy))
                                } else {
                                    drawCircle(dimDot, radius = dotR * 0.82f, center = Offset(cx, cy))
                                }
                            }
                        }
                        colCursor += gCols + 1
                    }
                }
            }
        }
    }
}

private enum class TransportIconKind { PREV, PLAY, PAUSE, NEXT, UNDO }

/**
 * Tasto meccanico incassato stile piastra trasporto (Panel 1), riusabile per gruppi di tasti
 * uniti o pad singoli con micro-LED opzionale in alto a destra.
 */
@Composable
fun HardwareWellKey(
    cornerShape: RoundedCornerShape,
    enabled: Boolean = true,
    ledState: Boolean? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val keyBrush = remember(isPressed, enabled) {
        if (isPressed && enabled) {
            Brush.verticalGradient(listOf(Color(0xFF1D1C1B), Color(0xFF282625)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF33302E), Color(0xFF201E1D), Color(0xFF171615)))
        }
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(cornerShape)
            .drawWithCache {
                val topLeftCr = cornerShape.topStart.toPx(size, this)
                val topRightCr = cornerShape.topEnd.toPx(size, this)
                val topHighlight = Color.White.copy(alpha = if (isPressed || !enabled) 0.04f else 0.14f)
                onDrawBehind {
                    drawRect(brush = keyBrush)
                    if (!isPressed && enabled) {
                        drawLine(
                            color = topHighlight,
                            start = Offset(topLeftCr.coerceAtLeast(4f), 1.5f),
                            end = Offset(size.width - topRightCr.coerceAtLeast(4f), 1.5f),
                            strokeWidth = 1.5f
                        )
                    }
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        if (ledState != null) {
            HardwareGlowLed(
                isOn = ledState,
                size = 14.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
            )
        }
        content()
    }
}

@Composable
private fun TransportWellKey(
    iconKind: TransportIconKind,
    enabled: Boolean,
    cornerShape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconColor = remember(enabled) {
        if (enabled) Color(0xFFF3EFE9) else Color(0xFF5D5954)
    }
    val undoPath = remember { Path() }

    HardwareWellKey(
        cornerShape = cornerShape,
        enabled = enabled,
        ledState = null,
        onClick = onClick,
        modifier = modifier
    ) {
        Spacer(
            modifier = Modifier
                .size(18.dp)
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val undoStrokeW = w * 0.13f
                    val undoStroke = Stroke(width = undoStrokeW, cap = StrokeCap.Round)
                    onDrawBehind {
                        when (iconKind) {
                            TransportIconKind.PREV -> {
                                val barW = w * 0.16f
                                drawRect(iconColor, topLeft = Offset(w * 0.14f, h * 0.20f), size = Size(barW, h * 0.60f))
                                undoPath.reset()
                                undoPath.moveTo(w * 0.84f, h * 0.18f)
                                undoPath.lineTo(w * 0.34f, h * 0.50f)
                                undoPath.lineTo(w * 0.84f, h * 0.82f)
                                undoPath.close()
                                drawPath(undoPath, iconColor)
                            }
                            TransportIconKind.PLAY -> {
                                undoPath.reset()
                                undoPath.moveTo(w * 0.24f, h * 0.16f)
                                undoPath.lineTo(w * 0.84f, h * 0.50f)
                                undoPath.lineTo(w * 0.24f, h * 0.84f)
                                undoPath.close()
                                drawPath(undoPath, iconColor)
                            }
                            TransportIconKind.PAUSE -> {
                                val barW = w * 0.24f
                                drawRect(iconColor, topLeft = Offset(w * 0.20f, h * 0.18f), size = Size(barW, h * 0.64f))
                                drawRect(iconColor, topLeft = Offset(w * 0.56f, h * 0.18f), size = Size(barW, h * 0.64f))
                            }
                            TransportIconKind.NEXT -> {
                                undoPath.reset()
                                undoPath.moveTo(w * 0.16f, h * 0.18f)
                                undoPath.lineTo(w * 0.66f, h * 0.50f)
                                undoPath.lineTo(w * 0.16f, h * 0.82f)
                                undoPath.close()
                                drawPath(undoPath, iconColor)
                                val barW = w * 0.16f
                                drawRect(iconColor, topLeft = Offset(w * 0.70f, h * 0.20f), size = Size(barW, h * 0.60f))
                            }
                            TransportIconKind.UNDO -> {
                                drawArc(
                                    color = iconColor,
                                    startAngle = -90f,
                                    sweepAngle = 215f,
                                    useCenter = false,
                                    topLeft = Offset(w * 0.24f, h * 0.30f),
                                    size = Size(w * 0.56f, h * 0.54f),
                                    style = undoStroke
                                )
                                drawLine(
                                    color = iconColor,
                                    start = Offset(w * 0.54f, h * 0.30f),
                                    end = Offset(w * 0.26f, h * 0.30f),
                                    strokeWidth = undoStrokeW,
                                    cap = StrokeCap.Round
                                )
                                undoPath.reset()
                                undoPath.moveTo(w * 0.14f, h * 0.30f)
                                undoPath.lineTo(w * 0.38f, h * 0.12f)
                                undoPath.lineTo(w * 0.38f, h * 0.48f)
                                undoPath.close()
                                drawPath(undoPath, iconColor)
                            }
                        }
                    }
                }
        )
    }
}

/**
 * Gruppo trasporto meccanico 3+1 da piastra analogica (stile Slide 01):
 * 3 tasti uniti in un'unica vaschetta incassata separati da fessure nere da 2dp,
 * più 1 tasto Undo quadrato separato nella propria vaschetta a destra.
 */
@Composable
fun JoinedTransportGroup(
    isPlaying: Boolean,
    canPrev: Boolean,
    canPlayPause: Boolean,
    canNext: Boolean,
    canUndo: Boolean,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val leftShape = remember { RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 2.dp, bottomEnd = 2.dp) }
    val midShape = remember { RoundedCornerShape(2.dp) }
    val rightShape = remember { RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 8.dp, bottomEnd = 8.dp) }
    val soloShape = remember { RoundedCornerShape(8.dp) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RecessedHardwareWell(
            cornerRadius = 10.dp,
            modifier = Modifier
                .weight(3f)
                .fillMaxHeight()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                TransportWellKey(
                    iconKind = TransportIconKind.PREV,
                    enabled = canPrev,
                    cornerShape = leftShape,
                    onClick = onPrev,
                    modifier = Modifier.weight(1f)
                )
                TransportWellKey(
                    iconKind = if (isPlaying) TransportIconKind.PAUSE else TransportIconKind.PLAY,
                    enabled = canPlayPause,
                    cornerShape = midShape,
                    onClick = onPlayPause,
                    modifier = Modifier.weight(1f)
                )
                TransportWellKey(
                    iconKind = TransportIconKind.NEXT,
                    enabled = canNext,
                    cornerShape = rightShape,
                    onClick = onNext,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        RecessedHardwareWell(
            cornerRadius = 10.dp,
            modifier = Modifier
                .width(62.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            ) {
                TransportWellKey(
                    iconKind = TransportIconKind.UNDO,
                    enabled = canUndo,
                    cornerShape = soloShape,
                    onClick = onUndo,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
