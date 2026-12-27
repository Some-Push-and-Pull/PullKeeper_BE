(w) => {
      if (location.origin !== w.origin) return;
      for (const [st, o] of [[localStorage, w.l], [sessionStorage, w.s]]) { st.clear(); for (const [k, v] of Object.entries(o)) st.setItem(k, v); }
    }
