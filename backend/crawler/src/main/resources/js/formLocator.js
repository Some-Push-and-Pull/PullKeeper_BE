([src, flags]) => {
    const rx = new RegExp(src, flags);
    document.querySelectorAll('[data-am-vform]').forEach((e) => e.removeAttribute('data-am-vform'));
    const vis = (e) => e.getClientRects().length && getComputedStyle(e).visibility !== 'hidden';
    for (const i of document.querySelectorAll('input, textarea, select')) {
      if (!vis(i) || i.disabled || i.readOnly || ['hidden', 'file', 'checkbox', 'radio', 'search', 'range', 'button', 'submit'].includes(i.type)) continue;
      if (i.closest('form, header, nav, aside, [role=navigation], [role=dialog], [aria-modal=true], .modal, [data-am-vform], tr, li')) continue;
      for (let a = i.parentElement, d = 0; a && a !== document.body && a.tagName !== 'MAIN' && d < 10; a = a.parentElement, d++) {
        if (a.querySelector('form, header, nav')) break;
        const bs = [...a.querySelectorAll('button, input[type=submit]')].filter(vis);
        if (bs.length > 8) break;
        if (bs.some((b) => b.disabled || b.getAttribute('type') === 'submit' || rx.test((b.innerText || b.value || '').trim()))) { a.setAttribute('data-am-vform', '1'); break; }
      }
    }
  }
