package com.bluetoothtelecom.remote

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluetoothtelecom.protocol.CallLogItem
import com.bluetoothtelecom.protocol.CallLogType
import com.bluetoothtelecom.protocol.CallOrigin
import com.bluetoothtelecom.protocol.CallStateType
import com.bluetoothtelecom.remote.data.SavedHostDevice
import com.bluetoothtelecom.remote.service.RemoteConnectionStatus
import com.bluetoothtelecom.remote.telecom.RemotePermissionHelper
import com.bluetoothtelecom.remote.ui.CallHistoryFilter
import com.bluetoothtelecom.remote.ui.RemoteTab
import com.bluetoothtelecom.remote.ui.RemoteUiState
import com.bluetoothtelecom.remote.ui.RemoteViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: RemoteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            viewModel.handleIncomingIntent(intent)
        }

        setContent {
            MaterialTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }
                var showSettingsDialog by remember { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.refreshEnvironment()
                }

                val activityResultLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    viewModel.refreshEnvironment()
                }

                LaunchedEffect(Unit) {
                    viewModel.uiMessages.collect { msg ->
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                RemoteDialerAppScreen(
                    uiState = uiState,
                    snackbarHostState = snackbarHostState,
                    onOpenSettings = {
                        viewModel.refreshEnvironment()
                        showSettingsDialog = true
                    },
                    onSelectTab = viewModel::selectTab,
                    onAppendDialChar = viewModel::appendDialChar,
                    onBackspace = viewModel::backspaceDialChar,
                    onClearDial = viewModel::clearDialInput,
                    onDial = viewModel::placeCallFromDialpad,
                    onEndCall = viewModel::endActiveCall,
                    onSelectFilter = viewModel::selectFilter,
                    onSyncCallLog = viewModel::syncCallLog,
                    onRedial = viewModel::placeCall
                )

                if (showSettingsDialog) {
                    RemoteSettingsDialog(
                        uiState = uiState,
                        onDismiss = { showSettingsDialog = false },
                        onRequestPermissions = {
                            permissionLauncher.launch(RemotePermissionHelper.requiredRuntimePermissions())
                        },
                        onEnableBluetooth = {
                            runCatching {
                                activityResultLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                            }
                        },
                        onRequestDefaultDialer = {
                            viewModel.createRequestDefaultDialerIntent()?.let { roleIntent ->
                                runCatching { activityResultLauncher.launch(roleIntent) }
                            }
                        },
                        onSelectHost = { device ->
                            viewModel.selectHostDevice(device)
                            showSettingsDialog = false
                        },
                        onReconnect = viewModel::reconnectHost,
                        onDisconnect = viewModel::disconnectHost
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshEnvironment()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteDialerAppScreen(
    uiState: RemoteUiState,
    snackbarHostState: SnackbarHostState,
    onOpenSettings: () -> Unit,
    onSelectTab: (RemoteTab) -> Unit,
    onAppendDialChar: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearDial: () -> Unit,
    onDial: () -> Unit,
    onEndCall: () -> Unit,
    onSelectFilter: (CallHistoryFilter) -> Unit,
    onSyncCallLog: () -> Unit,
    onRedial: (String) -> Unit
) {
    val activeCall = uiState.runtime.activeCallState
    val isCallActive = activeCall == CallStateType.DIALING ||
        activeCall == CallStateType.OFFHOOK ||
        activeCall == CallStateType.RINGING

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    ConnectionStatusTitle(
                        status = uiState.runtime.connectionStatus,
                        deviceName = uiState.runtime.connectedDeviceName ?: uiState.savedHost?.name
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Cài đặt"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.selectedTab == RemoteTab.DIALPAD,
                    onClick = { onSelectTab(RemoteTab.DIALPAD) },
                    icon = { Icon(Icons.Default.Dialpad, contentDescription = null) },
                    label = { Text(RemoteTab.DIALPAD.label) }
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == RemoteTab.HISTORY,
                    onClick = { onSelectTab(RemoteTab.HISTORY) },
                    icon = { Icon(Icons.Default.History, contentDescription = null) },
                    label = { Text(RemoteTab.HISTORY.label) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isCallActive) {
                ActiveCallBannerCard(
                    state = activeCall,
                    phoneNumber = uiState.runtime.activePhoneNumber ?: "",
                    contactName = uiState.runtime.activePhoneNumber?.let { uiState.contactNames[it] },
                    startedAtMillis = uiState.runtime.callStartedAtMillis,
                    onEndCall = onEndCall
                )
            }

            when (uiState.selectedTab) {
                RemoteTab.DIALPAD -> {
                    DialpadTabContent(
                        dialInput = uiState.dialInput,
                        onAppendChar = onAppendDialChar,
                        onBackspace = onBackspace,
                        onClear = onClearDial,
                        onDial = onDial
                    )
                }

                RemoteTab.HISTORY -> {
                    CallHistoryTabContent(
                        items = uiState.callHistory,
                        contactNames = uiState.contactNames,
                        selectedFilter = uiState.selectedFilter,
                        isSyncing = uiState.runtime.isSyncingCallLog,
                        onSelectFilter = onSelectFilter,
                        onSync = onSyncCallLog,
                        onItemClick = onRedial
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusTitle(
    status: RemoteConnectionStatus,
    deviceName: String?
) {
    val (dotColor, statusText) = when (status) {
        RemoteConnectionStatus.CONNECTED ->
            Color(0xFF2E7D32) to "Đã kết nối: ${deviceName ?: "Máy A"}"
        RemoteConnectionStatus.RECONNECTING ->
            Color(0xFFF9A825) to "Đang kết nối lại: ${deviceName ?: "Máy A"}"
        RemoteConnectionStatus.DISCONNECTED ->
            Color(0xFFC62828) to (if (deviceName != null) "Mất kết nối: $deviceName" else "Chưa chọn Máy A")
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = statusText,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ActiveCallBannerCard(
    state: CallStateType,
    phoneNumber: String,
    contactName: String?,
    startedAtMillis: Long?,
    onEndCall: () -> Unit
) {
    var elapsedSec by remember(startedAtMillis, state) { mutableLongStateOf(0L) }
    LaunchedEffect(startedAtMillis, state) {
        if (startedAtMillis == null) return@LaunchedEffect
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - startedAtMillis) / 1_000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val stateLabel = when (state) {
        CallStateType.DIALING -> "Đang quay số trên Máy A..."
        CallStateType.OFFHOOK -> "Đang đàm thoại trên Máy A"
        CallStateType.RINGING -> "Có cuộc gọi đến trên Máy A"
        else -> ""
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E20)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFA5D6A7)
                )
                Text(
                    text = contactName ?: phoneNumber.ifBlank { "Không rõ số" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                if (contactName != null && phoneNumber.isNotBlank()) {
                    Text(
                        text = phoneNumber,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE8F5E9)
                    )
                }
                Text(
                    text = formatDuration(elapsedSec),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
            }

            FloatingActionButton(
                onClick = onEndCall,
                containerColor = Color(0xFFD32F2F),
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "Kết thúc cuộc gọi"
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialpadTabContent(
    dialInput: String,
    onAppendChar: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onDial: () -> Unit
) {
    val rows = remember {
        listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to "")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dialInput.ifEmpty { "Nhập số điện thoại" },
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = if (dialInput.isEmpty()) 20.sp else 32.sp,
                fontWeight = if (dialInput.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                color = if (dialInput.isEmpty()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (dialInput.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            onClick = onBackspace,
                            onLongClick = onClear
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = "Xóa số"
                    )
                }
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            for (row in rows) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for ((digit, sub) in row) {
                        Surface(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { onAppendChar(digit) },
                                    onLongClick = {
                                        if (digit == "0") {
                                            onAppendChar("+")
                                        }
                                    }
                                ),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = digit,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                if (sub.isNotEmpty()) {
                                    Text(
                                        text = sub,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onDial,
            modifier = Modifier
                .padding(vertical = 12.dp)
                .size(68.dp),
            shape = CircleShape,
            containerColor = Color(0xFF2E7D32),
            contentColor = Color.White
        ) {
            Icon(
                imageVector = Icons.Default.Call,
                contentDescription = "Gọi qua Máy A",
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun CallHistoryTabContent(
    items: List<CallLogItem>,
    contactNames: Map<String, String>,
    selectedFilter: CallHistoryFilter,
    isSyncing: Boolean,
    onSelectFilter: (CallHistoryFilter) -> Unit,
    onSync: () -> Unit,
    onItemClick: (String) -> Unit
) {
    val dateFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CallHistoryFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text(filter.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(8.dp)
                        .size(24.dp),
                    strokeWidth = 2.dp
                )
            } else {
                IconButton(onClick = onSync) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Đồng bộ lịch sử"
                    )
                }
            }
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Chưa có lịch sử cuộc gọi.\nHãy kết nối Máy A và bấm nút Đồng bộ.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { "${it.id}_${it.timestamp}" }) { item ->
                    CallHistoryRowCard(
                        item = item,
                        contactName = contactNames[item.phoneNumber],
                        dateFormatter = dateFormatter,
                        onClick = { onItemClick(item.phoneNumber) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CallHistoryRowCard(
    item: CallLogItem,
    contactName: String?,
    dateFormatter: SimpleDateFormat,
    onClick: () -> Unit
) {
    val (callIcon, iconTint) = when (item.callType) {
        CallLogType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to Color(0xFF1565C0)
        CallLogType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to Color(0xFF2E7D32)
        CallLogType.MISSED -> Icons.AutoMirrored.Filled.CallMissed to Color(0xFFC62828)
        CallLogType.REJECTED -> Icons.Default.PhoneDisabled to Color(0xFFD84315)
    }

    val (badgeLabel, badgeContainer, badgeText) = when (item.origin) {
        CallOrigin.REMOTE_B -> Triple("Máy B gọi", Color(0xFF1565C0), Color.White)
        CallOrigin.HOST_A -> Triple("Máy A gọi", Color(0xFFEF6C00), Color.White)
        CallOrigin.INCOMING -> Triple("Đến / Nhỡ", Color(0xFF546E7A), Color.White)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = callIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contactName ?: item.phoneNumber,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (contactName != null) {
                    Text(
                        text = item.phoneNumber,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${dateFormatter.format(Date(item.timestamp))} • ${formatDuration(item.durationSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Badge(
                containerColor = badgeContainer,
                contentColor = badgeText
            ) {
                Text(
                    text = badgeLabel,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun RemoteSettingsDialog(
    uiState: RemoteUiState,
    onDismiss: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onSelectHost: (SavedHostDevice) -> Unit,
    onReconnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cài đặt Remote Dialer (B)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (uiState.permissions.isDefaultDialer) {
                            "Đã là Default Dialer"
                        } else {
                            "Chưa đặt làm Default Dialer"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (uiState.permissions.isDefaultDialer) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF2E7D32)
                        )
                    }
                }

                if (!uiState.permissions.isDefaultDialer) {
                    Button(
                        onClick = onRequestDefaultDialer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Đặt làm Ứng dụng gọi mặc định")
                    }
                }

                if (!uiState.permissions.bluetoothConnect || !uiState.permissions.readContacts) {
                    OutlinedButton(
                        onClick = onRequestPermissions,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cấp quyền Bluetooth & Danh bạ")
                    }
                }

                if (!uiState.isBluetoothEnabled) {
                    OutlinedButton(
                        onClick = onEnableBluetooth,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Bật Bluetooth")
                    }
                }

                if (uiState.savedHost != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onReconnect,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Kết nối lại")
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Ngắt")
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Chọn thiết bị Máy A (đã ghép đôi):",
                    style = MaterialTheme.typography.labelLarge
                )

                if (uiState.bondedDevices.isEmpty()) {
                    Text(
                        text = "Không thấy thiết bị đã ghép đôi. Hãy ghép đôi Bluetooth với Máy A trong Cài đặt Android và cấp quyền Bluetooth.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(uiState.bondedDevices, key = { it.address }) { device ->
                            val isSelected = uiState.savedHost?.address == device.address
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectHost(device) },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = device.address,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        }
    )
}

private fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}
