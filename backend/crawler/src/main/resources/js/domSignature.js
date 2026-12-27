() => {
    const d = document.querySelector('[role=dialog], .modal, [aria-modal=true]');
    // [13차] 이미 그려 둔 내용을 보이기만 하는 펼침 패널은 요소 수가 그대로다 → 펼침 상태(aria-expanded)와 보이는 입력칸 수도 본다
    const shown = [...document.querySelectorAll('input, textarea, select')].filter((e) => getComputedStyle(e).visibility !== 'hidden' && e.getClientRects().length).length;
    return `${location.pathname}${location.search}|${document.querySelectorAll('*').length}|${d ? 1 : 0}|${document.querySelectorAll('[aria-expanded=true]').length}|${shown}`;
  }
