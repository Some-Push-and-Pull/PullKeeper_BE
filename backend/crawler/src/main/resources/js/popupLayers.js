() => [...document.querySelectorAll('[role=menu], [role=listbox], [class*=backdrop]')].filter((e) => {
    if (e.closest('[role=dialog], [aria-modal=true]')) return false;
    const r = e.getBoundingClientRect(); const st = getComputedStyle(e);
    return r.width > 0 && r.height > 0 && st.visibility !== 'hidden' && st.display !== 'none';
  }).length
