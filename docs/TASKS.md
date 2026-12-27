# Danh sách task

`[ ]` chưa làm, `[x]` xong. (Zf) = phải thử trên máy thật.

## M0. Nền móng
- [ ] T01 Project Compose "NikonRemote" (`com.example.nikonremote`, minSdk 24), git init. Xong khi: app mẫu chạy trên điện thoại.
- [ ] T02 Cài impeccable, chạy `/impeccable init`. Xong khi: PRODUCT.md giữ Platform = android.
- [ ] T03 Theme theo DESIGN.md (Color.kt, Theme.kt). Xong khi: có preview sáng và tối.

## M1. Kết nối
- [ ] T04 Interface `PtpTransport` và `AndroidUsbTransport` (tách từ NikonPtp.kt, nếu đã có).
- [ ] T05 `PtpSession`: đóng gói lệnh/phản hồi. Xong khi: unit test với transport giả đạt (gồm gói bị chia nhỏ và gói rỗng).
- [ ] T06 Đọc `DeviceInfo`. Xong khi: unit test đạt.
- [ ] T07 Quyền USB, cắm/rút cáp, trạng thái kết nối trong ViewModel.
- [ ] T08 Màn hình kết nối (`/impeccable shape` trước).
- [ ] T09 (Zf) Hiện đúng tên máy và firmware; rút cắm 5 lần không crash.

## M2. Chụp
- [ ] T10 Mở/đóng session, xử lý lỗi "đã mở".
- [ ] T11 (Zf) Chụp một tấm, chờ máy sẵn sàng.
- [ ] T12 Nút chụp và phản hồi trạng thái.

## M3. Live view
- [ ] T13 (Zf) Bật/tắt live view, lấy một khung và lưu để xem header.
- [ ] T14 Tách JPEG khỏi header. Unit test bằng khung đã lưu.
- [ ] T15 Vòng lặp khung hình bằng Flow, bỏ khung cũ khi vẽ không kịp.
- [ ] T16 (Zf) Hiển thị toàn màn hình, đo fps, chạy 10 phút không tràn bộ nhớ.

## M4. Điều khiển
- [ ] T17 Đọc ISO, khẩu, tốc độ và danh sách giá trị hợp lệ.
- [ ] T18 (Zf) Đổi giá trị; chế độ không cho đổi thì làm mờ nút.
- [ ] T19 (Zf) Bắt đầu/dừng quay.
- [ ] T20 (Zf) Chạm để lấy nét.

## M5. Màn hình phụ
- [ ] T21 Khung lưới.
- [ ] T22 Zebra và focus peaking (đo hiệu năng).
- [ ] T23 (Zf) Thử chế độ UVC (firmware 3.00+). Quyết định giữ hay bỏ.
- [ ] T24 `/impeccable critique`, `audit`, `polish` toàn app.

## M6. iOS (cần máy Mac)
- [ ] T25 Chuyển `ptp/`, `nikon/` sang Kotlin Multiplatform (đề xuất: nên làm ngay sau M1).
- [ ] T26 (Zf) Thử ImageCaptureCore: đọc DeviceInfo trên iPhone.
- [ ] T27 Lập task chi tiết cho iOS dựa trên kết quả T26.
