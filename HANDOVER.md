# Tài liệu bàn giao cho T1-Android (`tad-attend-android`)

> **Ngày bàn giao**: 01/12/2026  
> **Repository**: `https://github.com/nobita6986/tad-attend-android` (tách độc lập từ monorepo `nobita6986/tad-attend`, bản hiện tại `V1.0.7.21112026` · `versionCode 8`)  
> **Backend Production**: `https://chamcong.tananhduong.com.vn` (đã mở sẵn toàn bộ API GPS, Geofencing, Registration GPS & Multi-branch — **KHÔNG cần sửa backend**)  
> **Tham chiếu bản iOS đã hoàn chỉnh**: `https://github.com/nobita6986/tad-attend-ios`

---

## 1. Vai trò & Phạm vi của T1-Android

- **Phụ trách duy nhất**: Ứng dụng Android native **TAD Attend** (`Kotlin`, `Jetpack Compose`, `CameraX`, `ML Kit`, `ONNX Runtime Android`).
- **Không tự ý sửa Backend / Database / VPS / iOS**: Mọi API cần thiết đã có sẵn trên production `https://chamcong.tananhduong.com.vn`. Nếu cần thay đổi API, đề xuất qua T0/Owner.
- **Quy tắc đặt phiên bản & PR / UAT**:
  - Format `versionName`: `1.0.<N>.<DDMMYYYY>` (VD: `1.0.8.01122026`), luôn tăng `versionCode` trong `app/build.gradle.kts`.
  - Làm trên nhánh tính năng, viết đầy đủ unit test trong `app/src/test/java/vn/tad/attend/`, push nhánh và mở PR (`gh pr create`) để **Android CI** (`testDebugUnitTest`, `lintDebug`, `assembleDebug`) chạy xanh 100%.
  - Tải APK bằng `.\scripts\download-apk.ps1 -Branch <branch>` gửi Owner UAT.
  - **Giữ PR ở trạng thái `OPEN`** — **TUYỆT ĐỐI KHÔNG tự ý merge** trước khi Owner hoàn tất UAT và ra lệnh merge.

---

## 2. Những tính năng Android ĐÃ CÓ (Giữ nguyên ổn định)

- **AI Face Recognition tương thích chéo 100% với iOS**:
  - `SFaceEngine.kt` + `FaceMath.kt`: 5-point Umeyama similarity alignment (`112×112` RGB `[0..255]` NCHW float32) chạy OpenCV Zoo `face_recognition_sface_2021dec.onnx` (SHA-256 `0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79`, tự tải bởi Gradle task `ensureSfaceModel`).
  - **KHÔNG đổi** preprocessing (`SFACE_TEMPLATE`, thứ tự RGB, chuẩn hóa L2) để đảm bảo nhân viên đăng ký trên Android chấm được trên iOS và ngược lại.
- **Liveness nhanh & mượt (`LivenessTracker.kt`)**: chớp mắt tự nhiên hoặc quay đầu ±9°, nhìn thẳng ±14°, smart retry 5 lần/3s, tự reset sau 4s.
- **Đăng ký khuôn mặt trực tiếp trên app** (`AttendanceViewModel.kt`): tạo nhân viên mới (kèm chọn giới tính, ca làm) hoặc chọn nhân viên đã có, thu 5 mẫu và gộp trung bình chuẩn hóa.
- **Tự đăng ký / tự kích hoạt theo Hardware ID** (`DeviceIdentity.kt`) & khóa PIN quản trị (`PinHash.kt` + `SecureStore.kt`).
- **Bộ icon thương hiệu TAD mới** (`mipmap-*` + adaptive icon nền trắng).

---

## 3. DANH SÁCH VIỆC CẦN LÀM ĐỂ ANDROID BẰNG TÍNH NĂNG BẢN iOS (Ưu tiên từ P0 → P2)

> Toàn bộ các hạng mục dưới đây **đã hoạt động trên Backend production và trên bản iOS (`tad-attend-ios`)**. T1-Android có thể tham khảo trực tiếp logic ở `tad-attend-ios` (`LocationService.swift`, `OfflineQueueStore.swift`, `APIClient.swift`, `RecognitionCoordinator.swift`, `ContentView.swift`).

### P0 — Bắt buộc (Tính năng nghiệp vụ cốt lõi)

#### 1. GPS Geofencing khi chấm công (chống mang máy về nhà chấm công)
- **Hiện trạng**: `AndroidManifest.xml` chưa có quyền vị trí; `DeviceInfo` chưa parse object `branch`; `submitAttendance()` chưa gửi tọa độ GPS.
- **Cần làm**:
  1. Thêm `ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION` vào `app/src/main/AndroidManifest.xml`, xin quyền runtime kèm hướng dẫn rõ nếu người dùng từ chối (có nút mở Cài đặt ứng dụng).
  2. Tạo `LocationTracker` (dùng `FusedLocationProviderClient` của Google Play Services hoặc `LocationManager` fallback) cập nhật `LocationSnapshot(latitude, longitude, accuracyMeters, capturedAt)` liên tục khi app mở, kèm hàm tính khoảng cách Haversine (`haversineMeters`).
  3. Cập nhật `ApiModels.kt`: bổ sung `BranchInfo` vào `DeviceInfo`:
     ```kotlin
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
     )
     ```
  4. Trong `AttendanceViewModel.extractAndPunch()`:
     - Nếu `branch.enforceGeofence == true` và `branch.latitude != null && branch.longitude != null && (branch.allowedRadiusMeters ?: 0) > 0`:
       - Nếu chưa có GPS → chặn sớm, báo *"Chưa xác định được vị trí. Vui lòng bật Định vị (GPS) trên điện thoại."*
       - Nếu khoảng cách Haversine > `allowedRadiusMeters` → chặn sớm, báo *"Bạn đang cách [Tên chi nhánh] khoảng X m (cho phép tối đa Y m)."*
     - Luôn gửi thêm 3 trường trong multipart `POST /api/v1/attendance` (khi có GPS):
       - `latitude` (định dạng `%.7f`)
       - `longitude` (định dạng `%.7f`)
       - `gps_accuracy_meters` (định dạng `%.2f`)
  5. Hiển thị pill trạng thái vị trí trên khung camera Kiosk:
     - Đúng phạm vi: `"[Tên chi nhánh] · Đúng vị trí"` (icon định vị xanh)
     - Ngoài phạm vi: `"Ngoài khu vực chi nhánh (X m)"` (icon đỏ)
     - Đang lấy GPS: `"[Tên chi nhánh] · Đang định vị..."`

#### 2. Bắt buộc GPS trụ sở chi nhánh khi đăng ký thiết bị lần đầu
- **Hiện trạng**: `DeviceRegisterPayload` chỉ gửi `hardware_id`, `name`, `device_model`.
- **Cần làm**:
  1. Cập nhật `DeviceRegisterPayload` thêm `latitude: Double?`, `longitude: Double?`, `gps_accuracy_meters: Double?`.
  2. Cập nhật `DeviceRegistrationResponse` thêm:
     ```kotlin
     @Serializable
     data class NearestBranchSummary(val id: Int, val code: String, val name: String)
     // Trong DeviceRegistrationResponse:
     @SerialName("nearest_branch") val nearestBranch: NearestBranchSummary? = null,
     @SerialName("nearest_distance_meters") val nearestDistanceMeters: Double? = null,
     ```
  3. Trên màn hình đăng ký thiết bị (lần đầu hoặc trong tab Cấu hình):
     - Thêm thẻ **Vị trí chi nhánh (Bắt buộc)** giải thích *"Đứng tại trụ sở chi nhánh khi đăng ký máy lần đầu"*, hiển thị trạng thái đã xác định vị trí + nút *Cập nhật* / *Mở Cài đặt bật Định vị*.
     - **Khóa nút "Gửi yêu cầu kích hoạt máy"** cho đến khi máy lấy được tọa độ GPS hợp lệ.
     - Sau khi gửi thành công (`status == "pending"`), nếu server trả `nearestBranch` & `nearestDistanceMeters` thì hiển thị rõ (*"Đã gửi yêu cầu (gần [Tên CN], cách X m). Chờ Quản lý duyệt..."*).

#### 3. Hàng đợi chấm công ngoại tuyến (`OfflineQueueStore`)
- **Hiện trạng**: Khi mất mạng Wi-Fi/4G, `submitAttendance()` báo lỗi và lượt chấm công bị mất.
- **Cần làm**:
  1. Khi `submitAttendance()` ném lỗi mất kết nối mạng (`UnknownHostException`, `ConnectException`, `SocketTimeoutException` — không phải HTTP 4xx), lưu tạm vào bộ nhớ nội bộ app (`filesDir/offline_queue/` gồm metadata JSON + file ảnh JPEG) với `event_uuid` cố định (tạo trước khi gọi API để backend deduplicate tuyệt đối).
  2. Hiển thị thông báo thân thiện: *"Đã lưu tạm (mất mạng) · Xin chào anh/chị [Tên], máy sẽ tự gửi khi có mạng."*
  3. Hiển thị badge số lượt đang chờ đồng bộ trên màn hình Kiosk (bấm vào để đẩy thủ công) và tự động `flushOfflineQueue()` với `offline = "1"` mỗi khi kết nối lại hoặc sau mỗi lượt chấm công online thành công.

---

### P1 — Quan trọng (Trải nghiệm lao động phổ thông & Độ chính xác vận hành)

#### 4. Đơn giản hóa ngôn ngữ & ẩn mã máy kỹ thuật cho lao động phổ thông
- **Hiện trạng**: `TadAttendApp.kt` dòng 247 (`${it.name} · ${direction} · ${rosterCount} NV`) và `AttendanceViewModel.kt` dòng 790 (`Chấm công · ${it.name}`) dễ lộ mã máy `AND-XXXX-...` và các thông số kỹ thuật; tab Cấu hình phơi `Hardware ID`, `Server URL`, `Bearer Token` ngay ở ngoài.
- **Cần làm**:
  1. Trên Header màn hình Chấm công: hiển thị **Logo TAD** (từ drawable) + tiêu đề `TAD Attend` + phụ đề chỉ hiện **Tên chi nhánh** (`ui.deviceInfo?.branch?.name ?: "Chấm công khuôn mặt"`), tuyệt đối không hiện mã máy `AND-...` hay số kỹ thuật.
  2. Tiêu đề mặc định thẻ trạng thái Kiosk: `"Sẵn sàng chấm công"` thay vì `"Chấm công · AND-..."`.
  3. Trong tab **Cấu hình**: gom *Mã máy cố định*, *Địa chỉ máy chủ*, *Mã kết nối dự phòng (Token)* vào mục đóng/mở gọn **"Cấu hình nâng cao (Dành cho kỹ thuật)"** (giống iOS `DisclosureGroup`).

#### 5. Âm thanh xác nhận, giọng chào tiếng Việt & Banner chúc mừng nổi bật
- **Hiện trạng**: Chấm công xong chỉ đổi chữ trong card trắng, dễ bị bỏ qua ở nhà xưởng / trang trại.
- **Cần làm**:
  1. Khi chấm công thành công: phát tiếng chuông xác nhận (`ToneGenerator` hoặc âm thanh ngắn) + **giọng đọc tiếng Việt (`android.speech.tts.TextToSpeech`, Locale `"vi", "VN"`)**: *"Xin chào anh/chị [Tên], chấm công thành công"* + rung Haptic nhẹ.
  2. Nổi bật thẻ trạng thái với nền xanh nhạt (`#087647` alpha 12%) + viền xanh + thêm **pill chúc mừng màu xanh** (`"✓ [Tên] · HH:mm:ss"`) nổi ở đáy khung camera trong 4 giây.

#### 6. Tách rõ cảnh báo "Trùng khuôn mặt 2 hồ sơ"
- **Hiện trạng**: `FaceMath.matchRoster()` trả về chung `MatchOutcome.Uncertain` cho cả 2 trường hợp (điểm thấp < `minScore` VÀ điểm cao nhưng 2 hồ sơ gần điểm nhau `margin < 0.08`).
- **Cần làm**:
  1. Thêm `MatchOutcome.Ambiguous(val first: MatchCandidate, val second: MatchCandidate)` trong `FaceMath.kt` khi `top.score >= minScore && margin < minMargin`.
  2. Khi gặp `Ambiguous`, dừng retry ngay và hiện cảnh báo rõ: **"Trùng khuôn mặt 2 hồ sơ"** — *"Khuôn mặt trùng giữa [Tên 1] và [Tên 2]. Vui lòng xóa/đăng ký lại để tách riêng."*

#### 7. Tự điền mã nhân viên từ server (`next_employee_code`)
- **Hiện trạng**: `EnrollmentOptionsResponse` chưa có field `next_employee_code`.
- **Cần làm**: Bổ sung `@SerialName("next_employee_code") val nextEmployeeCode: String = ""` vào `EnrollmentOptionsResponse` và tự điền sẵn vào ô mã nhân viên khi mở form *Tạo nhân viên mới*.

---

### P2 — Tinh chỉnh UI/UX (Tùy chọn sau P0 & P1)
- Nâng cấp màn hình khóa PIN quản trị (`AdminPinGateScreen`) sang bàn phím số 6 chấm trực quan (tương đồng `PINPadView` của iOS) kèm rung haptic.
- Bổ sung tùy chọn bật/tắt giọng đọc tiếng Việt trong *Cấu hình nâng cao*.
- Bổ sung unit tests cho Haversine geofencing, `MatchOutcome.Ambiguous`, `OfflineQueueStore`, và `DeviceRegisterPayload` có GPS.

---

## 4. Lưu ý về CI & Signing Keystore trên Repo mới

- Repo `nobita6986/tad-attend-android` hiện đang ở chế độ **`PUBLIC`** → **TUYỆT ĐỐI KHÔNG** commit keystore `.jks`, mật khẩu, token hay `.onnx` (Gradle `ensureSfaceModel` tự tải & cache trong CI).
- Nếu muốn giữ chữ ký APK cố định khi cài đè nâng cấp trên máy Android đã triển khai, Owner cần copy 4 GitHub Secrets từ repo cũ `nobita6986/tad-attend` sang repo mới `nobita6986/tad-attend-android`:
  - `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASS`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASS`.
