@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.flabuis.tgmusic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.flabuis.tgmusic.data.EqPreset
import com.flabuis.tgmusic.data.Equalizer
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    val enabled by Equalizer.enabled.collectAsState()
    val gains by Equalizer.gains.collectAsState()
    val preset by Equalizer.preset.collectAsState()

    Column(Modifier.fillMaxSize()) {
        TopBar("Эквалайзер", onBack = onBack) {
            Switch(checked = enabled, onCheckedChange = Equalizer::setEnabled, modifier = Modifier.padding(end = 12.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqPreset.entries.filter { it.gains != null || preset == EqPreset.CUSTOM }.forEach { p ->
                    FilterChip(
                        selected = preset == p,
                        onClick = { Equalizer.applyPreset(p) },
                        label = { Text(p.title) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp).alpha(if (enabled) 1f else 0.45f),
                ) {
                    gains.forEachIndexed { i, g ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                formatDb(g),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (g == 0f) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(8.dp))
                            BandSlider(
                                value = g,
                                pulse = i <= 2, // lowest bands breathe with the bass
                                onChange = { Equalizer.setGain(i, it) },
                                onDone = Equalizer::save,
                                modifier = Modifier.fillMaxWidth().height(300.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                Equalizer.LABELS[i],
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(
                onClick = { Equalizer.applyPreset(EqPreset.FLAT) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp),
            ) { Text("Сбросить") }
            Text(
                "Тяни полоски вверх и вниз, двойной тап возвращает полоску в ноль. Слева басы, справа верха. " +
                    "Работает на всех треках, в наушниках и в машине тоже.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(24.dp),
            )
        }
    }
}

private fun formatDb(g: Float): String {
    val r = (g * 2).roundToInt() / 2f
    val text = if (r % 1f == 0f) r.toInt().toString() else r.toString()
    return if (r > 0) "+$text" else text
}

/** Vertical band slider: fills from the middle up (boost) or down (cut). */
@Composable
private fun BandSlider(
    value: Float,
    pulse: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val current by rememberUpdatedState(value)
    val shown by animateFloatAsState(value, spring(dampingRatio = 0.8f, stiffness = 1400f), label = "band")

    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val fill = MaterialTheme.colorScheme.primary
    val thumb = MaterialTheme.colorScheme.primary
    val mid = MaterialTheme.colorScheme.outlineVariant

    fun dbAt(y: Float, height: Float): Float {
        val raw = (1f - 2f * (y / height)).coerceIn(-1f, 1f) * Equalizer.MAX_DB
        val snapped = (raw * 2).roundToInt() / 2f // half-dB steps
        return if (abs(snapped) < 0.75f) 0f else snapped // sticks to zero a little
    }

    Canvas(
        modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        change(0f)
                        done()
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    },
                    onTap = { change(dbAt(it.y, size.height.toFloat())); done() },
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { done() },
                    onDragCancel = { done() },
                ) { ev, _ ->
                    val db = dbAt(ev.position.y, size.height.toFloat())
                    if (db != current) {
                        // tick when crossing zero or every 3 dB
                        if (db == 0f || (db * 2).roundToInt() % 6 == 0) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        change(db)
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val barW = (w * 0.42f).coerceAtMost(14.dp.toPx())
        val left = (w - barW) / 2
        val radius = CornerRadius(barW / 2)
        drawRoundRect(track, Offset(left, 0f), Size(barW, h), radius)
        val midY = h / 2
        drawLine(mid, Offset(left - 4.dp.toPx(), midY), Offset(left + barW + 4.dp.toPx(), midY), 1.dp.toPx())

        val y = midY - (shown / Equalizer.MAX_DB) * midY
        val top = minOf(y, midY)
        val bottom = maxOf(y, midY)
        if (bottom - top > 0.5f) drawRoundRect(fill, Offset(left, top), Size(barW, bottom - top), radius)

        val bass = if (pulse) LiveClock.bass else 0f
        val r = barW * (0.95f + bass * 0.35f)
        drawCircle(thumb, r, Offset(w / 2, y))
        drawCircle(track, r * 0.45f, Offset(w / 2, y))
    }
}
