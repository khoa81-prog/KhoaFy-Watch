# KhoaFy Watch v1.0.0 (Huawei Watch 3 Pro HarmonyOS & Wear OS)

Ứng dụng nghe nhạc độc lập siêu nhẹ kết nối trực tiếp máy chủ Mirasonic / Navidrome, thiết kế không phụ thuộc Google Play Services (Zero-GMS) để chạy mượt trên cả **Huawei Watch 3 Pro (HarmonyOS)** lẫn **Wear OS**.

## Tính năng chính
- **Đăng nhập nhanh không cần gõ phím trên đồng hồ**:
  - **Quét mã QR / Mở trình duyệt điện thoại qua Wi-Fi nội bộ:** Đồng hồ tự mở máy chủ ghép nối cục bộ (`http://192.168.x.x:8765`) kèm mã QR + mã PIN 4 số. Chỉ cần quét QR trên điện thoại, nhập thông tin server rồi bấm **Gửi sang Đồng hồ**.
  - **Hỗ trợ đăng nhập qua ADB / Bugjaeger:** `adb shell am start -n com.khoa.khoafywatch/.MainActivity --es url "https://..." --es user "admin" --es pass "..."`
  - Có sẵn chế độ nhập tay dự phòng khi không kết nối Wi-Fi.
- **Giao diện màn hình tròn AMOLED đen tuyệt đối + Núm xoay Crown:**
  - Vòng cung tiến trình chạy dọc viền màn hình tròn, xoay núm Crown để cuộn danh sách hoặc tăng/giảm âm lượng trực tiếp khi đang phát.
- **Phát nền + Tai nghe Bluetooth + Tải nhạc Offline:**
  - Chạy `MediaSessionService` nền để nghe nhạc khi tắt màn hình và điều khiển từ tai nghe Bluetooth.
  - Tải trước từng bài hoặc cả playlist ở mức 128/192/256/320 kbps (mặc định 256 kbps) để nghe độc lập khi ra ngoài không cần điện thoại.
