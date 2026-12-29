# N-Control

App Android (iOS sau) điều khiển và làm màn hình phụ cho Nikon Zf qua cáp USB.
Kotlin, Jetpack Compose, USB Host + PTP. Bối cảnh sản phẩm: `PRODUCT.md`. Giao diện: `DESIGN.md`.

Trả lời và ghi chú bằng tiếng Việt. Tên biến, hàm, lớp bằng tiếng Anh.

## Bài học đã rút ra (đọc trước khi làm)
@[Bài học](docs/LESSONS.md)
Luôn đọc `docs/LESSONS.md` trước khi sửa code.

## Quy trình cho mỗi task
1. Lấy task đầu tiên chưa xong trong `docs/TASKS.md`. Mỗi lần chỉ làm MỘT task.
2. Nói ngắn gọn kế hoạch và các file sẽ sửa. Task lớn hơn dự kiến thì tách ra trước khi code.
3. Viết code, kèm unit test cho phần logic thuần (đóng gói và đọc gói PTP).
4. Chạy `bash .agents/hooks/check.sh`.
5. Gọi subagent `code-reviewer`. Sửa hết lỗi mức BLOCKER và MAJOR, rồi review lại.
6. Việc cần máy ảnh thật: viết các bước thử, chờ người dùng báo kết quả. Chưa thử thì KHÔNG đánh dấu xong.
7. Đánh dấu task, commit, dừng lại.

## Ghi nhớ lỗi
Khi build/test hỏng vì một nguyên nhân mới, review tìm ra BLOCKER/MAJOR, hoặc người dùng sửa bạn:
ghi vào `docs/LESSONS.md` ngay (dùng skill `lesson`).

## Quy tắc kiến trúc
- `ui/` không gọi trực tiếp USB hay PTP. Luồng đi: UI > ViewModel > NikonCamera > PtpSession > PtpTransport.
- `ptp/` và `nikon/` không import `android.*`, để sau này chuyển sang Kotlin Multiplatform.
- Mọi I/O USB chạy ngoài main thread, và chỉ một lệnh PTP tại một thời điểm (Mutex).
- Không đoán mã lệnh Nikon. Đối chiếu `camlibs/ptp2/ptp.h` của libgphoto2 và ghi nguồn trong comment.
- Không chép code từ dự án khác khi chưa kiểm tra giấy phép.
- Không thêm thư viện mới khi chưa hỏi.

## Giao diện
Dùng skill `/impeccable`: `shape` trước khi code màn hình mới, `critique` và `audit` khi xong, `polish` cuối cùng.
Màu chỉ lấy từ theme, không viết mã màu trực tiếp trong composable.

## Git và PR (thay cho bước "commit" ở quy trình trên)
- Bắt đầu task bằng tool `start_task`, kết thúc bằng `finish_task` của MCP task-flow.
- `finish_task` đánh dấu task, commit, push, tạo PR, merge và pull main. Không tự làm bằng lệnh git.
- PR chưa merge được thì dừng và báo người dùng.
