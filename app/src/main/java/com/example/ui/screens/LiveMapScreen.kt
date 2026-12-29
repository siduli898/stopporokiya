package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.util.Formatters
import com.example.data.model.AppSettings
import com.example.data.model.ChildDevice
import com.example.data.model.LocationIntervalPreset
import com.example.data.model.LocationPoint
import com.example.data.model.SafeZone
import com.example.ui.components.DeviceQuickPickerSheet
import com.example.ui.components.DeviceSwitcherPill
import com.example.ui.components.SoftSurfaceCard
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.theme.TabularNumericStyle
import com.example.ui.theme.ambientSageBackdrop
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveMapScreen(
    device: ChildDevice?,
    devices: List<ChildDevice>,
    onSelectDevice: (String) -> Unit,
    locationHistory: List<LocationPoint>,
    safeZones: List<SafeZone>,
    safeZonesUnavailable: Boolean = false,
    locationPingStatus: String?,
    historyRange: String,
    settings: AppSettings,
    onHistoryRangeChange: (String) -> Unit,
    onPingNow: (String) -> Unit,
    onSelectInterval: (String, LocationIntervalPreset) -> Unit,
    onCreateSafeZone: (deviceId: String, name: String, lat: Double, lng: Double, radiusMeters: Int) -> Unit,
    onToggleSafeZone: (deviceId: String, zoneId: String, isActive: Boolean) -> Unit,
    onDeleteSafeZone: (deviceId: String, zoneId: String) -> Unit,
    onOpenPairing: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberNirapodHaptics()
    var showDevicePicker by remember { mutableStateOf(false) }
    var showSafeZonesSheet by remember { mutableStateOf(false) }
    var showAddZoneDialog by remember { mutableStateOf(false) }

    val primaryArgb = MaterialTheme.colorScheme.primary.toArgb()
    val accuracyFillArgb = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f).toArgb()
    val accuracyStrokeArgb = MaterialTheme.colorScheme.primary.copy(alpha = 0.50f).toArgb()
    val safeZoneFillArgb = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f).toArgb()
    val safeZoneStrokeArgb = MaterialTheme.colorScheme.secondary.copy(alpha = 0.72f).toArgb()
    val alertZoneFillArgb = MaterialTheme.colorScheme.error.copy(alpha = 0.14f).toArgb()
    val alertZoneStrokeArgb = MaterialTheme.colorScheme.error.copy(alpha = 0.72f).toArgb()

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
                            text = "Pair a child device to view its live location, safe zones, and route history.",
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (device.locationUpdatedAt > 0L) {
                            "Updated ${Formatters.formatRelativeTime(device.locationUpdatedAt)}"
                        } else {
                            "Awaiting first GPS report from child app"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (devices.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    DeviceSwitcherPill(
                        device = device,
                        totalCount = devices.size,
                        onClick = { showDevicePicker = true },
                    )
                }
            }

            // Trail range & Safe Zones chips (horizontally scrollable for narrow phones)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = historyRange == "today",
                    onClick = {
                        haptics.tick()
                        onHistoryRangeChange("today")
                    },
                    label = { Text("Today", maxLines = 1) },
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
                    label = { Text("Last 24h", maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    modifier = Modifier.testTag("map_range_24h"),
                )
                FilterChip(
                    selected = safeZones.any { it.isActive },
                    onClick = {
                        haptics.tap()
                        showSafeZonesSheet = true
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = {
                        val activeCount = safeZones.count { it.isActive }
                        Text(if (activeCount > 0) "Zones ($activeCount)" else "Safe Zones", maxLines = 1)
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier.testTag("map_safe_zones_chip"),
                )
            }

            // Map Container with crisp ceramic hairline rim
            Surface(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 210.dp),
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
                        val mapView = remember(context) {
                            MapView(context).apply {
                                setTileSource(TileSourceFactory.MAPNIK)
                                setMultiTouchControls(true)
                                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                                minZoomLevel = 4.0
                                maxZoomLevel = 20.0
                                controller.setZoom(15.5)
                            }
                        }

                        DisposableEffect(mapView) {
                            mapView.onResume()
                            onDispose {
                                mapView.onPause()
                                mapView.onDetach()
                            }
                        }

                        var lastCenteredDeviceId by remember { mutableStateOf<String?>(null) }
                        var lastOverlaySignature by remember { mutableStateOf<Int?>(null) }
                        val activeZones = remember(safeZones) { safeZones.filter { it.isActive } }
                        val overlaySignature = remember(
                            device.id,
                            lat,
                            lng,
                            device.accuracyMeters,
                            device.addressLabel,
                            locationHistory,
                            activeZones,
                        ) {
                            var h = device.id.hashCode()
                            h = 31 * h + lat.hashCode()
                            h = 31 * h + lng.hashCode()
                            h = 31 * h + (device.accuracyMeters?.roundToInt() ?: 0)
                            h = 31 * h + (device.addressLabel?.hashCode() ?: 0)
                            h = 31 * h + locationHistory.size
                            h = 31 * h + (locationHistory.lastOrNull()?.recordedAt?.hashCode() ?: 0)
                            h = 31 * h + activeZones.hashCode()
                            h
                        }

                        AndroidView(
                            factory = { mapView },
                            update = { map ->
                                val currentPoint = GeoPoint(lat!!, lng!!)
                                if (lastOverlaySignature != overlaySignature) {
                                    lastOverlaySignature = overlaySignature
                                    map.overlays.clear()

                                    // Draw active Safe Zones behind track/pin
                                    activeZones.forEach { zone ->
                                        val isOutside = zone.lastState == "outside"
                                        val zoneCircle = Polygon(map).apply {
                                            points = Polygon.pointsAsCircle(
                                                GeoPoint(zone.latitude, zone.longitude),
                                                zone.radiusMeters.toDouble(),
                                            )
                                            fillPaint.color = if (isOutside) alertZoneFillArgb else safeZoneFillArgb
                                            outlinePaint.color = if (isOutside) alertZoneStrokeArgb else safeZoneStrokeArgb
                                            outlinePaint.strokeWidth = 3f
                                            title = zone.name
                                        }
                                        map.overlays.add(zoneCircle)
                                    }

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
                                    map.invalidate()
                                }

                                // Auto-center only on first load or when switching devices so panning never snaps back.
                                if (lastCenteredDeviceId != device.id) {
                                    lastCenteredDeviceId = device.id
                                    map.controller.setCenter(currentPoint)
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.large),
                        )

                        // Floating Porcelain Glass Map Controls (Zoom In, Zoom Out, Recenter)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.94f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 3.dp,
                            ) {
                                IconButton(
                                    onClick = {
                                        haptics.tick()
                                        mapView.controller.zoomIn()
                                    },
                                    modifier = Modifier.testTag("map_zoom_in_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Add,
                                        contentDescription = "Zoom in",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.94f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 3.dp,
                            ) {
                                IconButton(
                                    onClick = {
                                        haptics.tick()
                                        mapView.controller.zoomOut()
                                    },
                                    modifier = Modifier.testTag("map_zoom_out_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Remove,
                                        contentDescription = "Zoom out",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                                shadowElevation = 3.dp,
                            ) {
                                IconButton(
                                    onClick = {
                                        haptics.tap()
                                        mapView.controller.animateTo(GeoPoint(lat!!, lng!!))
                                    },
                                    modifier = Modifier.testTag("map_recenter_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MyLocation,
                                        contentDescription = "Center on child location",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${Formatters.formatCoordinate(lat!!)}, ${Formatters.formatCoordinate(lng!!)} • ±${(device.accuracyMeters ?: 0f).toInt()}m",
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumericStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                }

                if (!locationPingStatus.isNullOrBlank()) {
                    Text(
                        text = locationPingStatus,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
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
                        Text(
                            text = stringResource(R.string.action_ping_now),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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
                        Text(
                            text = stringResource(R.string.action_open_maps),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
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
                            Text(preset.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    if (showSafeZonesSheet && device != null) {
        ModalBottomSheet(
            onDismissRequest = { showSafeZonesSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.safe_zones_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Get alerted if ${device.name} leaves or enters a zone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = {
                            if (device.latitude == null || device.longitude == null) {
                                onShowMessage("Wait for a GPS location before adding a safe zone.")
                            } else {
                                showAddZoneDialog = true
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("add_safe_zone_button"),
                    ) {
                        Icon(Icons.Outlined.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add", maxLines = 1)
                    }
                }

                if (safeZonesUnavailable) {
                    Text(
                        text = "Safe Zones will appear automatically once your server is updated to the latest version.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else if (safeZones.isEmpty()) {
                    Text(
                        text = "No safe zones yet. Tap Add to mark ${device.name}'s current location as Home or School.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                    ) {
                        items(safeZones, key = { it.id }) { zone ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = zone.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val statusLabel = when (zone.lastState) {
                                            "inside" -> "Inside"
                                            "outside" -> "Outside"
                                            else -> "Monitoring"
                                        }
                                        Text(
                                            text = "${zone.radiusMeters} m radius • $statusLabel",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (zone.lastState == "outside") {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                    Switch(
                                        checked = zone.isActive,
                                        onCheckedChange = {
                                            haptics.tick()
                                            onToggleSafeZone(device.id, zone.id, it)
                                        },
                                    )
                                    IconButton(
                                        onClick = {
                                            haptics.reject()
                                            onDeleteSafeZone(device.id, zone.id)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete safe zone",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showAddZoneDialog && device != null && device.latitude != null && device.longitude != null) {
        var zoneName by remember { mutableStateOf("Home") }
        var radiusSlider by remember { mutableFloatStateOf(250f) }

        AlertDialog(
            onDismissRequest = { showAddZoneDialog = false },
            title = { Text(stringResource(R.string.action_add_safe_zone)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Centered on ${device.name}'s latest pin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = zoneName,
                        onValueChange = { zoneName = it },
                        label = { Text("Zone Name (e.g., Home, School)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("safe_zone_name_input"),
                        shape = MaterialTheme.shapes.medium,
                    )
                    Text(
                        text = "Radius: ${radiusSlider.roundToInt()} m",
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumericStyle),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Slider(
                        value = radiusSlider,
                        onValueChange = { radiusSlider = it },
                        valueRange = 100f..2000f,
                        steps = 18,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.confirm()
                        onCreateSafeZone(
                            device.id,
                            zoneName.trim(),
                            device.latitude,
                            device.longitude,
                            radiusSlider.roundToInt(),
                        )
                        showAddZoneDialog = false
                    },
                    enabled = zoneName.isNotBlank(),
                ) {
                    Text("Save Zone")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddZoneDialog = false }) {
                    Text("Cancel")
                }
            },
        )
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
