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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluetoothtelecom.host.data.HostCommandLogEntry
import com.bluetoothtelecom.host.data.HostConnectionStatus
import com.bluetoothtelecom.host.telecom.HostPermissionHelper
import com.bluetoothtelecom.host.ui.HostUiState
import com.bluetoothtelecom.host.ui.HostViewModel
import com.bluetoothtelecom.host.ui.theme.SimLinkHubTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: HostViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SimLinkHubTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var showAccessibilityDialog by remember { mutableStateOf(false) }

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
                    onToggleAutoClipboard = { enabled ->
                        if (enabled && !uiState.isAccessibilityEnabled) {
                            viewModel.setAutoClipboardEnabled(true)
                            showAccessibilityDialog = true
                        } else {
                            viewModel.setAutoClipboardEnabled(enabled)
                        }
                    },
                    onOpenAccessibilitySettings = { showAccessibilityDialog = true },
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
                        val targetName = uiState.runtime.connectedDeviceName ?: "thiết bị điều khiển"
                        val msg = if (sent) {
                            "Đã gửi clipboard sang $targetName"
                        } else {
                            "Clipboard hiện đang trống"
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

                if (showAccessibilityDialog) {
                    AlertDialog(
                        onDismissRequest = { showAccessibilityDialog = false },
                        title = { Text("Bật dịch vụ Trợ năng cho Clipboard") },
                        text = {
                            Text(
                                "Từ Android 10 trở lên, ứng dụng cần Dịch vụ Trợ năng (SimLink Hub) " +
                                    "để nhận biết thao tác sao chép khi chạy nền và tự đồng bộ sang thiết bị kia."
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showAccessibilityDialog = false
                                    runCatching {
                                        genericActivityLauncher.launch(viewModel.buildAccessibilitySettingsIntent())
                                    }
                                }
                            ) {
                                Text("Mở Cài đặt Trợ năng")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showAccessibilityDialog = false }) {
                                Text("Để sau")
                            }
                        }
                    )
                }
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
    onToggleAutoClipboard: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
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
                title = {
                    Text(
                        text = "SimLink Hub",
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(2.dp))
                HeroStatusCard(
                    uiState = uiState,
                    onToggleService = onToggleService,
                    onEnableBluetooth = onEnableBluetooth
                )
            }

            item {
                SimAndClipboardQuickCard(
                    uiState = uiState,
                    onToggleAutoClipboard = onToggleAutoClipboard,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onSendClipboard = onSendClipboard,
                    onOpenSimSettings = onOpenSimSettings
                )
            }

            item {
                CollapsiblePermissionsCard(
                    uiState = uiState,
                    onRequestAllPermissions = onRequestAllPermissions,
                    onRequestBatteryOptimization = onRequestBatteryOptimization,
                    onRequestOverlayPermission = onRequestOverlayPermission
                )
            }

            item {
                ExpandableActivityLogCard(
                    logs = uiState.runtime.recentLogs,
                    timeFormatter = timeFormatter
                )
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HeroStatusCard(
    uiState: HostUiState,
    onToggleService: () -> Unit,
    onEnableBluetooth: () -> Unit
) {
    val runtime = uiState.runtime
    val (containerColor, contentColor, icon, headline, subtitle) = when (runtime.connectionStatus) {
        HostConnectionStatus.CONNECTED -> HeroCardStyle(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            icon = Icons.Default.BluetoothConnected,
            headline = "Đã kết nối với ${runtime.connectedDeviceName ?: "thiết bị điều khiển"}",
            subtitle = buildString {
                if (!runtime.connectedDeviceAddress.isNullOrBlank()) {
                    append(runtime.connectedDeviceAddress)
                    append(" • ")
                }
                append("Cuộc gọi: ${runtime.lastCallStateLabel}")
                runtime.activePhoneNumber?.let { append(" ($it)") }
            }
        )

        HostConnectionStatus.LISTENING -> HeroCardStyle(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            icon = Icons.Default.Bluetooth,
            headline = "Đang bật dịch vụ & chờ kết nối",
            subtitle = "Sẵn sàng nhận lệnh gọi, Zalo và clipboard qua Bluetooth"
        )

        HostConnectionStatus.STOPPED -> HeroCardStyle(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = Icons.Default.BluetoothDisabled,
            headline = "Dịch vụ đang tắt",
            subtitle = "Bật công tắc để thiết bị điều khiển có thể kết nối"
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = contentColor.copy(alpha = 0.12f),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.85f)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = runtime.isServiceRunning,
                    onCheckedChange = { onToggleService() }
                )
            }

            if (!uiState.isBluetoothEnabled) {
                OutlinedButton(
                    onClick = onEnableBluetooth,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Bật Bluetooth ngay")
                }
            }
        }
    }
}

private data class HeroCardStyle(
    val containerColor: androidx.compose.ui.graphics.Color,
    val contentColor: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val headline: String,
    val subtitle: String
)

@Composable
private fun SimAndClipboardQuickCard(
    uiState: HostUiState,
    onToggleAutoClipboard: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSendClipboard: () -> Unit,
    onOpenSimSettings: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SimCard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "SIM & Đồng bộ nhanh",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            if (uiState.activeSims.isEmpty()) {
                Text(
                    text = "Chưa nhận diện được SIM (kiểm tra quyền READ_PHONE_STATE hoặc khe SIM)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                uiState.activeSims.forEach { sim ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SIM ${sim.slotIndex + 1}: ${sim.displayName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = sim.carrierName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (uiState.dualSimCheck.shouldWarnSelectDefaultSim) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Chưa chọn SIM gọi mặc định cho chế độ gọi nhanh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenSimSettings) {
                            Text("Cài đặt SIM")
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tự động đồng bộ Clipboard",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when {
                            !uiState.isAutoClipboardEnabled -> "Đang tắt"
                            uiState.isAccessibilityEnabled -> "Đang bật (hoạt động cả khi chạy nền)"
                            else -> "Cần bật Dịch vụ Trợ năng để chạy nền"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.isAutoClipboardEnabled && !uiState.isAccessibilityEnabled) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(
                    checked = uiState.isAutoClipboardEnabled,
                    onCheckedChange = onToggleAutoClipboard
                )
            }

            if (uiState.isAutoClipboardEnabled && !uiState.isAccessibilityEnabled) {
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Bật Dịch vụ Trợ năng")
                }
            }

            OutlinedButton(
                onClick = onSendClipboard,
                modifier = Modifier.fillMaxWidth(),
                enabled = uiState.runtime.connectionStatus == HostConnectionStatus.CONNECTED,
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentPasteGo,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Gửi Clipboard ngay")
            }
        }
    }
}

@Composable
private fun CollapsiblePermissionsCard(
    uiState: HostUiState,
    onRequestAllPermissions: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val perms = uiState.permissions
    val allReady = perms.allCoreGranted &&
        perms.postNotifications &&
        perms.systemAlertWindow &&
        perms.ignoringBatteryOptimizations

    var expanded by remember(allReady) { mutableStateOf(!allReady) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (allReady) {
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (allReady) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = if (allReady) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (allReady) {
                        "Tất cả quyền đã sẵn sàng"
                    } else {
                        "Còn quyền cần cấp để hoạt động ổn định"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PermissionRow("Bluetooth (Kết nối & Quét)", perms.bluetoothConnect && perms.bluetoothScan)
                    PermissionRow("Thực hiện cuộc gọi (CALL_PHONE)", perms.callPhone)
                    PermissionRow("Theo dõi trạng thái & SIM (READ_PHONE_STATE)", perms.readPhoneState)
                    PermissionRow("Đọc lịch sử cuộc gọi (READ_CALL_LOG)", perms.readCallLog)
                    PermissionRow("Ngắt cuộc gọi từ xa (ANSWER_PHONE_CALLS)", perms.answerPhoneCalls)
                    PermissionRow("Điều khiển âm thanh (MODIFY_AUDIO_SETTINGS)", perms.modifyAudioSettings)
                    PermissionRow("Thông báo nền (POST_NOTIFICATIONS)", perms.postNotifications)

                    if (!perms.allCoreGranted || !perms.postNotifications) {
                        Button(
                            onClick = onRequestAllPermissions,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Cấp quyền ngay")
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    PermissionActionRow(
                        label = "Hiển thị trên ứng dụng khác (Mở Zalo nền)",
                        granted = perms.systemAlertWindow,
                        actionLabel = "Cài đặt",
                        onAction = onRequestOverlayPermission
                    )
                    PermissionActionRow(
                        label = "Bỏ qua tối ưu hóa pin",
                        granted = perms.ignoringBatteryOptimizations,
                        actionLabel = "Cho phép",
                        onAction = onRequestBatteryOptimization
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth()
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun PermissionActionRow(
    label: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PermissionRow(
            label = label,
            granted = granted,
            modifier = Modifier.weight(1f)
        )
        if (!granted) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun ExpandableActivityLogCard(
    logs: List<HostCommandLogEntry>,
    timeFormatter: SimpleDateFormat
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Nhật ký hoạt động (${logs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (logs.isEmpty()) {
                        Text(
                            text = "Chưa có hoạt động nào được ghi nhận.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        logs.forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (entry.isError) {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.labelMedium,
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
                    }
                }
            }
        }
    }
}
