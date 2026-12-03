package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.AppLanguage
import com.example.data.CaptureEngineMode
import com.example.data.MirrorSettings
import com.example.data.ResolutionPreset
import com.example.ui.strings.UiStrings
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SignalCyan
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: MirrorSettings,
    strings: UiStrings,
    onSetCaptureMode: (CaptureEngineMode) -> Unit,
    onSetResolution: (ResolutionPreset) -> Unit,
    onSetBitrate: (Int) -> Unit,
    onSetMotionEventStream: (Boolean) -> Unit,
    onSetTouchFeedback: (Boolean) -> Unit,
    onSetKeepAwake: (Boolean) -> Unit,
    onSetAutoRescue: (Boolean) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SettingsSectionCard(title = strings.settingsVideoTitle) {
                    Text(
                        text = strings.settingsCaptureEngine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = settings.captureMode == CaptureEngineMode.HYBRID_H264,
                            onClick = { onSetCaptureMode(CaptureEngineMode.HYBRID_H264) },
                            label = { Text(strings.engineH264) },
                            modifier = Modifier.testTag("setting_engine_h264")
                        )
                        FilterChip(
                            selected = settings.captureMode == CaptureEngineMode.RAW_FRAMEBUFFER,
                            onClick = { onSetCaptureMode(CaptureEngineMode.RAW_FRAMEBUFFER) },
                            label = { Text(strings.engineRaw) },
                            modifier = Modifier.testTag("setting_engine_raw")
                        )
                    }

                    Text(
                        text = strings.settingsEngineHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = strings.settingsResolution,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ResolutionPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = settings.resolutionPreset == preset,
                                onClick = { onSetResolution(preset) },
                                label = { Text(preset.id) },
                                modifier = Modifier.testTag("setting_res_${preset.id}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.settingsBitrate,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${settings.bitrateMbps} Mbps",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalCyan
                        )
                    }
                    Slider(
                        value = settings.bitrateMbps.toFloat(),
                        onValueChange = { onSetBitrate(it.roundToInt()) },
                        valueRange = 2f..20f,
                        steps = 17,
                        modifier = Modifier.testTag("setting_bitrate_slider")
                    )
                }
            }

            item {
                SettingsSectionCard(title = strings.settingsInputTitle) {
                    ToggleSettingRow(
                        title = strings.settingsMotionStream,
                        subtitle = strings.settingsMotionStreamDesc,
                        checked = settings.useMotionEventStream,
                        tag = "setting_motion_stream_switch",
                        onCheckedChange = onSetMotionEventStream
                    )
                    ToggleSettingRow(
                        title = strings.settingsTouchRipple,
                        subtitle = strings.settingsTouchRippleDesc,
                        checked = settings.showTouchFeedback,
                        tag = "setting_touch_feedback_switch",
                        onCheckedChange = onSetTouchFeedback
                    )
                }
            }

            item {
                SettingsSectionCard(title = strings.settingsRescueTitle) {
                    ToggleSettingRow(
                        title = strings.settingsKeepAwake,
                        subtitle = strings.settingsKeepAwakeDesc,
                        checked = settings.keepScreenAwake,
                        tag = "setting_keep_awake_switch",
                        onCheckedChange = onSetKeepAwake
                    )
                    ToggleSettingRow(
                        title = strings.settingsAutoRescue,
                        subtitle = strings.settingsAutoRescueDesc,
                        checked = settings.autoOpenRescuePad,
                        tag = "setting_auto_rescue_switch",
                        onCheckedChange = onSetAutoRescue
                    )
                }
            }

            item {
                SettingsSectionCard(title = strings.settingsLanguageTitle) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = settings.language == AppLanguage.PERSIAN,
                            onClick = { onSetLanguage(AppLanguage.PERSIAN) },
                            label = { Text("فارسی (RTL)") },
                            modifier = Modifier.testTag("setting_lang_fa")
                        )
                        FilterChip(
                            selected = settings.language == AppLanguage.ENGLISH,
                            onClick = { onSetLanguage(AppLanguage.ENGLISH) },
                            label = { Text("English (LTR)") },
                            modifier = Modifier.testTag("setting_lang_en")
                        )
                    }
                }
            }

            item {
                SettingsSectionCard(title = strings.aboutTitle) {
                    Text(
                        text = strings.aboutBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${strings.versionLabel} ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalCyan
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}
