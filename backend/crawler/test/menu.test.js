// 중첩 메뉴 자체 점검: 포털에 그려지는 메뉴 → 하위 메뉴 항목 5개가 모두 화면으로 열려 API 5개가 잡혀야 한다.  실행: node test/menu.test.js
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os'; import assert from 'node:assert';
import { execFile } from 'node:child_process'; import { promisify } from 'node:util';
const html = fs.readFileSync(new URL('./menu-fixture.html', import.meta.url));
const srv = http.createServer((q, r) => { const api = q.url.startsWith('/api/'); r.writeHead(q.url === '/' || api ? 200 : 404, { 'content-type': api ? 'application/json' : 'text/html' }); r.end(api ? '{}' : html); });
await new Promise((r) => srv.listen(0, '127.0.0.1', r));
const target = `http://127.0.0.1:${srv.address().port}`;
const out = fs.mkdtempSync(path.join(os.tmpdir(), 'am-menu-'));
fs.writeFileSync(path.join(out, 'cfg.json'), JSON.stringify({ target, roles: [{ name: 'anonymous', level: 0 }], outDir: out, discover: { useKatana: false }, crawl: { maxMinutesPerRole: 1, maxPagesPerRole: 12, screenshots: false } }));
const { stdout } = await promisify(execFile)('java', ['-cp', process.env.APIMAPPER_CP, 'apimapper.Main', path.join(out, 'cfg.json'), '--only', 'crawl'], { cwd: path.resolve(import.meta.dirname, '..'), env: { ...process.env, APIMAPPER_DEBUG: process.env.APIMAPPER_DEBUG || '' }, maxBuffer: 1e8 });
if (process.env.APIMAPPER_DEBUG) console.log(stdout);
const got = [...new Set(JSON.parse(fs.readFileSync(path.join(out, '03-exchanges.json'))).map((x) => new URL(x.url).pathname))].filter((p) => p.startsWith('/api/')).sort();
srv.close(); fs.rmSync(out, { recursive: true });
assert.deepEqual(got, ['/api/a', '/api/b', '/api/c', '/api/d', '/api/e']); console.log('ok', got.join(' '));
