package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.util.Formatters
import com.example.data.model.AppSettings
import com.example.data.model.ChildDevice
import com.example.data.model.LocationIntervalPreset
import com.example.data.model.LocationPoint
import com.example.ui.components.DeviceQuickPickerSheet
import com.example.ui.components.DeviceSwitcherPill
import com.example.ui.components.SoftSurfaceCard
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.theme.TabularNumericStyle
import com.example.ui.theme.ambientSageBackdrop
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

@Composable
fun LiveMapScreen(
    device: ChildDevice?,
    devices: List<ChildDevice>,
    onSelectDevice: (String) -> Unit,
    locationHistory: List<LocationPoint>,
    historyRange: String,
    settings: AppSettings,
    onHistoryRangeChange: (String) -> Unit,
    onPingNow: (String) -> Unit,
    onSelectInterval: (String, LocationIntervalPreset) -> Unit,
    onOpenPairing: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberNirapodHaptics()
    var showDevicePicker by remember { mutableStateOf(false) }

    val primaryArgb = MaterialTheme.colorScheme.primary.toArgb()
    val accuracyFillArgb = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f).toArgb()
    val accuracyStrokeArgb = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f).toArgb()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientSageBackdrop(),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (device == null) {
            Box(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                SoftSurfaceCard(shadowElevation = 3.dp) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = "No device selected",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Pair a child device to view its live location, accuracy circle, and route history.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = {
                                haptics.confirm()
                                onOpenPairing()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(stringResource(R.string.action_pair_device))
                        }
                    }
                }
            }
            return@Box
        }

        val lat = device.latitude
        val lng = device.longitude
        val hasFix = lat != null && lng != null

        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (devices.size > 1) "Live Map" else "${device.name} • Live Map",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (device.locationUpdatedAt > 0L) {
                            "Updated ${Formatters.formatRelativeTime(device.locationUpdatedAt)}"
                        } else {
                            "Awaiting first GPS report from child app"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (devices.size > 1) {
                    DeviceSwitcherPill(
                        device = device,
                        totalCount = devices.size,
                        onClick = { showDevicePicker = true },
                    )
                }
            }

            // Trail range chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = historyRange == "today",
                    onClick = {
                        haptics.tick()
                        onHistoryRangeChange("today")
                    },
                    label = { Text("Today") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    modifier = Modifier.testTag("map_range_today"),
                )
                FilterChip(
                    selected = historyRange == "24h",
                    onClick = {
                        haptics.tick()
                        onHistoryRangeChange("24h")
                    },
                    label = { Text("Last 24h") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    modifier = Modifier.testTag("map_range_24h"),
                )
            }

            // Map Container with crisp hairline rim & depth
            Surface(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!hasFix) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MyLocation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = stringResource(R.string.map_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = stringResource(R.string.map_empty_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        val mapView = remember {
                            MapView(context).apply {
                                setTileSource(TileSourceFactory.MAPNIK)
                                setMultiTouchControls(true)
                                controller.setZoom(15.5)
                            }
                        }

                        DisposableEffect(Unit) {
                            mapView.onResume()
                            onDispose {
                                mapView.onPause()
                                mapView.onDetach()
                            }
                        }

                        var lastCenteredKey by remember { mutableStateOf<String?>(null) }

                        AndroidView(
                            factory = { mapView },
                            update = { map ->
                                map.overlays.clear()
                                val currentPoint = GeoPoint(lat!!, lng!!)

                                if (locationHistory.size >= 2) {
                                    val line = Polyline(map).apply {
                                        setPoints(locationHistory.map { GeoPoint(it.latitude, it.longitude) })
                                        outlinePaint.color = primaryArgb
                                        outlinePaint.strokeWidth = 7f
                                    }
                                    map.overlays.add(line)
                                }

                                val radiusMeters = (device.accuracyMeters ?: 25f).toDouble().coerceAtLeast(10.0)
                                val accuracyCircle = Polygon(map).apply {
                                    points = Polygon.pointsAsCircle(currentPoint, radiusMeters)
                                    fillPaint.color = accuracyFillArgb
                                    outlinePaint.color = accuracyStrokeArgb
                                    outlinePaint.strokeWidth = 2f
                                }
                                map.overlays.add(accuracyCircle)

                                val marker = Marker(map).apply {
                                    position = currentPoint
                                    title = device.name
                                    snippet = device.addressLabel ?: "${Formatters.formatCoordinate(lat)}, ${Formatters.formatCoordinate(lng)}"
                                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                }
                                map.overlays.add(marker)
                                val centerKey = "${device.id}:${Formatters.formatCoordinate(lat)}:${Formatters.formatCoordinate(lng)}"
                                if (lastCenteredKey != centerKey) {
                                    lastCenteredKey = centerKey
                                    map.controller.setCenter(currentPoint)
                                }
                                map.invalidate()
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.large),
                        )
                    }
                }
            }

            // Bottom Detail & Battery Interval Card
            SoftSurfaceCard(shadowElevation = 3.dp) {
                if (hasFix) {
                    Text(
                        text = device.addressLabel ?: "Coordinates",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${Formatters.formatCoordinate(lat!!)}, ${Formatters.formatCoordinate(lng!!)} • ±${(device.accuracyMeters ?: 0f).toInt()}m",
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumericStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            onPingNow(device.id)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("map_ping_now_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_ping_now))
                    }
                    OutlinedButton(
                        onClick = {
                            if (hasFix) {
                                haptics.tap()
                                val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(device.name)})")
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                }.onFailure {
                                    onShowMessage("No maps app found on this device.")
                                }
                            }
                        },
                        enabled = hasFix,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("map_open_external_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_open_maps))
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Child GPS Interval (Battery Saver)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    LocationIntervalPreset.entries.forEachIndexed { idx, preset ->
                        SegmentedButton(
                            selected = settings.locationInterval == preset,
                            onClick = {
                                haptics.tick()
                                onSelectInterval(device.id, preset)
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = LocationIntervalPreset.entries.size,
                            ),
                            modifier = Modifier.testTag("interval_${preset.name.lowercase()}"),
                        ) {
                            Text(preset.label)
                        }
                    }
                }
            }
        }
    }

    DeviceQuickPickerSheet(
        isOpen = showDevicePicker,
        devices = devices,
        selectedDeviceId = device?.id,
        onSelectDevice = onSelectDevice,
        onAddDevice = onOpenPairing,
        onDismiss = { showDevicePicker = false },
    )
}
