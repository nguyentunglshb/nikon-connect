// MCP server (stdio, không cần thư viện): start_task -> code/review -> finish_task
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { createInterface } from 'node:readline';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const TASKS = path.join(ROOT, 'docs/TASKS.md');
const env = {
  ...process.env,
  // App GUI trên macOS thường thiếu PATH của Homebrew và JAVA_HOME
  PATH: `${process.env.PATH}:/opt/homebrew/bin:/usr/local/bin`,
  JAVA_HOME: process.env.JAVA_HOME || '/Applications/Android Studio.app/Contents/jbr/Contents/Home',
  GIT_TERMINAL_PROMPT: '0',
  GH_PROMPT_DISABLED: '1',
};

function run(cmd, args) {
  try {
    return execFileSync(cmd, args, { cwd: ROOT, env, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], maxBuffer: 64 << 20 }).trim();
  } catch (e) {
    const out = `${e.stdout ?? ''}\n${e.stderr ?? e.message}`.trim().split('\n').slice(-40).join('\n');
    throw new Error(`Lệnh "${cmd} ${args.join(' ')}" thất bại:\n${out}`);
  }
}
const git = (...a) => run('git', a);
const gh = (...a) => run('gh', a);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function findTask(id) {
  if (!/^T\d+$/.test(id)) throw new Error('task_id phải có dạng T05');
  const line = readFileSync(TASKS, 'utf8').split('\n').find((l) => new RegExp(`^- \\[[ x]\\] ${id} `).test(l));
  if (!line) throw new Error(`Không thấy ${id} trong docs/TASKS.md`);
  return { line, done: line.startsWith('- [x]'), needsDevice: line.includes('(Zf)'), name: line.replace(/^- \[[ x]\] T\d+ /, '').split(' Xong khi:')[0].trim() };
}

function syncMain() {
  git('switch', 'main');
  git('pull', '--ff-only', 'origin', 'main');
}

function startTask({ task_id, slug }) {
  const task = findTask(task_id);
  if (task.done) throw new Error(`${task_id} đã xong`);
  if (!/^[a-z0-9]+(-[a-z0-9]+)*$/.test(slug ?? '')) throw new Error('slug chỉ gồm chữ thường không dấu, số, dấu -');
  if (git('status', '--porcelain')) throw new Error('Còn thay đổi chưa commit, hãy hỏi người dùng trước khi tạo nhánh mới');
  syncMain();
  const branch = `task/${task_id}-${slug}`;
  if (git('branch', '--list', branch)) git('switch', branch);
  else git('switch', '-c', branch);
  return `Đang ở nhánh ${branch} (tách từ main mới nhất). Task: ${task.name}`;
}

async function finishTask({ task_id, summary, changes, review_passed, device_test_confirmed }) {
  const task = findTask(task_id);
  const branch = git('branch', '--show-current');
  if (!branch.startsWith(`task/${task_id}-`)) throw new Error(`Đang ở nhánh "${branch}", không phải nhánh của ${task_id}`);
  if (review_passed !== true) throw new Error('Chưa qua code review');
  if (task.needsDevice && device_test_confirmed !== true) throw new Error(`${task_id} cần thử trên Zf, hãy chờ người dùng xác nhận`);
  if (!summary?.trim() || !Array.isArray(changes) || changes.length === 0) throw new Error('Cần summary và ít nhất một mục trong changes');

  run('bash', ['.agents/hooks/check.sh']); // kiến trúc, unit test, lint
  run('./gradlew', ['--quiet', 'assembleDebug']); // build

  const tasks = readFileSync(TASKS, 'utf8');
  writeFileSync(TASKS, tasks.replace(task.line, task.line.replace('- [ ]', '- [x]')));
  git('add', '-A');
  const secret = git('diff', '--cached', '--name-only').split('\n')
    .find((f) => /(^|\/)(local\.properties|\.env[^/]*|[^/]+\.(jks|keystore|pem))$/.test(f));
  if (secret) {
    git('reset', '-q');
    writeFileSync(TASKS, tasks);
    throw new Error(`File nhạy cảm sắp bị commit: ${secret}. Thêm vào .gitignore.`);
  }

  const title = `${task_id} ${task.name.replace(/\.$/, '')}: ${summary.trim()}`.slice(0, 250);
  const body = changes.map((c) => `- ${c.trim().replace(/^-\s*/, '')}`).join('\n');
  if (git('status', '--porcelain')) git('commit', '-m', title, '-m', body);
  git('push', '-u', 'origin', branch);

  const open = JSON.parse(gh('pr', 'list', '--head', branch, '--base', 'main', '--state', 'open', '--json', 'url'));
  const url = open[0]?.url ?? gh('pr', 'create', '--base', 'main', '--head', branch, '--title', title, '--body', body).split('\n').pop();
  if (open[0]) gh('pr', 'edit', url, '--title', title, '--body', body);

  let state = 'UNKNOWN';
  for (let i = 0; i < 10 && state === 'UNKNOWN'; i++) {
    if (i) await sleep(3000);
    state = JSON.parse(gh('pr', 'view', url, '--json', 'mergeable')).mergeable;
  }
  if (state !== 'MERGEABLE') {
    return `Đã tạo PR ${url} nhưng CHƯA merge (trạng thái: ${state}). Dừng lại và báo người dùng, không làm task tiếp.`;
  }
  gh('pr', 'merge', url, '--merge', '--match-head-commit', git('rev-parse', 'HEAD'));
  const merged = JSON.parse(gh('pr', 'view', url, '--json', 'state')).state;
  if (merged !== 'MERGED') return `PR ${url} chưa được merge (${merged}). Báo người dùng.`;
  syncMain();
  return `Đã merge ${url}. main đã pull code mới nhất. Task tiếp theo: gọi start_task.`;
}

const str = { type: 'string' };
const tools = [
  {
    name: 'start_task',
    description: 'Gọi TRƯỚC khi code một task: pull main mới nhất và tạo nhánh task/<id>-<slug>.',
    inputSchema: { type: 'object', properties: { task_id: str, slug: str }, required: ['task_id', 'slug'] },
  },
  {
    name: 'finish_task',
    description: 'Gọi SAU khi code-reviewer báo đạt: build, commit, push, tạo PR vào main, merge nếu không conflict, pull main.',
    inputSchema: {
      type: 'object',
      properties: {
        task_id: str,
        summary: { type: 'string', description: 'Việc đã làm, ngắn gọn (dùng cho title)' },
        changes: { type: 'array', items: str, description: 'Mỗi mục là một thay đổi trong diff' },
        review_passed: { type: 'boolean' },
        device_test_confirmed: { type: 'boolean', description: 'Chỉ true khi người dùng đã xác nhận thử trên Zf' },
      },
      required: ['task_id', 'summary', 'changes', 'review_passed'],
    },
  },
];

const send = (msg) => process.stdout.write(JSON.stringify({ jsonrpc: '2.0', ...msg }) + '\n');
let queue = Promise.resolve(); // chạy tuần tự, tránh hai lệnh git cùng lúc

async function handle({ id, method, params }) {
  if (id === undefined) return; // notification
  if (method === 'initialize') {
    return send({ id, result: { protocolVersion: params?.protocolVersion ?? '2025-06-18', capabilities: { tools: {} }, serverInfo: { name: 'task-flow', version: '1.0.0' } } });
  }
  if (method === 'ping') return send({ id, result: {} });
  if (method === 'tools/list') return send({ id, result: { tools } });
  if (method === 'tools/call') {
    try {
      const fn = { start_task: startTask, finish_task: finishTask }[params.name];
      if (!fn) throw new Error(`Không có tool ${params.name}`);
      const text = await fn(params.arguments ?? {});
      return send({ id, result: { content: [{ type: 'text', text }] } });
    } catch (e) {
      return send({ id, result: { content: [{ type: 'text', text: e.message }], isError: true } });
    }
  }
  send({ id, error: { code: -32601, message: 'Method not found' } });
}

createInterface({ input: process.stdin }).on('line', (line) => {
  let msg;
  try { msg = JSON.parse(line); } catch { return; }
  queue = queue.then(() => handle(msg));
});
