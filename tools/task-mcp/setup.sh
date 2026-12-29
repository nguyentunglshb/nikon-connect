#!/usr/bin/env bash
# Chạy ở thư mục gốc project: bash tools/task-mcp/setup.sh
set -e
node -e '
const fs=require("fs"), f=".agents/mcp_config.json";
const c=fs.existsSync(f)?JSON.parse(fs.readFileSync(f)||"{}"):{};
c.mcpServers={...c.mcpServers,"task-flow":{command:"node",args:[process.cwd()+"/tools/task-mcp/server.mjs"],timeoutSeconds:900}};
fs.writeFileSync(f,JSON.stringify(c,null,2)+"\n");'
if ! grep -q "## Git và PR" AGENTS.md; then
cat >> AGENTS.md <<'MD'

## Git và PR (thay cho bước "commit" ở quy trình trên)
- Bắt đầu task bằng tool `start_task`, kết thúc bằng `finish_task` của MCP task-flow.
- `finish_task` đánh dấu task, commit, push, tạo PR, merge và pull main. Không tự làm bằng lệnh git.
- PR chưa merge được thì dừng và báo người dùng.
MD
fi
grep -qxF ".agents/mcp_config.json" .gitignore 2>/dev/null || printf '\n.agents/mcp_config.json\nlocal.properties\n' >> .gitignore
echo "Xong."
