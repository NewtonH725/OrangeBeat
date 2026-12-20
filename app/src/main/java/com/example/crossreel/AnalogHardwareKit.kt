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
import androidx.compose.ui.unit.TextUnit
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

fun amberLedGlowTextStyle(fontSize: TextUnit, fontWeight: FontWeight = FontWeight.Black): TextStyle {
    return TabularNumberStyle.copy(
        fontSize = fontSize,
        fontWeight = fontWeight,
        color = WarmAmber,
        shadow = Shadow(
            color = Color(0xFFFF7A00).copy(alpha = 0.78f),
            offset = Offset.Zero,
            blurRadius = 14f
        )
    )
}

/**
 * Disegna una vite nera anodizzata 3D svasata con sede incassata, testa bombata e fessura inclinata.
 */
fun DrawScope.draw3DScrew(center: Offset, radiusPx: Float, slotAngleDeg: Float = 35f) {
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
        style = Stroke(width = 1.2f)
    )

    // 2. Testa bombata metallica scura con riflesso radiale disassato
    val headBrush = Brush.radialGradient(
        colors = listOf(Color(0xFF423E3A), Color(0xFF1A1816), Color(0xFF0A0909)),
        center = Offset(center.x - radiusPx * 0.28f, center.y - radiusPx * 0.28f),
        radius = radiusPx * 1.35f
    )
    drawCircle(brush = headBrush, radius = radiusPx, center = center)

    // 3. Fessura a taglio inclinata con ombra + bordo lucido
    rotate(degrees = slotAngleDeg, pivot = center) {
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

                    // 4 viti 3D anodizzate agli angoli
                    if (showScrews) {
                        draw3DScrew(Offset(screwInset, screwInset), screwRadius, 35f)
                        draw3DScrew(Offset(size.width - screwInset, screwInset), screwRadius, -28f)
                        draw3DScrew(Offset(screwInset, size.height - screwInset), screwRadius, -42f)
                        draw3DScrew(Offset(size.width - screwInset, size.height - screwInset), screwRadius, 22f)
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
    Canvas(modifier = modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val housingR = minOf(this.size.width, this.size.height) * 0.28f
        val bloomR = minOf(this.size.width, this.size.height) * 0.5f

        if (isOn) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        FlameOrange.copy(alpha = 0.65f),
                        FlameOrange.copy(alpha = 0.22f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = bloomR
                ),
                radius = bloomR,
                center = c
            )
        }

        // Ghiera nera d'incasso
        drawCircle(color = Color(0xFF070606), radius = housingR * 1.2f, center = c)

        if (isOn) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFE0B2), FlameOrange, Color(0xFFB33E00)),
                    center = Offset(c.x - housingR * 0.22f, c.y - housingR * 0.22f),
                    radius = housingR * 1.2f
                ),
                radius = housingR,
                center = c
            )
        } else {
            drawCircle(color = Color(0xFF2B2724), radius = housingR, center = c)
            drawCircle(
                color = Color.White.copy(alpha = 0.22f),
                radius = housingR * 0.26f,
                center = Offset(c.x - housingR * 0.3f, c.y - housingR * 0.3f)
            )
        }
    }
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
                        strokeWidth = 1.2.dp.toPx(),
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
    val currentValue by rememberUpdatedState(value)
    val currentOnGestureStart by rememberUpdatedState(onGestureStart)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val activeArcColor = remember { FlameOrange }
    val inactiveTickColor = remember { Color(0xFF4B4641) }
    val knurlRingColor = remember { Color(0xFF141312) }
    val knurlTickColor = remember { Color(0xFF2D2A27) }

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
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val outerR = minOf(this.size.width, this.size.height) / 2f - 4f

            // 1. Corona di 21 tacche radiali (con bloom arancione sulle attive)
            val totalTicks = 20
            for (i in 0..totalTicks) {
                val tFrac = i.toFloat() / totalTicks.toFloat()
                val deg = -225f + tFrac * 270f
                val rad = Math.toRadians(deg.toDouble())
                val p1 = Offset(c.x + (outerR - 7.5f) * cos(rad).toFloat(), c.y + (outerR - 7.5f) * sin(rad).toFloat())
                val p2 = Offset(c.x + outerR * cos(rad).toFloat(), c.y + outerR * sin(rad).toFloat())
                val isLit = enabled && tFrac <= value + 0.01f
                if (isLit) {
                    drawLine(
                        color = activeArcColor.copy(alpha = 0.35f),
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
            val bodyR = outerR - 13f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent),
                    center = Offset(c.x, c.y + 5f),
                    radius = bodyR * 1.24f
                ),
                radius = bodyR * 1.24f,
                center = Offset(c.x, c.y + 5f)
            )

            // 3. Anello esterno zigrinato in alluminio anodizzato nero (ruota con la manopola)
            drawCircle(color = knurlRingColor, radius = bodyR, center = c)
            rotate(degrees = (value.coerceIn(0f, 1f) * 270f) - 135f, pivot = c) {
                val knurls = 36
                for (k in 0 until knurls) {
                    val rad = Math.toRadians((k * (360f / knurls)).toDouble())
                    drawLine(
                        color = knurlTickColor,
                        start = Offset(c.x + (bodyR - 4f) * cos(rad).toFloat(), c.y + (bodyR - 4f) * sin(rad).toFloat()),
                        end = Offset(c.x + bodyR * cos(rad).toFloat(), c.y + bodyR * sin(rad).toFloat()),
                        strokeWidth = 1.6f
                    )
                }
            }

            // 4. Faccia superiore tornita con SweepGradient anisotropico a 4 quadranti
            val faceR = bodyR - 4.5f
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
            drawCircle(brush = anisotropicBrush, radius = faceR, center = c)
            drawCircle(
                color = Color.White.copy(alpha = 0.14f),
                radius = faceR,
                center = c,
                style = Stroke(width = 1.2f)
            )

            // 5. Tacca indicatrice arancione luminosa con bloom
            val valDeg = -225f + value.coerceIn(0f, 1f) * 270f
            val valRad = Math.toRadians(valDeg.toDouble())
            val indStart = Offset(c.x + (faceR * 0.34f) * cos(valRad).toFloat(), c.y + (faceR * 0.34f) * sin(valRad).toFloat())
            val indEnd = Offset(c.x + (faceR - 3.5f) * cos(valRad).toFloat(), c.y + (faceR - 3.5f) * sin(valRad).toFloat())
            if (enabled) {
                drawLine(
                    color = activeArcColor.copy(alpha = 0.45f),
                    start = indStart,
                    end = indEnd,
                    strokeWidth = 8f,
                    cap = StrokeCap.Round
                )
            }
            drawLine(
                color = if (enabled) Color(0xFFFF8F3F) else TextMuted,
                start = indStart,
                end = indEnd,
                strokeWidth = 3.8f,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Fader orizzontale calibrato da banco mixer con scanalatura incassata, tacche illuminate
 * e cap 3D zigrinato con intarsio centrale arancione incandescente.
 */
@Composable
fun CalibratedAnalogFader(
    fraction: Float,
    tickCount: Int = 16,
    majorEvery: Int = 4,
    enabled: Boolean = true,
    height: Dp = 54.dp,
    onGestureStart: () -> Unit = {},
    onFractionChange: (Float) -> Unit
) {
    val density = LocalDensity.current
    val currentOnGestureStart by rememberUpdatedState(onGestureStart)
    val currentOnFractionChange by rememberUpdatedState(onFractionChange)
    val faderCapBrush = remember {
        Brush.horizontalGradient(
            0.00f to Color(0xFF474340),
            0.22f to Color(0xFF282624),
            0.50f to Color(0xFF171615),
            0.78f to Color(0xFF282624),
            1.00f to Color(0xFF43403D)
        )
    }
    val activeTickColor = remember { FlameOrange }
    val inactiveTickColor = remember { Color(0xFF56514C) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val thumbW = 36.dp
        val thumbPx = with(density) { thumbW.toPx() }
        val usable = (widthPx - thumbPx).coerceAtLeast(1f)
        val clampedFrac = fraction.coerceIn(0f, 1f)
        val thumbOffset = clampedFrac * usable

        // Tacche calibrate inferiori + traccia luminosa attiva nella fessura
        Canvas(modifier = Modifier.fillMaxSize()) {
            val slotCenterY = size.height * 0.42f
            val tickTop = size.height * 0.78f
            for (i in 0..tickCount) {
                val tFrac = i.toFloat() / tickCount.toFloat()
                val x = (thumbPx / 2f) + tFrac * usable
                val isMajor = (i % majorEvery == 0)
                val isLit = enabled && tFrac <= clampedFrac + 0.01f
                drawLine(
                    color = if (isLit) activeTickColor else inactiveTickColor,
                    start = Offset(x, tickTop),
                    end = Offset(x, tickTop + if (isMajor) 9f else 5f),
                    strokeWidth = if (isMajor) 2.5f else 1.4f,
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
                    color = activeTickColor.copy(alpha = 0.75f),
                    start = Offset(thumbPx / 2f, slotCenterY),
                    end = Offset(thumbPx / 2f + thumbOffset, slotCenterY),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
        }

        // Scanalatura scavata intorno al binario
        RecessedHardwareWell(
            cornerRadius = 5.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(11.dp)
                .align(Alignment.TopCenter)
                .padding(top = 0.dp)
                .offset(y = with(density) { (height.toPx() * 0.42f - 5.5.dp.toPx()).toDp() })
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.Center)
            )
        }

        // Cap 3D concavo zigrinato con intarsio centrale arancione
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToInt(), 0) }
                .align(Alignment.TopStart)
                .padding(top = 2.dp)
                .width(thumbW)
                .height(38.dp)
                .shadow(8.dp, RoundedCornerShape(5.dp))
                .clip(RoundedCornerShape(5.dp))
                .drawWithCache {
                    val cr = CornerRadius(5.dp.toPx())
                    val borderStroke = Stroke(width = 1.2.dp.toPx())
                    val coreGrad = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFCA8A), FlameOrange, Color(0xFFD64B00))
                    )
                    onDrawBehind {
                        drawRoundRect(brush = faderCapBrush, cornerRadius = cr)
                        drawRoundRect(color = Color(0xFF070606), cornerRadius = cr, style = borderStroke)
                        // Zigrinature laterali
                        val gripPositions = listOf(0.18f, 0.30f, 0.70f, 0.82f)
                        gripPositions.forEach { gf ->
                            val gx = size.width * gf
                            drawLine(
                                color = Color(0xFF0B0A09),
                                start = Offset(gx, size.height * 0.16f),
                                end = Offset(gx, size.height * 0.84f),
                                strokeWidth = 2f
                            )
                        }
                        // Intarsio arancione centrale incandescente
                        val coreW = 4.dp.toPx()
                        val coreX = (size.width - coreW) / 2f
                        drawRoundRect(
                            color = FlameOrange.copy(alpha = 0.45f),
                            topLeft = Offset(coreX - 2f, size.height * 0.10f),
                            size = Size(coreW + 4f, size.height * 0.80f),
                            cornerRadius = CornerRadius(3f)
                        )
                        drawRoundRect(
                            brush = coreGrad,
                            topLeft = Offset(coreX, size.height * 0.12f),
                            size = Size(coreW, size.height * 0.76f),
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
