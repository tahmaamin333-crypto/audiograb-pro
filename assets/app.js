(function () {
  var $ = function (id) { return document.getElementById(id); };
  var urlEl = $('url'), analyzeBtn = $('analyze'), cancelBtn = $('cancel');
  var resultCard = $('resultCard'), meta = $('meta'), note = $('note');
  var streamsEl = $('streams'), dlBtn = $('download');
  var progressCard = $('progressCard'), bar = $('bar'), ptext = $('ptext');
  var msgCard = $('msgCard'), msg = $('msg');
  var picked = -1, busy = false;

  function show(el) { el.classList.remove('hidden'); }
  function hide(el) { el.classList.add('hidden'); }
  function setMsg(text, kind) {
    msg.textContent = text;
    msgCard.className = 'card' + (kind ? ' ' + kind : '');
    show(msgCard);
  }
  function clearMsg() { hide(msgCard); msg.textContent = ''; }

  function fmtDur(s) {
    if (!s || s <= 0) return '';
    var h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), x = Math.floor(s % 60);
    var out = (m < 10 ? '0' + m : m) + ':' + (x < 10 ? '0' + x : x);
    return h > 0 ? h + ':' + out : out;
  }
  function fmtBytes(b) {
    if (!b || b <= 0) return '';
    if (b < 1024) return b + ' B';
    if (b < 1048576) return (b / 1024).toFixed(0) + ' KB';
    if (b < 1073741824) return (b / 1048576).toFixed(1) + ' MB';
    return (b / 1073741824).toFixed(2) + ' GB';
  }

  window.AG_setUrl = function (u) {
    urlEl.value = u || '';
    clearMsg(); hide(resultCard);
  };

  window.AG_onResult = function (data) {
    busy = false;
    analyzeBtn.disabled = false;
    hide(cancelBtn);
    clearMsg();
    if (!data || !data.ok) { setMsg((data && data.error) || 'حصلت مشكلة في التحليل', 'error'); return; }
    var html = '';
    if (data.title) html += '<div class="title">' + escapeHtml(data.title) + '</div>';
    var parts = [];
    if (data.service) parts.push(serviceName(data.service));
    if (data.duration > 0) parts.push('المدة ' + fmtDur(data.duration));
    if (parts.length) html += '<div class="line">' + parts.join(' · ') + '</div>';
    meta.innerHTML = html;

    if (data.note) { note.textContent = data.note; show(note); } else { hide(note); }

    streamsEl.innerHTML = '';
    picked = -1;
    (data.streams || []).forEach(function (s, idx) {
      var wrap = document.createElement('label');
      wrap.className = 'stream';
      var input = document.createElement('input');
      input.type = 'radio'; input.name = 'stream'; input.value = s.i;
      input.addEventListener('change', function () { picked = s.i; dlBtn.disabled = false; });
      var span = document.createElement('span');
      span.textContent = s.label;
      wrap.appendChild(input); wrap.appendChild(span);
      streamsEl.appendChild(wrap);
      if (idx === 0) { input.checked = true; picked = s.i; }
    });
    dlBtn.disabled = (picked < 0);
    show(resultCard);
  };

  window.AG_onError = function (text) {
    busy = false;
    analyzeBtn.disabled = false;
    dlBtn.disabled = false;
    hide(cancelBtn);
    hide(progressCard);
    setMsg(text || 'حصل خطأ', 'error');
  };

  window.AG_onProgress = function (pct, done, total) {
    show(progressCard);
    if (pct >= 0) bar.style.width = pct + '%'; else bar.style.width = '100%';
    var line = pct >= 0 ? pct + '%' : 'بيتم التنزيل';
    if (total > 0) line += ' — ' + fmtBytes(done) + ' من ' + fmtBytes(total);
    else if (done > 0) line += ' — ' + fmtBytes(done);
    ptext.textContent = line;
  };

  window.AG_onDone = function (path) {
    busy = false;
    analyzeBtn.disabled = false;
    dlBtn.disabled = false;
    hide(cancelBtn);
    bar.style.width = '100%';
    ptext.textContent = 'خلص 100%';
    setMsg('اتحفظ في: ' + path, 'ok');
  };

  function serviceName(s) {
    if (s === 'youtube') return 'يوتيوب';
    if (s === 'tiktok') return 'تيك توك';
    return 'ملف مباشر';
  }
  function escapeHtml(t) {
    return String(t).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  analyzeBtn.addEventListener('click', function () {
    var u = urlEl.value.trim();
    if (!u) { setMsg('حط لينك الأول', 'error'); return; }
    busy = true;
    analyzeBtn.disabled = true;
    hide(resultCard); hide(progressCard); clearMsg();
    setMsg('بيتم التحليل…', '');
    if (window.AG && window.AG.analyze) window.AG.analyze(u);
  });

  dlBtn.addEventListener('click', function () {
    if (picked < 0) return;
    hide(resultCard);
    show(progressCard);
    bar.style.width = '0%';
    ptext.textContent = 'بيبدأ…';
    show(cancelBtn);
    analyzeBtn.disabled = true;
    dlBtn.disabled = true;
    clearMsg();
    if (window.AG && window.AG.download) window.AG.download(picked);
  });

  cancelBtn.addEventListener('click', function () {
    if (window.AG && window.AG.cancel) window.AG.cancel();
    hide(cancelBtn);
    setMsg('بيتم الإيقاف…', '');
  });

  var logCard = $('logCard'), logBox = $('logBox');
  function refreshLog() {
    if (window.AG && window.AG.getLog) logBox.textContent = window.AG.getLog();
  }
  $('logToggle').addEventListener('click', function () {
    logCard.classList.toggle('hidden');
    if (!logCard.classList.contains('hidden')) refreshLog();
  });
  $('logRefresh').addEventListener('click', refreshLog);
  $('logCopy').addEventListener('click', function () {
    refreshLog();
    var text = logBox.textContent || '';
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(function () { setMsg('اتنسخ السجل', 'ok'); },
        function () { setMsg('مش قادر أنسخ — استخدم زرار شارك', 'error'); });
    } else { setMsg('مش قادر أنسخ — استخدم زرار شارك', 'error'); }
  });
  $('logShare').addEventListener('click', function () {
    if (window.AG && window.AG.shareLog) window.AG.shareLog();
  });
  $('logClear').addEventListener('click', function () {
    if (window.AG && window.AG.clearLog) window.AG.clearLog();
  });
  window.AG_onLogCleared = function () { logBox.textContent = '(السجل فضي)'; setMsg('اتمسح السجل', 'ok'); };

  $('paste').addEventListener('click', function () {
    if (navigator.clipboard && navigator.clipboard.readText) {
      navigator.clipboard.readText().then(function (t) { urlEl.value = t.trim(); }).catch(function () { urlEl.focus(); });
    } else { urlEl.focus(); }
  });

  urlEl.addEventListener('keydown', function (e) { if (e.key === 'Enter') analyzeBtn.click(); });
})();
