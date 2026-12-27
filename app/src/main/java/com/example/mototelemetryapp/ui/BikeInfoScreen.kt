package com.example.mototelemetryapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mototelemetryapp.BluetoothOBDManager
import com.example.mototelemetryapp.DtcDescriptions
import com.example.mototelemetryapp.ObdSweepEntry
import com.example.mototelemetryapp.ObdSweepExport
import com.example.mototelemetryapp.R
import com.example.mototelemetryapp.ui.theme.TelemetryAccent
import com.example.mototelemetryapp.ui.theme.TelemetryOnSurfaceMuted

private val CardBg = Color(0xFF161616)
private val CardBorderSoft = Color(0xFF202020)
private const val COOLANT_HOT_THRESHOLD_C = 100
private const val MIN_SPEED_FOR_ECONOMY_KMH = 5

private fun formatRunTime(totalSeconds: Int): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, totalSeconds % 60) else "%d:%02d".format(m, totalSeconds % 60)
}

@Composable
fun BikeInfoScreen(
    obdConnected: Boolean,
    // Per-command (keys match CONFIRMED_PID_MAP.command) live status: true = last response
    // matched what parsing expected, false = it didn't (negative/NO DATA/garbage), missing =
    // not queried yet this connection. Lets the sensor map below show what's *actually* working
    // right now instead of just listing commands as if all were equally "confirmed" - user
    // feedback after odometer/fuel turned out to be silently broken despite being listed, 2026-08-01.
    pidStatus: Map<String, Boolean>,
    odometerKm: Int?,
    // Standard mode 01 PID 0131, NOT the real lifetime odometer above (that DID answers
    // unsupported on this ECU) - shown separately and honestly labeled rather than silently
    // swapped in as "the odometer", since this one resets whenever DTCs are cleared.
    distanceSinceClearKm: Int?,
    serviceRemainingKm: Int?,
    coolantC: Int?,
    fuelLevelPct: Int?,
    fuelRateLph: Float?,
    speedKmh: Int?,
    batteryVolts: Float?,
    intakeTempC: Int?,
    engineLoadPct: Int?,
    ambientTempC: Int?,
    mapKpa: Int?,
    catalystTempB1: Int?,
    engineRunTimeSec: Int?,
    distanceMilOnKm: Int?,
    obdMilOn: Boolean,
    obdDtcCodes: List<String>,
    onClearObdDtcs: () -> Unit,
    obdSweepRunning: Boolean,
    obdSweepResults: List<ObdSweepEntry>,
    obdSweepProgress: Pair<Int, Int> = 0 to 0,
    onRunObdSweep: () -> Unit,
    onRunStandardPidSweep: () -> Unit,
    onRunSecuritySessionProbe: () -> Unit,
    onCancelObdSweep: () -> Unit = {},
    canMonitorRunning: Boolean = false,
    canMonitorFrames: List<String> = emptyList(),
    onRunCanMonitor: (Int) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.bike_info),
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(16.dp))
                .border(1.dp, CardBorderSoft, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(text = stringResource(R.string.bike_info_model), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "LX900-A · 4M96001",
                color = TelemetryOnSurfaceMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.2.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text(
                    text = odometerKm?.let { "%,d".format(it) } ?: "--",
                    color = TelemetryAccent,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.bike_info_odometer_label),
                    color = TelemetryOnSurfaceMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
            if (serviceRemainingKm != null) {
                Text(
                    text = "${stringResource(R.string.service)} · %,d ${stringResource(R.string.km_left)}".format(serviceRemainingKm),
                    color = TelemetryOnSurfaceMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (distanceSinceClearKm != null) {
                Text(
                    text = stringResource(R.string.bike_info_distance_since_clear, distanceSinceClearKm),
                    color = TelemetryOnSurfaceMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        SectionLabel(stringResource(R.string.bike_info_engine_health))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = stringResource(R.string.bike_info_coolant),
                    value = coolantC?.toString() ?: "--",
                    unit = "°C",
                    hot = coolantC?.let { it >= COOLANT_HOT_THRESHOLD_C } == true,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.bike_info_fuel_level),
                    value = fuelLevelPct?.toString() ?: "--",
                    unit = "%",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val l100km = if (fuelRateLph != null && fuelRateLph > 0f && speedKmh != null && speedKmh >= MIN_SPEED_FOR_ECONOMY_KMH) {
                    (fuelRateLph / speedKmh) * 100f
                } else null
                StatCard(
                    label = stringResource(R.string.bike_info_fuel_rate),
                    value = fuelRateLph?.let { "%.1f".format(it) } ?: "--",
                    unit = "L/h",
                    secondaryText = l100km?.let { "%.1f L/100km".format(it) },
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.bike_info_battery),
                    // Standard mode 01 PID 0142 ("control module voltage") - found working on
                    // this ECU via the user's other OBD app's sensor dump, 2026-08-01.
                    value = batteryVolts?.let { "%.1f".format(it) } ?: "--",
                    unit = "V",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.bike_info_intake_temp),
                    value = intakeTempC?.toString() ?: "--",
                    unit = "°C",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = stringResource(R.string.bike_info_engine_load),
                    value = engineLoadPct?.toString() ?: "--",
                    unit = "%",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.bike_info_ambient_temp),
                    value = ambientTempC?.toString() ?: "--",
                    unit = "°C",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = stringResource(R.string.bike_info_map_pressure),
                    value = mapKpa?.toString() ?: "--",
                    unit = "kPa",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.bike_info_catalyst_temp),
                    value = catalystTempB1?.toString() ?: "--",
                    unit = "°C",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    label = stringResource(R.string.bike_info_engine_runtime),
                    value = engineRunTimeSec?.let(::formatRunTime) ?: "--",
                    unit = "",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = stringResource(R.string.bike_info_distance_mil_on),
                    value = distanceMilOnKm?.toString() ?: "--",
                    unit = "km",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        SectionLabel(stringResource(R.string.bike_info_diagnostics))
        DiagnosticsCard(obdConnected = obdConnected, obdMilOn = obdMilOn, dtcCodes = obdDtcCodes, onClearDtcs = onClearObdDtcs)

        SectionLabel(stringResource(R.string.bike_info_sensor_map))
        PidMapTable(pidStatus = pidStatus)

        SweepCta(
            title = stringResource(R.string.bike_info_standard_sweep_title),
            hint = stringResource(R.string.bike_info_standard_sweep_hint),
            running = obdSweepRunning,
            results = obdSweepResults,
            kind = "standard_pid",
            progress = obdSweepProgress,
            onRunSweep = onRunStandardPidSweep,
            onCancelSweep = onCancelObdSweep
        )

        SweepCta(
            title = stringResource(R.string.bike_info_sweep_title),
            hint = stringResource(R.string.bike_info_sweep_hint),
            running = obdSweepRunning,
            results = obdSweepResults,
            kind = "manufacturer_did",
            progress = obdSweepProgress,
            onRunSweep = onRunObdSweep,
            onCancelSweep = onCancelObdSweep
        )

        RiskySessionCta(
            running = obdSweepRunning,
            results = obdSweepResults,
            progress = obdSweepProgress,
            onRun = onRunSecuritySessionProbe,
            onCancel = onCancelObdSweep
        )

        CanMonitorCta(
            running = canMonitorRunning,
            frames = canMonitorFrames,
            onRun = onRunCanMonitor
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = Color(0xFF5A5A5A),
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.4.sp
    )
}

@Composable
private fun StatCard(label: String, value: String, unit: String, hot: Boolean = false, secondaryText: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(CardBg, RoundedCornerShape(14.dp))
            .border(1.dp, CardBorderSoft, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, color = TelemetryOnSurfaceMuted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
            if (hot) {
                Text(
                    text = stringResource(R.string.bike_info_high_tag),
                    color = Color(0xFFFFC107),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(Color(0xFF241C0A), RoundedCornerShape(100.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 5.dp)) {
            Text(
                text = value,
                color = if (hot) Color(0xFFFFC107) else Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(text = unit, color = TelemetryOnSurfaceMuted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
        }
        if (secondaryText != null) {
            Text(
                text = secondaryText,
                color = TelemetryOnSurfaceMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

// A bare "P0133" tells a rider nothing, so each code carries a one-line summary and expands on tap
// for the fuller explanation - which is too long to sit on the row without pushing the codes
// themselves off the screen.
@Composable
private fun DtcRow(code: String) {
    var expanded by remember { mutableStateOf(false) }
    val description = remember(code) { DtcDescriptions.describe(code) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x38000000), RoundedCornerShape(10.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = code,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.dtc_collapse else R.string.dtc_expand
                ),
                tint = Color(0xFFFF8A80),
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = description.summary,
            color = Color(0xFFE0B4B0),
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 3.dp)
        )
        if (expanded) {
            Text(
                text = description.detail,
                color = TelemetryOnSurfaceMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
            // Said plainly rather than implied, so a structural guess is never mistaken for a
            // real diagnosis of this specific fault.
            if (!description.isKnownCode) {
                Text(
                    text = stringResource(R.string.dtc_not_in_database),
                    color = Color(0xFF8A8A8A),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(obdConnected: Boolean, obdMilOn: Boolean, dtcCodes: List<String>, onClearDtcs: () -> Unit) {
    var showClearConfirm by remember { mutableStateOf(false) }

    if (!obdConnected) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(16.dp))
                .border(1.dp, CardBorderSoft, RoundedCornerShape(16.dp))
                .padding(horizontal = 15.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF5A5A5A)))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.bike_info_dtc_unknown), color = TelemetryOnSurfaceMuted, fontSize = 12.sp)
        }
    } else if (obdMilOn) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF2A1414), RoundedCornerShape(16.dp))
                .border(1.dp, Color(0xFF5A2020), RoundedCornerShape(16.dp))
                .padding(horizontal = 15.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFFF5252)))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.bike_info_check_engine_count, dtcCodes.size),
                    color = Color(0xFFFF8A80),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            dtcCodes.forEach { code ->
                DtcRow(code)
            }
            OutlinedButton(
                onClick = { showClearConfirm = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.obd_clear_dtcs), fontWeight = FontWeight.SemiBold)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(16.dp))
                .border(1.dp, CardBorderSoft, RoundedCornerShape(16.dp))
                .padding(horizontal = 15.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF29E0A8)))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.bike_info_no_dtc), color = TelemetryOnSurfaceMuted, fontSize = 12.sp)
        }
    }

    if (showClearConfirm) {
        ClearDtcsConfirmDialog(
            onDismiss = { showClearConfirm = false },
            onConfirm = {
                onClearDtcs()
                showClearConfirm = false
            }
        )
    }
}

@Composable
private fun PidMapTable(pidStatus: Map<String, Boolean>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardBg, RoundedCornerShape(14.dp))
            .border(1.dp, CardBorderSoft, RoundedCornerShape(14.dp))
            .padding(vertical = 4.dp)
    ) {
        BluetoothOBDManager.CONFIRMED_PID_MAP.forEachIndexed { index, mapping ->
            if (index > 0) {
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF1E1E1E)))
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${mapping.header}/${mapping.command}",
                    color = TelemetryOnSurfaceMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(110.dp)
                )
                Text(
                    text = mapping.signal,
                    color = Color(0xFFCCCCCC),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                // null (not queried yet this connection) reads as a neutral dot rather than a
                // false accusation of failure - only an actual mismatched/negative response
                // (false) or a real successful parse (true) get a color.
                val ok = pidStatus[mapping.command]
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when (ok) {
                                true -> TelemetryAccent
                                false -> Color(0xFFE05C5C)
                                null -> Color(0xFF3A3A3A)
                            }
                        )
                )
            }
        }
    }
}

@Composable
private fun SweepCta(
    title: String,
    hint: String,
    running: Boolean,
    results: List<ObdSweepEntry>,
    kind: String,
    progress: Pair<Int, Int> = 0 to 0,
    onRunSweep: () -> Unit,
    onCancelSweep: () -> Unit = {}
) {
    var showSweepDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardBg, RoundedCornerShape(14.dp))
            .border(1.dp, CardBorderSoft, RoundedCornerShape(14.dp))
            .clickable {
                showSweepDialog = true
                onRunSweep()
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color(0xFFCCCCCC), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                hint,
                color = TelemetryOnSurfaceMuted,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = TelemetryAccent,
            modifier = Modifier.size(16.dp)
        )
    }

    if (showSweepDialog) {
        ObdSweepDialog(
            running = running,
            results = results,
            kind = kind,
            progress = progress,
            onCancel = onCancelSweep,
            onDismiss = { showSweepDialog = false }
        )
    }
}

// EXPLICITLY RISKY - see BluetoothOBDManager.trySecuritySessionProbe for why this is kept apart
// from the two SweepCta rows above (own warm colors, own confirmation gate) instead of just
// being a third entry in the same list.
@Composable
private fun RiskySessionCta(
    running: Boolean,
    results: List<ObdSweepEntry>,
    progress: Pair<Int, Int> = 0 to 0,
    onRun: () -> Unit,
    onCancel: () -> Unit = {}
) {
    var showConfirm by remember { mutableStateOf(false) }
    var showResultDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF241414), RoundedCornerShape(14.dp))
            .border(1.dp, Color(0xFF5A2A2A), RoundedCornerShape(14.dp))
            .clickable { showConfirm = true }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.bike_info_risky_session_title),
                color = Color(0xFFE0A0A0),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.bike_info_risky_session_hint),
                color = TelemetryOnSurfaceMuted,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = Color(0xFFE0A0A0),
            modifier = Modifier.size(16.dp)
        )
    }

    if (showConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showConfirm = false },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showConfirm = false
                    showResultDialog = true
                    onRun()
                }) {
                    Text(stringResource(R.string.bike_info_risky_session_confirm_button), color = Color(0xFFE0A0A0))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            title = { Text(stringResource(R.string.bike_info_risky_session_confirm_title), color = Color.White) },
            text = {
                Text(
                    stringResource(R.string.bike_info_risky_session_confirm_message),
                    color = TelemetryOnSurfaceMuted,
                    fontSize = 12.sp
                )
            },
            containerColor = Color(0xFF1C1C1C)
        )
    }

    if (showResultDialog) {
        ObdSweepDialog(
            running = running,
            results = results,
            kind = "extended_session_probe",
            progress = progress,
            onCancel = onCancel,
            onDismiss = { showResultDialog = false }
        )
    }
}

// Read-only passive capture (ATMA) - no ECU state change, so unlike RiskySessionCta this needs
// no confirmation gate, just its own dialog since the result shape (raw text lines, not
// ObdSweepEntry) differs from the two sweeps above.
@Composable
private fun CanMonitorCta(
    running: Boolean,
    frames: List<String>,
    onRun: (Int) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardBg, RoundedCornerShape(14.dp))
            .border(1.dp, CardBorderSoft, RoundedCornerShape(14.dp))
            .clickable { showDialog = true }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.bike_info_can_monitor_title), color = Color(0xFFCCCCCC), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.bike_info_can_monitor_hint),
                color = TelemetryOnSurfaceMuted,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = TelemetryAccent,
            modifier = Modifier.size(16.dp)
        )
    }

    if (showDialog) {
        CanMonitorDialog(
            running = running,
            frames = frames,
            onRun = onRun,
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
private fun CanMonitorDialog(
    running: Boolean,
    frames: List<String>,
    onRun: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Longer options for a proper reverse-engineering dump (capture continuously, note down real
    // dashboard readings with timestamps, correlate afterward) rather than just the original
    // quick 8s tilt-test - BUFFER FULL restarts are now handled automatically in
    // BluetoothOBDManager.startCanMonitor so a multi-minute capture no longer just stops early.
    var durationSeconds by remember { mutableStateOf(8) }
    val durationOptions = listOf(8, 30, 60, 300)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.obd_sweep_close))
            }
        },
        dismissButton = {
            Row {
                if (!running) {
                    androidx.compose.material3.TextButton(onClick = { onRun(durationSeconds) }) {
                        Text(stringResource(R.string.bike_info_can_monitor_start, durationSeconds))
                    }
                }
                if (!running && frames.isNotEmpty()) {
                    val shareChooserTitle = stringResource(R.string.share_obd_sweep)
                    androidx.compose.material3.TextButton(onClick = {
                        val intent = ObdSweepExport.shareCanFramesIntent(context, frames)
                        if (intent != null) {
                            context.startActivity(android.content.Intent.createChooser(intent, shareChooserTitle))
                        }
                    }) {
                        Text(stringResource(R.string.obd_sweep_share))
                    }
                }
            }
        },
        title = {
            Text(
                if (running) {
                    stringResource(R.string.bike_info_can_monitor_running, frames.size)
                } else if (frames.isNotEmpty()) {
                    stringResource(R.string.bike_info_can_monitor_done, frames.size)
                } else {
                    stringResource(R.string.bike_info_can_monitor_title)
                },
                color = Color.White
            )
        },
        text = {
            Column(modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                // Used to be gated on frames.isEmpty() too, which hid this the moment a first
                // capture finished (frames stays populated until the dialog/app restarts) -
                // every run after the first silently reused whichever duration was last picked,
                // reported 2026-08-03 as "always stuck at 8s" since 8 is durationSeconds' default.
                if (!running) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        durationOptions.forEach { seconds ->
                            val selected = seconds == durationSeconds
                            Text(
                                text = if (seconds < 60) "${seconds}s" else "${seconds / 60}dk",
                                color = if (selected) Color.Black else Color(0xFFCCCCCC),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .background(
                                        if (selected) TelemetryAccent else Color(0xFF2A2A2A),
                                        RoundedCornerShape(100.dp)
                                    )
                                    .clickable { durationSeconds = seconds }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                if (frames.isEmpty()) {
                    Text(
                        stringResource(R.string.bike_info_can_monitor_intro),
                        color = TelemetryOnSurfaceMuted,
                        fontSize = 12.sp
                    )
                } else {
                    frames.takeLast(300).forEach { frame ->
                        Text(frame, color = Color(0xFFCCCCCC), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        },
        containerColor = Color(0xFF1C1C1C)
    )
}
