(e) => `${e.name || ''} ${e.id || ''} ${e.placeholder || ''} ${e.getAttribute('aria-label') || ''} ${e.labels?.[0]?.innerText || ''}`.toLowerCase()
