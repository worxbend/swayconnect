package com.swayconnect.android.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swayconnect.android.BuildConfig
import com.swayconnect.android.R
import com.swayconnect.android.data.AppSettings
import com.swayconnect.android.ui.theme.HapticLevel
import com.swayconnect.android.ui.theme.LocalHaptics
import com.swayconnect.android.ui.theme.SwayHaptic
import com.swayconnect.android.ui.theme.ThemeMode

/**
 * Local phone preferences card in the More area (docs/UX.md 10.1, 17.1):
 * Theme mode, haptic level, reduce motion, and app version.
 */
@Composable
internal fun PreferencesSection(
    settings: AppSettings,
    onThemeMode: (ThemeMode) -> Unit,
    onHapticLevel: (HapticLevel) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
) {
    val haptics = LocalHaptics.current
    Text(
        stringResource(R.string.more_preferences),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SegmentedSetting(
                title = stringResource(R.string.pref_theme),
                options = listOf(
                    ThemeMode.System to stringResource(R.string.pref_theme_system),
                    ThemeMode.Light to stringResource(R.string.pref_theme_light),
                    ThemeMode.Dark to stringResource(R.string.pref_theme_dark),
                ),
                selected = settings.themeMode,
                onSelect = { mode ->
                    haptics.perform(SwayHaptic.SegmentTick)
                    onThemeMode(mode)
                },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SegmentedSetting(
                title = stringResource(R.string.pref_haptics),
                options = listOf(
                    HapticLevel.Full to stringResource(R.string.pref_haptics_full),
                    HapticLevel.Subtle to stringResource(R.string.pref_haptics_subtle),
                    HapticLevel.Off to stringResource(R.string.pref_haptics_off),
                ),
                selected = settings.hapticLevel,
                onSelect = { level ->
                    onHapticLevel(level)
                    if (level != HapticLevel.Off) haptics.perform(SwayHaptic.Confirm)
                },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ReduceMotionRow(
                checked = settings.reduceMotion,
                onCheckedChange = { enabled ->
                    haptics.perform(if (enabled) SwayHaptic.ToggleOn else SwayHaptic.ToggleOff)
                    onReduceMotion(enabled)
                },
            )
        }
    }
    Text(
        text = stringResource(R.string.more_version, BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun <T> SegmentedSetting(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for ((value, label) in options) {
                val active = value == selected
                val bg = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer
                val fg = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(value) })
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReduceMotionRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.pref_reduce_motion), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.pref_reduce_motion_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
