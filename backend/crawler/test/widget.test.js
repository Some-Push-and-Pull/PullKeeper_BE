// 떠 있는 공용 위젯은 화면마다 되풀이하지 않고, 생김새가 같아도 화면마다 요청이 다른 팝업은 모두 연다.  실행: node test/widget.test.js
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os'; import assert from 'node:assert';
import { execFile } from 'node:child_process'; import { promisify } from 'node:util';
const N = 6;
const html = (p) => `<!doctype html><meta charset=utf-8><h1>${p}</h1>${Array.from({ length: N }, (_, i) => `<a href="/p${i}x">화면${i}</a>`).join(' ')}
<button onclick="d1.hidden=false">작성</button><button onclick="d2.hidden=false">상담</button>
<div id=d1 role=dialog aria-modal=true hidden><input name=t><button type=button onclick="fetch('/api/own${p}',{method:'POST'}).then(()=>d1.hidden=true)">등록</button></div>
<div id=d2 role=dialog aria-modal=true hidden><input name=m><button type=button onclick="fetch('/api/chat',{method:'POST'}).then(()=>d2.hidden=true)">보내기</button></div>
<script>addEventListener('keydown',e=>{if(e.key==='Escape')d1.hidden=d2.hidden=true})</script>`;
const srv = http.createServer((q, r) => { const api = q.url.startsWith('/api/'); const ok = api || q.url === '/' || /^\/p\dx$/.test(q.url); r.writeHead(ok ? 200 : 404, { 'content-type': api ? 'application/json' : 'text/html' }); r.end(api ? '{}' : ok ? html(q.url.slice(1)) : ''); });
await new Promise((r) => srv.listen(0, '127.0.0.1', r));
const out = fs.mkdtempSync(path.join(os.tmpdir(), 'am-widget-'));
fs.writeFileSync(path.join(out, 'cfg.json'), JSON.stringify({ target: `http://127.0.0.1:${srv.address().port}`, roles: [{ name: 'anonymous', level: 0 }], outDir: out, discover: { useKatana: false }, crawl: { maxMinutesPerRole: 1, maxPagesPerRole: 12, revisitAfterWrite: 0, screenshots: false } }));
await promisify(execFile)('java', ['-cp', process.env.APIMAPPER_CP, 'apimapper.Main', path.join(out, 'cfg.json'), '--only', 'crawl'], { cwd: path.resolve(import.meta.dirname, '..'), maxBuffer: 1e8 });
const posts = JSON.parse(fs.readFileSync(path.join(out, '03-exchanges.json'))).filter((x) => x.method === 'POST').map((x) => [x.page, new URL(x.url).pathname]);
srv.close(); fs.rmSync(out, { recursive: true });
const own = new Set(posts.map(([, u]) => u).filter((u) => /own/.test(u)));
const chatPages = new Set(posts.filter(([, u]) => u === '/api/chat').map(([p]) => p));
assert.equal(own.size, N + 1, [...own].join());
assert.equal(chatPages.size, 2, [...chatPages].join());
console.log('ok 화면별 팝업', own.size, '· 공용 위젯은 화면', chatPages.size, '곳만');
