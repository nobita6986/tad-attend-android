package vn.tad.attend.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.face.Face
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.tad.attend.BuildConfig
import vn.tad.attend.audio.AttendanceFeedback
import vn.tad.attend.camera.AnalyzedFrame
import vn.tad.attend.data.ApiException
import vn.tad.attend.data.AttendanceApiClient
import vn.tad.attend.data.OfflineQueueStore
import vn.tad.attend.data.QueuedAttendanceRecord
import vn.tad.attend.data.isOfflineNetworkError
import vn.tad.attend.location.GeofenceEvaluation
import vn.tad.attend.location.LocationSnapshot
import vn.tad.attend.location.LocationTracker
import vn.tad.attend.location.evaluateGeofence
import vn.tad.attend.location.haversineMeters
import vn.tad.attend.ml.FaceMath
import vn.tad.attend.ml.LivenessStage
import vn.tad.attend.ml.LivenessTracker
import vn.tad.attend.ml.MatchOutcome
import vn.tad.attend.ml.SFaceEngine
import vn.tad.attend.model.AttendanceReceipt
import vn.tad.attend.model.DeviceInfo
import vn.tad.attend.model.EmployeeOption
import vn.tad.attend.model.EnrolledPerson
import vn.tad.attend.model.EnrollmentOptionsResponse
import vn.tad.attend.model.NearestBranchSummary
import vn.tad.attend.model.ShiftOption
import vn.tad.attend.security.DeviceIdentity
import vn.tad.attend.security.PinHash
import vn.tad.attend.security.SecureStore
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AppMode { KIOSK, ENROLLMENT }

sealed class EnrollmentTarget {
    data class CreateNew(
        val code: String,
        val fullName: String,
        val gender: String?,
        val department: String?,
        val shiftId: Int?,
    ) : EnrollmentTarget()

    data class ExistingEmployee(
        val employeeId: Int,
        val label: String,
    ) : EnrollmentTarget()
}

data class SuccessBanner(
    val name: String,
    val timeFormatted: String,
    val isAccepted: Boolean = true,
    val isOffline: Boolean = false,
)

data class AttendUiState(
    val mode: AppMode = AppMode.KIOSK,
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val isModelReady: Boolean = false,
    val modelStatus: String = "Đang khởi động nhận diện khuôn mặt...",
    val deviceInfo: DeviceInfo? = null,
    val rosterCount: Int = 0,
    val availableShifts: List<ShiftOption> = emptyList(),
    val availableEmployees: List<EmployeeOption> = emptyList(),
    val nextEmployeeCode: String = "",
    val headline: String = "Đang chuẩn bị...",
    val message: String = "Vui lòng đợi trong giây lát.",
    val livenessStage: LivenessStage = LivenessStage.WAITING_FOR_FACE,
    val lastReceipt: AttendanceReceipt? = null,
    val recentSuccessBanner: SuccessBanner? = null,
    val punchSuccessActive: Boolean = false,
    val isWarning: Boolean = false,
    val isError: Boolean = false,
    val enrollmentSamples: Int = 0,
    val enrollmentRequired: Int = 5,
    val enrollmentActive: Boolean = false,
    val enrollmentSuccessNonce: Int = 0,
    val enrollmentStatus: String = "Nhập thông tin nhân viên mới hoặc chọn nhân viên đã có, sau đó chụp 5 mẫu khuôn mặt.",
    val enrollmentError: Boolean = false,
    val hardwareId: String = "",
    val deviceModelLabel: String = "",
    val registrationStatus: String? = null,
    val nearestBranch: NearestBranchSummary? = null,
    val nearestDistanceMeters: Double? = null,
    val serverUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    val hasToken: Boolean = false,
    val adminPinSet: Boolean = false,
    val adminUnlocked: Boolean = false,
    val pinError: String? = null,
    val locationSnapshot: LocationSnapshot? = null,
    val hasLocationPermission: Boolean = false,
    val isLocationEnabled: Boolean = false,
    val geofenceEvaluation: GeofenceEvaluation = GeofenceEvaluation.NotEnforced,
    val currentDistanceMeters: Double? = null,
    val pendingOfflineCount: Int = 0,
    val isFlushingOffline: Boolean = false,
    val voiceGreetingEnabled: Boolean = true,
    val hapticSuccessNonce: Int = 0,
    val hapticErrorNonce: Int = 0,
)

class AttendanceViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SecureStore(application)
    private val hardwareId: String = DeviceIdentity.getHardwareId(application)
    private val deviceModelLabel: String = DeviceIdentity.getDeviceModelLabel()
    private val api = AttendanceApiClient()
    private val liveness = LivenessTracker()
    private val locationTracker = LocationTracker(application)
    private val offlineQueueStore = OfflineQueueStore(File(application.filesDir, "offline_queue"))
    private val feedback = AttendanceFeedback(application)

    private val _ui = MutableStateFlow(
        AttendUiState(
            hardwareId = hardwareId,
            deviceModelLabel = deviceModelLabel,
            serverUrl = store.getServerUrl(),
            hasToken = store.hasDeviceToken(),
            adminPinSet = store.hasAdminPin(),
            hasLocationPermission = locationTracker.hasPermission.value,
            isLocationEnabled = locationTracker.isLocationEnabled.value,
            locationSnapshot = locationTracker.location.value,
            pendingOfflineCount = offlineQueueStore.countFlow.value,
            voiceGreetingEnabled = store.voiceGreetingEnabled,
        ),
    )
    val ui: StateFlow<AttendUiState> = _ui.asStateFlow()

    @Volatile
    private var engine: SFaceEngine? = null
    @Volatile
    private var roster: List<EnrolledPerson> = emptyList()
    @Volatile
    private var busyProcessing = false
    @Volatile
    private var lastSampleCaptureMs = 0L
    @Volatile
    private var holdFeedbackUntilMs = 0L

    private var autoResetJob: Job? = null
    private var successBannerJob: Job? = null
    private var pendingPollJob: Job? = null

    private var activeEnrollmentTarget: EnrollmentTarget? = null
    private val enrollmentVectors = mutableListOf<DoubleArray>()
    private var failedPinAttempts = 0
    private var pinBlockedUntilMs = 0L

    init {
        observeServices()
        locationTracker.startUpdates()
        viewModelScope.launch {
            initModelAndConnect()
        }
    }

    private fun observeServices() {
        viewModelScope.launch {
            locationTracker.location.collect { snapshot ->
                _ui.update { prev ->
                    val (eval, dist) = computeGeofence(snapshot, prev.deviceInfo)
                    prev.copy(
                        locationSnapshot = snapshot,
                        geofenceEvaluation = eval,
                        currentDistanceMeters = dist,
                    )
                }
            }
        }
        viewModelScope.launch {
            locationTracker.hasPermission.collect { granted ->
                _ui.update { it.copy(hasLocationPermission = granted) }
            }
        }
        viewModelScope.launch {
            locationTracker.isLocationEnabled.collect { enabled ->
                _ui.update { it.copy(isLocationEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            offlineQueueStore.countFlow.collect { count ->
                _ui.update { it.copy(pendingOfflineCount = count) }
            }
        }
    }

    private fun computeGeofence(
        snapshot: LocationSnapshot?,
        info: DeviceInfo?,
    ): Pair<GeofenceEvaluation, Double?> {
        val branch = info?.branch
        val eval = evaluateGeofence(
            snapshot = snapshot,
            branchLat = branch?.latitude,
            branchLon = branch?.longitude,
            allowedRadiusMeters = branch?.allowedRadiusMeters,
            enforceGeofence = branch?.enforceGeofence == true,
        )
        val dist = if (snapshot != null && branch?.latitude != null && branch.longitude != null) {
            haversineMeters(snapshot.latitude, snapshot.longitude, branch.latitude, branch.longitude)
        } else {
            null
        }
        return eval to dist
    }

    fun onAppResumed() {
        locationTracker.refreshPermissionAndProviderState()
        if (locationTracker.hasPermission.value) {
            locationTracker.startUpdates()
            locationTracker.requestSingleRefresh()
        }
    }

    fun onAppStopped() {
        locationTracker.stopUpdates()
    }

    fun onLocationPermissionResult(granted: Boolean) {
        locationTracker.refreshPermissionAndProviderState()
        if (granted) {
            locationTracker.startUpdates()
            locationTracker.requestSingleRefresh()
        }
    }

    fun refreshLocation() {
        locationTracker.refreshPermissionAndProviderState()
        locationTracker.startUpdates()
        locationTracker.requestSingleRefresh()
    }

    fun setVoiceGreetingEnabled(enabled: Boolean) {
        store.voiceGreetingEnabled = enabled
        _ui.update { it.copy(voiceGreetingEnabled = enabled) }
    }

    fun clearPinError() {
        if (_ui.value.pinError != null) {
            _ui.update { it.copy(pinError = null) }
        }
    }

    private fun defaultKioskHeadline(): String =
        if (roster.isEmpty()) "Chưa có khuôn mặt đăng ký" else "Sẵn sàng chấm công"

    private suspend fun initModelAndConnect() {
        val loaded = withContext(Dispatchers.Default) {
            runCatching { SFaceEngine(getApplication()) }
        }
        loaded.onSuccess { sface ->
            engine = sface
            _ui.update {
                it.copy(
                    isModelReady = true,
                    modelStatus = "Sẵn sàng",
                )
            }
            // Always attempt connect: if no token is cached yet (fresh install/reinstall),
            // connect() automatically activates using the device's fixed Hardware ID.
            connect()
        }.onFailure {
            engine = null
            _ui.update {
                it.copy(
                    isModelReady = false,
                    modelStatus = "Chưa sẵn sàng",
                    headline = "Không thể khởi động nhận diện",
                    message = "Vui lòng đóng ứng dụng mở lại hoặc báo quản lý kiểm tra.",
                    isWarning = false,
                    isError = true,
                )
            }
        }
    }

    fun connect() {
        viewModelScope.launch {
            val sface = engine
            if (sface == null) {
                _ui.update {
                    it.copy(
                        isConnected = false,
                        headline = "Chưa sẵn sàng nhận diện",
                        message = "Vui lòng đóng ứng dụng mở lại hoặc báo quản lý.",
                        isWarning = false,
                        isError = true,
                    )
                }
                return@launch
            }
            locationTracker.startUpdates()
            val url = store.getServerUrl()
            _ui.update {
                it.copy(
                    isConnecting = true,
                    headline = "Đang kết nối...",
                    message = "Đang kiểm tra kết nối máy chấm công...",
                    isWarning = false,
                    isError = false,
                )
            }

            runCatching {
                var token = store.getDeviceToken()
                val info = if (token.isNullOrBlank()) {
                    val activated = api.activateByHardwareId(url, hardwareId, deviceModelLabel)
                    store.setDeviceToken(activated.token)
                    token = activated.token
                    _ui.update { it.copy(hasToken = true) }
                    api.getDeviceInfo(url, token)
                } else {
                    try {
                        api.getDeviceInfo(url, token)
                    } catch (e: ApiException) {
                        if (e.statusCode == 401) {
                            // Saved token expired/rotated -> auto re-activate via fixed Hardware ID.
                            val activated = api.activateByHardwareId(url, hardwareId, deviceModelLabel)
                            store.setDeviceToken(activated.token)
                            token = activated.token
                            _ui.update { it.copy(hasToken = true) }
                            api.getDeviceInfo(url, token)
                        } else {
                            throw e
                        }
                    }
                }
                if (info.modelId == "UNCONFIGURED" || info.modelVersion == "UNCONFIGURED") {
                    throw IllegalStateException("Hệ thống chưa hoàn tất cài đặt. Vui lòng báo quản lý.")
                }
                if (info.modelId != BuildConfig.EXPECTED_MODEL_ID ||
                    info.modelVersion != BuildConfig.EXPECTED_MODEL_VERSION ||
                    info.embeddingDimensions != sface.dimensions()
                ) {
                    throw IllegalStateException(
                        "Ứng dụng cần được cập nhật phiên bản mới. Vui lòng báo quản lý.",
                    )
                }
                val people = api.getRoster(url, token, info.modelId, info.modelVersion)
                val options = runCatching { api.getEnrollmentOptions(url, token) }
                    .getOrDefault(EnrollmentOptionsResponse())
                Triple(info, people, options)
            }.onSuccess { (info, people, options) ->
                roster = people
                autoResetJob?.cancel()
                successBannerJob?.cancel()
                pendingPollJob?.cancel()
                liveness.reset()
                holdFeedbackUntilMs = 0L
                enrollmentVectors.clear()
                activeEnrollmentTarget = null
                _ui.update { prev ->
                    val (eval, dist) = computeGeofence(prev.locationSnapshot, info)
                    prev.copy(
                        mode = AppMode.KIOSK,
                        isConnected = true,
                        isConnecting = false,
                        registrationStatus = "approved",
                        nearestBranch = null,
                        nearestDistanceMeters = null,
                        deviceInfo = info,
                        geofenceEvaluation = eval,
                        currentDistanceMeters = dist,
                        rosterCount = people.size,
                        availableShifts = options.shifts,
                        availableEmployees = sortEmployeesForEnrollment(options.employees),
                        nextEmployeeCode = options.nextEmployeeCode,
                        headline = defaultKioskHeadline(),
                        message = if (people.isEmpty()) {
                            "Máy đã sẵn sàng nhưng chưa có khuôn mặt nhân viên nào."
                        } else {
                            "Mời bạn đưa khuôn mặt vào khung, chớp mắt hoặc quay nhẹ đầu."
                        },
                        lastReceipt = null,
                        recentSuccessBanner = null,
                        punchSuccessActive = false,
                        livenessStage = LivenessStage.WAITING_FOR_FACE,
                        isWarning = false,
                        isError = false,
                        enrollmentActive = false,
                        enrollmentSamples = 0,
                    )
                }
                flushOfflineQueue()
            }.onFailure { err ->
                applyActivationError(err)
            }
        }
    }

    fun requestAutoRegistration(customName: String = "", serverUrlOverride: String? = null) {
        if (!serverUrlOverride.isNullOrBlank()) {
            store.setServerUrl(serverUrlOverride.trim().trimEnd('/'))
            _ui.update { it.copy(serverUrl = store.getServerUrl()) }
        }
        val loc = locationTracker.location.value
        if (loc == null) {
            refreshLocation()
            _ui.update {
                it.copy(
                    headline = "Chưa xác định được vị trí",
                    message = "Hãy đứng tại trụ sở chi nhánh, bật Định vị (GPS) rồi thử lại.",
                    isWarning = true,
                    isError = false,
                    hapticErrorNonce = it.hapticErrorNonce + 1,
                )
            }
            return
        }
        val url = store.getServerUrl()
        viewModelScope.launch {
            pendingPollJob?.cancel()
            _ui.update {
                it.copy(
                    isConnecting = true,
                    headline = "Đang gửi yêu cầu đăng ký...",
                    message = "Vui lòng đợi trong giây lát...",
                    isWarning = false,
                    isError = false,
                )
            }
            runCatching {
                api.registerByHardwareId(
                    baseUrl = url,
                    hardwareId = hardwareId,
                    name = customName,
                    deviceModel = deviceModelLabel,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    gpsAccuracyMeters = loc.accuracyMeters,
                )
            }.onSuccess { resp ->
                if (resp.status == "approved" && !resp.token.isNullOrBlank()) {
                    store.setDeviceToken(resp.token)
                    _ui.update {
                        it.copy(
                            hasToken = true,
                            registrationStatus = "approved",
                            nearestBranch = null,
                            nearestDistanceMeters = null,
                        )
                    }
                    connect()
                } else {
                    val nb = resp.nearestBranch
                    val dist = resp.nearestDistanceMeters
                    val pendingMessage = if (nb != null && dist != null) {
                        "Đã gửi yêu cầu (gần ${nb.name}, cách ${dist.roundToInt()} m). Chờ Quản lý duyệt..."
                    } else {
                        resp.message?.takeIf { it.isNotBlank() }
                            ?: "Đã gửi yêu cầu đăng ký máy. Vui lòng báo quản lý bấm Đồng ý, máy sẽ tự kết nối ngay."
                    }
                    _ui.update {
                        it.copy(
                            isConnected = false,
                            isConnecting = false,
                            registrationStatus = "pending",
                            nearestBranch = nb,
                            nearestDistanceMeters = dist,
                            headline = "Đang chờ quản lý duyệt",
                            message = pendingMessage,
                            isWarning = false,
                            isError = false,
                            hapticSuccessNonce = it.hapticSuccessNonce + 1,
                        )
                    }
                    startPendingApprovalPolling()
                }
            }.onFailure { err ->
                applyActivationError(err)
            }
        }
    }

    fun activateByHardwareIdNow(serverUrl: String) {
        store.setServerUrl(serverUrl.trim().trimEnd('/'))
        _ui.update { it.copy(serverUrl = store.getServerUrl()) }
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    isConnecting = true,
                    headline = "Đang kết nối máy chấm công...",
                    message = "Vui lòng đợi trong giây lát...",
                    isWarning = false,
                    isError = false,
                )
            }
            runCatching {
                val activated = api.activateByHardwareId(store.getServerUrl(), hardwareId, deviceModelLabel)
                store.setDeviceToken(activated.token)
            }.onSuccess {
                pendingPollJob?.cancel()
                _ui.update { it.copy(hasToken = true, registrationStatus = "approved") }
                connect()
            }.onFailure { err ->
                applyActivationError(err)
            }
        }
    }

    private fun applyActivationError(err: Throwable) {
        val apiErr = err as? ApiException
        val status = when {
            apiErr?.errorStatus != null -> apiErr.errorStatus
            apiErr?.statusCode == 404 -> "unregistered"
            else -> null
        }
        val (headline, isErr) = when (status) {
            "pending" -> "Đang chờ quản lý duyệt" to false
            "rejected" -> "Yêu cầu đăng ký bị từ chối" to true
            "revoked" -> "Máy đã bị khóa quyền chấm công" to true
            "unregistered" -> "Máy chưa được đăng ký" to false
            else -> "Chưa kết nối được" to true
        }
        val msg = when (status) {
            "unregistered" -> "Đứng tại trụ sở chi nhánh, xác định vị trí rồi bấm 'Gửi yêu cầu kích hoạt máy'."
            "pending" -> {
                val nb = _ui.value.nearestBranch
                val dist = _ui.value.nearestDistanceMeters
                if (nb != null && dist != null) {
                    "Đã gửi yêu cầu (gần ${nb.name}, cách ${dist.roundToInt()} m). Chờ Quản lý duyệt..."
                } else {
                    "Vui lòng báo quản lý bấm Đồng ý. Máy sẽ tự mở chấm công ngay sau khi duyệt."
                }
            }
            "rejected" -> "Quản lý đã từ chối máy này. Bạn có thể bấm 'Gửi đăng ký lại' hoặc báo quản lý."
            "revoked" -> "Vui lòng liên hệ quản lý để mở lại máy chấm công này."
            else -> friendlyError(err, "Vui lòng kiểm tra lại kết nối mạng và thử lại.")
        }
        _ui.update {
            it.copy(
                isConnected = false,
                isConnecting = false,
                registrationStatus = status,
                headline = headline,
                message = msg,
                isWarning = status == "pending" || status == "unregistered",
                isError = isErr,
            )
        }
        if (status == "pending") {
            startPendingApprovalPolling()
        } else {
            pendingPollJob?.cancel()
        }
    }

    private fun startPendingApprovalPolling() {
        pendingPollJob?.cancel()
        pendingPollJob = viewModelScope.launch {
            while (true) {
                delay(5_000L)
                if (_ui.value.isConnected || _ui.value.registrationStatus != "pending") {
                    break
                }
                val url = store.getServerUrl()
                val attempt = runCatching {
                    api.activateByHardwareId(url, hardwareId, deviceModelLabel)
                }
                if (attempt.isSuccess) {
                    val activated = attempt.getOrThrow()
                    store.setDeviceToken(activated.token)
                    _ui.update { it.copy(hasToken = true, registrationStatus = "approved") }
                    connect()
                    break
                } else {
                    val apiErr = attempt.exceptionOrNull() as? ApiException
                    if (apiErr?.errorStatus == "rejected" || apiErr?.errorStatus == "revoked") {
                        applyActivationError(apiErr)
                        break
                    }
                }
            }
        }
    }

    fun saveSettingsAndConnect(serverUrl: String, newToken: String) {
        val cleanUrl = serverUrl.trim().trimEnd('/')
        store.setServerUrl(cleanUrl)
        if (newToken.isNotBlank()) {
            store.setDeviceToken(newToken.trim())
        }
        _ui.update {
            it.copy(
                serverUrl = store.getServerUrl(),
                hasToken = store.hasDeviceToken(),
            )
        }
        connect()
    }

    fun refreshRoster() {
        val info = _ui.value.deviceInfo ?: run {
            connect()
            return
        }
        viewModelScope.launch {
            runCatching {
                val url = store.getServerUrl()
                val token = store.getDeviceToken()
                val people = api.getRoster(url, token, info.modelId, info.modelVersion)
                val options = runCatching { api.getEnrollmentOptions(url, token) }.getOrNull()
                people to options
            }.onSuccess { (people, options) ->
                roster = people
                autoResetJob?.cancel()
                successBannerJob?.cancel()
                liveness.reset()
                holdFeedbackUntilMs = 0L
                _ui.update { prev ->
                    prev.copy(
                        rosterCount = people.size,
                        availableShifts = options?.shifts ?: prev.availableShifts,
                        availableEmployees = options?.employees?.let(::sortEmployeesForEnrollment) ?: prev.availableEmployees,
                        nextEmployeeCode = options?.nextEmployeeCode?.takeIf { it.isNotBlank() } ?: prev.nextEmployeeCode,
                        lastReceipt = null,
                        recentSuccessBanner = null,
                        punchSuccessActive = false,
                        livenessStage = LivenessStage.WAITING_FOR_FACE,
                        headline = defaultKioskHeadline(),
                        message = if (people.isEmpty()) {
                            "Máy đã sẵn sàng nhưng chưa có khuôn mặt nhân viên nào."
                        } else {
                            "Đã cập nhật danh sách nhân viên. Sẵn sàng chấm công."
                        },
                        isWarning = false,
                        isError = false,
                    )
                }
                flushOfflineQueue()
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        message = friendlyError(err, "Không thể cập nhật danh sách nhân viên. Kiểm tra lại mạng."),
                        isWarning = false,
                        isError = true,
                    )
                }
            }
        }
    }

    fun flushOfflineQueue() {
        if (_ui.value.isFlushingOffline) return
        val info = _ui.value.deviceInfo ?: return
        val token = store.getDeviceToken()
        if (token.isNullOrBlank()) return

        viewModelScope.launch {
            if (_ui.value.isFlushingOffline) return@launch
            val pending = withContext(Dispatchers.IO) { offlineQueueStore.listPending() }
            if (pending.isEmpty()) return@launch

            _ui.update { it.copy(isFlushingOffline = true) }
            try {
                val url = store.getServerUrl()
                for (record in pending) {
                    val photo = withContext(Dispatchers.IO) { offlineQueueStore.readPhoto(record) }
                    if (photo == null) {
                        withContext(Dispatchers.IO) { offlineQueueStore.remove(record.eventUuid) }
                        continue
                    }
                    val capturedAt = runCatching { Instant.parse(record.capturedAtIso) }
                        .getOrDefault(Instant.now())
                    val result = runCatching {
                        api.submitAttendance(
                            baseUrl = url,
                            token = token,
                            employeeId = record.employeeId,
                            score = record.matchScore,
                            evidenceJpeg = photo,
                            modelId = info.modelId,
                            modelVersion = info.modelVersion,
                            capturedAt = capturedAt,
                            eventUuid = record.eventUuid,
                            latitude = record.latitude,
                            longitude = record.longitude,
                            gpsAccuracyMeters = record.gpsAccuracyMeters,
                            offline = true,
                        )
                    }
                    if (result.isSuccess) {
                        withContext(Dispatchers.IO) { offlineQueueStore.remove(record.eventUuid) }
                    } else {
                        val err = result.exceptionOrNull()
                        if (err != null && isOfflineNetworkError(err)) {
                            // Still offline: stop and retry when connection returns.
                            break
                        }
                        val statusCode = (err as? ApiException)?.statusCode
                        val isPermanentClientRejection =
                            statusCode != null && statusCode in 400..499 && statusCode != 401 && statusCode != 429
                        if (isPermanentClientRejection) {
                            // Remove rejected/duplicate record so it doesn't block subsequent punches.
                            withContext(Dispatchers.IO) { offlineQueueStore.remove(record.eventUuid) }
                        } else {
                            // Transient 5xx, 401 token expiry, 429 rate-limit, or SSL issue: retry later.
                            break
                        }
                    }
                }
            } finally {
                _ui.update { it.copy(isFlushingOffline = false) }
            }
        }
    }

    fun unlockAdmin(pin: String, confirmPin: String) {
        val now = SystemClock.elapsedRealtime()
        if (now < pinBlockedUntilMs) {
            val sec = ((pinBlockedUntilMs - now) / 1000L) + 1L
            _ui.update {
                it.copy(
                    pinError = "Đã khóa tạm thời. Thử lại sau ${sec}s.",
                    hapticErrorNonce = it.hapticErrorNonce + 1,
                )
            }
            return
        }

        if (!store.hasAdminPin()) {
            if (pin.length < PinHash.MIN_LENGTH || pin != confirmPin) {
                _ui.update {
                    it.copy(
                        pinError = "Mã PIN xác nhận chưa khớp. Vui lòng nhập lại.",
                        hapticErrorNonce = it.hapticErrorNonce + 1,
                    )
                }
                return
            }
            if (!store.saveAdminPin(pin)) {
                _ui.update {
                    it.copy(
                        pinError = "Không lưu được mã PIN.",
                        hapticErrorNonce = it.hapticErrorNonce + 1,
                    )
                }
                return
            }
            _ui.update {
                it.copy(
                    adminPinSet = true,
                    adminUnlocked = true,
                    pinError = null,
                    hapticSuccessNonce = it.hapticSuccessNonce + 1,
                )
            }
            return
        }

        if (!store.verifyAdminPin(pin)) {
            failedPinAttempts++
            if (failedPinAttempts >= 5) {
                pinBlockedUntilMs = now + 60_000L
                failedPinAttempts = 0
                _ui.update {
                    it.copy(
                        pinError = "Nhập sai 5 lần. Khóa tạm thời 60 giây.",
                        hapticErrorNonce = it.hapticErrorNonce + 1,
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        pinError = "Mã PIN không đúng (lần $failedPinAttempts/5).",
                        hapticErrorNonce = it.hapticErrorNonce + 1,
                    )
                }
            }
            return
        }

        failedPinAttempts = 0
        _ui.update {
            it.copy(
                adminUnlocked = true,
                pinError = null,
                hapticSuccessNonce = it.hapticSuccessNonce + 1,
            )
        }
    }

    fun lockAdmin() {
        cancelEnrollment()
        _ui.update { it.copy(adminUnlocked = false, pinError = null) }
    }

    fun startCreateAndEnroll(
        code: String,
        fullName: String,
        gender: String?,
        department: String?,
        shiftId: Int?,
        consentConfirmed: Boolean,
    ) {
        if (!_ui.value.isConnected || engine == null) {
            _ui.update { it.copy(enrollmentStatus = "Cần kết nối máy chủ trước khi đăng ký.", enrollmentError = true) }
            return
        }
        val cleanCode = code.trim().uppercase(Locale.US)
        val cleanName = fullName.trim()
        if (cleanCode.isEmpty() || cleanName.isEmpty()) {
            _ui.update { it.copy(enrollmentStatus = "Vui lòng nhập đầy đủ Mã nhân viên và Họ tên.", enrollmentError = true) }
            return
        }
        if (_ui.value.availableEmployees.any { it.code.equals(cleanCode, ignoreCase = true) }) {
            _ui.update {
                it.copy(
                    enrollmentStatus = "Mã nhân viên $cleanCode đã tồn tại. Chuyển sang mục \"Cập nhật NV đã có\" nếu muốn đăng ký lại khuôn mặt.",
                    enrollmentError = true,
                )
            }
            return
        }
        if (!consentConfirmed) {
            _ui.update { it.copy(enrollmentStatus = "Cần xác nhận nhân viên đồng ý thu thập khuôn mặt.", enrollmentError = true) }
            return
        }

        beginEnrollmentCapture(
            EnrollmentTarget.CreateNew(
                code = cleanCode,
                fullName = cleanName,
                gender = gender,
                department = department?.trim()?.takeIf { it.isNotEmpty() },
                shiftId = shiftId,
            ),
            "Đang chụp 5 mẫu cho $cleanCode · $cleanName. Nhìn thẳng vào camera...",
        )
    }

    fun startExistingEnrollment(employee: EmployeeOption?, consentConfirmed: Boolean) {
        if (!_ui.value.isConnected || engine == null) {
            _ui.update { it.copy(enrollmentStatus = "Cần kết nối máy chủ trước khi đăng ký.", enrollmentError = true) }
            return
        }
        if (employee == null) {
            _ui.update { it.copy(enrollmentStatus = "Vui lòng chọn nhân viên cần đăng ký khuôn mặt.", enrollmentError = true) }
            return
        }
        if (!consentConfirmed) {
            _ui.update { it.copy(enrollmentStatus = "Cần xác nhận nhân viên đồng ý thu thập khuôn mặt.", enrollmentError = true) }
            return
        }

        val label = "${employee.code} · ${employee.fullName}"
        beginEnrollmentCapture(
            EnrollmentTarget.ExistingEmployee(employeeId = employee.id, label = label),
            "Đang chụp 5 mẫu cho $label. Nhìn thẳng vào camera...",
        )
    }

    private fun beginEnrollmentCapture(target: EnrollmentTarget, initialStatus: String) {
        activeEnrollmentTarget = target
        enrollmentVectors.clear()
        lastSampleCaptureMs = 0L
        _ui.update {
            it.copy(
                mode = AppMode.ENROLLMENT,
                enrollmentSamples = 0,
                enrollmentActive = true,
                enrollmentStatus = initialStatus,
                enrollmentError = false,
            )
        }
    }

    fun cancelEnrollment() {
        enrollmentVectors.clear()
        activeEnrollmentTarget = null
        liveness.reset()
        _ui.update {
            it.copy(
                mode = AppMode.KIOSK,
                enrollmentActive = false,
                enrollmentSamples = 0,
                enrollmentStatus = "Đã hủy phiên chụp mẫu.",
                enrollmentError = false,
                headline = if (it.isConnected) defaultKioskHeadline() else it.headline,
            )
        }
    }

    fun onCameraFrame(frame: AnalyzedFrame) {
        val state = _ui.value
        if (!state.isConnected || engine == null || busyProcessing) {
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            return
        }

        if (state.mode == AppMode.ENROLLMENT && state.enrollmentActive) {
            handleEnrollmentFrame(frame)
        } else {
            handleKioskFrame(frame)
        }
    }

    private fun handleEnrollmentFrame(frame: AnalyzedFrame) {
        val faces = frame.faces
        if (faces.size != 1) {
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            _ui.update {
                it.copy(
                    enrollmentStatus = if (faces.isEmpty()) "Đưa khuôn mặt vào khung để thu mẫu." else "Chỉ được có 1 người trong khung khi đăng ký.",
                    enrollmentError = faces.size > 1,
                )
            }
            return
        }
        val face = faces.first()
        val widthRatio = face.boundingBox.width().toFloat() / frame.bitmap.width.coerceAtLeast(1).toFloat()
        if (widthRatio < 0.20f || abs(face.headEulerAngleY) > 18f || abs(face.headEulerAngleZ) > 15f) {
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            _ui.update {
                it.copy(
                    enrollmentStatus = "Giữ khuôn mặt nhìn thẳng và đủ gần camera (${enrollmentVectors.size}/5 mẫu).",
                    enrollmentError = false,
                )
            }
            return
        }
        if (frame.timestampMs - lastSampleCaptureMs < 450L) {
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            return
        }

        busyProcessing = true
        lastSampleCaptureMs = frame.timestampMs
        extractForEnrollment(frame.bitmap, face)
    }

    private fun extractForEnrollment(bitmap: Bitmap, face: Face) {
        val sface = engine ?: run {
            if (!bitmap.isRecycled) bitmap.recycle()
            busyProcessing = false
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    Result.success(sface.extract(bitmap, face))
                } catch (e: Throwable) {
                    Result.failure(e)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }

            result.onFailure { err ->
                _ui.update {
                    it.copy(
                        enrollmentStatus = err.message ?: "Không đọc được đặc trưng khuôn mặt.",
                        enrollmentError = true,
                    )
                }
                busyProcessing = false
            }.onSuccess { extracted ->
                enrollmentVectors.add(extracted.embedding)
                val count = enrollmentVectors.size
                _ui.update {
                    it.copy(
                        enrollmentSamples = count,
                        enrollmentStatus = if (count < 5) "Đã thu $count/5 mẫu, giữ nguyên mặt..." else "Đã đủ 5/5 mẫu. Đang lưu lên máy chủ...",
                        enrollmentError = false,
                    )
                }
                if (count < 5) {
                    busyProcessing = false
                    return@launch
                }

                val info = _ui.value.deviceInfo
                val target = activeEnrollmentTarget
                val averaged = FaceMath.averageAndNormalize(enrollmentVectors.toList())
                enrollmentVectors.clear()
                activeEnrollmentTarget = null

                runCatching {
                    requireNotNull(info) { "Mất kết nối thiết bị." }
                    requireNotNull(target) { "Thiếu thông tin nhân viên đăng ký." }
                    val url = store.getServerUrl()
                    val token = store.getDeviceToken()
                    val resp = when (target) {
                        is EnrollmentTarget.CreateNew -> api.createAndEnrollEmployee(
                            baseUrl = url,
                            token = token,
                            code = target.code,
                            fullName = target.fullName,
                            gender = target.gender,
                            department = target.department,
                            shiftId = target.shiftId,
                            modelId = info.modelId,
                            modelVersion = info.modelVersion,
                            embedding = averaged,
                        )

                        is EnrollmentTarget.ExistingEmployee -> api.enrollExistingEmployee(
                            baseUrl = url,
                            token = token,
                            employeeId = target.employeeId,
                            modelId = info.modelId,
                            modelVersion = info.modelVersion,
                            embedding = averaged,
                        )
                    }
                    val updatedRoster = api.getRoster(url, token, info.modelId, info.modelVersion)
                    val updatedOptions = runCatching { api.getEnrollmentOptions(url, token) }.getOrNull()
                    Triple(resp, updatedRoster, updatedOptions)
                }.onSuccess { (resp, updatedRoster, updatedOptions) ->
                    roster = updatedRoster
                    liveness.reset()
                    feedback.playChime()
                    _ui.update { prev ->
                        prev.copy(
                            mode = AppMode.KIOSK,
                            enrollmentActive = false,
                            enrollmentSamples = 0,
                            enrollmentSuccessNonce = prev.enrollmentSuccessNonce + 1,
                            rosterCount = updatedRoster.size,
                            availableShifts = updatedOptions?.shifts ?: prev.availableShifts,
                            availableEmployees = updatedOptions?.employees?.let(::sortEmployeesForEnrollment) ?: prev.availableEmployees,
                            nextEmployeeCode = updatedOptions?.nextEmployeeCode?.takeIf { it.isNotBlank() } ?: prev.nextEmployeeCode,
                            enrollmentStatus = "Đã lưu & đăng ký khuôn mặt cho ${resp.code} · ${resp.fullName}! Có thể chấm công ngay.",
                            enrollmentError = false,
                            headline = defaultKioskHeadline(),
                            message = "Đã lưu khuôn mặt cho ${resp.fullName}. Sẵn sàng chấm công.",
                            isWarning = false,
                            isError = false,
                            hapticSuccessNonce = prev.hapticSuccessNonce + 1,
                        )
                    }
                }.onFailure { err ->
                    liveness.reset()
                    _ui.update {
                        it.copy(
                            mode = AppMode.KIOSK,
                            enrollmentActive = false,
                            enrollmentSamples = 0,
                            enrollmentStatus = friendlyError(err, "Chưa lưu được thông tin nhân viên. Vui lòng thử lại."),
                            enrollmentError = true,
                            hapticErrorNonce = it.hapticErrorNonce + 1,
                        )
                    }
                }
                busyProcessing = false
            }
        }
    }

    private fun handleKioskFrame(frame: AnalyzedFrame) {
        val faces = frame.faces
        val singleFace = faces.singleOrNull()
        val widthRatio = if (singleFace != null) {
            singleFace.boundingBox.width().toFloat() / frame.bitmap.width.coerceAtLeast(1).toFloat()
        } else {
            0f
        }

        val update = liveness.onObservation(
            faceCount = faces.size,
            yawDeg = singleFace?.headEulerAngleY,
            rollDeg = singleFace?.headEulerAngleZ,
            faceWidthRatio = widthRatio,
            leftEyeOpenProb = singleFace?.leftEyeOpenProbability,
            rightEyeOpenProb = singleFace?.rightEyeOpenProbability,
            nowMs = frame.timestampMs,
        )

        if (!update.shouldCapture || singleFace == null) {
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            if (update.autoResetJustTriggered) {
                autoResetJob?.cancel()
                holdFeedbackUntilMs = 0L
            }
            val holdingFeedback = frame.timestampMs < holdFeedbackUntilMs
            _ui.update { prev ->
                val keepSuccessCard = update.stage == LivenessStage.COOLDOWN_WAIT_LEAVE
                val preserveBanner = (keepSuccessCard && (prev.lastReceipt != null || prev.punchSuccessActive)) ||
                    (holdingFeedback && update.stage != LivenessStage.MULTIPLE_FACES)
                val shouldResetHeader = update.autoResetJustTriggered ||
                    (update.stage == LivenessStage.WAITING_FOR_FACE && !holdingFeedback)
                prev.copy(
                    livenessStage = update.stage,
                    message = if (preserveBanner) prev.message else update.prompt,
                    headline = if (shouldResetHeader) defaultKioskHeadline() else prev.headline,
                    lastReceipt = if (shouldResetHeader) null else prev.lastReceipt,
                    punchSuccessActive = if (shouldResetHeader) false else prev.punchSuccessActive,
                    isWarning = if (preserveBanner) prev.isWarning else false,
                    isError = if (preserveBanner) prev.isError else update.stage == LivenessStage.MULTIPLE_FACES,
                )
            }
            return
        }

        busyProcessing = true
        _ui.update {
            it.copy(
                livenessStage = LivenessStage.READY_TO_CAPTURE,
                message = update.prompt,
                isWarning = false,
                isError = false,
            )
        }
        extractAndPunch(frame.bitmap, singleFace, Instant.now())
    }

    private fun extractAndPunch(bitmap: Bitmap, face: Face, capturedAt: Instant) {
        val sface = engine ?: run {
            if (!bitmap.isRecycled) bitmap.recycle()
            busyProcessing = false
            return
        }
        val info = _ui.value.deviceInfo ?: run {
            if (!bitmap.isRecycled) bitmap.recycle()
            busyProcessing = false
            return
        }

        viewModelScope.launch {
            val extracted = withContext(Dispatchers.Default) {
                try {
                    Result.success(sface.extract(bitmap, face))
                } catch (e: Throwable) {
                    Result.failure(e)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }

            extracted.onFailure {
                val canRetry = liveness.markCaptureAttemptFailed(SystemClock.elapsedRealtime())
                if (canRetry) {
                    _ui.update {
                        it.copy(
                            livenessStage = LivenessStage.LOOK_STRAIGHT,
                            message = "Ảnh hơi mờ, vui lòng giữ yên mặt nhìn thẳng...",
                            isWarning = false,
                            isError = false,
                        )
                    }
                } else {
                    holdFeedbackUntilMs = SystemClock.elapsedRealtime() + 2_500L
                    _ui.update {
                        it.copy(
                            headline = "Chưa chụp rõ khuôn mặt",
                            message = "Vui lòng đứng đủ sáng, nhìn thẳng vào camera và thử lại.",
                            punchSuccessActive = false,
                            isWarning = false,
                            isError = true,
                            hapticErrorNonce = it.hapticErrorNonce + 1,
                        )
                    }
                }
                busyProcessing = false
                return@launch
            }

            // P0.1: Enforce branch geofence early before matching/uploading.
            val loc = locationTracker.location.value
            val branch = info.branch
            val allowedRadius = branch?.allowedRadiusMeters
            if (branch != null &&
                branch.enforceGeofence &&
                branch.latitude != null &&
                branch.longitude != null &&
                allowedRadius != null &&
                allowedRadius > 0
            ) {
                when (
                    val eval = evaluateGeofence(
                        snapshot = loc,
                        branchLat = branch.latitude,
                        branchLon = branch.longitude,
                        allowedRadiusMeters = allowedRadius,
                        enforceGeofence = true,
                    )
                ) {
                    is GeofenceEvaluation.Locating -> {
                        locationTracker.requestSingleRefresh()
                        liveness.reset()
                        holdFeedbackUntilMs = SystemClock.elapsedRealtime() + 3_000L
                        _ui.update {
                            it.copy(
                                livenessStage = LivenessStage.WAITING_FOR_FACE,
                                lastReceipt = null,
                                recentSuccessBanner = null,
                                punchSuccessActive = false,
                                headline = "Chưa có tín hiệu định vị",
                                message = "Chưa xác định được vị trí. Vui lòng bật Định vị (GPS) trên điện thoại.",
                                isWarning = true,
                                isError = false,
                                hapticErrorNonce = it.hapticErrorNonce + 1,
                            )
                        }
                        busyProcessing = false
                        return@launch
                    }

                    is GeofenceEvaluation.Outside -> {
                        liveness.reset()
                        holdFeedbackUntilMs = SystemClock.elapsedRealtime() + 3_500L
                        _ui.update {
                            it.copy(
                                livenessStage = LivenessStage.WAITING_FOR_FACE,
                                lastReceipt = null,
                                recentSuccessBanner = null,
                                punchSuccessActive = false,
                                headline = "Ngoài khu vực chi nhánh",
                                message = "Bạn đang cách ${branch.name} khoảng ${eval.distanceMeters.roundToInt()} m (cho phép tối đa $allowedRadius m).",
                                isWarning = false,
                                isError = true,
                                hapticErrorNonce = it.hapticErrorNonce + 1,
                            )
                        }
                        busyProcessing = false
                        return@launch
                    }

                    else -> Unit
                }
            }

            val faceData = extracted.getOrThrow()
            when (val match = FaceMath.matchRoster(faceData.embedding, roster, info.minScore)) {
                is MatchOutcome.Ambiguous -> {
                    // P1.6: Stop retry immediately and warn about two overlapping profiles.
                    liveness.reset()
                    holdFeedbackUntilMs = SystemClock.elapsedRealtime() + 4_000L
                    _ui.update {
                        it.copy(
                            livenessStage = LivenessStage.WAITING_FOR_FACE,
                            lastReceipt = null,
                            recentSuccessBanner = null,
                            punchSuccessActive = false,
                            headline = "Trùng khuôn mặt 2 hồ sơ",
                            message = "Khuôn mặt trùng giữa ${match.first.person.fullName} và ${match.second.person.fullName}. Vui lòng xóa/đăng ký lại để tách riêng.",
                            isWarning = true,
                            isError = false,
                            hapticErrorNonce = it.hapticErrorNonce + 1,
                        )
                    }
                    busyProcessing = false
                }

                is MatchOutcome.Uncertain -> {
                    val canRetry = if (roster.isEmpty()) {
                        liveness.reset()
                        false
                    } else {
                        liveness.markCaptureAttemptFailed(SystemClock.elapsedRealtime())
                    }
                    if (canRetry) {
                        _ui.update {
                            it.copy(
                                livenessStage = LivenessStage.LOOK_STRAIGHT,
                                message = "Giữ yên khuôn mặt nhìn thẳng vào camera...",
                                isWarning = false,
                                isError = false,
                            )
                        }
                    } else {
                        holdFeedbackUntilMs = SystemClock.elapsedRealtime() + 2_500L
                        _ui.update {
                            it.copy(
                                headline = "Chưa nhận diện được",
                                message = if (roster.isEmpty()) {
                                    "Chưa có khuôn mặt nhân viên nào trong hệ thống."
                                } else {
                                    "Vui lòng đứng đủ sáng, nhìn thẳng vào camera và thử lại."
                                },
                                lastReceipt = null,
                                recentSuccessBanner = null,
                                punchSuccessActive = false,
                                isWarning = false,
                                isError = true,
                                hapticErrorNonce = it.hapticErrorNonce + 1,
                            )
                        }
                    }
                    busyProcessing = false
                }

                is MatchOutcome.Matched -> {
                    val person = match.candidate.person
                    val score = match.candidate.score
                    val salutation = when (person.gender) {
                        "female" -> "chị"
                        "male" -> "anh"
                        else -> "anh/chị"
                    }
                    // P0.3: Generate stable event_uuid BEFORE API call for exact backend deduplication.
                    val eventUuid = UUID.randomUUID().toString()
                    runCatching {
                        api.submitAttendance(
                            baseUrl = store.getServerUrl(),
                            token = store.getDeviceToken(),
                            employeeId = person.id,
                            score = score,
                            evidenceJpeg = faceData.evidenceJpeg,
                            modelId = info.modelId,
                            modelVersion = info.modelVersion,
                            capturedAt = capturedAt,
                            eventUuid = eventUuid,
                            latitude = loc?.latitude,
                            longitude = loc?.longitude,
                            gpsAccuracyMeters = loc?.accuracyMeters,
                            offline = false,
                        )
                    }.onSuccess { receipt ->
                        val nowMs = SystemClock.elapsedRealtime()
                        liveness.markPunchCompleted(nowMs)
                        holdFeedbackUntilMs = 0L
                        val formattedFull = formatVnTime(receipt.recordedAt)
                        val formattedShort = formatVnShortTime(receipt.recordedAt)
                        val accepted = receipt.reviewState == "accepted"
                        val headlineText = if (accepted) {
                            if (receipt.direction == "both") "Chấm công thành công"
                            else "Chấm công thành công (${directionLabel(receipt.direction)})"
                        } else {
                            "Đã ghi nhận — chờ xác nhận"
                        }
                        // P1.5: Play chime + Vietnamese voice greeting + haptic + 4s green pill & card.
                        feedback.playSuccess(receipt.employeeName, store.voiceGreetingEnabled)
                        _ui.update {
                            it.copy(
                                livenessStage = LivenessStage.COOLDOWN_WAIT_LEAVE,
                                lastReceipt = receipt,
                                recentSuccessBanner = SuccessBanner(
                                    name = receipt.employeeName,
                                    timeFormatted = formattedShort,
                                    isAccepted = accepted,
                                    isOffline = false,
                                ),
                                punchSuccessActive = accepted,
                                headline = headlineText,
                                message = "Xin chào $salutation ${receipt.employeeName}! Đã chấm công lúc $formattedFull.",
                                isWarning = !accepted,
                                isError = false,
                                hapticSuccessNonce = it.hapticSuccessNonce + 1,
                            )
                        }
                        scheduleSuccessBannerClear()
                        scheduleAutoResetAfterPunch()
                        flushOfflineQueue()
                    }.onFailure { err ->
                        val nowMs = SystemClock.elapsedRealtime()
                        if (isOfflineNetworkError(err)) {
                            // P0.3: Persist punch offline with fixed eventUuid for automatic sync later.
                            val record = QueuedAttendanceRecord(
                                eventUuid = eventUuid,
                                employeeId = person.id,
                                employeeName = person.fullName,
                                direction = info.direction,
                                matchScore = score,
                                capturedAtIso = capturedAt.toString(),
                                latitude = loc?.latitude,
                                longitude = loc?.longitude,
                                gpsAccuracyMeters = loc?.accuracyMeters,
                                photoFileName = "$eventUuid.jpg",
                            )
                            withContext(Dispatchers.IO) {
                                offlineQueueStore.enqueue(record, faceData.evidenceJpeg)
                            }
                            val formattedShort = formatVnShortTime(capturedAt.toString())
                            liveness.markPunchCompleted(nowMs)
                            holdFeedbackUntilMs = 0L
                            feedback.playSuccess(person.fullName, store.voiceGreetingEnabled)
                            _ui.update {
                                it.copy(
                                    livenessStage = LivenessStage.COOLDOWN_WAIT_LEAVE,
                                    lastReceipt = null,
                                    recentSuccessBanner = SuccessBanner(
                                        name = person.fullName,
                                        timeFormatted = formattedShort,
                                        isAccepted = true,
                                        isOffline = true,
                                    ),
                                    punchSuccessActive = true,
                                    headline = "Đã lưu tạm (mất mạng)",
                                    message = "Đã lưu tạm (mất mạng) · Xin chào anh/chị ${person.fullName}, máy sẽ tự gửi khi có mạng.",
                                    isWarning = false,
                                    isError = false,
                                    hapticSuccessNonce = it.hapticSuccessNonce + 1,
                                )
                            }
                            scheduleSuccessBannerClear()
                            scheduleAutoResetAfterPunch()
                        } else {
                            val isCooldown = (err as? ApiException)?.statusCode == 409
                            if (isCooldown) {
                                liveness.markPunchCompleted(nowMs)
                                scheduleAutoResetAfterPunch()
                            } else {
                                liveness.reset()
                            }
                            holdFeedbackUntilMs = nowMs + 2_500L
                            _ui.update {
                                it.copy(
                                    lastReceipt = null,
                                    recentSuccessBanner = null,
                                    punchSuccessActive = false,
                                    headline = if (isCooldown) "Bạn vừa chấm công rồi" else "Chưa gửi được chấm công",
                                    message = if (isCooldown) {
                                        "Hệ thống đã ghi nhận lượt chấm công trước đó của $salutation ${person.fullName}."
                                    } else {
                                        friendlyError(err, "Mạng đang không ổn định, vui lòng thử lại sau vài giây.")
                                    },
                                    isWarning = isCooldown,
                                    isError = !isCooldown,
                                    hapticErrorNonce = it.hapticErrorNonce + 1,
                                )
                            }
                        }
                    }
                    busyProcessing = false
                }
            }
        }
    }

    private fun scheduleSuccessBannerClear() {
        successBannerJob?.cancel()
        successBannerJob = viewModelScope.launch {
            delay(4_000L)
            _ui.update { it.copy(recentSuccessBanner = null) }
        }
    }

    private fun scheduleAutoResetAfterPunch() {
        autoResetJob?.cancel()
        autoResetJob = viewModelScope.launch {
            delay(4_000L)
            if (_ui.value.mode == AppMode.KIOSK && !busyProcessing) {
                liveness.reset()
                holdFeedbackUntilMs = 0L
                _ui.update { prev ->
                    prev.copy(
                        livenessStage = LivenessStage.WAITING_FOR_FACE,
                        lastReceipt = null,
                        recentSuccessBanner = null,
                        punchSuccessActive = false,
                        headline = defaultKioskHeadline(),
                        message = "Sẵn sàng lượt tiếp theo. Đưa khuôn mặt vào khung.",
                        isWarning = false,
                        isError = false,
                    )
                }
            }
        }
    }

    private fun friendlyError(err: Throwable, fallback: String): String {
        val raw = err.message?.trim().orEmpty()
        if (raw.isEmpty()) return fallback
        val cleaned = raw.replace(Regex("^HTTP\\s+\\d+\\s*:\\s*", RegexOption.IGNORE_CASE), "").trim()
        val looksTechnical = cleaned.contains("Exception", ignoreCase = true) ||
            cleaned.contains("Unable to resolve host", ignoreCase = true) ||
            cleaned.contains("Failed to connect", ignoreCase = true) ||
            cleaned.contains("timeout", ignoreCase = true) ||
            cleaned.contains("SSL", ignoreCase = true) ||
            cleaned.contains("CLEARTEXT", ignoreCase = true)
        return if (cleaned.isEmpty() || looksTechnical) fallback else cleaned
    }

    override fun onCleared() {
        super.onCleared()
        autoResetJob?.cancel()
        successBannerJob?.cancel()
        pendingPollJob?.cancel()
        locationTracker.stopUpdates()
        feedback.shutdown()
        engine?.close()
    }

    companion object {
        private val VN_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        private val VN_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss 'ngày' dd/MM/yyyy", Locale("vi", "VN"))
        private val VN_SHORT_TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss", Locale("vi", "VN"))

        private fun sortEmployeesForEnrollment(list: List<EmployeeOption>): List<EmployeeOption> =
            list.sortedWith(compareBy<EmployeeOption> { it.hasFace }.thenBy { it.code })

        fun formatVnTime(isoUtc: String): String =
            runCatching { Instant.parse(isoUtc).atZone(VN_ZONE).format(VN_FORMATTER) }.getOrDefault(isoUtc)

        fun formatVnShortTime(isoUtc: String): String =
            runCatching { Instant.parse(isoUtc).atZone(VN_ZONE).format(VN_SHORT_TIME_FORMATTER) }
                .getOrDefault(Instant.now().atZone(VN_ZONE).format(VN_SHORT_TIME_FORMATTER))

        fun directionLabel(direction: String): String = when (direction) {
            "both" -> "Vào / Ra"
            "in" -> "Cổng vào"
            "out" -> "Cổng ra"
            else -> direction
        }
    }
}
