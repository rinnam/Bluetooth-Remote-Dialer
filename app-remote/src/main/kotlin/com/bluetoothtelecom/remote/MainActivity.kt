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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluetoothtelecom.protocol.AudioRoute
import com.bluetoothtelecom.protocol.AudioStateEvent
import com.bluetoothtelecom.protocol.CallLogItem
import com.bluetoothtelecom.protocol.CallLogType
import com.bluetoothtelecom.protocol.CallOrigin
import com.bluetoothtelecom.protocol.CallStateType
import com.bluetoothtelecom.protocol.SimInfo
import com.bluetoothtelecom.remote.data.SavedHostDevice
import com.bluetoothtelecom.remote.service.RemoteConnectionStatus
import com.bluetoothtelecom.remote.telecom.RemotePermissionHelper
import com.bluetoothtelecom.remote.ui.CallHistoryFilter
import com.bluetoothtelecom.remote.ui.RemoteTab
import com.bluetoothtelecom.remote.ui.RemoteUiState
import com.bluetoothtelecom.remote.ui.RemoteViewModel
import com.bluetoothtelecom.remote.ui.theme.SimLinkDialerTheme
import kotlinx.coroutines.awaitCancellation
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
            SimLinkDialerTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }
                var showSettingsSheet by remember { mutableStateOf(false) }
                var showDevicePickerSheet by remember { mutableStateOf(false) }
                var showAccessibilityDialog by remember { mutableStateOf(false) }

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

                Box(modifier = Modifier.fillMaxSize()) {
                    RemoteDialerAppScreen(
                        uiState = uiState,
                        snackbarHostState = snackbarHostState,
                        onOpenDevicePicker = {
                            viewModel.refreshEnvironment()
                            showDevicePickerSheet = true
                        },
                        onOpenSettings = {
                            viewModel.refreshEnvironment()
                            showSettingsSheet = true
                        },
                        onSelectTab = viewModel::selectTab,
                        onDialInputValueChange = viewModel::onDialInputValueChange,
                        onAppendDialChar = viewModel::appendDialChar,
                        onBackspace = viewModel::backspaceDialChar,
                        onClearDial = viewModel::clearDialInput,
                        onToggleSystemKeyboard = viewModel::toggleSystemKeyboard,
                        onSelectSim = viewModel::selectSim,
                        onDial = viewModel::placeCallFromDialpad,
                        onOpenZaloFromDialpad = viewModel::openZaloFromDialpad,
                        onSelectFilter = viewModel::selectFilter,
                        onSyncCallLog = viewModel::syncCallLog,
                        onCallHistoryItem = { number, subId -> viewModel.placeCall(number, subId) },
                        onOpenZaloNumber = viewModel::openZalo
                    )

                    val activeCall = uiState.runtime.activeCallState
                    val isCallActive = activeCall == CallStateType.DIALING ||
                        activeCall == CallStateType.OFFHOOK ||
                        activeCall == CallStateType.RINGING

                    if (isCallActive) {
                        val activeSimName = uiState.selectedSimId?.let { subId ->
                            uiState.runtime.sims.firstOrNull { it.subscriptionId == subId }?.displayName
                        } ?: "SIM mặc định"

                        ActiveCallFullOverlay(
                            state = activeCall,
                            phoneNumber = uiState.runtime.activePhoneNumber ?: "",
                            contactName = uiState.runtime.activePhoneNumber?.let { uiState.contactNames[it] },
                            simLabel = activeSimName,
                            startedAtMillis = uiState.runtime.callStartedAtMillis,
                            audioState = uiState.runtime.audioState,
                            onSetAudioRoute = viewModel::setAudioRoute,
                            onEndCall = viewModel::endActiveCall
                        )
                    }
                }

                if (showDevicePickerSheet) {
                    DevicePickerBottomSheet(
                        uiState = uiState,
                        onDismiss = { showDevicePickerSheet = false },
                        onRequestPermissions = {
                            permissionLauncher.launch(RemotePermissionHelper.requiredRuntimePermissions())
                        },
                        onEnableBluetooth = {
                            runCatching {
                                activityResultLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                            }
                        },
                        onSelectHost = { device ->
                            viewModel.selectHostDevice(device)
                            showDevicePickerSheet = false
                        },
                        onReconnect = viewModel::reconnectHost,
                        onDisconnect = viewModel::disconnectHost
                    )
                }

                if (showSettingsSheet) {
                    SettingsBottomSheet(
                        uiState = uiState,
                        onDismiss = { showSettingsSheet = false },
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
                        onToggleAutoClipboard = { enabled ->
                            if (enabled && !uiState.isAccessibilityEnabled) {
                                viewModel.setAutoClipboardEnabled(true)
                                showAccessibilityDialog = true
                            } else {
                                viewModel.setAutoClipboardEnabled(enabled)
                            }
                        },
                        onOpenAccessibilitySettings = { showAccessibilityDialog = true },
                        onSendClipboardNow = {
                            viewModel.sendClipboardFromApp()
                            showSettingsSheet = false
                        },
                        onOpenDevicePicker = {
                            showSettingsSheet = false
                            showDevicePickerSheet = true
                        }
                    )
                }

                if (showAccessibilityDialog) {
                    AlertDialog(
                        onDismissRequest = { showAccessibilityDialog = false },
                        title = { Text("Bật dịch vụ Trợ năng cho Clipboard") },
                        text = {
                            Text(
                                "Từ Android 10 trở lên, ứng dụng cần Dịch vụ Trợ năng (SimLink Dialer) " +
                                    "để tự phát hiện khi bạn sao chép văn bản ở ứng dụng khác và đồng bộ sang thiết bị SIM."
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showAccessibilityDialog = false
                                    runCatching {
                                        activityResultLauncher.launch(viewModel.buildAccessibilitySettingsIntent())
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
    onOpenDevicePicker: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectTab: (RemoteTab) -> Unit,
    onDialInputValueChange: (TextFieldValue) -> Unit,
    onAppendDialChar: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearDial: () -> Unit,
    onToggleSystemKeyboard: () -> Unit,
    onSelectSim: (Int?) -> Unit,
    onDial: () -> Unit,
    onOpenZaloFromDialpad: () -> Unit,
    onSelectFilter: (CallHistoryFilter) -> Unit,
    onSyncCallLog: () -> Unit,
    onCallHistoryItem: (String, Int?) -> Unit,
    onOpenZaloNumber: (String) -> Unit
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    ConnectionStatusPill(
                        status = uiState.runtime.connectionStatus,
                        deviceName = uiState.runtime.connectedDeviceName ?: uiState.savedHost?.name,
                        onClick = onOpenDevicePicker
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
            when (uiState.selectedTab) {
                RemoteTab.DIALPAD -> {
                    DialpadTabContent(
                        dialInput = uiState.dialInput,
                        isSystemKeyboardEnabled = uiState.isSystemKeyboardEnabled,
                        sims = uiState.runtime.sims,
                        selectedSimId = uiState.selectedSimId,
                        onValueChange = onDialInputValueChange,
                        onAppendChar = onAppendDialChar,
                        onBackspace = onBackspace,
                        onClear = onClearDial,
                        onToggleSystemKeyboard = onToggleSystemKeyboard,
                        onSelectSim = onSelectSim,
                        onDial = onDial,
                        onOpenZalo = onOpenZaloFromDialpad
                    )
                }

                RemoteTab.HISTORY -> {
                    CallHistoryTabContent(
                        items = uiState.callHistory,
                        contactNames = uiState.contactNames,
                        hostDeviceName = uiState.runtime.connectedDeviceName ?: uiState.savedHost?.name,
                        sims = uiState.runtime.sims,
                        selectedSimId = uiState.selectedSimId,
                        selectedFilter = uiState.selectedFilter,
                        isSyncing = uiState.runtime.isSyncingCallLog,
                        onSelectFilter = onSelectFilter,
                        onSync = onSyncCallLog,
                        onCallWithSim = onCallHistoryItem,
                        onOpenZalo = onOpenZaloNumber
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusPill(
    status: RemoteConnectionStatus,
    deviceName: String?,
    onClick: () -> Unit
) {
    val (dotColor, containerColor, label) = when (status) {
        RemoteConnectionStatus.CONNECTED -> Triple(
            Color(0xFF2E7D32),
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
            deviceName ?: "Đã kết nối"
        )
        RemoteConnectionStatus.RECONNECTING -> Triple(
            Color(0xFFF9A825),
            MaterialTheme.colorScheme.secondaryContainer,
            "Đang kết nối: ${deviceName ?: "..."}"
        )
        RemoteConnectionStatus.DISCONNECTED -> Triple(
            Color(0xFFC62828),
            MaterialTheme.colorScheme.surfaceVariant,
            deviceName ?: "Chọn thiết bị SIM"
        )
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActiveCallFullOverlay(
    state: CallStateType,
    phoneNumber: String,
    contactName: String?,
    simLabel: String,
    startedAtMillis: Long?,
    audioState: AudioStateEvent?,
    onSetAudioRoute: (AudioRoute) -> Unit,
    onEndCall: () -> Unit
) {
    var elapsedSec by remember(startedAtMillis, state) { mutableLongStateOf(0L) }
    var showAudioMenu by remember { mutableStateOf(false) }

    LaunchedEffect(startedAtMillis, state) {
        if (startedAtMillis == null) return@LaunchedEffect
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - startedAtMillis) / 1_000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val statusText = when (state) {
        CallStateType.DIALING -> "Đang đổ chuông..."
        CallStateType.OFFHOOK -> formatDuration(elapsedSec)
        CallStateType.RINGING -> "Cuộc gọi đến..."
        else -> ""
    }

    val currentRoute = audioState?.currentRoute ?: AudioRoute.EARPIECE
    val availableRoutes = audioState?.availableRoutes?.takeIf { it.isNotEmpty() }
        ?: listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)

    val audioIcon = when (currentRoute) {
        AudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
        AudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
        AudioRoute.EARPIECE -> Icons.Default.PhoneInTalk
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SimCard,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = simLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    modifier = Modifier.size(104.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val initial = contactName?.firstOrNull()?.uppercaseChar()?.toString()
                        if (initial != null) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.displayMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                modifier = Modifier.size(52.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                Text(
                    text = contactName ?: phoneNumber.ifBlank { "Không rõ số" },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                if (contactName != null && phoneNumber.isNotBlank()) {
                    Text(
                        text = phoneNumber,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box {
                        FilledTonalIconButton(
                            onClick = {
                                if (AudioRoute.BLUETOOTH in availableRoutes || availableRoutes.size > 2) {
                                    showAudioMenu = true
                                } else {
                                    val next = if (currentRoute == AudioRoute.SPEAKER) {
                                        AudioRoute.EARPIECE
                                    } else {
                                        AudioRoute.SPEAKER
                                    }
                                    onSetAudioRoute(next)
                                }
                            },
                            modifier = Modifier.size(68.dp)
                        ) {
                            Icon(
                                imageVector = audioIcon,
                                contentDescription = "Nguồn âm thanh",
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showAudioMenu,
                            onDismissRequest = { showAudioMenu = false }
                        ) {
                            availableRoutes.forEach { route ->
                                DropdownMenuItem(
                                    text = { Text(audioRouteLabel(route)) },
                                    leadingIcon = {
                                        if (route == currentRoute) {
                                            Icon(Icons.Default.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        showAudioMenu = false
                                        onSetAudioRoute(route)
                                    }
                                )
                            }
                        }
                    }
                    Text(
                        text = audioRouteLabel(currentRoute),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FloatingActionButton(
                        onClick = onEndCall,
                        modifier = Modifier.size(68.dp),
                        shape = CircleShape,
                        containerColor = Color(0xFFD32F2F),
                        contentColor = Color.White
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "Kết thúc cuộc gọi",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Text(
                        text = "Kết thúc",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun DialpadTabContent(
    dialInput: TextFieldValue,
    isSystemKeyboardEnabled: Boolean,
    sims: List<SimInfo>,
    selectedSimId: Int?,
    onValueChange: (TextFieldValue) -> Unit,
    onAppendChar: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onToggleSystemKeyboard: () -> Unit,
    onSelectSim: (Int?) -> Unit,
    onDial: () -> Unit,
    onOpenZalo: () -> Unit
) {
    val rows = remember {
        listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to "")
        )
    }

    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(isSystemKeyboardEnabled) {
        if (isSystemKeyboardEnabled) {
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggleSystemKeyboard) {
                Icon(
                    imageVector = if (isSystemKeyboardEnabled) {
                        Icons.Default.KeyboardHide
                    } else {
                        Icons.Default.Keyboard
                    },
                    contentDescription = "Bật/Tắt bàn phím hệ thống",
                    tint = if (isSystemKeyboardEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .border(
                        width = 1.dp,
                        color = if (isSystemKeyboardEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Transparent
                        },
                        shape = RoundedCornerShape(16.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val inputContent: @Composable () -> Unit = {
                    BasicTextField(
                        value = dialInput,
                        onValueChange = onValueChange,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        textStyle = TextStyle(
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (dialInput.text.isEmpty()) {
                                    Text(
                                        text = "Nhập hoặc dán số",
                                        fontSize = 18.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }

                if (isSystemKeyboardEnabled) {
                    inputContent()
                } else {
                    InterceptPlatformTextInput(
                        interceptor = { _, _ -> awaitCancellation() }
                    ) {
                        inputContent()
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        enabled = dialInput.text.isNotEmpty(),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onBackspace()
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onClear()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = "Xóa số",
                    tint = if (dialInput.text.isNotEmpty()) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    }
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (sims.size >= 2) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedSimId == null,
                        onClick = { onSelectSim(null) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.SimCard,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Mặc định") }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    sims.forEach { sim ->
                        FilterChip(
                            selected = selectedSimId == sim.subscriptionId,
                            onClick = { onSelectSim(sim.subscriptionId) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.SimCard,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("SIM ${sim.slotIndex + 1}: ${sim.displayName}") }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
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
                                    .size(74.dp)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onAppendChar(digit)
                                        },
                                        onLongClick = {
                                            if (digit == "0") {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onAppendChar("+")
                                            }
                                        }
                                    ),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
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
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            FilledTonalButton(
                onClick = onOpenZalo,
                enabled = dialInput.text.isNotBlank(),
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Text(
                    text = "Zalo",
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.width(20.dp))

            FloatingActionButton(
                onClick = onDial,
                modifier = Modifier.size(width = 88.dp, height = 64.dp),
                shape = CircleShape,
                containerColor = Color(0xFF2E7D32),
                contentColor = Color.White
            ) {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "Gọi điện",
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun CallHistoryTabContent(
    items: List<CallLogItem>,
    contactNames: Map<String, String>,
    hostDeviceName: String?,
    sims: List<SimInfo>,
    selectedSimId: Int?,
    selectedFilter: CallHistoryFilter,
    isSyncing: Boolean,
    onSelectFilter: (CallHistoryFilter) -> Unit,
    onSync: () -> Unit,
    onCallWithSim: (String, Int?) -> Unit,
    onOpenZalo: (String) -> Unit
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
                    text = "Chưa có lịch sử cuộc gọi.\nKết nối thiết bị SIM và bấm Đồng bộ.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { "${it.id}_${it.timestamp}" }) { item ->
                    CallHistoryRowCard(
                        item = item,
                        contactName = contactNames[item.phoneNumber],
                        hostDeviceName = hostDeviceName,
                        sims = sims,
                        selectedSimId = selectedSimId,
                        dateFormatter = dateFormatter,
                        onCallWithSim = { subId -> onCallWithSim(item.phoneNumber, subId) },
                        onOpenZalo = { onOpenZalo(item.phoneNumber) }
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
    hostDeviceName: String?,
    sims: List<SimInfo>,
    selectedSimId: Int?,
    dateFormatter: SimpleDateFormat,
    onCallWithSim: (Int?) -> Unit,
    onOpenZalo: () -> Unit
) {
    var showSimPicker by remember { mutableStateOf(false) }

    val (callIcon, iconTint) = when (item.callType) {
        CallLogType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to MaterialTheme.colorScheme.primary
        CallLogType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to MaterialTheme.colorScheme.tertiary
        CallLogType.MISSED -> Icons.AutoMirrored.Filled.CallMissed to MaterialTheme.colorScheme.error
        CallLogType.REJECTED -> Icons.Default.PhoneDisabled to MaterialTheme.colorScheme.error
    }

    val (badgeLabel, badgeContainer, badgeText) = when (item.origin) {
        CallOrigin.REMOTE_B -> Triple(
            "Máy này gọi",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )

        CallOrigin.HOST_A -> Triple(
            hostDeviceName?.let { "Từ $it" } ?: "Máy SIM gọi",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )

        CallOrigin.INCOMING -> when (item.callType) {
            CallLogType.MISSED -> Triple(
                "Gọi nhỡ",
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer
            )

            CallLogType.REJECTED -> Triple(
                "Từ chối",
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer
            )

            else -> Triple(
                "Cuộc gọi đến",
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }

    val avatarLabel = contactName?.firstOrNull()?.uppercaseChar()?.toString()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCallWithSim(selectedSimId) },
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (avatarLabel != null) {
                        Text(
                            text = avatarLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contactName ?: item.phoneNumber,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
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
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = callIcon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${dateFormatter.format(Date(item.timestamp))} • ${formatDuration(item.durationSeconds)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeContainer
                ) {
                    Text(
                        text = badgeLabel,
                        color = badgeText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onOpenZalo,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Zalo",
                        fontWeight = FontWeight.Bold
                    )
                }

                Box {
                    IconButton(
                        onClick = {
                            if (sims.size >= 2) {
                                showSimPicker = true
                            } else {
                                onCallWithSim(selectedSimId)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Gọi lại",
                            tint = Color(0xFF2E7D32)
                        )
                    }

                    if (sims.size >= 2) {
                        DropdownMenu(
                            expanded = showSimPicker,
                            onDismissRequest = { showSimPicker = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Gọi bằng SIM đang chọn") },
                                onClick = {
                                    showSimPicker = false
                                    onCallWithSim(selectedSimId)
                                }
                            )
                            sims.forEach { sim ->
                                DropdownMenuItem(
                                    text = { Text("Gọi bằng SIM ${sim.slotIndex + 1} (${sim.displayName})") },
                                    onClick = {
                                        showSimPicker = false
                                        onCallWithSim(sim.subscriptionId)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DevicePickerBottomSheet(
    uiState: RemoteUiState,
    onDismiss: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onSelectHost: (SavedHostDevice) -> Unit,
    onReconnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Kết nối thiết bị SIM",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            if (!uiState.permissions.bluetoothConnect) {
                OutlinedButton(
                    onClick = onRequestPermissions,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Cấp quyền Bluetooth")
                }
            }

            if (!uiState.isBluetoothEnabled) {
                OutlinedButton(
                    onClick = onEnableBluetooth,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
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
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Kết nối lại")
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Ngắt kết nối")
                    }
                }
            }

            HorizontalDivider()

            Text(
                text = "Thiết bị Bluetooth đã ghép đôi",
                style = MaterialTheme.typography.labelLarge
            )

            if (uiState.bondedDevices.isEmpty()) {
                Text(
                    text = "Chưa thấy thiết bị ghép đôi. Hãy ghép đôi Bluetooth với điện thoại có lắp SIM trong Cài đặt hệ thống.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(uiState.bondedDevices, key = { it.address }) { device ->
                        val isSelected = uiState.savedHost?.address == device.address
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectHost(device) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = device.address,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsBottomSheet(
    uiState: RemoteUiState,
    onDismiss: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onToggleAutoClipboard: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSendClipboardNow: () -> Unit,
    onOpenDevicePicker: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Cài đặt SimLink Dialer",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ứng dụng gọi điện mặc định",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (uiState.permissions.isDefaultDialer) {
                                    "Đang là ứng dụng gọi mặc định"
                                } else {
                                    "Bắt buộc để xử lý số từ Danh bạ và link tel:"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (uiState.permissions.isDefaultDialer) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    if (!uiState.permissions.isDefaultDialer) {
                        Button(
                            onClick = onRequestDefaultDialer,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Đặt làm Default Dialer")
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                                style = MaterialTheme.typography.titleSmall,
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
                        onClick = onSendClipboardNow,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = uiState.runtime.connectionStatus == RemoteConnectionStatus.CONNECTED,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPasteGo,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Gửi Clipboard hiện tại")
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenDevicePicker,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Chọn thiết bị SIM (${uiState.savedHost?.name ?: "Chưa chọn"})")
            }

            if (!uiState.permissions.bluetoothConnect || !uiState.permissions.readContacts) {
                OutlinedButton(
                    onClick = onRequestPermissions,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Cấp quyền Bluetooth & Danh bạ")
                }
            }

            if (!uiState.isBluetoothEnabled) {
                OutlinedButton(
                    onClick = onEnableBluetooth,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Bật Bluetooth")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private fun audioRouteLabel(route: AudioRoute): String {
    return when (route) {
        AudioRoute.EARPIECE -> "Loa trong"
        AudioRoute.SPEAKER -> "Loa ngoài"
        AudioRoute.BLUETOOTH -> "Bluetooth"
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}
