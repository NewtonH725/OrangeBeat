package com.example.crossreel

import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crossreel.ui.theme.*
import kotlin.math.roundToInt

/**
 * Schermata della modalità AUTO estratta da MainActivity per ridurre la complessità monolitica
 * e isolare le recomposition.
 */
@Composable
fun AutoDeckContent(
    soundtracks: List<String>,
    selectedOrientation: OutputOrientation,
    selectedVideos: List<Uri>,
    totalUsableSourceMs: Long,
    selectedDuration: Int,
    selectedDirectorStyle: DirectorStyle,
    selectedSoundtrack: String,
    selectedColorPreset: ColorPreset,
    selectedVfxPreset: VfxPreset,
    outputSpecs: OutputVideoSpecs,
    isGenerating: Boolean,
    generationStatus: String,
    savedVideoUri: Uri?,
    hasStudioDraft: Boolean,
    onSelectOrientation: (OutputOrientation) -> Unit,
    onPickVideos: () -> Unit,
    onOpenShootingGuide: () -> Unit,
    onDurationChange: (Int) -> Unit,
    onSelectDirectorStyle: (DirectorStyle) -> Unit,
    onSelectSoundtrack: (String) -> Unit,
    onSelectColorPreset: (ColorPreset) -> Unit,
    onSelectVfxPreset: (VfxPreset) -> Unit,
    onGenerateReel: () -> Unit,
    onOpenAiPreviewInStudio: () -> Unit,
    onOpenSavedVideo: (Uri) -> Unit,
    onSwitchToStudio: () -> Unit
) {
    // SEZIONE 0: ORIENTAMENTO OUTPUT FINALE
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ORIENTAMENTO OUTPUT",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                letterSpacing = 1.sp
            )
            Text(
                text = "${selectedOrientation.displayName.uppercase()} (${selectedOrientation.ratioLabel})",
                style = TabularNumberStyle.copy(
                    fontSize = 11.sp,
                    color = FlameOrange,
                    fontWeight = FontWeight.Bold
                )
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutputOrientation.entries.forEach { orientation ->
                ExpressiveFilterChip(
                    title = "${orientation.displayName} ${orientation.ratioLabel}",
                    isSelected = orientation == selectedOrientation,
                    onClick = { onSelectOrientation(orientation) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(20.dp))

    // SEZIONE 1: SORGENTI CLIP VIDEO
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CLIP VIDEO SORGENTE",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                letterSpacing = 1.sp
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selectedVideos.isNotEmpty()) PrimaryContainerColor else SurfaceContainerHighest
            ) {
                val usableSecBadge = (totalUsableSourceMs / 1000L).coerceAtLeast(1L)
                Text(
                    text = if (selectedVideos.isNotEmpty()) "${selectedVideos.size} CLIP • ~${usableSecBadge}s" else "NESSUNA",
                    style = TabularNumberStyle.copy(
                        fontSize = 11.sp,
                        color = if (selectedVideos.isNotEmpty()) FlameOrange else TextMuted
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Button(
            onClick = onPickVideos,
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (selectedVideos.isEmpty()) FlameOrange else SurfaceContainerHigh,
                contentColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = if (selectedVideos.isNotEmpty()) "MODIFICA SELEZIONE CLIP" else "SELEZIONA VIDEO DALLA GALLERIA",
                style = MaterialTheme.typography.labelLarge,
                letterSpacing = 0.5.sp
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onOpenShootingGuide,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.55f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = SurfaceContainer,
                contentColor = FlameOrange
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
        ) {
            Text(
                text = ShootingGuideCore.BUTTON_LABEL,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }
    }

    Spacer(modifier = Modifier.height(20.dp))

    // SEZIONE 2: REGOLAZIONE DURATA & STRUMENTO ANALOGICO
    SectionCard(
        modifier = Modifier.animateContentSize(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        )
    ) {
        MixerKnobWithVuMeter(
            value = selectedDuration,
            onValueChange = onDurationChange,
            range = 5..60
        )

        Spacer(modifier = Modifier.height(20.dp))

        ExpressiveDurationSlider(
            value = selectedDuration,
            onValueChange = onDurationChange,
            range = 5..60
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "5 s (Min)",
                style = TabularNumberStyle.copy(fontSize = 11.sp, color = TextMuted)
            )
            Text(
                text = "60 s (Max)",
                style = TabularNumberStyle.copy(fontSize = 11.sp, color = TextMuted)
            )
        }

        val usableSourceSec = (totalUsableSourceMs / 1000L).toInt()
        if (selectedVideos.size >= 2 && usableSourceSec > 0 && selectedDuration > usableSourceSec) {
            val isVeryShort = selectedDuration > (usableSourceSec * 1.65f).roundToInt()
            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = PrimaryContainerColor.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(FlameOrange)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (isVeryShort) {
                            "Girato ridotto (~${usableSourceSec}s per ${selectedDuration}s): attivati Slow-Motion adattivo e rotazione completa. Aggiungi più clip per zero riusi."
                        } else {
                            "Girato utile ~${usableSourceSec}s per ${selectedDuration}s: Slow-Motion adattivo attivo per coprire il Reel con scene inedite."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                        color = Color.White.copy(alpha = 0.92f)
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(20.dp))

    // SEZIONE 2B: STILE REGIA AI
    SectionCard {
        SectionHeader(title = "STILE REGIA AI", badge = selectedDirectorStyle.badgeLabel)
        Spacer(modifier = Modifier.height(14.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(DirectorStyle.entries) { style ->
                ExpressiveFilterChip(
                    title = style.chipLabel,
                    isSelected = style == selectedDirectorStyle,
                    onClick = { onSelectDirectorStyle(style) }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = selectedDirectorStyle.description,
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
            color = TextSecondary
        )
    }

    Spacer(modifier = Modifier.height(20.dp))

    // SEZIONE 3: COLONNA SONORA
    SectionCard {
        SectionHeader(title = "COLONNA SONORA", badge = selectedSoundtrack.uppercase())
        Spacer(modifier = Modifier.height(14.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(soundtracks) { track ->
                ExpressiveFilterChip(
                    title = track,
                    isSelected = track == selectedSoundtrack,
                    onClick = { onSelectSoundtrack(track) }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(20.dp))

    // SEZIONE 4: COLOR GRADING
    SectionCard {
        SectionHeader(title = "COLOR GRADING", badge = selectedColorPreset.title)
        Spacer(modifier = Modifier.height(14.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(ColorPreset.entries) { preset ->
                ExpressiveFilterChip(
                    title = preset.title,
                    isSelected = preset == selectedColorPreset,
                    onClick = { onSelectColorPreset(preset) }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(20.dp))

    // SEZIONE 5: EFFETTI VISIVI (VFX)
    SectionCard {
        SectionHeader(title = "EFFETTI VISIVI (VFX)", badge = selectedVfxPreset.title)
        Spacer(modifier = Modifier.height(14.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(VfxPreset.entries) { preset ->
                ExpressiveFilterChip(
                    title = preset.title,
                    isSelected = preset == selectedVfxPreset,
                    onClick = { onSelectVfxPreset(preset) }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(28.dp))

    // SEZIONE 6: SPECIFICHE OUTPUT & CTA
    OutputSpecsSummaryCard(
        specs = outputSpecs,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(12.dp))

    if (isGenerating) {
        GenerationProgressCard(status = generationStatus)
    } else {
        Button(
            onClick = onGenerateReel,
            shape = RoundedCornerShape(32.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = FlameOrange,
                contentColor = Color.White,
                disabledContainerColor = SurfaceContainerHighest,
                disabledContentColor = TextMuted
            ),
            enabled = selectedVideos.size >= 2,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
        ) {
            Text(
                text = "CREA REEL",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onOpenAiPreviewInStudio,
            enabled = selectedVideos.size >= 2,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(
                1.dp,
                if (selectedVideos.size >= 2) FlameOrange.copy(alpha = 0.6f) else OutlineVariantColor
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = SurfaceContainerLow,
                contentColor = FlameOrange,
                disabledContentColor = TextMuted
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(
                text = "⚡ ANTEPRIMA AI IN STUDIO DECK",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        ExportReadyBanner(
            text = if (savedVideoUri != null) {
                "REEL ESPORTATO! TOCCA PER GUARDARLO"
            } else {
                "VISUALIZZA REEL ESPORTATO"
            },
            showPlayIcon = true,
            enabled = savedVideoUri != null,
            onClick = { savedVideoUri?.let(onOpenSavedVideo) }
        )
    }

    if (selectedVideos.size < 2 && !isGenerating) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Seleziona almeno 2 video per abilitare la generazione automatica",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }

    if (savedVideoUri != null && !isGenerating && hasStudioDraft) {
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onSwitchToStudio,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, FlameOrange),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = SurfaceContainer,
                contentColor = FlameOrange
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
        ) {
            Text(
                text = "MODIFICA QUESTO REEL IN STUDIO DECK",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
            )
        }
    }

    if (generationStatus.isNotEmpty() && !isGenerating && generationStatus.startsWith("ERRORE")) {
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = generationStatus,
            color = Color(0xFFFF5252),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center
        )
    }

    Spacer(modifier = Modifier.height(32.dp))
}

@Composable
private fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = SurfaceContainerLow,
        border = BorderStroke(1.dp, OutlineVariantColor),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(20.dp), content = content)
    }
}

@Composable
private fun SectionHeader(title: String, badge: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            letterSpacing = 1.sp
        )
        Text(
            text = badge,
            style = TabularNumberStyle.copy(
                fontSize = 11.sp,
                color = FlameOrange,
                fontWeight = FontWeight.Bold
            )
        )
    }
}
