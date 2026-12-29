---
name: next-task
description: Làm task tiếp theo trong docs/TASKS.md, review, build, tạo PR và merge qua MCP task-flow. Dùng khi người dùng bảo làm task tiếp theo.
---
Mỗi lần chỉ MỘT task (người dùng có thể nêu mã task).

1. Lấy task đầu tiên chưa xong. Gọi tool `start_task` (MCP task-flow) TRƯỚC khi sửa file.
2. Code và viết test theo `AGENTS.md`. Đọc `docs/LESSONS.md` trước.
3. Chạy `bash .agents/hooks/check.sh`.
4. Gọi subagent `code-reviewer`. Sửa hết BLOCKER/MAJOR rồi review lại.
5. Task có (Zf): viết các bước thử, DỪNG và chờ người dùng xác nhận.
6. Gọi `finish_task`. `changes` viết theo `git diff` thật, mỗi mục một việc.
7. Báo link PR và kết quả rồi dừng.

Không tự đánh dấu TASKS.md, không tự chạy git commit/push/merge: `finish_task` làm việc đó.
Tool báo lỗi thì sửa nguyên nhân, không đi đường vòng.
