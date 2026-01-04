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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.spirometer.SpirometerViewModel
import com.example.spirometer.ble.BleConnectionState
import com.example.spirometer.data.SpirometerSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Bluetooth status: $statusText",
            style = MaterialTheme.typography.titleMedium,
        )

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
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage ?: "",
                color = MaterialTheme.colorScheme.error,
            )
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Results", style = MaterialTheme.typography.titleMedium)

                Text("Latest sample: ${latestSample ?: "—"}")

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

    if (sessions.isEmpty()) {
        Column(modifier = modifier.padding(16.dp)) {
            Text("No sessions yet.")
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Record a session from the Setup tab.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(
            items = sessions,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryRow(
    session: SpirometerSession,
    dateFormat: SimpleDateFormat,
    onDelete: () -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDelete()
                true
            } else {
                false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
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

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Started: ${dateFormat.format(Date(session.startedAt))}")
                Text("Duration: ${durationSeconds}s")

                val hasIr = session.ir1Detected != null || session.ir2Detected != null || session.ir3Detected != null

                if (hasIr) {
                    var volume = 0
                    if (session.ir1Detected == 1) volume += 600
                    if (session.ir2Detected == 1) volume += 300
                    if (session.ir3Detected == 1) volume += 300
                    Text("Volume: ${volume} cc")
                }
            }
        }
    }
}
