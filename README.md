# KhoaFy Watch v1.0.4 (Huawei AppGallery Release Edition)

Bản phát hành sạch dành riêng để nộp lên **Huawei AppGallery** (giữ nguyên toàn bộ tính năng của v1.0.3):
- **Đã gỡ bỏ hoàn toàn trình tự cập nhật GitHub (`WatchUpdater`, quyền `REQUEST_INSTALL_PACKAGES` và `FileProvider`)** để tuân thủ chính sách duyệt ứng dụng của Huawei AppGallery.
- **Build chuẩn Signed Release APK (`isDebuggable = false`, chữ ký V1 + V2)** tự động qua GitHub Actions (`KhoaFy-Watch-v1.0.4-AppGallery.apk`).
- Giữ nguyên đầy đủ tính năng: thanh Tìm kiếm trên cùng + nút Micro 1 chạm, nhãn chất lượng âm thanh đang phát, biểu tượng bo tròn 512×512 (`ic_launcher_watch.png`), đăng nhập nhanh bằng QR qua Wi-Fi nội bộ và hỗ trợ núm xoay Crown.
- Tích hợp sẵn tệp `PRIVACY_POLICY.md` để điền trực tiếp link Chính sách quyền riêng tư khi nộp lên AppGallery Connect.
