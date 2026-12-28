# Thiết kế: tông ấm kiểu Claude

Bảng màu lấy cảm hứng từ Claude (giá trị gần đúng, không phải bộ màu chính thức).
Không dùng logo hay tên Claude trong app.

| Vai trò | Màn điều khiển (tối, mặc định) | Màn cài đặt (sáng) |
|---|---|---|
| background | #1F1E1D | #FAF9F5 |
| surface | #2C2B28 | #F0EEE6 |
| primary (cam đất) | #D97757 | #D97757 |
| onPrimary | #141413 | #141413 |
| onBackground | #F5F4EE | #141413 |
| chữ phụ | #B0AEA5 | #5E5D59 |
| error | #F28B82 | #B3261E |

## Nguyên tắc
- Nền quanh live view và màn xem lại ảnh (Playback) là đen trung tính (#000000) để không làm lệch cảm nhận màu ảnh.
- Cam đất chỉ dùng cho hành động chính và giá trị đang chọn.
- Chữ trên nền cam dùng màu tối (chữ trắng không đủ tương phản).
- Nút quay đang ghi phải khác rõ màu primary: đỏ, kèm biểu tượng và đồng hồ.
- Vùng chạm tối thiểu 48dp. Ưu tiên bố cục ngang.
- Thông số phơi sáng dùng chữ số đều nhau (tabular figures).
- Bộ chọn ISO, khẩu độ, tốc độ và Picture Control bố trí gọn một chạm trên thanh điều khiển, không che vùng trung tâm live view; thông số không thể thay đổi ở chế độ hiện tại phải làm mờ rõ ràng.
- Theo Material 3, tắt dynamic color để giữ tông màu.
