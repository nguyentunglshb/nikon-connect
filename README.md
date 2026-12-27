# Harness cho Nikon Remote (Google Antigravity)

## Cài
1. Giải nén vào thư mục gốc project (nhớ thư mục ẩn `.agents`).
2. Tại thư mục gốc: `npx impeccable install` (cần Node), chọn Google Antigravity, phạm vi project.
3. Mở project trong Antigravity và tin cậy (trust) thư mục, nếu không hook bị chặn.
4. Gõ `/impeccable init`. Nếu không thấy lệnh này, chép `.agent/skills/impeccable` sang `.agents/skills/impeccable`.
5. `git init && git add -A && git commit -m "harness"`

## Dùng
- `/next-task` làm task tiếp theo
- `/lesson` ghi lại lỗi

## Thành phần
| File | Vai trò |
|---|---|
| `AGENTS.md` | Quy tắc chung |
| `.agents/skills/` | next-task, lesson |
| `.agents/agents/code-reviewer.md` | Subagent review |
| `.agents/hooks.json` | Chạy check.sh khi agent định dừng |
| `docs/TASKS.md`, `docs/LESSONS.md` | Task và sổ lỗi |

## Lưu ý
- Trên Windows cần Git Bash (lệnh `bash` phải chạy được).
- Hook lỗi thì Antigravity bỏ qua và chỉ ghi log, nên lần đầu hãy kiểm tra hook có chạy không.
- Detector của impeccable chỉ cho web.
- `reference/` là code bước 1, chưa biên dịch hay thử trên máy thật.
