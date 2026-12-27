(e) => {
      e.scrollIntoView({ block: 'center', inline: 'center' });
      const r = e.getBoundingClientRect();
      const cands = [[4, r.height / 2], [r.width / 2, 3], [r.width - 4, r.height / 2], [r.width / 2, r.height - 3], [4, 4], [Math.min(12, r.width / 2), r.height / 2]];
      const own = (h) => { if (!h || !e.contains(h)) return false; const c = h.closest('a[href],button,[role=button],[role=link],[role=menuitem],[onclick],[tabindex]'); return !c || c === e || !e.contains(c); };
      for (const [x, y] of cands) if (own(document.elementFromPoint(r.left + x, r.top + y))) return { x, y };
      return null;
    }
