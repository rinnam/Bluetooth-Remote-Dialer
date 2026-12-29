package com.bluetoothtelecom.host

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluetoothtelecom.host.data.HostCommandLogEntry
import com.bluetoothtelecom.host.data.HostConnectionStatus
import com.bluetoothtelecom.host.telecom.HostPermissionHelper
import com.bluetoothtelecom.host.ui.HostUiState
import com.bluetoothtelecom.host.ui.HostViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: HostViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.refreshStatus()
                }

                val genericActivityLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    viewModel.refreshStatus()
                }

                HostDashboardScreen(
                    uiState = uiState,
                    onToggleService = {
                        if (!uiState.runtime.isServiceRunning && !uiState.permissions.allCoreGranted) {
                            permissionLauncher.launch(HostPermissionHelper.requiredRuntimePermissions())
                        } else {
                            viewModel.toggleService()
                        }
                    },
                    onRequestAllPermissions = {
                        permissionLauncher.launch(HostPermissionHelper.requiredRuntimePermissions())
                    },
                    onRequestBatteryOptimization = {
                        runCatching {
                            genericActivityLauncher.launch(viewModel.buildBatteryOptimizationIntent())
                        }
                    },
                    onRequestOverlayPermission = {
                        runCatching {
                            genericActivityLauncher.launch(viewModel.buildOverlayPermissionIntent())
                        }
                    },
                    onSendClipboard = {
                        val sent = viewModel.sendCurrentClipboard()
                        val msg = if (sent) {
                            "Đã gửi Clipboard sang Máy B"
                        } else {
                            "Clipboard trên Máy A đang trống"
                        }
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    },
                    onEnableBluetooth = {
                        runCatching {
                            genericActivityLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                        }
                    },
                    onOpenSimSettings = {
                        runCatching {
                            genericActivityLauncher.launch(viewModel.buildPhoneAccountSettingsIntent())
                        }
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setUiForeground(true)
    }

    override fun onStop() {
        super.onStop()
        viewModel.setUiForeground(false)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStatus()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostDashboardScreen(
    uiState: HostUiState,
    onToggleService: () -> Unit,
    onRequestAllPermissions: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onSendClipboard: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenSimSettings: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Host Dialer (Máy A có SIM)") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                ServiceStatusCard(
                    uiState = uiState,
                    onToggleService = onToggleService,
                    onEnableBluetooth = onEnableBluetooth,
                    onSendClipboard = onSendClipboard
                )
            }

            if (uiState.dualSimCheck.shouldWarnSelectDefaultSim) {
                item {
                    DualSimWarningCard(onOpenSimSettings = onOpenSimSettings)
                }
            }

            item {
                PermissionsChecklistCard(
                    uiState = uiState,
                    onRequestAllPermissions = onRequestAllPermissions,
                    onRequestBatteryOptimization = onRequestBatteryOptimization,
                    onRequestOverlayPermission = onRequestOverlayPermission
                )
            }

            item {
                Text(
                    text = "Nhật ký lệnh gần đây (10 lệnh mới nhất)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (uiState.runtime.recentLogs.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Text(
                            text = "Chưa có lệnh nào. Bật Host Service và kết nối từ Máy B.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(uiState.runtime.recentLogs, key = { it.id }) { entry ->
                    CommandLogItemCard(entry = entry, timeFormatter = timeFormatter)
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ServiceStatusCard(
    uiState: HostUiState,
    onToggleService: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onSendClipboard: () -> Unit
) {
    val runtime = uiState.runtime
    val (statusColor, statusLabel) = when (runtime.connectionStatus) {
        HostConnectionStatus.CONNECTED -> Color(0xFF2E7D32) to
            "Đã kết nối với ${runtime.connectedDeviceName ?: "Máy B"}"
        HostConnectionStatus.LISTENING -> Color(0xFFF9A825) to
            "Đang chờ kết nối từ Máy B..."
        HostConnectionStatus.STOPPED -> Color(0xFFC62828) to
            "Host Service đang tắt"
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!runtime.connectedDeviceAddress.isNullOrBlank()) {
                        Text(
                            text = "MAC: ${runtime.connectedDeviceAddress}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Default.Bluetooth,
                    contentDescription = null,
                    tint = statusColor
                )
            }

            Text(
                text = "Trạng thái cuộc gọi: ${runtime.lastCallStateLabel}" +
                    (runtime.activePhoneNumber?.let { " ($it)" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!uiState.isBluetoothEnabled) {
                OutlinedButton(
                    onClick = onEnableBluetooth,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Bật Bluetooth ngay")
                }
            }

            Button(
                onClick = onToggleService,
                modifier = Modifier.fillMaxWidth(),
                colors = if (runtime.isServiceRunning) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Icon(
                    imageVector = if (runtime.isServiceRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (runtime.isServiceRunning) "Tắt Host Service" else "Bật Host Service")
            }

            OutlinedButton(
                onClick = onSendClipboard,
                modifier = Modifier.fillMaxWidth(),
                enabled = runtime.connectionStatus == HostConnectionStatus.CONNECTED
            ) {
                Icon(
                    imageVector = Icons.Default.ContentPasteGo,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Gửi Clipboard sang Máy B")
            }
        }
    }
}

@Composable
private fun DualSimWarningCard(onOpenSimSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.SimCard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Chưa chọn SIM gọi mặc định",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = "Máy có nhiều SIM nhưng chưa chọn SIM mặc định cho cuộc gọi đi. Hãy chọn SIM mặc định để cuộc gọi từ Máy B tự quay số không bị kẹt hộp thoại.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            TextButton(onClick = onOpenSimSettings) {
                Text("Mở cài đặt SIM gọi")
            }
        }
    }
}

@Composable
private fun PermissionsChecklistCard(
    uiState: HostUiState,
    onRequestAllPermissions: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val perms = uiState.permissions
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Checklist quyền hệ thống",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (!perms.allCoreGranted || !perms.postNotifications) {
                    TextButton(onClick = onRequestAllPermissions) {
                        Text("Cấp quyền")
                    }
                }
            }

            PermissionRow("Bluetooth (Kết nối & Quét)", perms.bluetoothConnect && perms.bluetoothScan)
            PermissionRow("Thực hiện cuộc gọi (CALL_PHONE)", perms.callPhone)
            PermissionRow("Theo dõi trạng thái (READ_PHONE_STATE)", perms.readPhoneState)
            PermissionRow("Đọc lịch sử cuộc gọi (READ_CALL_LOG)", perms.readCallLog)
            PermissionRow("Ngắt cuộc gọi (ANSWER_PHONE_CALLS)", perms.answerPhoneCalls)
            PermissionRow("Điều khiển âm thanh (MODIFY_AUDIO_SETTINGS)", perms.modifyAudioSettings)
            PermissionRow("Thông báo nền (POST_NOTIFICATIONS)", perms.postNotifications)

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (perms.systemAlertWindow) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.Layers
                        },
                        contentDescription = null,
                        tint = if (perms.systemAlertWindow) Color(0xFF2E7D32) else Color(0xFFF57C00),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Hiển thị trên ứng dụng khác (Mở Zalo nền)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!perms.systemAlertWindow) {
                    TextButton(onClick = onRequestOverlayPermission) {
                        Text("Mở Cài đặt")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (perms.ignoringBatteryOptimizations) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.BatteryChargingFull
                        },
                        contentDescription = null,
                        tint = if (perms.ignoringBatteryOptimizations) Color(0xFF2E7D32) else Color(0xFFF57C00),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Bỏ qua tối ưu hóa pin",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!perms.ignoringBatteryOptimizations) {
                    TextButton(onClick = onRequestBatteryOptimization) {
                        Text("Cho phép")
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = if (granted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun CommandLogItemCard(
    entry: HostCommandLogEntry,
    timeFormatter: SimpleDateFormat
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (entry.isError) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = entry.detail,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = timeFormatter.format(Date(entry.timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
