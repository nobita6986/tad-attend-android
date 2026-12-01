package vn.tad.attend

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.tad.attend.data.ApiException
import vn.tad.attend.data.AttendanceApiClient
import vn.tad.attend.data.isOfflineNetworkError
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class AttendanceApiClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun rejectsCleartextHttpInProductionMode() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = false)
        var threw = false
        try {
            client.getDeviceInfo("http://example.com", "token-123")
        } catch (e: ApiException) {
            threw = true
            assertTrue(e.message!!.contains("https://", ignoreCase = true))
        }
        assertTrue(threw)
    }

    @Test
    fun fetchesDeviceInfoAndSubmitsAndroidAttendanceMultipart() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"device_id":"d-1","name":"Cổng Android","direction":"both","server_time":"2026-11-19T10:00:00Z","model_id":"sface","model_version":"2021dec","embedding_dimensions":128,"min_score":0.42}""",
                ),
        )
        val info = client.getDeviceInfo(baseUrl, "secret-token")
        assertEquals("sface", info.modelId)
        assertEquals("both", info.direction)
        assertEquals(128, info.embeddingDimensions)
        val deviceReq = server.takeRequest()
        assertEquals("Bearer secret-token", deviceReq.getHeader("Authorization"))
        assertEquals("/api/v1/device", deviceReq.path)

        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """{"event_uuid":"u-1","employee_name":"Nguyễn Văn A","direction":"in","recorded_at":"2026-11-19T10:00:05Z","review_state":"accepted","duplicate":false}""",
                ),
        )
        val receipt = client.submitAttendance(
            baseUrl = baseUrl,
            token = "secret-token",
            employeeId = 7,
            score = 0.72,
            evidenceJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()),
            modelId = "sface",
            modelVersion = "2021dec",
            eventUuid = "u-1",
        )
        assertEquals("accepted", receipt.reviewState)
        val punchReq = server.takeRequest()
        val bodyText = punchReq.body.readUtf8()
        assertTrue(Regex("""name="liveness_method"\r\n(?:[^\r\n]+\r\n)*\r\nmlkit_head_turn""").containsMatchIn(bodyText))
        assertTrue(Regex("""name="model_id"\r\n(?:[^\r\n]+\r\n)*\r\nsface""").containsMatchIn(bodyText))
        assertTrue(bodyText.contains("filename=\"evidence.jpg\""))
    }

    @Test
    fun fetchesEnrollmentOptionsAndDirectEnrollsNewEmployee() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"shifts":[{"id":1,"code":"HC","name":"Hành chính","starts_at":"08:00:00","ends_at":"17:30:00"}],"employees":[{"id":5,"code":"NV005","full_name":"Trần B","department":"IT","shift_id":1,"has_face":false}]}""",
                ),
        )
        val options = client.getEnrollmentOptions(baseUrl, "tok")
        assertEquals(1, options.shifts.size)
        assertEquals("NV005", options.employees.first().code)
        assertEquals("/api/v1/enrollment-options", server.takeRequest().path)

        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody("""{"employee_id":9,"code":"NV009","full_name":"Lê C","enrolled_at":"2026-11-20T01:45:00Z"}"""),
        )
        val created = client.createAndEnrollEmployee(
            baseUrl = baseUrl,
            token = "tok",
            code = "nv009",
            fullName = "Lê C",
            gender = "male",
            department = "Kho",
            shiftId = 1,
            modelId = "sface",
            modelVersion = "2021dec",
            embedding = DoubleArray(128) { if (it == 0) 1.0 else 0.0 },
        )
        assertEquals(9, created.employeeId)
        assertEquals("NV009", created.code)
        val createReq = server.takeRequest()
        assertEquals("/api/v1/employees/enroll", createReq.path)
        val jsonBody = createReq.body.readUtf8()
        assertTrue(jsonBody.contains("\"mode\":\"create\""))
        assertTrue(jsonBody.contains("\"code\":\"NV009\""))
        assertTrue(jsonBody.contains("\"consent_confirmed\":true"))
    }

    @Test
    fun activatesDeviceByFixedHardwareId() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        val formatted = vn.tad.attend.security.DeviceIdentity.formatHardwareId("a1b2c3d4e5f67890")
        assertEquals("AND-A1B2-C3D4-E5F6-7890", formatted)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"token":"new-tok-64","device_id":"d-2","name":"TB2","direction":"both","hardware_id":"AND-A1B2-C3D4-E5F6-7890"}""",
                ),
        )
        val act = client.activateByHardwareId(baseUrl, formatted)
        assertEquals("new-tok-64", act.token)
        assertEquals("TB2", act.name)
        val req = server.takeRequest()
        assertEquals("/api/v1/devices/activate", req.path)
        assertTrue(req.body.readUtf8().contains("AND-A1B2-C3D4-E5F6-7890"))
    }

    @Test
    fun registersDeviceAndParsesPendingRejectedStatus() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(202)
                .setBody(
                    """{"status":"pending","device_id":"d-3","name":"Cổng chính","hardware_id":"AND-1111-2222-3333-4444","message":"Đang chờ duyệt"}""",
                ),
        )
        val reg = client.registerByHardwareId(
            baseUrl = baseUrl,
            hardwareId = "and-1111-2222-3333-4444",
            name = "Cổng chính",
            deviceModel = "Xiaomi 23049PCD8G (Android 14)",
        )
        assertEquals("pending", reg.status)
        assertEquals("d-3", reg.deviceId)
        val regReq = server.takeRequest()
        assertEquals("/api/v1/devices/register", regReq.path)
        val regBody = regReq.body.readUtf8()
        assertTrue(regBody.contains("AND-1111-2222-3333-4444"))
        assertTrue(regBody.contains("Xiaomi 23049PCD8G"))

        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"status":"rejected","message":"Bị từ chối"}"""),
        )
        var caught: vn.tad.attend.data.ApiException? = null
        try {
            client.activateByHardwareId(baseUrl, "AND-1111-2222-3333-4444")
        } catch (e: vn.tad.attend.data.ApiException) {
            caught = e
        }
        assertEquals(403, caught?.statusCode)
        assertEquals("rejected", caught?.errorStatus)
        assertEquals("Bị từ chối", caught?.message)
        assertTrue(!(caught?.message.orEmpty().contains("HTTP", ignoreCase = true)))
    }

    @Test
    fun parsesDeviceInfoBranchAndGeofenceFlags() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "device_id": "d-10",
                      "name": "Cổng Nhà máy",
                      "direction": "both",
                      "server_time": "2026-12-01T08:00:00Z",
                      "model_id": "sface",
                      "model_version": "2021dec",
                      "embedding_dimensions": 128,
                      "min_score": 0.42,
                      "branch": {
                        "id": 3,
                        "code": "CN-BD",
                        "name": "Chi nhánh Bình Dương",
                        "region": "Miền Nam",
                        "active": true,
                        "latitude": 10.9804604,
                        "longitude": 106.6518918,
                        "allowed_radius_meters": 150,
                        "enforce_geofence": true
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val info = client.getDeviceInfo(baseUrl, "tok-branch")
        val branch = info.branch
        assertNotNull(branch)
        assertEquals(3, branch!!.id)
        assertEquals("CN-BD", branch.code)
        assertEquals("Chi nhánh Bình Dương", branch.name)
        assertEquals("Miền Nam", branch.region)
        assertTrue(branch.active)
        assertEquals(10.9804604, branch.latitude!!, 1e-7)
        assertEquals(106.6518918, branch.longitude!!, 1e-7)
        assertEquals(150, branch.allowedRadiusMeters)
        assertTrue(branch.enforceGeofence)
        assertTrue(branch.hasCoordinates)
        assertTrue(branch.hasEnforcedGeofence)
    }

    @Test
    fun registersDeviceWithGpsAndParsesNearestBranch() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(202)
                .setBody(
                    """
                    {
                      "status": "pending",
                      "device_id": "d-20",
                      "name": "Máy cổng A",
                      "hardware_id": "AND-AAAA-BBBB-CCCC-DDDD",
                      "message": "Đang chờ duyệt",
                      "nearest_branch": {
                        "id": 5,
                        "code": "CN-DN",
                        "name": "Trại Đồng Nai"
                      },
                      "nearest_distance_meters": 42.5
                    }
                    """.trimIndent(),
                ),
        )

        val res = client.registerByHardwareId(
            baseUrl = baseUrl,
            hardwareId = "and-aaaa-bbbb-cccc-dddd",
            name = "Máy cổng A",
            deviceModel = "Samsung SM-A556E",
            latitude = 10.9574123,
            longitude = 106.8426891,
            gpsAccuracyMeters = 8.4,
        )

        assertEquals("pending", res.status)
        assertNotNull(res.nearestBranch)
        assertEquals(5, res.nearestBranch!!.id)
        assertEquals("CN-DN", res.nearestBranch!!.code)
        assertEquals("Trại Đồng Nai", res.nearestBranch!!.name)
        assertEquals(42.5, res.nearestDistanceMeters!!, 1e-6)

        val req = server.takeRequest()
        assertEquals("/api/v1/devices/register", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"hardware_id\":\"AND-AAAA-BBBB-CCCC-DDDD\""))
        assertTrue(body.contains("\"latitude\":10.9574123"))
        assertTrue(body.contains("\"longitude\":106.8426891"))
        assertTrue(body.contains("\"gps_accuracy_meters\":8.4"))
    }

    @Test
    fun submitsAttendanceWithGpsAndOfflineFlagInMultipart() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody(
                    """{"event_uuid":"evt-gps-1","employee_name":"Lê Văn C","direction":"in","recorded_at":"2026-12-01T08:05:00Z","review_state":"accepted","duplicate":false}""",
                ),
        )

        val receipt = client.submitAttendance(
            baseUrl = baseUrl,
            token = "tok-gps",
            employeeId = 42,
            score = 0.812345,
            evidenceJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()),
            modelId = "sface",
            modelVersion = "2021dec",
            eventUuid = "evt-gps-1",
            latitude = 10.7768891,
            longitude = 106.7008062,
            gpsAccuracyMeters = 12.345,
            offline = true,
        )

        assertEquals("evt-gps-1", receipt.eventUuid)
        assertEquals("accepted", receipt.reviewState)

        val req = server.takeRequest()
        assertEquals("/api/v1/attendance", req.path)
        val bodyText = req.body.readUtf8()
        assertTrue(Regex("""name="offline"\r\n(?:[^\r\n]+\r\n)*\r\n1""").containsMatchIn(bodyText))
        assertTrue(Regex("""name="latitude"\r\n(?:[^\r\n]+\r\n)*\r\n10\.7768891""").containsMatchIn(bodyText))
        assertTrue(Regex("""name="longitude"\r\n(?:[^\r\n]+\r\n)*\r\n106\.7008062""").containsMatchIn(bodyText))
        assertTrue(Regex("""name="gps_accuracy_meters"\r\n(?:[^\r\n]+\r\n)*\r\n12\.35""").containsMatchIn(bodyText))
    }

    @Test
    fun parsesNextEmployeeCodeFromEnrollmentOptions() = runTest {
        val client = AttendanceApiClient(allowCleartextForTest = true)
        val baseUrl = server.url("/").toString().trimEnd('/')

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"shifts":[],"employees":[],"next_employee_code":"NV0128"}""",
                ),
        )

        val options = client.getEnrollmentOptions(baseUrl, "tok-enroll")
        assertEquals("NV0128", options.nextEmployeeCode)
        assertNull(options.employees.firstOrNull())
    }

    @Test
    fun classifiesOfflineNetworkErrorsAccurately() {
        assertTrue(isOfflineNetworkError(UnknownHostException("chamcong.tananhduong.com.vn")))
        assertTrue(isOfflineNetworkError(ConnectException("Connection refused")))
        assertTrue(isOfflineNetworkError(SocketTimeoutException("timeout")))
        assertTrue(isOfflineNetworkError(NoRouteToHostException("no route")))
        assertTrue(isOfflineNetworkError(IOException("unexpected EOF")))
        assertTrue(
            AttendanceApiClient.isOfflineNetworkError(
                ApiException(null, "Không có mạng", isNetworkError = true, cause = UnknownHostException()),
            ),
        )
        assertTrue(isOfflineNetworkError(RuntimeException("wrapped", SocketTimeoutException("slow"))))

        assertFalse(isOfflineNetworkError(ApiException(400, "Bad request")))
        assertFalse(isOfflineNetworkError(ApiException(403, "Outside geofence")))
        assertFalse(isOfflineNetworkError(ApiException(422, "Validation error")))
        assertFalse(isOfflineNetworkError(ApiException(500, "Server error")))
        assertFalse(isOfflineNetworkError(SSLHandshakeException("cert mismatch")))
        assertFalse(
            isOfflineNetworkError(
                ApiException(null, "SSL error", isNetworkError = false, cause = SSLHandshakeException("bad cert")),
            ),
        )
        assertFalse(isOfflineNetworkError(ApiException(null, "Missing token", isNetworkError = false)))
        assertFalse(isOfflineNetworkError(IllegalStateException("local bug")))
    }
}
