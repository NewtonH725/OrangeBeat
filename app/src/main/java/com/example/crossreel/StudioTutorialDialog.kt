package com.example.crossreel

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.crossreel.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Finestra di Onboarding & Guida Interattiva dello Studio Deck in stile Adobe "What's New".
 * Mostra 4 slide illustrate con i render dei tasti reali, spiegazione controllo-per-controllo
 * e suggerimenti operativi pro.
 */
@Composable
fun StudioTutorialDialog(
    onDismiss: () -> Unit
) {
    val steps = StudioGuideCore.STEPS
    val pagerState = rememberPagerState(pageCount = { steps.size })
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(28.dp),
            color = SurfaceContainerLow,
            border = BorderStroke(1.dp, OutlineVariantColor),
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar stile Adobe "What's New"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = PrimaryContainerColor,
                            border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = StudioGuideCore.HEADER_BADGE,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.8.sp
                                ),
                                color = FlameOrange,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }

                        Text(
                            text = "PASSO ${pagerState.currentPage + 1} DI ${steps.size}",
                            style = TabularNumberStyle.copy(
                                fontSize = 11.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(SurfaceContainerHigh)
                            .border(1.dp, OutlineVariantColor, CircleShape)
                            .clickable { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "✕",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HorizontalDivider(color = OutlineVariantColor.copy(alpha = 0.6f))

                // Corpo centrale scorrevole a pagine
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { page ->
                    val step = steps[page]
                    StudioTutorialPage(
                        step = step,
                        drawableRes = stepDrawableRes(page)
                    )
                }

                HorizontalDivider(color = OutlineVariantColor.copy(alpha = 0.6f))

                // Footer fisso di navigazione
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceContainerLowest)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Indicatori di pagina a pillola animati
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(steps.size) { index ->
                            val isSelected = index == pagerState.currentPage
                            val widthDp by animateDpAsState(
                                targetValue = if (isSelected) 22.dp else 7.dp,
                                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                                label = "dotWidth"
                            )
                            val dotColor by animateColorAsState(
                                targetValue = if (isSelected) FlameOrange else OutlineVariantColor,
                                label = "dotColor"
                            )
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .height(7.dp)
                                    .width(widthDp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isFirst = pagerState.currentPage == 0
                        val isLast = pagerState.currentPage == steps.lastIndex

                        TextButton(
                            onClick = {
                                if (isFirst) {
                                    onDismiss()
                                } else {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                }
                            }
                        ) {
                            Text(
                                text = if (isFirst) "SALTA" else "◀ INDIETRO",
                                color = TextSecondary,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }

                        Button(
                            onClick = {
                                if (isLast) {
                                    onDismiss()
                                } else {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FlameOrange,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Text(
                                text = if (isLast) "INIZIA A MONTARE" else "AVANTI ▶",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.6.sp
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTutorialPage(
    step: StudioGuideStep,
    @DrawableRes drawableRes: Int
) {
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Banner renderizzato 16:9 con badge categoria
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .border(1.dp, OutlineVariantColor, RoundedCornerShape(18.dp))
        ) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = step.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.5f))
            ) {
                Text(
                    text = step.categoryBadge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp
                    ),
                    color = WarmAmber,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Titolo & Descrizione
        Text(
            text = step.title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
            color = Color.White
        )
        Text(
            text = step.summary,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
            color = TextSecondary
        )

        Text(
            text = "I TASTI DI QUESTA SEZIONE",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp
            ),
            color = FlameOrange
        )

        step.controls.forEach { ctrl ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceContainer,
                border = BorderStroke(1.dp, OutlineVariantColor)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = PrimaryContainerColor,
                        border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.5f)),
                        modifier = Modifier.widthIn(min = 84.dp)
                    ) {
                        Text(
                            text = ctrl.keyBadge,
                            style = TabularNumberStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                color = FlameOrange
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = ctrl.actionTitle,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Text(
                            text = ctrl.explanation,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Box Consiglio Pro
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SecondaryContainerColor.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "💡 CONSIGLIO PRO",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp
                    ),
                    color = WarmAmber
                )
                Text(
                    text = step.proTip,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                    color = OnSecondaryContainerColor
                )
            }
        }
    }
}

@DrawableRes
private fun stepDrawableRes(page: Int): Int = when (page) {
    0 -> R.drawable.tutorial_studio_01_monitor
    1 -> R.drawable.tutorial_studio_02_slip_trim
    2 -> R.drawable.tutorial_studio_03_waveform
    else -> R.drawable.tutorial_studio_04_rack
}
