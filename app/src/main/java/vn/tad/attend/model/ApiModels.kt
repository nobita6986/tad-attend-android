package vn.tad.attend.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BranchInfo(
    val id: Int,
    val code: String,
    val name: String,
    val region: String = "",
    val active: Boolean = true,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("allowed_radius_meters") val allowedRadiusMeters: Int? = null,
    @SerialName("enforce_geofence") val enforceGeofence: Boolean = false,
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val hasEnforcedGeofence: Boolean
        get() = enforceGeofence && hasCoordinates && (allowedRadiusMeters ?: 0) > 0
}

@Serializable
data class DeviceInfo(
    @SerialName("device_id") val deviceId: String,
    val name: String,
    val direction: String,
    @SerialName("hardware_id") val hardwareId: String? = null,
    @SerialName("server_time") val serverTime: String,
    @SerialName("model_id") val modelId: String,
    @SerialName("model_version") val modelVersion: String,
    @SerialName("embedding_dimensions") val embeddingDimensions: Int = 128,
    @SerialName("min_score") val minScore: Double,
    val branch: BranchInfo? = null,
)

@Serializable
data class DeviceRegisterPayload(
    @SerialName("hardware_id") val hardwareId: String,
    val name: String? = null,
    @SerialName("device_model") val deviceModel: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("gps_accuracy_meters") val gpsAccuracyMeters: Double? = null,
)

@Serializable
data class NearestBranchSummary(
    val id: Int,
    val code: String,
    val name: String,
)

@Serializable
data class DeviceActivationResponse(
    val status: String = "approved",
    val token: String,
    @SerialName("device_id") val deviceId: String,
    val name: String,
    val direction: String,
    @SerialName("hardware_id") val hardwareId: String? = null,
)

@Serializable
data class DeviceRegistrationResponse(
    val status: String,
    val message: String? = null,
    val token: String? = null,
    @SerialName("device_id") val deviceId: String? = null,
    val name: String? = null,
    val direction: String? = null,
    @SerialName("hardware_id") val hardwareId: String? = null,
    @SerialName("nearest_branch") val nearestBranch: NearestBranchSummary? = null,
    @SerialName("nearest_distance_meters") val nearestDistanceMeters: Double? = null,
)

@Serializable
data class EnrolledPerson(
    val id: Int,
    val code: String,
    @SerialName("full_name") val fullName: String,
    val gender: String? = null,
    val template: List<Double>,
)

@Serializable
data class RosterResponse(
    val employees: List<EnrolledPerson> = emptyList(),
)

@Serializable
data class ShiftOption(
    val id: Int,
    val code: String,
    val name: String,
    @SerialName("starts_at") val startsAt: String,
    @SerialName("ends_at") val endsAt: String,
)

@Serializable
data class EmployeeOption(
    val id: Int,
    val code: String,
    @SerialName("full_name") val fullName: String,
    val department: String? = null,
    @SerialName("shift_id") val shiftId: Int? = null,
    @SerialName("has_face") val hasFace: Boolean = false,
)

@Serializable
data class EnrollmentOptionsResponse(
    val shifts: List<ShiftOption> = emptyList(),
    val employees: List<EmployeeOption> = emptyList(),
    @SerialName("next_employee_code") val nextEmployeeCode: String = "",
)

@Serializable
data class EnrollmentResponse(
    @SerialName("employee_id") val employeeId: Int,
    @SerialName("enrolled_at") val enrolledAt: String,
)

@Serializable
data class DirectEnrollResponse(
    @SerialName("employee_id") val employeeId: Int,
    val code: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("enrolled_at") val enrolledAt: String,
)

@Serializable
data class AttendanceReceipt(
    @SerialName("event_uuid") val eventUuid: String,
    @SerialName("employee_name") val employeeName: String,
    val direction: String,
    @SerialName("recorded_at") val recordedAt: String,
    @SerialName("review_state") val reviewState: String,
    val duplicate: Boolean = false,
)

@Serializable
data class ApiErrorBody(
    val status: String? = null,
    val message: String? = null,
)
