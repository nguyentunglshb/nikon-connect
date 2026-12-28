# Bài học đã rút ra

Mỗi bài: **lỗi** / **nguyên nhân** / **quy tắc**. Gộp bài trùng, giữ file dưới 100 dòng.
Bài nào kiểm tra tự động được thì thêm vào `.agents/hooks/check.sh`.

### 2026-12-27 USB attach & race condition khi đóng/mở kết nối
- Lỗi: Đăng ký `ACTION_USB_DEVICE_ATTACHED` trên dynamic `BroadcastReceiver`; và để `teardownConnection()` chạy `camera.close()` không tuần tự, khiến `PtpTransportException` lúc rút cáp ghi đè state `Disconnected` thành `Error`.
- Nguyên nhân: AOSP chỉ gửi `USB_DEVICE_ATTACHED` tới Activity qua Manifest (`onCreate`/`onNewIntent`), không phát tới dynamic receiver; đồng thời hủy kết nối đang chặn `bulkTransfer` gây lỗi I/O trả về bất đồng bộ.
- Quy tắc: Chuyển tiếp `USB_DEVICE_ATTACHED` từ Activity (`onNewIntent`/`onUsbIntent`); tuần tự hóa đóng kết nối cũ trước khi mở kết nối mới và dùng `connectionGeneration` để chặn cập nhật state từ phiên đã hủy.

### 2026-12-27 Guard chống duplicate làm nút Refresh bị no-op
- Lỗi: Nút "Làm mới" ở trạng thái `Connected` gọi chung `refreshConnection()` có guard bỏ qua khi `activeDeviceId` đã kết nối, khiến người dùng bấm nút không có tác dụng.
- Nguyên nhân: Dùng chung một luồng cho cả sự kiện tự động (`onNewIntent`/`Attached`) và hành động chủ động của người dùng.
- Quy tắc: Tách rõ `forceReconnect` (hoặc hàm riêng) giữa hành động chủ động của người dùng và sự kiện hệ thống, kèm unit test xác nhận cả hai nhánh.

### 2026-12-27 Retry OpenSession sau 0x201E chỉ được chấp nhận RESPONSE_OK
- Lỗi: Lần gọi `OpenSession` thứ hai sau `CloseSession` vẫn dùng chung `okCodes` chứa `0x201E`, khiến phiên không thực sự mở mới nhưng vẫn đánh dấu `isSessionOpen = true`.
- Nguyên nhân: Dùng lại bộ `okCodes` khoan dung của lần thử đầu cho lần retry sau khi đã đóng phiên cũ.
- Quy tắc: Lần retry `OpenSession` sau `CloseSession` chỉ chấp nhận `RESPONSE_OK` (`0x2001`), đặt `isSessionOpen = false` đầu `openSession()` và có unit test cho ca retry thất bại.

### 2026-12-28 Khóa tương tranh hai chiều cho các tác vụ máy ảnh trong ViewModel
- Lỗi: `toggleLiveView`/`grabLiveViewFrame` chặn khi đang `Capturing`, nhưng `capturePhoto`/`setAutofocus` và `ShutterControl` không chặn khi `LiveViewStatus.Busy`.
- Nguyên nhân: Kiểm tra trạng thái bận rời rạc từng hàm thay vì dùng điều kiện `isCameraBusy` thống nhất cho cả ViewModel lẫn UI.
- Quy tắc: Dùng một thuộc tính chung `isCameraBusy` để khóa hai chiều mọi lệnh điều khiển máy ảnh trên cả ViewModel và UI.

### 2026-12-29 Vòng lặp Flow.buffer(DROP_OLDEST) cần yield() tránh starvation
- Lỗi: `NikonCamera.liveViewFrames().take(2)` gây OOM khi test với `Dispatchers.Unconfined` trên `runBlocking`.
- Nguyên nhân: `buffer(DROP_OLDEST)` không bao giờ suspend khi `emit()`, nên vòng lặp producer đồng bộ chiếm trọn single-threaded event loop và không nhường cho collector.
- Quy tắc: Mọi vòng lặp producer vô hạn dùng `BufferOverflow.DROP_OLDEST` phải gọi `yield()` (khi không `delay`) sau mỗi lần `emit()`.

### 2026-12-29 Decode inBitmap bằng snapshotFlow.conflate() và join() stream cũ trước khi mở lại
- Lỗi: `LaunchedEffect(seq)` hủy coroutine nhưng `BitmapFactory.decodeByteArray` blocking khiến 2 luồng gọi `inBitmap` song song; và `stopLiveViewStream`/`launchLiveViewStream` không `join()` job cũ nên `finally { endLiveView() }` tắt nhầm stream mới.
- Nguyên nhân: Native blocking decode không bị ngắt bởi coroutine cancellation, còn cleanup `NonCancellable` của Flow chạy bất đồng bộ sau `cancel()`.
- Quy tắc: Decode khung Live View tuần tự bằng một `LaunchedEffect(Unit)` dùng `snapshotFlow.conflate()` + `@Synchronized`; luôn `cancelAndJoin()` stream cũ trước khi đồng bộ trạng thái hoặc mở stream mới.
