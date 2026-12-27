(sel) => {
    const out = [];
    const seen = new Set();
    const els = [...document.querySelectorAll(sel)];
    // [4차] 버튼 태그가 아니어도 커서가 손가락 모양인 요소(아이콘, 카드, 달력 일정 등)를 후보에 추가
    const inSel = new Set(els);
    let scanned = 0;
    // [8차] React/Vue가 요소에 직접 단 클릭 핸들러 감지 (DOM 런타임 속성만 본다. 소스 코드는 보지 않음)
    //       달력 칸(role=button) 안의 일정 칩처럼 '클릭 요소 안의 클릭 요소'는 커서 모양이 상속돼 7차까지 못 골랐다
    const vw = window.innerWidth * window.innerHeight;
    const hasHandler = (el) => {
      for (const k of Object.keys(el)) {
        if (k.startsWith('__reactProps')) { const p = el[k]; return !!(p && (p.onClick || p.onMouseDown || p.onPointerDown || p.onDoubleClick)); }
      }
      return !!(el._vei && (el._vei.onClick || el._vei.onMousedown));
    };
    for (const el of document.body.querySelectorAll('*')) {
      if (++scanned > 4000 || els.length > 400) break;
      if (inSel.has(el)) continue;
      const box = el.closest(sel);
      const handler = hasHandler(el);
      if (box) {
        if (!handler || box === el) continue;
        const r1 = el.getBoundingClientRect(); const r2 = box.getBoundingClientRect();
        if (r1.width * r1.height > 0.6 * r2.width * r2.height || !(el.innerText || '').trim()) continue;
        els.push(el);
        continue;
      }
      const cs = getComputedStyle(el);
      if (cs.cursor !== 'pointer' && !handler) continue;
      if (handler) { const r = el.getBoundingClientRect(); if (r.width * r.height > vw * 0.5) continue; }
      if (!handler && el.parentElement && getComputedStyle(el.parentElement).cursor === 'pointer') continue;
      if (el.tagName === 'A' && el.getAttribute('href') && el.getAttribute('href') !== '#') continue; // 링크는 링크 수집에서 처리
      if (['INPUT', 'TEXTAREA', 'SELECT', 'LABEL', 'OPTION'].includes(el.tagName)) continue;
      els.push(el);
    }
    // [14차] 글자 없는 버튼은 겉 클래스가 모두 같아도 아이콘이 다르면 다른 버튼이다 (장바구니의 빼기, 더하기, 휴지통)
    const iconOf = (el) => {
      const s = el.querySelector('svg');
      const n = s.getAttribute('data-icon') || s.querySelector('use')?.getAttribute('href')?.split('#').pop() || [...s.classList].find((c) => /^(lucide|fa|bi|icon|tabler-icon|heroicon)-\D/.test(c));
      return n ? n + ' ' : '';
    };
    for (const el of els) {
      const r = el.getBoundingClientRect();
      const st = getComputedStyle(el);
      if (r.width < 2 || r.height < 2 || st.visibility === 'hidden' || st.display === 'none' || el.disabled) continue;
      // [4차] 아이콘만 있는 버튼은 aria-label/title/svg 제목/클래스명으로 이름을 붙인다
      const svgT = el.querySelector('svg title')?.textContent;
      const text = (el.innerText || el.getAttribute('aria-label') || el.getAttribute('title') || svgT || el.value || (el.querySelector('svg') ? 'icon:' + iconOf(el) + String(el.className || '').split(/\s+/).filter((c) => !/^(p|m|w|h|px|py|mx|my|text|bg|flex|items|justify|rounded|border|inline|gap|min|max)-/.test(c)).slice(0, 2).join('.') : '') || '').trim().replace(/\s+/g, ' ').slice(0, 40);
      const inHeader = !!el.closest('header, nav, aside, [role=navigation]');
      let sig = `${el.tagName}|${el.getAttribute('role') || ''}|${text}|${el.getAttribute('type') || ''}`;
      let n = 0;
      while (seen.has(sig + '#' + n)) n++;
      sig = sig + '#' + n;
      seen.add(sig);
      el.setAttribute('data-am', sig);
      // [8차] 안에 다른 클릭 요소를 품은 요소(달력 날짜 칸 안의 일정 버튼)는 가운데가 아니라 모서리를 눌러야 '자기 자신'이 눌린다
      const hasInner = !!el.querySelector(sel);
      // [9차] 버튼이 속한 구역의 제목(가장 가까운 앞쪽 제목: h1~h5, legend, role=heading, 모달 제목).
      //       같은 문구 '회수'라도 '공유 링크' 구역과 '권한' 구역의 버튼은 다른 API 라서, 위험 버튼을 구역별로 따로 기록한다
      let ctx = '';
      for (let a = el.parentElement, i = 0; a && a !== document.body && i < 8 && !ctx; a = a.parentElement, i++) {
        const hs = [...a.querySelectorAll('h1,h2,h3,h4,h5,legend,[role=heading]')].filter((h) => !h.contains(el) && (h.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING));
        if (hs.length) ctx = (hs[hs.length - 1].innerText || '').trim().replace(/\s+/g, ' ').slice(0, 30);
      }
      // [JS-2] 구조 틀: 자기와 조상 3단계의 태그+클래스(숫자 든 클래스 제외). 글자만 다른 큰 목록(상품 카드 36개)을 같은 틀로 묶는다
      const tplOf = (e) => { const parts = []; for (let a = e, i = 0; a && a !== document.body && i < 4; a = a.parentElement, i++) parts.push(a.tagName + '.' + [...a.classList].filter((c) => !/\d/.test(c)).sort().join('.')); return parts.join('<'); };
      out.push({ sig, text, ctx, inHeader, hasInner, inForm: !!el.closest('form'), type: el.getAttribute('type') || '', popup: /^(true|menu)$/.test(el.getAttribute('aria-haspopup') || ''), y: Math.round(r.top + window.scrollY), tpl: tplOf(el) });
    }
    const tc = {}; for (const o of out) tc[o.tpl] = (tc[o.tpl] || 0) + 1;
    for (const o of out) o.tplN = tc[o.tpl];
    return out;
  }
