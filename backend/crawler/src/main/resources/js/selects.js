() => {
      const out = [];
      let i = 0;
      for (const s of document.querySelectorAll('select')) {
        if (s.closest('form') || s.disabled || s.options.length < 2 || s.getBoundingClientRect().width < 2) continue;
        s.setAttribute('data-am-sel', String(i));
        out.push({ i: i++, inRow: !!s.closest('tr, li, [role=row]') });
      }
      return out;
    }
