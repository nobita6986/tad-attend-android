package vn.tad.attend.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import vn.tad.attend.BuildConfig
import vn.tad.attend.R
import vn.tad.attend.location.GeofenceEvaluation
import vn.tad.attend.ml.LivenessStage
import vn.tad.attend.model.EmployeeOption
import java.util.Locale
import kotlin.math.roundToInt

private val TadBrandGreen = Color(0xFF087647)
private val TadWarningAmber = Color(0xFFD97706)
private val TadWarningBg = Color(0xFFFFFBEB)
private val TadWarningBorder = Color(0xFFF59E0B)
private val TadWarningText = Color(0xFF92400E)

private val TadColorScheme = lightColorScheme(
    primary = Color(0xFF1955AA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8F1FE),
    onPrimaryContainer = Color(0xFF142946),
    secondary = TadBrandGreen,
    background = Color(0xFFF3F6FB),
    surface = Color.White,
    error = Color(0xFFBA2B32),
)

private fun openAppSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

private fun openLocationSettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

@Composable
fun TadAttendApp(viewModel: AttendanceViewModel) {
    val ui by viewModel.ui.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val initialPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.containsKey(Manifest.permission.CAMERA)) {
            hasCameraPermission = grants[Manifest.permission.CAMERA] == true
        }
        val locationGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(locationGranted || ui.hasLocationPermission)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        val missing = mutableListOf<String>()
        if (!hasCameraPermission) {
            missing.add(Manifest.permission.CAMERA)
        }
        if (!ui.hasLocationPermission) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION)
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (missing.isNotEmpty()) {
            initialPermissionLauncher.launch(missing.toTypedArray())
        } else {
            viewModel.refreshLocation()
        }
    }

    LaunchedEffect(ui.hapticSuccessNonce) {
        if (ui.hapticSuccessNonce > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    LaunchedEffect(ui.hapticErrorNonce) {
        if (ui.hapticErrorNonce > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != 1 && ui.enrollmentActive) {
            viewModel.cancelEnrollment()
        }
        if (selectedTab == 1 && ui.isConnected) {
            viewModel.refreshRoster()
        }
        if (selectedTab == 2) {
            viewModel.refreshLocation()
        }
    }

    val requestLocationPermission: () -> Unit = {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        )
    }

    MaterialTheme(colorScheme = TadColorScheme) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.Face, contentDescription = null) },
                        label = { Text("Chấm công") },
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.PersonAdd, contentDescription = null) },
                        label = { Text("Đăng ký") },
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Cấu hình") },
                    )
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when (selectedTab) {
                    0 -> KioskScreen(
                        ui = ui,
                        hasCameraPermission = hasCameraPermission,
                        onRequestCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        onRequestLocation = requestLocationPermission,
                        onRefreshLocation = viewModel::refreshLocation,
                        onOpenAppSettings = { openAppSettings(context) },
                        onOpenLocationSettings = { openLocationSettings(context) },
                        onFrame = viewModel::onCameraFrame,
                        onReconnect = viewModel::connect,
                        onRequestRegistration = { customName ->
                            viewModel.requestAutoRegistration(customName)
                        },
                        onSyncRoster = viewModel::refreshRoster,
                        onFlushOffline = viewModel::flushOfflineQueue,
                    )

                    1 -> if (ui.adminUnlocked) {
                        EnrollmentScreen(
                            ui = ui,
                            hasCameraPermission = hasCameraPermission,
                            onRequestCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                            onFrame = viewModel::onCameraFrame,
                            onRefreshOptions = viewModel::refreshRoster,
                            onStartCreate = viewModel::startCreateAndEnroll,
                            onStartExisting = viewModel::startExistingEnrollment,
                            onCancel = viewModel::cancelEnrollment,
                        )
                    } else {
                        AdminPinGateScreen(
                            ui = ui,
                            onSubmit = viewModel::unlockAdmin,
                            onClearError = viewModel::clearPinError,
                        )
                    }

                    2 -> if (ui.adminUnlocked) {
                        SettingsScreen(
                            ui = ui,
                            onRequestLocation = requestLocationPermission,
                            onRefreshLocation = viewModel::refreshLocation,
                            onOpenAppSettings = { openAppSettings(context) },
                            onOpenLocationSettings = { openLocationSettings(context) },
                            onSave = { url, token ->
                                viewModel.saveSettingsAndConnect(url, token)
                                selectedTab = 0
                            },
                            onRequestRegistration = { url, customName ->
                                viewModel.requestAutoRegistration(customName, url)
                                selectedTab = 0
                            },
                            onActivateByHardwareId = { url ->
                                viewModel.activateByHardwareIdNow(url)
                                selectedTab = 0
                            },
                            onRefreshRoster = viewModel::refreshRoster,
                            onFlushOffline = viewModel::flushOfflineQueue,
                            onToggleVoiceGreeting = viewModel::setVoiceGreetingEnabled,
                            onLock = viewModel::lockAdmin,
                        )
                    } else {
                        AdminPinGateScreen(
                            ui = ui,
                            onSubmit = viewModel::unlockAdmin,
                            onClearError = viewModel::clearPinError,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KioskScreen(
    ui: AttendUiState,
    hasCameraPermission: Boolean,
    onRequestCamera: () -> Unit,
    onRequestLocation: () -> Unit,
    onRefreshLocation: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onFrame: (vn.tad.attend.camera.AnalyzedFrame) -> Unit,
    onReconnect: () -> Unit,
    onRequestRegistration: (String) -> Unit,
    onSyncRoster: () -> Unit,
    onFlushOffline: () -> Unit,
) {
    val isOutsideGeofence = ui.geofenceEvaluation is GeofenceEvaluation.Outside
    val isSuccessHighlight = ui.punchSuccessActive || ui.lastReceipt?.reviewState == "accepted"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // P1.4: Clean TAD Header with brand logo & branch name only — zero technical IDs or counts.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
                    modifier = Modifier.size(38.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "TAD Attend",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(2.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TAD Attend",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF142946),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = ui.deviceInfo?.branch?.name ?: "Chấm công khuôn mặt",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF52657B),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (ui.isConnected) Color(0xFF16A34A) else TadWarningAmber),
                        )
                        Text(
                            text = if (ui.isConnected) "Sẵn sàng" else "Chưa kết nối",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF475569),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (ui.isConnected) {
                    IconButton(onClick = onSyncRoster, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Cập nhật",
                            tint = Color(0xFF475569),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (!ui.isConnected && !ui.isConnecting) {
            // First-run / disconnected onboarding view with mandatory GPS check & registration card.
            DisconnectedRegistrationContent(
                ui = ui,
                onRequestLocation = onRequestLocation,
                onRefreshLocation = onRefreshLocation,
                onOpenAppSettings = onOpenAppSettings,
                onOpenLocationSettings = onOpenLocationSettings,
                onReconnect = onReconnect,
                onRequestRegistration = onRequestRegistration,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            val frameBorderColor = when {
                isOutsideGeofence -> MaterialTheme.colorScheme.error
                isSuccessHighlight -> TadBrandGreen
                ui.isError -> MaterialTheme.colorScheme.error
                ui.isWarning -> TadWarningAmber
                ui.livenessStage == LivenessStage.LOOK_STRAIGHT ||
                    ui.livenessStage == LivenessStage.READY_TO_CAPTURE -> Color(0xFF10B981)
                ui.livenessStage == LivenessStage.VERIFY_LIVENESS -> Color(0xFF2563EB)
                else -> Color(0xFF94A3B8)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0F172A))
                    .border(3.dp, frameBorderColor, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (hasCameraPermission) {
                    CameraPreviewView(
                        modifier = Modifier.fillMaxSize(),
                        onFrame = onFrame,
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 220.dp, height = 280.dp)
                            .border(2.5.dp, frameBorderColor.copy(alpha = 0.88f), CircleShape),
                    )

                    // Top floating bar: GPS geofence pill (P0.1) + Offline pending badge (P0.3) + liveness step pill
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val branch = ui.deviceInfo?.branch
                        if (branch != null || ui.pendingOfflineCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                if (branch != null) {
                                    KioskLocationPill(
                                        branchName = branch.name,
                                        evaluation = ui.geofenceEvaluation,
                                        hasLocationFix = ui.locationSnapshot != null,
                                        hasPermission = ui.hasLocationPermission,
                                        onRequestLocation = onRequestLocation,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                } else {
                                    Spacer(Modifier.width(1.dp))
                                }

                                if (ui.pendingOfflineCount > 0) {
                                    Spacer(Modifier.width(8.dp))
                                    PendingOfflineBadge(
                                        count = ui.pendingOfflineCount,
                                        isFlushing = ui.isFlushingOffline,
                                        onClick = onFlushOffline,
                                    )
                                }
                            }
                        }

                        if (ui.isConnected) {
                            val stepPillText = when (ui.livenessStage) {
                                LivenessStage.LOOK_STRAIGHT, LivenessStage.READY_TO_CAPTURE -> "✓ Giữ yên nhìn thẳng..."
                                LivenessStage.COOLDOWN_WAIT_LEAVE -> "✓ Đã ghi nhận"
                                LivenessStage.VERIFY_LIVENESS -> "Chớp mắt hoặc quay nhẹ đầu"
                                LivenessStage.FACE_TOO_SMALL -> "Đưa mặt lại gần hơn"
                                LivenessStage.MULTIPLE_FACES -> "Chỉ đứng 1 người trong khung"
                                else -> "Đưa khuôn mặt vào khung"
                            }
                            val pillBg = when (ui.livenessStage) {
                                LivenessStage.LOOK_STRAIGHT, LivenessStage.READY_TO_CAPTURE, LivenessStage.COOLDOWN_WAIT_LEAVE ->
                                    Color(0xFF047857).copy(alpha = 0.88f)
                                LivenessStage.MULTIPLE_FACES -> Color(0xFFDC2626).copy(alpha = 0.90f)
                                else -> Color(0xFF0F172A).copy(alpha = 0.72f)
                            }
                            Surface(
                                color = pillBg,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = stepPillText,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    // P1.5: Floating green celebration pill at bottom of camera frame for 4 seconds
                    val banner = ui.recentSuccessBanner
                    androidx.compose.animation.AnimatedVisibility(
                        visible = banner != null,
                        enter = fadeIn() + scaleIn(initialScale = 0.9f),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp, start = 16.dp, end = 16.dp),
                    ) {
                        if (banner != null) {
                            Surface(
                                color = if (banner.isAccepted) TadBrandGreen else TadWarningAmber,
                                shape = RoundedCornerShape(999.dp),
                                shadowElevation = 6.dp,
                            ) {
                                Text(
                                    text = "✓ ${banner.name} · ${banner.timeFormatted}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text(
                            text = "Ứng dụng cần quyền Camera trước để chấm công khuôn mặt.",
                            color = Color.White,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRequestCamera) {
                            Text("Cấp quyền Camera")
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // P1.5 & P1.6: Status card with clear green highlight on success & amber warning styling on Ambiguous/Warning
            val cardContainerColor = when {
                isSuccessHighlight -> TadBrandGreen.copy(alpha = 0.12f)
                ui.isWarning -> TadWarningBg
                ui.isError -> Color(0xFFFEF2F2)
                else -> Color.White
            }
            val cardBorder = when {
                isSuccessHighlight -> BorderStroke(1.5.dp, TadBrandGreen)
                ui.isWarning -> BorderStroke(1.5.dp, TadWarningBorder)
                ui.isError -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f))
                else -> BorderStroke(1.dp, Color(0xFFE1E8F1))
            }
            val headlineColor = when {
                isSuccessHighlight -> TadBrandGreen
                ui.isWarning -> TadWarningText
                ui.isError -> MaterialTheme.colorScheme.error
                else -> Color(0xFF142946)
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = cardContainerColor),
                border = cardBorder,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        when {
                            ui.isConnecting -> {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            isSuccessHighlight -> {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = TadBrandGreen,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            ui.isWarning -> {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = TadWarningAmber,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            ui.isError -> {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                        Text(
                            text = ui.headline,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = headlineColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = ui.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isSuccessHighlight) Color(0xFF0F172A) else Color(0xFF334155),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun KioskLocationPill(
    branchName: String,
    evaluation: GeofenceEvaluation,
    hasLocationFix: Boolean,
    hasPermission: Boolean,
    onRequestLocation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isOutside = evaluation is GeofenceEvaluation.Outside
    val isInside = evaluation is GeofenceEvaluation.Inside ||
        (evaluation is GeofenceEvaluation.NotEnforced && hasLocationFix)

    val text = when (evaluation) {
        is GeofenceEvaluation.Outside -> "Ngoài khu vực chi nhánh (${evaluation.distanceMeters.roundToInt()} m)"
        is GeofenceEvaluation.Inside -> "$branchName · Đúng vị trí"
        is GeofenceEvaluation.Locating -> "$branchName · Đang định vị..."
        is GeofenceEvaluation.NotEnforced -> if (hasLocationFix) {
            "$branchName · Đúng vị trí"
        } else {
            "$branchName · Đang định vị..."
        }
    }

    val iconTint = when {
        isOutside -> Color(0xFFF87171)
        isInside -> Color(0xFF34D399)
        else -> Color(0xFFFBBF24)
    }

    val bgColor = if (isOutside) {
        Color(0xFF7F1D1D).copy(alpha = 0.88f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.76f)
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.then(
            if (!hasPermission) Modifier.clickable(onClick = onRequestLocation) else Modifier,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (isOutside) Icons.Default.LocationOff else Icons.Default.LocationOn,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = text,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PendingOfflineBadge(
    count: Int,
    isFlushing: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0xFF92400E).copy(alpha = 0.92f),
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = !isFlushing, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (isFlushing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = "Đồng bộ ngoại tuyến",
                    tint = Color(0xFFFDE68A),
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = if (isFlushing) "Đang gửi..." else "$count chờ gửi",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun DisconnectedRegistrationContent(
    ui: AttendUiState,
    onRequestLocation: () -> Unit,
    onRefreshLocation: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onReconnect: () -> Unit,
    onRequestRegistration: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var customDeviceName by rememberSaveable { mutableStateOf("") }
    val isPending = ui.registrationStatus == "pending"
    val isRejected = ui.registrationStatus == "rejected"
    val isRevoked = ui.registrationStatus == "revoked"
    val hasValidGps = ui.locationSnapshot != null

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Status banner card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = when {
                    isPending -> TadWarningBg
                    ui.isError -> Color(0xFFFEF2F2)
                    else -> Color.White
                },
            ),
            border = BorderStroke(
                1.dp,
                when {
                    isPending -> TadWarningBorder
                    ui.isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    else -> Color(0xFFE1E8F1)
                },
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = ui.headline,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        isPending -> TadWarningText
                        ui.isError -> MaterialTheme.colorScheme.error
                        else -> Color(0xFF142946)
                    },
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = ui.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF334155),
                    textAlign = TextAlign.Center,
                )
                if (isPending) {
                    val nb = ui.nearestBranch
                    val dist = ui.nearestDistanceMeters
                    if (nb != null && dist != null) {
                        Spacer(Modifier.height(2.dp))
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TadWarningBorder.copy(alpha = 0.5f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = TadBrandGreen,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Gần ${nb.name} · cách ${dist.roundToInt()} m",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF142946),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Tự động kiểm tra duyệt mỗi 5 giây...",
                            style = MaterialTheme.typography.bodySmall,
                            color = TadWarningText,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = onReconnect) {
                        Text("Kiểm tra ngay")
                    }
                }
            }
        }

        if (!isPending && !isRevoked) {
            // P0.2: Mandatory Branch HQ Location Card
            BranchLocationCard(
                ui = ui,
                onRequestLocation = onRequestLocation,
                onRefreshLocation = onRefreshLocation,
                onOpenAppSettings = onOpenAppSettings,
                onOpenLocationSettings = onOpenLocationSettings,
            )

            // Registration action card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Kích hoạt máy chấm công",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF142946),
                    )
                    OutlinedTextField(
                        value = customDeviceName,
                        onValueChange = { customDeviceName = it },
                        label = { Text("Tên máy chấm công (VD: Cổng chính)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onRequestRegistration(customDeviceName) },
                        enabled = hasValidGps,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Text(
                            text = if (isRejected) "Gửi đăng ký lại" else "Gửi yêu cầu kích hoạt máy",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (!hasValidGps) {
                        Text(
                            text = "Nút đăng ký sẽ mở ngay khi điện thoại xác định được vị trí tại chi nhánh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TadWarningText,
                        )
                    }
                    OutlinedButton(
                        onClick = onReconnect,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Kết nối lại")
                    }
                }
            }
        } else if (isRevoked) {
            OutlinedButton(
                onClick = onReconnect,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Thử kết nối lại")
            }
        }
    }
}

/**
 * P0.2: Reusable mandatory Branch HQ GPS verification card used on both
 * first-run Kiosk registration screen and Settings tab.
 */
@Composable
private fun BranchLocationCard(
    ui: AttendUiState,
    onRequestLocation: () -> Unit,
    onRefreshLocation: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
) {
    val snapshot = ui.locationSnapshot

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(
            1.dp,
            if (snapshot != null) TadBrandGreen.copy(alpha = 0.45f) else TadWarningBorder.copy(alpha = 0.7f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Business,
                    contentDescription = null,
                    tint = TadBrandGreen,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Vị trí chi nhánh (Bắt buộc)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF142946),
                )
            }
            Text(
                text = "Đứng tại trụ sở chi nhánh khi đăng ký máy lần đầu. Ứng dụng sẽ tự gửi vị trí hiện tại để Quản lý xác nhận máy đặt đúng chi nhánh.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF475569),
            )

            when {
                snapshot != null -> {
                    Surface(
                        color = TadBrandGreen.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = TadBrandGreen,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column {
                                    Text(
                                        text = "Đã xác định vị trí",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TadBrandGreen,
                                    )
                                    val accText = if (snapshot.accuracyMeters in 0.1..50.0) {
                                        "Tín hiệu định vị tốt (±${snapshot.accuracyMeters.roundToInt()} m)"
                                    } else if (snapshot.accuracyMeters > 50.0) {
                                        "Đang định vị chính xác hơn (±${snapshot.accuracyMeters.roundToInt()} m)..."
                                    } else {
                                        "Tín hiệu định vị sẵn sàng"
                                    }
                                    Text(
                                        text = accText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF475569),
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = onRefreshLocation) {
                                Text("Cập nhật")
                            }
                        }
                    }
                }

                !ui.hasLocationPermission -> {
                    Surface(
                        color = Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Ứng dụng chưa được cấp quyền Định vị (GPS)",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onRequestLocation,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Cấp quyền Vị trí")
                                }
                                OutlinedButton(onClick = onOpenAppSettings) {
                                    Text("Mở Cài đặt")
                                }
                            }
                        }
                    }
                }

                !ui.isLocationEnabled -> {
                    Surface(
                        color = Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Định vị (GPS) trên điện thoại đang bị tắt",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onOpenLocationSettings,
                                    colors = ButtonDefaults.buttonColors(containerColor = TadWarningAmber),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Mở Cài đặt bật Định vị")
                                }
                                OutlinedButton(onClick = onRefreshLocation) {
                                    Text("Cập nhật")
                                }
                            }
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Đang tìm vị trí chi nhánh...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF475569),
                            )
                        }
                        OutlinedButton(onClick = onRefreshLocation) {
                            Text("Cập nhật")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EnrollmentScreen(
    ui: AttendUiState,
    hasCameraPermission: Boolean,
    onRequestCamera: () -> Unit,
    onFrame: (vn.tad.attend.camera.AnalyzedFrame) -> Unit,
    onRefreshOptions: () -> Unit,
    onStartCreate: (String, String, String?, String?, Int?, Boolean) -> Unit,
    onStartExisting: (EmployeeOption?, Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    var createMode by rememberSaveable { mutableStateOf(true) }
    var empCode by rememberSaveable { mutableStateOf("") }
    var fullName by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf("male") }
    var department by rememberSaveable { mutableStateOf("") }
    var selectedShiftId by rememberSaveable { mutableStateOf<Int?>(null) }
    var shiftMenuOpen by remember { mutableStateOf(false) }

    var selectedEmployeeId by rememberSaveable { mutableStateOf<Int?>(null) }
    var employeeMenuOpen by remember { mutableStateOf(false) }
    var consentChecked by rememberSaveable { mutableStateOf(false) }

    // Default to first shift if there is only one configured on server
    LaunchedEffect(ui.availableShifts) {
        if (selectedShiftId == null && ui.availableShifts.size == 1) {
            selectedShiftId = ui.availableShifts.first().id
        }
    }

    // P1.7: Auto-prefill employee code from server's next_employee_code when creating a new employee
    LaunchedEffect(ui.nextEmployeeCode, createMode) {
        if (createMode && empCode.isBlank() && ui.nextEmployeeCode.isNotBlank()) {
            empCode = ui.nextEmployeeCode.uppercase(Locale.US)
        }
    }

    // Clear form fields cleanly right after a successful creation/enrollment, pre-filling next code
    LaunchedEffect(ui.enrollmentSuccessNonce) {
        if (ui.enrollmentSuccessNonce > 0) {
            empCode = ui.nextEmployeeCode.uppercase(Locale.US)
            fullName = ""
            department = ""
            consentChecked = false
            selectedEmployeeId = null
        }
    }

    val selectedShift = ui.availableShifts.find { it.id == selectedShiftId }
    val selectedEmployee = ui.availableEmployees.find { it.id == selectedEmployeeId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Đăng ký nhân viên & khuôn mặt", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            IconButton(onClick = onRefreshOptions, enabled = !ui.enrollmentActive) {
                Icon(Icons.Default.Refresh, contentDescription = "Tải lại danh sách")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = createMode,
                onClick = { if (!ui.enrollmentActive) createMode = true },
                label = { Text("Tạo nhân viên mới") },
            )
            FilterChip(
                selected = !createMode,
                onClick = { if (!ui.enrollmentActive) createMode = false },
                label = { Text("Cập nhật NV đã có (${ui.availableEmployees.size})") },
            )
        }

        if (createMode) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = empCode,
                        onValueChange = { empCode = it.uppercase(Locale.US) },
                        label = { Text("Mã nhân viên * (tự điền hoặc nhập mới)") },
                        singleLine = true,
                        enabled = !ui.enrollmentActive,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Họ và tên *") },
                        singleLine = true,
                        enabled = !ui.enrollmentActive,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Giới tính:", style = MaterialTheme.typography.bodySmall, color = Color(0xFF52657B))
                        listOf("male" to "Nam", "female" to "Nữ", "other" to "Khác").forEach { (key, label) ->
                            FilterChip(
                                selected = gender == key,
                                onClick = { if (!ui.enrollmentActive) gender = key },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = department,
                        onValueChange = { department = it },
                        label = { Text("Bộ phận (không bắt buộc)") },
                        singleLine = true,
                        enabled = !ui.enrollmentActive,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (ui.availableShifts.isNotEmpty()) {
                        ExposedDropdownMenuBox(
                            expanded = shiftMenuOpen && !ui.enrollmentActive,
                            onExpandedChange = { if (!ui.enrollmentActive) shiftMenuOpen = it },
                        ) {
                            OutlinedTextField(
                                value = selectedShift?.let {
                                    "${it.name} (${it.startsAt.take(5)}–${it.endsAt.take(5)})"
                                } ?: "Chưa chọn ca làm",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Ca làm mặc định") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = shiftMenuOpen) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth(),
                            )
                            ExposedDropdownMenu(
                                expanded = shiftMenuOpen && !ui.enrollmentActive,
                                onDismissRequest = { shiftMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Chưa phân ca") },
                                    onClick = {
                                        selectedShiftId = null
                                        shiftMenuOpen = false
                                    },
                                )
                                ui.availableShifts.forEach { sh ->
                                    DropdownMenuItem(
                                        text = { Text("${sh.name} (${sh.startsAt.take(5)}–${sh.endsAt.take(5)})") },
                                        onClick = {
                                            selectedShiftId = sh.id
                                            shiftMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (ui.availableEmployees.isEmpty()) {
                        Text(
                            "Chưa có nhân viên nào trên máy chủ. Hãy chuyển sang \"Tạo nhân viên mới\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF52657B),
                        )
                    } else {
                        ExposedDropdownMenuBox(
                            expanded = employeeMenuOpen && !ui.enrollmentActive,
                            onExpandedChange = { if (!ui.enrollmentActive) employeeMenuOpen = it },
                        ) {
                            OutlinedTextField(
                                value = selectedEmployee?.let {
                                    "${it.code} · ${it.fullName} (${if (it.hasFace) "Đã có mặt" else "Chưa có mặt"})"
                                } ?: "Chọn nhân viên...",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Nhân viên cần đăng ký / cập nhật mặt") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = employeeMenuOpen) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth(),
                            )
                            ExposedDropdownMenu(
                                expanded = employeeMenuOpen && !ui.enrollmentActive,
                                onDismissRequest = { employeeMenuOpen = false },
                            ) {
                                ui.availableEmployees.forEach { emp ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "${emp.code} · ${emp.fullName} — ${if (emp.hasFace) "Đã có mặt" else "Chưa có mặt"}",
                                                color = if (emp.hasFace) Color(0xFF52657B) else Color(0xFF1955AA),
                                            )
                                        },
                                        onClick = {
                                            selectedEmployeeId = emp.id
                                            employeeMenuOpen = false
                                        },
                                    )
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
                .clickable(enabled = !ui.enrollmentActive) { consentChecked = !consentChecked },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = consentChecked,
                onCheckedChange = { if (!ui.enrollmentActive) consentChecked = it },
            )
            Text(
                text = "Nhân viên xác nhận đồng ý cung cấp khuôn mặt để chấm công.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF334155),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    if (createMode) {
                        onStartCreate(empCode, fullName, gender, department, selectedShiftId, consentChecked)
                    } else {
                        onStartExisting(selectedEmployee, consentChecked)
                    }
                },
                enabled = ui.isConnected && !ui.enrollmentActive && consentChecked && (
                    if (createMode) empCode.isNotBlank() && fullName.isNotBlank() else selectedEmployee != null
                ),
            ) {
                Text(if (createMode) "Chụp 5 mẫu & Lưu NV" else "Chụp 5 mẫu & Cập nhật")
            }
            if (ui.enrollmentActive) {
                OutlinedButton(onClick = onCancel) {
                    Text("Hủy chụp")
                }
            }
        }

        if (ui.enrollmentActive || ui.enrollmentSamples > 0) {
            Text(
                text = "Tiến độ: ${ui.enrollmentSamples}/${ui.enrollmentRequired} mẫu",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            LinearProgressIndicator(
                progress = { ui.enrollmentSamples.toFloat() / ui.enrollmentRequired.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (ui.enrollmentError) Color(0xFFFFF0EE) else Color(0xFFE8F1FE),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = ui.enrollmentStatus,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = if (ui.enrollmentError) Color(0xFF9B2222) else Color(0xFF142946),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0F172A)),
            contentAlignment = Alignment.Center,
        ) {
            if (hasCameraPermission) {
                CameraPreviewView(modifier = Modifier.fillMaxSize(), onFrame = onFrame)
                Box(
                    modifier = Modifier
                        .size(width = 180.dp, height = 220.dp)
                        .border(
                            2.dp,
                            if (ui.enrollmentActive) Color(0xFF22C55E) else Color.White.copy(alpha = 0.55f),
                            CircleShape,
                        ),
                )
            } else {
                Button(onClick = onRequestCamera) { Text("Cấp quyền Camera") }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    ui: AttendUiState,
    onRequestLocation: () -> Unit,
    onRefreshLocation: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onSave: (String, String) -> Unit,
    onRequestRegistration: (String, String) -> Unit,
    onActivateByHardwareId: (String) -> Unit,
    onRefreshRoster: () -> Unit,
    onFlushOffline: () -> Unit,
    onToggleVoiceGreeting: (Boolean) -> Unit,
    onLock: () -> Unit,
) {
    var serverUrl by rememberSaveable(ui.serverUrl) { mutableStateOf(ui.serverUrl) }
    var newToken by rememberSaveable { mutableStateOf("") }
    var customDeviceName by rememberSaveable { mutableStateOf("") }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var copiedHw by remember { mutableStateOf(false) }
    val hasValidGps = ui.locationSnapshot != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Cấu hình thiết bị", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = onLock) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Khóa")
            }
        }

        // P0.2: Mandatory Branch HQ Location Card
        BranchLocationCard(
            ui = ui,
            onRequestLocation = onRequestLocation,
            onRefreshLocation = onRefreshLocation,
            onOpenAppSettings = onOpenAppSettings,
            onOpenLocationSettings = onOpenLocationSettings,
        )

        // P0.2: Device Registration Card (disabled until GPS fix is available)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Đăng ký máy chấm công",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF142946),
                )
                OutlinedTextField(
                    value = customDeviceName,
                    onValueChange = { customDeviceName = it },
                    label = { Text("Tên máy chấm công (VD: Máy cổng chính)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onRequestRegistration(serverUrl, customDeviceName) },
                    enabled = hasValidGps && !ui.isConnecting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text("Gửi yêu cầu kích hoạt máy", fontWeight = FontWeight.SemiBold)
                }
                if (!hasValidGps) {
                    Text(
                        text = "Nút đăng ký sẽ mở ngay khi điện thoại xác định được vị trí tại chi nhánh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TadWarningText,
                    )
                }
                if (ui.registrationStatus == "pending") {
                    val nb = ui.nearestBranch
                    val dist = ui.nearestDistanceMeters
                    val pendingInfo = if (nb != null && dist != null) {
                        "Đã gửi yêu cầu (gần ${nb.name}, cách ${dist.roundToInt()} m). Chờ Quản lý duyệt..."
                    } else {
                        "Đang chờ Quản lý bấm Đồng ý..."
                    }
                    Surface(
                        color = TadWarningBg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TadWarningBorder.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                text = pendingInfo,
                                style = MaterialTheme.typography.bodySmall,
                                color = TadWarningText,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { onActivateByHardwareId(serverUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Kích hoạt ngay (nếu quản lý đã duyệt)")
                }
            }
        }

        // Branch & Device Info Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text("Thông tin máy chấm công", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                val info = ui.deviceInfo
                val branch = info?.branch
                if (branch != null) {
                    InfoRow("Chi nhánh", branch.name)
                    if (branch.allowedRadiusMeters != null && branch.allowedRadiusMeters > 0) {
                        InfoRow("Phạm vi chấm công", "${branch.allowedRadiusMeters} m quanh chi nhánh")
                    }
                } else {
                    InfoRow("Chi nhánh", "Chưa gắn chi nhánh")
                }
                InfoRow("Nhận diện khuôn mặt", ui.modelStatus)
                InfoRow("Phiên bản", "V${BuildConfig.VERSION_NAME}")
                if (info != null) {
                    InfoRow("Tên máy", info.name)
                    InfoRow("Chế độ", AttendanceViewModel.directionLabel(info.direction))
                    InfoRow("Số nhân viên đã tải", "${ui.rosterCount} người")
                } else {
                    InfoRow("Kết nối", "Chưa kết nối")
                }
                if (ui.pendingOfflineCount > 0) {
                    HorizontalDivider(color = Color(0xFFE1E8F1))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Lượt chờ gửi ngoại tuyến: ${ui.pendingOfflineCount}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TadWarningText,
                        )
                        OutlinedButton(
                            onClick = onFlushOffline,
                            enabled = !ui.isFlushingOffline,
                        ) {
                            Text(if (ui.isFlushingOffline) "Đang gửi..." else "Đồng bộ ngay")
                        }
                    }
                }
            }
        }

        // P1.4 & P2: Collapsible Advanced Technical Configuration Card (collapsed by default)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE1E8F1)),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = Color(0xFF475569),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Cấu hình nâng cao (Dành cho kỹ thuật)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF142946),
                        )
                    }
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (advancedExpanded) "Thu gọn" else "Mở rộng",
                        tint = Color(0xFF475569),
                    )
                }

                AnimatedVisibility(
                    visible = advancedExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HorizontalDivider(color = Color(0xFFE1E8F1))

                        // P2: Vietnamese TTS voice greeting toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VolumeUp,
                                    contentDescription = null,
                                    tint = TadBrandGreen,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column {
                                    Text(
                                        text = "Giọng đọc chào tiếng Việt",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF142946),
                                    )
                                    Text(
                                        text = "Đọc lời chào khi chấm công thành công",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF52657B),
                                    )
                                }
                            }
                            Switch(
                                checked = ui.voiceGreetingEnabled,
                                onCheckedChange = onToggleVoiceGreeting,
                            )
                        }

                        HorizontalDivider(color = Color(0xFFE1E8F1))

                        // Fixed Hardware ID
                        Surface(
                            color = Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Mã máy cố định",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF52657B),
                                    )
                                    Text(
                                        text = ui.hardwareId,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF1955AA),
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(ui.hardwareId))
                                        copiedHw = true
                                    },
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (copiedHw) "Đã chép" else "Sao chép")
                                }
                            }
                        }

                        // Server URL & Fallback Bearer Token
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("Địa chỉ máy chủ") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = newToken,
                            onValueChange = { newToken = it },
                            label = {
                                Text(
                                    if (ui.hasToken) "Mã kết nối dự phòng (Token — không cần nhập)" else "Mã kết nối dự phòng (Token — tùy chọn)",
                                )
                            },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    onSave(serverUrl, newToken)
                                    newToken = ""
                                },
                            ) {
                                Text("Lưu & Kết nối")
                            }
                            if (ui.isConnected) {
                                OutlinedButton(onClick = onRefreshRoster) {
                                    Text("Cập nhật danh sách")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color(0xFF52657B))
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun AdminPinGateScreen(
    ui: AttendUiState,
    onSubmit: (String, String) -> Unit,
    onClearError: () -> Unit,
) {
    val pinLength = 6
    var enteredPin by remember { mutableStateOf("") }
    var firstSetupPin by remember { mutableStateOf("") }
    var isConfirmingNewPin by remember { mutableStateOf(false) }

    val title = when {
        ui.adminPinSet -> "Nhập mã PIN quản trị"
        isConfirmingNewPin -> "Xác nhận mã PIN"
        else -> "Tạo mã PIN quản trị"
    }
    val subtitle = when {
        ui.adminPinSet -> "Nhập mã PIN 6 số để truy cập Đăng ký khuôn mặt và Cấu hình."
        isConfirmingNewPin -> "Nhập lại 6 chữ số vừa tạo để xác nhận."
        else -> "Đặt mã PIN 6 số để bảo vệ màn hình Đăng ký và Cấu hình trên máy chấm công."
    }

    AdminPinPad(
        title = title,
        subtitle = subtitle,
        errorMessage = ui.pinError,
        digitsCount = enteredPin.length,
        pinLength = pinLength,
        showResetAction = !ui.adminPinSet && isConfirmingNewPin,
        resetActionLabel = "Nhập lại mã PIN mới",
        onResetAction = {
            isConfirmingNewPin = false
            firstSetupPin = ""
            enteredPin = ""
            onClearError()
        },
        onDigit = { digit ->
            if (enteredPin.length >= pinLength) return@AdminPinPad
            onClearError()
            val updated = enteredPin + digit
            if (updated.length < pinLength) {
                enteredPin = updated
            } else {
                if (ui.adminPinSet) {
                    enteredPin = ""
                    onSubmit(updated, "")
                } else if (!isConfirmingNewPin) {
                    firstSetupPin = updated
                    enteredPin = ""
                    isConfirmingNewPin = true
                } else {
                    val first = firstSetupPin
                    enteredPin = ""
                    firstSetupPin = ""
                    isConfirmingNewPin = false
                    onSubmit(first, updated)
                }
            }
        },
        onDelete = {
            if (enteredPin.isNotEmpty()) {
                enteredPin = enteredPin.dropLast(1)
            }
        },
    )
}
