() => {
      const groups = new Set();
      for (const r of document.querySelectorAll('input[type=radio]')) {
        if (r.closest('form') || r.disabled || groups.has(r.name)) continue;
        groups.add(r.name);
        if (!document.querySelector(`input[type=radio][name="${CSS.escape(r.name)}"]:checked`)) r.click();
      }
    }
