---
name: lesson
description: Ghi lại lỗi vừa gặp để không lặp lại. Dùng khi build/test hỏng vì nguyên nhân mới, review có BLOCKER/MAJOR, hoặc người dùng sửa một việc làm sai.
---
1. Tìm nguyên nhân gốc. Chưa chắc thì ghi rõ "chưa xác nhận".
2. Đọc `docs/LESSONS.md`. Có bài tương tự thì sửa bài đó, không thêm mới.
3. Thêm theo mẫu:

   ### <ngày> <tên ngắn>
   - Lỗi: ...
   - Nguyên nhân: ...
   - Quy tắc: <một câu, làm được và kiểm tra được>

4. Nếu kiểm tra được bằng unit test hoặc grep, thêm vào test hoặc `.agents/hooks/check.sh`.
