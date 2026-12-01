# TAD Attend — Android Client (Kotlin · Jetpack Compose · ML Kit · SFace ONNX)

Ứng dụng chấm công khuôn mặt on-device Android của **CTCP TMDV & XNK Tân Ánh Dương**, kết nối hệ thống backend `https://chamcong.tananhduong.com.vn`.

> **Tài liệu bàn giao & Danh sách tính năng cần bổ sung cho T1-Android**: xem chi tiết tại [HANDOVER.md](./HANDOVER.md).

## Trạng thái hiện tại (`V1.0.7.21112026` · `versionCode 8`)
- Đã có: CameraX + ML Kit Face Detection, căn chỉnh 5 điểm mốc Umeyama (`FaceMath.kt`), nhận diện on-device **SFace ONNX** (`SFaceEngine.kt`, tương thích 100% vector 128 chiều với iOS), liveness nhanh (chớp mắt hoặc quay đầu 9°, smart retry 5 lần/3s), đăng ký nhân viên & thu 5 mẫu trực tiếp, tự kích hoạt bằng Hardware ID, khóa PIN quản trị, bộ icon thương hiệu TAD mới.
- **Còn thiếu so với bản iOS (ưu tiên triển khai tiếp)**: GPS Geofencing khi chấm công, bắt buộc GPS trụ sở khi đăng ký thiết bị lần đầu, hàng đợi chấm công ngoại tuyến (`OfflineQueue`), auto-code `next_employee_code`, cảnh báo tách riêng khi trùng khuôn mặt 2 hồ sơ, âm thanh + giọng chào tiếng Việt, và đơn giản hóa UI/ngôn ngữ cho lao động phổ thông. Xem lộ trình chi tiết trong [HANDOVER.md](./HANDOVER.md).

## Build & Tải `.apk`
CI chạy tự động trên GitHub Actions (`.github/workflows/android-ci.yml`) — tự động tải & kiểm SHA-256 mô hình SFace ONNX (`0ba9fbfa...`):
```powershell
.\scripts\download-apk.ps1
```
