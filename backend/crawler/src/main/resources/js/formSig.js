(f) => [...f.querySelectorAll('input, textarea, select, button')].map((e) => `${e.tagName}:${e.name || e.getAttribute('aria-label') || e.placeholder || e.innerText || ''}`.slice(0, 30)).join('|')
