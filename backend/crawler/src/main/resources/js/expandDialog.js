() => {
    const d = [...document.querySelectorAll('[role=dialog], .modal, [aria-modal=true]')].pop();
    const els = d ? [...d.querySelectorAll('[aria-expanded=false]:not([aria-haspopup]):not([role=combobox])')].filter((e) => e.getClientRects().length).slice(0, 3) : [];
    els.forEach((e) => e.click());
    return els.length;
  }
