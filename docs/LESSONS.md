# Bài học đã rút ra

Mỗi bài: **lỗi** / **nguyên nhân** / **quy tắc**. Gộp bài trùng, giữ file dưới 100 dòng.
Bài nào kiểm tra tự động được thì thêm vào `.agents/hooks/check.sh`.

### 2026-12-27 USB attach & race condition khi đóng/mở kết nối
- Lỗi: Đăng ký `ACTION_USB_DEVICE_ATTACHED` trên dynamic `BroadcastReceiver`; và để `teardownConnection()` chạy `camera.close()` không tuần tự, khiến `PtpTransportException` lúc rút cáp ghi đè state `Disconnected` thành `Error`.
- Nguyên nhân: AOSP chỉ gửi `USB_DEVICE_ATTACHED` tới Activity qua Manifest (`onCreate`/`onNewIntent`), không phát tới dynamic receiver; đồng thời hủy kết nối đang chặn `bulkTransfer` gây lỗi I/O trả về bất đồng bộ.
- Quy tắc: Chuyển tiếp `USB_DEVICE_ATTACHED` từ Activity (`onNewIntent`/`onUsbIntent`); tuần tự hóa đóng kết nối cũ trước khi mở kết nối mới và dùng `connectionGeneration` để chặn cập nhật state từ phiên đã hủy.
