() => [...document.querySelectorAll('a[href]')].filter((a) => {
  const st = getComputedStyle(a);
  return st.visibility !== 'hidden' && [...a.getClientRects(), ...[...a.children].flatMap((c) => [...c.getClientRects()])].some((r) => r.width > 1 && r.height > 1);
}).slice(0, 500).map((a) => ({ url: a.href, text: (a.innerText || a.getAttribute('aria-label') || a.title || a.querySelector('img[alt]')?.alt || '').trim() }))
