package com.example.crossreel

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crossreel.ui.theme.*
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Card di avanzamento condivisa tra Modalità AUTO e STUDIO DECK durante l'elaborazione AI/Media3.
 */
@Composable
fun GenerationProgressCard(
    status: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = SurfaceContainerHigh,
        border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = FlameOrange,
                trackColor = SurfaceContainerHighest
            )
            Spacer(modifier = Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    color = FlameOrange,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Banner condiviso per aprire il video esportato nella galleria/player di sistema.
 */
@Composable
fun ExportReadyBanner(
    text: String,
    showPlayIcon: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = if (enabled) PrimaryContainerColor else SurfaceContainerLow,
        border = BorderStroke(
            width = if (enabled) 1.5.dp else 1.dp,
            color = if (enabled) FlameOrange else OutlineVariantColor
        )
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (showPlayIcon) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_play_arrow),
                    contentDescription = "Apri video",
                    tint = if (enabled) FlameOrange else TextMuted,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                ),
                color = if (enabled) Color.White else TextMuted
            )
        }
    }
}

/**
 * Riquadro riepilogativo in stile Google Material 3 Expressive posizionato sopra il pulsante
 * CTA "CREA REEL" / "ESPORTA REEL", con aggiornamento reattivo delle specifiche tecniche.
 */
@Composable
fun OutputSpecsSummaryCard(
    specs: OutputVideoSpecs,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.animateContentSize(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        ),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(FlameOrange)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SPECIFICHE OUTPUT FINALE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.sp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = PrimaryContainerColor
                ) {
                    AnimatedContent(
                        targetState = specs.formatBadge,
                        label = "formatBadgeAnim"
                    ) { badge ->
                        Text(
                            text = badge,
                            style = TabularNumberStyle.copy(
                                fontSize = 10.sp,
                                color = FlameOrange,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutputSpecPill(
                    label = "Risoluzione",
                    value = specs.resolutionLabel,
                    subValue = "px",
                    modifier = Modifier.weight(1f)
                )
                OutputSpecPill(
                    label = "Frame Rate",
                    value = specs.frameRateLabel,
                    subValue = "Costante",
                    modifier = Modifier.weight(1f)
                )
                OutputSpecPill(
                    label = "Profondità Colore",
                    value = specs.colorDepthLabel,
                    subValue = specs.colorSpaceBadge,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun OutputSpecPill(
    label: String,
    value: String,
    subValue: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, OutlineVariantColor.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height(4.dp))
            AnimatedContent(
                targetState = value,
                label = "specValueAnim"
            ) { currentVal ->
                Text(
                    text = currentVal,
                    style = TabularNumberStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subValue,
                style = TabularNumberStyle.copy(
                    fontSize = 9.sp,
                    color = FlameOrange.copy(alpha = 0.85f),
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Fader orizzontale per la durata del Reel, costruito sopra `CalibratedAnalogFader` per evitare
 * duplicazioni di gesture handling e disegno 3D.
 */
@Composable
fun ExpressiveDurationSlider(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange = 5..60,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var lastHapticValue by remember { mutableIntStateOf(value) }
    val span = (range.last - range.first).coerceAtLeast(1)
    val frac = ((value - range.first).toFloat() / span.toFloat()).coerceIn(0f, 1f)

    Box(modifier = modifier.fillMaxWidth()) {
        CalibratedAnalogFader(
            fraction = frac,
            tickCount = 22,
            majorEvery = 2,
            enabled = true,
            height = 60.dp,
            onFractionChange = { newFrac ->
                val newVal = (range.first + (newFrac * span).roundToInt()).coerceIn(range.first, range.last)
                if (newVal != lastHapticValue) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    lastHapticValue = newVal
                    onValueChange(newVal)
                }
            }
        )
    }
}

/**
 * Chip selettore M3 Expressive a forma dinamica.
 */
@Composable
fun ExpressiveFilterChip(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cornerRadius: Dp by animateDpAsState(
        targetValue = if (isSelected) 22.dp else 14.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "chipCorner"
    )

    val backgroundColor by animateColorAsState(
        targetValue = if (isSelected) FlameOrange else SurfaceContainerHigh,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "chipBg"
    )

    val contentColor = if (isSelected) Color.White else TextPrimary
    val borderColor = if (isSelected) FlameOrange else OutlineVariantColor

    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(cornerRadius))
            .background(backgroundColor)
            .border(1.dp, borderColor, RoundedCornerShape(cornerRadius))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title.uppercase(),
            color = contentColor,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
            letterSpacing = 0.5.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun UpdatePromptDialog(
    update: AppUpdater.UpdateInfo,
    downloadFailed: Boolean,
    downloadProgress: Float,
    downloadedMb: Float,
    totalMb: Float,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceContainerHigh,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFDADADA),
        title = {
            Text(
                text = "Nuova versione disponibile (${update.versionName})",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = when {
                        update.isReady -> "Aggiornamento scaricato e pronto per l'installazione."
                        downloadFailed -> "Download dell'aggiornamento non riuscito. Verifica la connessione e riprova."
                        else -> "Download dell'aggiornamento dal repository ufficiale in corso..."
                    }
                )
                if (!update.isReady && !downloadFailed) {
                    if (totalMb > 0f) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = FlameOrange,
                            trackColor = Color(0xFF2E2E2E)
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f / %.1f MB (%d%%)",
                                downloadedMb,
                                totalMb,
                                (downloadProgress * 100f).toInt().coerceIn(0, 100)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFDADADA)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = FlameOrange,
                            trackColor = Color(0xFF2E2E2E)
                        )
                    }
                }
                Text(
                    text = "Versione attuale: ${BuildConfig.VERSION_NAME}\nNuova versione: ${update.versionName}\nFile: ${update.apkFileName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = FlameOrange
                )
            }
        },
        confirmButton = {
            when {
                update.isReady -> {
                    Button(
                        onClick = onInstall,
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                    ) {
                        Text("Installa", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                downloadFailed -> {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                    ) {
                        Text("Riprova", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                    ) {
                        Text("Download...", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Continua con la versione attuale", color = Color(0xFFB0B0B0))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShootingGuideBottomSheet(onDismiss: () -> Unit) {
    val sheetScroll = rememberScrollState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceContainerLow,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(sheetScroll)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = ShootingGuideCore.SHEET_TITLE,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
            Text(
                text = ShootingGuideCore.SHEET_SUBTITLE,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(ShootingGuideCore.QUICK_SPECS) { spec ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = PrimaryContainerColor,
                        border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = spec,
                            color = FlameOrange,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SurfaceContainer,
                border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = ShootingGuideCore.AI_SHIELD_NOTE,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFD8C2),
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = ShootingGuideCore.CLIP_PLAN_TITLE,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = FlameOrange,
                letterSpacing = 0.8.sp
            )
            Text(
                text = ShootingGuideCore.CLIP_PLAN_SUBTITLE,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = TextSecondary
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainer,
                border = BorderStroke(1.dp, OutlineVariantColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    ShootingGuideCore.CLIP_PLAN_PRESETS.forEachIndexed { idx, preset ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = OutlineVariantColor.copy(alpha = 0.55f),
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                        ReelClipPlanPresetRow(preset = preset)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SecondaryContainerColor.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "📐 PERCHÉ FUNZIONA QUESTO SCHEMA",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp
                        ),
                        color = WarmAmber
                    )
                    Text(
                        text = ShootingGuideCore.CLIP_PLAN_RULE_NOTE,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = OnSecondaryContainerColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "✅ COSA FARE",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = Color(0xFF4CAF50),
                letterSpacing = 0.8.sp
            )
            ShootingGuideCore.DO_TIPS.forEach { tip ->
                ShootingGuideTipCard(tip = tip, accentColor = Color(0xFF4CAF50))
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "❌ COSA EVITARE",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = Color(0xFFFF7043),
                letterSpacing = 0.8.sp
            )
            ShootingGuideCore.DONT_TIPS.forEach { tip ->
                ShootingGuideTipCard(tip = tip, accentColor = Color(0xFFFF7043))
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FlameOrange),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("HO CAPITO", color = Color.White, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun ReelClipPlanPresetRow(preset: ReelClipPlanPreset) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = PrimaryContainerColor,
            border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.55f)),
            modifier = Modifier.width(54.dp)
        ) {
            Column(
                modifier = Modifier.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "REEL",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    color = TextSecondary,
                    letterSpacing = 0.6.sp
                )
                Text(
                    text = preset.reelDurationLabel,
                    style = TabularNumberStyle.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = FlameOrange
                    )
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = preset.idealClipCount,
                    style = TabularNumberStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                )
                Text(
                    text = "• ${preset.clipDurationRange}",
                    style = TabularNumberStyle.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = WarmAmber
                    )
                )
            }
            Text(
                text = "${preset.totalRawFootage} • ${preset.directorSummary}",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                ),
                color = TextSecondary
            )
            Text(
                text = preset.formatHint,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = TextMuted
            )
        }
    }
}

@Composable
private fun ShootingGuideTipCard(tip: ShootingGuideTip, accentColor: Color) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceContainer,
        border = BorderStroke(1.dp, OutlineVariantColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = tip.badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = accentColor,
                letterSpacing = 0.8.sp
            )
            Text(
                text = tip.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = tip.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}
