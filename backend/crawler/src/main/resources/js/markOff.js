(r) => r.querySelectorAll('button').forEach((b) => (b.disabled ? b.setAttribute('data-am-off', '1') : b.removeAttribute('data-am-off')))
