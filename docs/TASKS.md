# Danh sách task

`[ ]` chưa làm, `[x]` xong. (Zf) = phải thử trên máy thật.

## M0. Nền móng
- [ ] T01 Project Compose "N-Control" (`com.example.n_control`, minSdk 29), git init. Xong khi: app mẫu chạy trên điện thoại.
- [ ] T02 Cài impeccable, chạy `/impeccable init`. Xong khi: PRODUCT.md giữ Platform = android.
- [x] T03 Theme theo DESIGN.md (Color.kt, Theme.kt). Xong khi: có preview sáng và tối.

## M1. Kết nối
- [x] T04 Interface `PtpTransport` và `AndroidUsbTransport` (tách từ NikonPtp.kt, nếu đã có).
- [x] T05 `PtpSession`: đóng gói lệnh/phản hồi. Xong khi: unit test với transport giả đạt (gồm gói bị chia nhỏ và gói rỗng).
- [x] T06 Đọc `DeviceInfo`. Xong khi: unit test đạt.
- [x] T07 Quyền USB, cắm/rút cáp, trạng thái kết nối trong ViewModel.
- [x] T08 Màn hình kết nối (`/impeccable shape` trước).
- [x] T09 (Zf) Hiện đúng tên máy và firmware; rút cắm 5 lần không crash.

## M2. Chụp
- [x] T10 Mở/đóng session, xử lý lỗi "đã mở".
- [x] T11 (Zf) Chụp một tấm, chờ máy sẵn sàng.
- [x] T12 Nút chụp và phản hồi trạng thái.

## M3. Live view
- [x] T13 (Zf) Bật/tắt live view, lấy một khung và lưu để xem header.
- [x] T14 Tách JPEG khỏi header. Unit test bằng khung đã lưu.
- [x] T15 Vòng lặp khung hình bằng Flow, bỏ khung cũ khi vẽ không kịp.
- [x] T16 (Zf) Hiển thị toàn màn hình, đo fps, chạy 10 phút không tràn bộ nhớ.

## M4. Điều khiển & Xem ảnh
- [x] T17 Đọc ISO, khẩu độ, tốc độ màn trập và danh sách giá trị hợp lệ (giải mã `DevicePropDesc`, kèm unit test).
- [ ] T18 (Zf) UI chỉnh ISO, khẩu độ, tốc độ trên điện thoại (tích hợp trên màn Live View); chế độ không cho đổi thì làm mờ nút.
- [ ] T19 Đọc danh sách và giá trị Picture Control hiện tại trên Nikon (đối chiếu `libgphoto2`, kèm unit test).
- [ ] T20 (Zf) Chọn Picture Control trên điện thoại (UI gọn trên màn Live View/điều khiển, kiểm thử đổi Picture Control trực tiếp trên Zf).
- [ ] T21 (Zf) Quay video bằng điện thoại: bắt đầu/dừng quay qua PTP, nút quay đỏ kèm biểu tượng và đồng hồ đếm giờ (`tnum`).
- [ ] T22 Đọc danh sách ảnh trên thẻ nhớ và ảnh vừa chụp qua PTP (`GetStorageIDs`, `GetObjectHandles`, `GetObjectInfo`, `GetThumb`, `GetObject`), kèm unit test.
- [ ] T23 (Zf) Xem ảnh trực tiếp trên điện thoại (`/impeccable shape` trước): xem nhanh ảnh vừa chụp, duyệt lưới thumbnail, phóng to kiểm tra nét trên nền `#000000`, tùy chọn lưu về điện thoại.
- [ ] T24 (Zf) Chạm để lấy nét (Touch AF trên Live View).

## M5. Màn hình phụ
- [ ] T25 Khung lưới.
- [ ] T26 Zebra và focus peaking (đo hiệu năng).
- [ ] T27 (Zf) Thử chế độ UVC (firmware 3.00+). Quyết định giữ hay bỏ.
- [ ] T28 `/impeccable critique`, `audit`, `polish` toàn app.

## M6. iOS (cần máy Mac)
- [ ] T29 Chuyển `ptp/`, `nikon/` sang Kotlin Multiplatform (đề xuất: nên làm ngay sau M1).
- [ ] T30 (Zf) Thử ImageCaptureCore: đọc DeviceInfo trên iPhone.
- [ ] T31 Lập task chi tiết cho iOS dựa trên kết quả T30.
