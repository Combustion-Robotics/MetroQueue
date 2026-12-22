/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.ui.screens.mix

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrolist.music.R
import com.metrolist.music.playback.mix.CurveKind
import com.metrolist.music.playback.mix.EqPreset
import com.metrolist.music.playback.mix.FilterPreset
import com.metrolist.music.playback.mix.TransitionCurves
import com.metrolist.music.playback.mix.VolumePreset

private val EQ_KINDS = listOf(CurveKind.LOW, CurveKind.MID, CurveKind.HIGH)

/**
 * Volume, EQ and Filter tabs with their presets. The timeline above shows the curve of [kind],
 * and its points can be dragged there while [customizing].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CurveControls(
    curves: TransitionCurves,
    kind: CurveKind,
    customizing: Boolean,
    onCurvesChange: (TransitionCurves) -> Unit,
    onKindChange: (CurveKind) -> Unit,
    onCustomizingChange: (Boolean) -> Unit,
) {
    val eq = kind in EQ_KINDS
    Column {
        SecondaryTabRow(
            selectedTabIndex =
                when {
                    eq -> 1
                    kind == CurveKind.FILTER -> 2
                    else -> 0
                },
            containerColor = Color.Transparent,
        ) {
            CurveTab(R.string.transition_curve_volume, kind == CurveKind.VOLUME) { onKindChange(CurveKind.VOLUME) }
            CurveTab(R.string.transition_curve_eq, eq) { if (!eq) onKindChange(CurveKind.LOW) }
            CurveTab(R.string.mix_transition_filter, kind == CurveKind.FILTER) { onKindChange(CurveKind.FILTER) }
        }
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                eq ->
                    EqPreset.entries.forEach {
                        PresetChip(it.labelRes, it.matches(curves)) { onCurvesChange(it.applyTo(curves)) }
                    }
                kind == CurveKind.FILTER ->
                    FilterPreset.entries.forEach {
                        PresetChip(it.labelRes, it.matches(curves)) { onCurvesChange(it.applyTo(curves)) }
                    }
                else ->
                    VolumePreset.entries.forEach {
                        PresetChip(it.labelRes, it.matches(curves)) { onCurvesChange(it.applyTo(curves)) }
                    }
            }
            FilterChip(
                selected = customizing,
                onClick = { onCustomizingChange(!customizing) },
                label = { Text(stringResource(R.string.transition_curve_customize)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.edit),
                        contentDescription = null,
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
            )
        }
        if (eq) {
            // Which band the timeline shows
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PresetChip(R.string.transition_curve_low, kind == CurveKind.LOW) { onKindChange(CurveKind.LOW) }
                PresetChip(R.string.transition_curve_mid, kind == CurveKind.MID) { onKindChange(CurveKind.MID) }
                PresetChip(R.string.transition_curve_high, kind == CurveKind.HIGH) { onKindChange(CurveKind.HIGH) }
            }
        }
        if (customizing) {
            Text(
                text = stringResource(R.string.transition_curve_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CurveTab(
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
) = Tab(selected = selected, onClick = onClick, text = { Text(stringResource(label)) })

@Composable
private fun PresetChip(
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
) = FilterChip(selected = selected, onClick = onClick, label = { Text(stringResource(label)) })

private val VolumePreset.labelRes: Int
    get() =
        when (this) {
            VolumePreset.SMOOTH -> R.string.transition_preset_smooth
            VolumePreset.EVEN -> R.string.transition_preset_even
            VolumePreset.QUICK_SWAP -> R.string.transition_preset_quick_swap
            VolumePreset.HOLD_THEN_DROP -> R.string.transition_preset_hold_then_drop
            VolumePreset.SLOW_BUILD -> R.string.transition_preset_slow_build
            VolumePreset.BOTH_FULL -> R.string.transition_preset_both_full
        }

private val EqPreset.labelRes: Int
    get() =
        when (this) {
            EqPreset.FLAT -> R.string.transition_preset_off
            EqPreset.BASS_SWAP -> R.string.transition_preset_bass_swap
            EqPreset.BASS_BLEND -> R.string.transition_preset_bass_blend
            EqPreset.BASS_DROP -> R.string.transition_preset_bass_drop
            EqPreset.VOCAL_SWAP -> R.string.transition_preset_vocal_swap
            EqPreset.BAND_BY_BAND -> R.string.transition_preset_band_by_band
        }

private val FilterPreset.labelRes: Int
    get() =
        when (this) {
            FilterPreset.OFF -> R.string.transition_preset_off
            FilterPreset.SWEEP -> R.string.transition_preset_sweep
            FilterPreset.SWEEP_OUT -> R.string.transition_preset_sweep_out
            FilterPreset.OPEN_UP -> R.string.transition_preset_open_up
            FilterPreset.LATE_SWEEP -> R.string.transition_preset_late_sweep
            FilterPreset.QUICK_SWEEP -> R.string.transition_preset_quick_sweep
        }
