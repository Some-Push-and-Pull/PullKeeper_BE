(root, { base, server }) => {
    // 폼에 넣은 값과 화면의 오류 메시지를 읽고, 고칠 칸에 data-am-err 로 메시지를 적는다. base 는 제출 전에 이미 있던 글이라 뺀다
    const vis = (e) => e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden';
    const txt = (e) => (e.innerText || e.textContent || '').trim().replace(/\s+/g, ' ');
    const BAD = '[role=alert], [aria-live=assertive], [class*=error i], [class*=invalid i], [class*=danger i], [class*=toast i], [class*=feedback i], [class*=alert i]';
    const MARKED = /(^|[^a-z])(is-?)?(error|invalid)([^a-z]|$)/i;
    const drops = '[role=combobox], [aria-haspopup=listbox], [data-am-dd]';
    const fields = [...root.querySelectorAll('input, textarea, select, [contenteditable=true], ' + drops)].filter((e) => !['hidden', 'submit', 'button', 'reset', 'image'].includes(e.type === undefined || e.tagName === 'BUTTON' ? '' : e.type) && (vis(e) || e.type === 'file'));
    const label = (e) => txt(e.labels?.[0] || {}) || (e.getAttribute('aria-labelledby') || '').split(/\s+/).map((i) => (i && document.getElementById(i) ? txt(document.getElementById(i)) : '')).join(' ').trim();
    const nameOf = (e, i) => e.name || e.id || e.getAttribute('aria-label') || label(e) || e.placeholder || `${e.tagName.toLowerCase()}${i + 1}`;

    const values = [];
    fields.forEach((e, i) => {
      const native = /^(INPUT|TEXTAREA|SELECT)$/.test(e.tagName);
      if (/^(checkbox|radio)$/.test(e.type) && !e.checked) return;
      const v = !native ? txt(e) : e.type === 'file' ? [...e.files].map((f) => f.name).join(', ') : e.tagName === 'SELECT' ? e.value || txt(e.selectedOptions[0] || {}) : e.value;
      if (v !== '') values.push([nameOf(e, i), e.type === 'password' ? 'password' : '', String(v).slice(0, 200)]);
    });

    const all = [...new Set([...document.querySelectorAll(BAD)].filter((e) => vis(e) && !e.querySelector('input, textarea, select, button[type=submit]')).map(txt).filter((t) => t.length > 1 && t.length <= 300))];
    const page = all.filter((t) => !base.includes(t) && !all.some((o) => o !== t && !base.includes(o) && t.includes(o)));
    const said = [...page, server || ''].join(' \n ').toLowerCase(), own = [];
    for (const e of fields) {
      e.removeAttribute('data-am-err');
      let msg = '';
      if (e.willValidate && !e.validity.valid) msg = e.validationMessage || 'invalid';
      const ids = `${e.getAttribute('aria-errormessage') || ''} ${e.getAttribute('aria-describedby') || ''}`.split(/\s+/).filter(Boolean).map((i) => document.getElementById(i)).filter((x) => x && vis(x)).map(txt).filter((t) => t && !base.includes(t));
      let near = '';
      for (let a = e.parentElement, d = 0; !near && a && a !== root.parentElement && d < 4; a = a.parentElement, d++) { // 이 칸 하나만 든 묶음 안의 메시지
        if (fields.some((f) => f !== e && a.contains(f))) break;
        near = page.find((t) => [...a.querySelectorAll('*')].some((x) => vis(x) && txt(x) === t)) || '';
      }
      const flagged = e.getAttribute('aria-invalid') === 'true' || MARKED.test(String(e.className || ''));
      if (!msg && (flagged || near)) msg = near || ids[0] || 'invalid';
      if (!msg && said.trim()) { // 다른 곳에 뜬 메시지나 응답이 칸의 이름을 말하는 경우
        const keys = [label(e).replace(/[*:()（）]/g, '').trim(), e.getAttribute('aria-label'), e.placeholder].filter((k) => k && k.length >= 2 && k.length <= 20).map((k) => k.toLowerCase());
        const words = [e.name, e.id].filter((k) => k && k.length >= 3).map((k) => k.toLowerCase().replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
        const line = [...page, server || ''].find((t) => keys.some((k) => t.toLowerCase().includes(k)) || words.some((w) => new RegExp(`(^|[^a-z0-9])${w}([^a-z0-9]|$)`).test(t.toLowerCase())));
        if (line) msg = line;
      }
      if (msg) { e.setAttribute('data-am-err', msg.slice(0, 300)); if (msg !== 'invalid' && msg !== server) own.push(msg); }
    }
    return { values, seen: all, message: [...new Set([...page, ...own])].join(' / ').slice(0, 300), marked: fields.filter((e) => e.hasAttribute('data-am-err')).length };
  }
