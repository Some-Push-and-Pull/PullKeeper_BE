(el) => {
          const dt = new DataTransfer();
          dt.items.add(new File([`apimapper drop test ${Date.now()} ${Math.random()}`], 'apimapper-drop.txt', { type: 'text/plain' }));
          dt.items.add(new File([`apimapper drop test 2 ${Date.now()} ${Math.random()}`], 'apimapper-drop-2.txt', { type: 'text/plain' }));
          for (const type of ['dragenter', 'dragover', 'drop']) el.dispatchEvent(new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: dt }));
        }
