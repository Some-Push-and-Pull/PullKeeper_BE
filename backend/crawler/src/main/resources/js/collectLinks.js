() => {
    const out = [...document.querySelectorAll('a[href]')].map((a) => a.href);
    for (const i of document.querySelectorAll('input, textarea')) if (/^https?:\/\//.test(i.value || '')) out.push(i.value.trim());
    for (const m of (document.body.innerText || '').matchAll(/https?:\/\/[^\s"'<>]+/g)) out.push(m[0]);
    return out;
  }
