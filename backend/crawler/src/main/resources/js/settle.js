() => new Promise((res) => {
    let t = setTimeout(done, 100);
    const cap = setTimeout(done, 600);
    const mo = new MutationObserver(() => { clearTimeout(t); t = setTimeout(done, 100); });
    function done() { mo.disconnect(); clearTimeout(t); clearTimeout(cap); res(); }
    mo.observe(document, { childList: true, subtree: true, attributes: true });
  })
