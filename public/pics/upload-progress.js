// Shared same-origin upload transport. XHR exposes actual request-body progress;
// fetch does not expose upload progress consistently across browsers.
export function uploadJson(url, options = {}, notify = () => {}) {
  return new Promise((resolve, reject) => {
    const target = new URL(url, location.origin);
    if (target.origin !== location.origin) {
      reject(new Error('不允许向其他站点上传'));
      return;
    }
    const xhr = new XMLHttpRequest();
    const update = (phase, loaded = 0, total = 0) => notify({ phase, loaded, total });
    xhr.upload.addEventListener('progress', event => {
      update('sending', event.loaded, event.lengthComputable ? event.total : 0);
    });
    xhr.upload.addEventListener('load', () => update('processing'));
    xhr.addEventListener('load', () => {
      const ct = xhr.getResponseHeader('content-type') || '';
      if (!ct.includes('application/json')) {
        reject(new Error(xhr.status === 401 || xhr.status === 403 || (xhr.responseURL && xhr.responseURL !== target.href)
          ? '登录已失效，请重新登录后重试' : '请求失败 (' + xhr.status + ')'));
        return;
      }
      let data;
      try { data = JSON.parse(xhr.responseText); }
      catch { reject(new Error('服务器响应无效，请重试')); return; }
      if (xhr.status < 200 || xhr.status >= 300 || data?.ok === false) {
        const error = new Error(data?.error || '上传失败 (' + xhr.status + ')');
        error.status = xhr.status;
        error.note = data?.note;
        reject(error);
      } else {
        resolve(data);
      }
    });
    xhr.addEventListener('error', () => reject(new Error('网络连接中断，请重试')));
    xhr.addEventListener('abort', () => reject(new Error('上传已取消')));
    xhr.addEventListener('timeout', () => reject(new Error('上传超时，请重试')));
    try {
      xhr.open(options.method || 'POST', target.href, true);
      for (const [name, value] of new Headers(options.headers || {})) xhr.setRequestHeader(name, value);
      update('sending');
      xhr.send(options.body ?? null);
    } catch (error) {
      reject(error);
    }
  });
}

function bytes(value) {
  const units = ['B','KB','MB','GB'];
  let n = Math.max(0, Number(value) || 0), i = 0;
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++; }
  return (i ? n.toFixed(1) : String(Math.round(n))) + ' ' + units[i];
}

export function mediaProgress(host, { after = false, total = 1, processing = '正在保存到图床…' } = {}) {
  const panel = document.createElement('div');
  panel.className = 'irin-media-progress';
  panel.innerHTML = '<div class="irin-media-progress-head"><span class="irin-media-progress-name"></span><strong class="irin-media-progress-percent"></strong></div><progress max="100" aria-label="文件传输进度"></progress><div class="irin-media-progress-status" role="status" aria-live="polite"></div><button type="button" class="irin-media-progress-close" aria-label="关闭上传提示" hidden>×</button>';
  const name = panel.querySelector('.irin-media-progress-name');
  const percent = panel.querySelector('.irin-media-progress-percent');
  const bar = panel.querySelector('progress');
  const status = panel.querySelector('.irin-media-progress-status');
  const close = panel.querySelector('button');
  close.onclick = () => panel.remove();
  if (after) host.insertAdjacentElement('afterend', panel);
  else host.prepend(panel);
  let current = 0, file = null, phase = '', lastPercent = -1;
  const setStatus = s => { if (status.textContent !== s) status.textContent = s; };
  const caption = () => total > 1 ? '第 ' + current + '/' + total + ' 项 · ' : '';
  return {
    element: panel,
    prepare(f, index, message = '准备上传…') {
      file = f; current = index; phase = 'prepare'; lastPercent = -1;
      panel.dataset.phase = 'prepare';
      name.textContent = f?.name || '原图';
      name.title = name.textContent;
      percent.textContent = '';
      bar.hidden = false; bar.value = 0;
      setStatus(caption() + message + (f?.size ? ' · ' + bytes(f.size) : ''));
    },
    update(event) {
      if (event.phase === 'processing') {
        phase = 'processing'; panel.dataset.phase = phase;
        percent.textContent = '100%';
        bar.value = 100;
        setStatus(caption() + '传输完成 · ' + processing);
        return;
      }
      // Report network progress only. A 100% body transfer is not a successful save.
      if (phase === 'processing') return;
      phase = 'sending'; panel.dataset.phase = phase;
      if (event.total > 0) {
        const p = Math.min(100, Math.floor(event.loaded / event.total * 100));
        if (p === lastPercent) return;
        lastPercent = p;
        bar.value = p; percent.textContent = p + '%';
        // Multipart overhead is included in the XHR total; the byte label uses
        // the actual file size and the same measured transfer ratio.
        const loaded = Math.min(file?.size || 0, Math.round((file?.size || 0) * event.loaded / event.total));
        setStatus(caption() + '正在上传 · ' + bytes(loaded) + ' / ' + bytes(file?.size));
      } else {
        bar.removeAttribute('value');
        percent.textContent = '';
        setStatus(caption() + '正在上传…');
      }
    },
    finish(success, failed = 0, message = '') {
      phase = 'finished'; panel.dataset.phase = failed ? 'error' : 'done';
      bar.hidden = true; percent.textContent = '';
      name.textContent = message || (failed ? (success ? '上传部分完成' : '上传失败') : '上传完成');
      name.title = name.textContent;
      setStatus(total > 1 || failed ? '成功 ' + success + ' 项' + (failed ? ' · 失败 ' + failed + ' 项' : '') : '服务器已确认保存');
      close.hidden = false;
      if (!failed) setTimeout(() => panel.remove(), 6500);
    },
    remove() { panel.remove(); },
  };
}
