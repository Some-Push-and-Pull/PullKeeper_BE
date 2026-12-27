() => {
        const els = [...document.querySelectorAll('div, section, label, form')].filter((e) => /드래그|끌어|drag|drop|놓아|놓으/i.test(e.innerText || '') && (e.innerText || '').length < 300 && e.getBoundingClientRect().width > 80);
        const el = els[els.length - 1];
        if (!el) return false;
        el.setAttribute('data-am-drop', '1');
        return true;
      }
