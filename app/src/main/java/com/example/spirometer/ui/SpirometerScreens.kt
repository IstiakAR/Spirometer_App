package com.example.spirometer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.spirometer.SpirometerViewModel
import com.example.spirometer.ble.BleConnectionState
import com.example.spirometer.data.SpirometerSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    TODAY("Today"),
    THIS_HOUR("This hour"),
}

private const val HISTORY_DAY_MS = 24L * 60L * 60L * 1000L
private const val HISTORY_HOUR_MS = 60L * 60L * 1000L

private fun historyStartOfDayMillis(timeMs: Long): Long {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = timeMs }
    c.set(java.util.Calendar.HOUR_OF_DAY, 0)
    c.set(java.util.Calendar.MINUTE, 0)
    c.set(java.util.Calendar.SECOND, 0)
    c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun historyStartOfHourMillis(timeMs: Long): Long {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = timeMs }
    c.set(java.util.Calendar.MINUTE, 0)
    c.set(java.util.Calendar.SECOND, 0)
    c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

@Composable
fun SetupScreen(
    viewModel: SpirometerViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val connectionState by viewModel.connectionState.collectAsState()
    val latestSample by viewModel.latestSample.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val isCapturing by viewModel.isCapturing.collectAsState()

    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }
    }

    fun hasPermissions(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    var permissionsGranted by remember { mutableStateOf(hasPermissions()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { result ->
            permissionsGranted = result.values.all { it }
        }
    )

    LaunchedEffect(Unit) {
        permissionsGranted = hasPermissions()
    }

    val statusText = when (connectionState) {
        BleConnectionState.NOT_CONNECTED -> "Not connected"
        BleConnectionState.SCANNING -> "Scanning…"
        BleConnectionState.CONNECTING -> "Connecting…"
        BleConnectionState.CONNECTED -> "Connected"
    }

    val primaryLabel = if (connectionState == BleConnectionState.CONNECTED) {
        "Disconnect"
    } else {
        "Connect to spirometer"
    }

    val primaryEnabled = when (connectionState) {
        BleConnectionState.NOT_CONNECTED, BleConnectionState.CONNECTED -> true
        BleConnectionState.SCANNING, BleConnectionState.CONNECTING -> false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Spirometer",
            style = MaterialTheme.typography.titleLarge,
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Connection", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Status:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                Button(
                    onClick = {
                        viewModel.clearError()
                        if (!permissionsGranted) {
                            permissionLauncher.launch(requiredPermissions)
                            return@Button
                        }
                        if (connectionState == BleConnectionState.CONNECTED) {
                            viewModel.disconnect()
                        } else {
                            viewModel.connect()
                        }
                    },
                    enabled = primaryEnabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(primaryLabel)
                }

                if (!permissionsGranted) {
                    Text(
                        text = "Bluetooth permissions are required to connect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Results", style = MaterialTheme.typography.titleMedium)

                Text(
                    text = "Latest sample",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = latestSample ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Button(
                    onClick = { viewModel.startGetResultsWindow() },
                    enabled = connectionState == BleConnectionState.CONNECTED && !isCapturing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isCapturing) "Getting results…" else "Get results")
                }

                OutlinedButton(
                    onClick = { viewModel.deleteOnDevice() },
                    enabled = connectionState == BleConnectionState.CONNECTED,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Delete on device")
                }

                Text(
                    text = "Helper: when connected, the spirometer can resend stored data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun HistoryScreen(
    sessions: List<SpirometerSession>,
    onDeleteSession: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    val nowMs = remember { System.currentTimeMillis() }
    val filteredSessions = remember(sessions, filter, nowMs) {
        when (filter) {
            HistoryFilter.ALL -> sessions
            HistoryFilter.TODAY -> {
                val start = historyStartOfDayMillis(nowMs)
                val end = start + HISTORY_DAY_MS
                sessions.filter { it.startedAt in start until end }
            }

            HistoryFilter.THIS_HOUR -> {
                val start = historyStartOfHourMillis(nowMs)
                val end = start + HISTORY_HOUR_MS
                sessions.filter { it.startedAt in start until end }
            }
        }
    }

    if (sessions.isEmpty()) {
        Column(modifier = modifier.padding(16.dp)) {
            Text("History", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text("No sessions yet.", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Record a session from the Setup tab.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Column(modifier = modifier.padding(16.dp)) {
        Text("History", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            text = buildString {
                append("${filteredSessions.size} session${if (filteredSessions.size == 1) "" else "s"}")
                if (filter != HistoryFilter.ALL) append(" (of ${sessions.size})")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        if (filteredSessions.isEmpty()) {
            Text(
                text = "No sessions in this time range.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = filteredSessions,
                key = { it.id },
            ) { session ->
                HistoryRow(
                    session = session,
                    dateFormat = dateFormat,
                    onDelete = { onDeleteSession(session.id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryRow(
    session: SpirometerSession,
    dateFormat: SimpleDateFormat,
    onDelete: () -> Unit,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                showDeleteConfirm = true
                false
            } else {
                false
            }
        }
    )

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete session?") },
            text = { Text("This can’t be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "Delete",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd),
                )
            }
        },
    ) {
        val durationMs = session.deviceDurationMs ?: (session.endedAt - session.startedAt)
        val durationSeconds = (durationMs / 1000F)

        val hasIr = session.ir1Detected != null || session.ir2Detected != null || session.ir3Detected != null
        val volumeCc = if (hasIr) {
            var v = 0
            if (session.ir1Detected == 1) v += 600
            if (session.ir2Detected == 1) v += 300
            if (session.ir3Detected == 1) v += 300
            v
        } else {
            null
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RectangleShape) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = dateFormat.format(Date(session.startedAt)),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${"%.2f".format(durationSeconds)}s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "Session ID: ${session.id}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (volumeCc != null) {
                        Text(
                            text = "${volumeCc} cc",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
