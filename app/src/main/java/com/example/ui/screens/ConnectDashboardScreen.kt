package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Phonelink
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppLanguage
import com.example.ui.ConnectionStage
import com.example.ui.DetectedUsbDevice
import com.example.ui.MirrorUiState
import com.example.ui.strings.UiStrings
import com.example.ui.theme.CriticalCoral
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SuccessMint
import com.example.ui.theme.TelemetryAmber

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectDashboardScreen(
    state: MirrorUiState,
    strings: UiStrings,
    onScanUsb: () -> Unit,
    onConnectDevice: (Int) -> Unit,
    onDisconnect: () -> Unit,
    onOpenMirror: () -> Unit,
    onToggleLanguage: () -> Unit,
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                DashboardHeader(
                    state = state,
                    strings = strings,
                    onToggleLanguage = onToggleLanguage
                )
            }

            item {
                HeroBridgeCard(
                    state = state,
                    strings = strings,
                    onScanUsb = onScanUsb,
                    onOpenMirror = onOpenMirror,
                    onDisconnect = onDisconnect
                )
            }

            item {
                AnimatedVisibility(visible = state.connectionStage == ConnectionStage.AWAITING_AUTHORIZATION) {
                    AwaitingAuthCard(
                        strings = strings,
                        sha256 = state.rsaSha256
                    )
                }
            }

            item {
                AnimatedVisibility(visible = state.connectionStage == ConnectionStage.ERROR && !state.errorMessage.isNullOrBlank()) {
                    ErrorBannerCard(message = state.errorMessage.orEmpty())
                }
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SecurityPill(Icons.Default.Shield, strings.zeroRootBadge, SignalCyan)
                    SecurityPill(Icons.Default.Key, strings.localRsaBadge, SuccessMint)
                    SecurityPill(Icons.Default.Cable, strings.offlineUsbBadge, SignalCyan)
                    SecurityPill(Icons.Default.VerifiedUser, strings.noDclBadge, TelemetryAmber)
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.detectedDevicesTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${state.usbDevices.size} USB",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalCyan,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (state.usbDevices.isEmpty()) {
                item {
                    EmptyUsbBusCard(
                        strings = strings,
                        onScanUsb = onScanUsb
                    )
                }
            } else {
                items(state.usbDevices, key = { it.deviceId }) { device ->
                    val isConnectedThis = state.connectedTarget?.usbDeviceId == device.deviceId
                    UsbDeviceCard(
                        device = device,
                        isConnectedThis = isConnectedThis,
                        isBusy = state.connectionStage == ConnectionStage.HANDSHAKING ||
                            state.connectionStage == ConnectionStage.REQUESTING_PERMISSION,
                        strings = strings,
                        onConnect = { onConnectDevice(device.deviceId) },
                        onDisconnect = onDisconnect,
                        onOpenMirror = onOpenMirror
                    )
                }
            }

            item {
                BrokenLcdChecklistCard(strings = strings)
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DashboardHeader(
    state: MirrorUiState,
    strings: UiStrings,
    onToggleLanguage: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            when (state.connectionStage) {
                                ConnectionStage.CONNECTED -> SuccessMint
                                ConnectionStage.AWAITING_AUTHORIZATION,
                                ConnectionStage.HANDSHAKING -> TelemetryAmber
                                ConnectionStage.ERROR -> CriticalCoral
                                else -> SignalCyan
                            }
                        )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = strings.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        OutlinedButton(
            onClick = onToggleLanguage,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.testTag("toggle_language_button")
        ) {
            Text(
                text = if (state.settings.language == AppLanguage.PERSIAN) "EN" else "فا",
                style = MaterialTheme.typography.labelMedium,
                color = SignalCyan
            )
        }
    }
}

@Composable
private fun HeroBridgeCard(
    state: MirrorUiState,
    strings: UiStrings,
    onScanUsb: () -> Unit,
    onOpenMirror: () -> Unit,
    onDisconnect: () -> Unit
) {
    val statusText = when (state.connectionStage) {
        ConnectionStage.IDLE -> strings.statusIdle
        ConnectionStage.REQUESTING_PERMISSION -> strings.statusRequestingPerm
        ConnectionStage.HANDSHAKING -> strings.statusHandshaking
        ConnectionStage.AWAITING_AUTHORIZATION -> strings.statusAwaitingAuth
        ConnectionStage.CONNECTED -> strings.statusConnected
        ConnectionStage.ERROR -> strings.statusError
    }
    val statusColor = when (state.connectionStage) {
        ConnectionStage.CONNECTED -> SuccessMint
        ConnectionStage.AWAITING_AUTHORIZATION,
        ConnectionStage.HANDSHAKING,
        ConnectionStage.REQUESTING_PERMISSION -> TelemetryAmber
        ConnectionStage.ERROR -> CriticalCoral
        ConnectionStage.IDLE -> SignalCyan
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (state.connectionStage == ConnectionStage.CONNECTED) SignalCyan else HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_usb_bridge_hero_1796249999885),
                    contentDescription = stringResource(id = R.string.cd_hero_illustration),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surface
                                )
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.6f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor
                            )
                        }
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        Text(
                            text = if (state.usbHostSupported) strings.usbHostReady else strings.usbHostUnsupported,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.usbHostSupported) MaterialTheme.colorScheme.onSurface else CriticalCoral,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                state.connectedTarget?.let { target ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = target.model,
                                style = MaterialTheme.typography.titleLarge,
                                color = SignalCyan
                            )
                            Text(
                                text = "Android ${target.androidVersion} • ${target.width}x${target.height}" +
                                    (target.batteryPercent?.let { " • $it%" } ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.connectionStage == ConnectionStage.CONNECTED) {
                        Button(
                            onClick = onOpenMirror,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_mirror_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SignalCyan)
                        ) {
                            Icon(Icons.Default.ScreenShare, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.openMirrorBtn, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hero_disconnect_button"),
                            border = BorderStroke(1.dp, CriticalCoral.copy(alpha = 0.6f))
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = strings.disconnectBtn, tint = CriticalCoral)
                        }
                    } else {
                        Button(
                            onClick = onScanUsb,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("scan_usb_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SignalCyan)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.scanUsb, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AwaitingAuthCard(strings: UiStrings, sha256: String) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        border = BorderStroke(1.dp, TelemetryAmber.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = TelemetryAmber)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.awaitingAuthTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = TelemetryAmber
                )
            }
            Text(
                text = strings.awaitingAuthBody,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (sha256.isNotBlank()) {
                Text(
                    text = "SHA-256: ${sha256.take(35)}...",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryAmber
                )
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(message: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        border = BorderStroke(1.dp, CriticalCoral.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = CriticalCoral)
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SecurityPill(icon: ImageVector, label: String, accent: Color) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun EmptyUsbBusCard(
    strings: UiStrings,
    onScanUsb: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Usb,
                    contentDescription = stringResource(id = R.string.cd_usb_icon),
                    tint = SignalCyan,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = strings.noUsbDevicesTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = strings.noUsbDevicesBody,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            FilledTonalButton(
                onClick = onScanUsb,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("empty_state_scan_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.scanUsb)
            }
        }
    }
}

@Composable
private fun UsbDeviceCard(
    device: DetectedUsbDevice,
    isConnectedThis: Boolean,
    isBusy: Boolean,
    strings: UiStrings,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenMirror: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isConnectedThis -> SuccessMint
                device.hasAdbInterface -> SignalCyan.copy(alpha = 0.45f)
                else -> HairlineBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("usb_device_card_${device.deviceId}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Phonelink,
                            contentDescription = null,
                            tint = if (device.hasAdbInterface) SignalCyan else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = device.productName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${device.manufacturerName} • VID:${"%04X".format(device.vendorId)} PID:${"%04X".format(device.productId)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (device.hasAdbInterface) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = if (device.hasAdbInterface) SuccessMint else TelemetryAmber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (device.hasAdbInterface) strings.adbInterfaceReady else strings.nonAdbDevice,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (device.hasAdbInterface) SuccessMint else TelemetryAmber
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    isConnectedThis -> {
                        Button(
                            onClick = onOpenMirror,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("device_open_mirror_${device.deviceId}")
                        ) {
                            Text(strings.openMirrorBtn)
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("device_disconnect_${device.deviceId}")
                        ) {
                            Text(strings.disconnectBtn, color = CriticalCoral)
                        }
                    }

                    else -> {
                        Button(
                            onClick = onConnect,
                            enabled = device.hasAdbInterface && !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("connect_device_button_${device.deviceId}")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(strings.connectBtn, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrokenLcdChecklistCard(strings: UiStrings) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Security, contentDescription = null, tint = SignalCyan, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.brokenLcdChecklistTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            ChecklistBullet("01", strings.checklistItem1)
            ChecklistBullet("02", strings.checklistItem2)
            ChecklistBullet("03", strings.checklistItem3)
        }
    }
}

@Composable
private fun ChecklistBullet(index: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = index,
            style = MaterialTheme.typography.labelMedium,
            color = SignalCyan,
            modifier = Modifier
                .border(1.dp, SignalCyan.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}
