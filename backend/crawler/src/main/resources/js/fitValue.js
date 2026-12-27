(e) => {
    let ml = e.maxLength ?? -1;
    // [14차] maxlength 없이 '0/10' 같은 글자 수 표시만 있는 칸: 앞 숫자가 지금 글자 수와 같으면 뒤 숫자를 제한으로 본다
    for (let a = e.parentElement, d = 0; ml < 0 && a && d < 6 && !a.matches('form, body'); a = a.parentElement, d++) {
      const m = [...a.querySelectorAll('*')].filter((x) => !x.children.length).map((x) => /^(\d+)\s*\/\s*(\d+)$/.exec((x.textContent || '').trim())).find(Boolean);
      if (m) { if (+m[1] === (e.value || '').length && +m[2] > 0) ml = +m[2]; break; }
    }
    return { min: e.getAttribute('min'), max: e.getAttribute('max'), ml };
  }
