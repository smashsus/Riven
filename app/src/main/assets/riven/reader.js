(function () {
  if (window.__rivenReaderToggle) return;

  var STRIP = 'script,style,noscript,template,iframe,object,embed,form,button,input,select,textarea,' +
    'nav,header,footer,aside,svg,canvas,video,audio,[aria-hidden="true"],[role="navigation"],[role="banner"],' +
    '.advertisement,.ad-banner,.ads,.newsletter,.social-share,.comments,#comments,.sidebar';

  var FONT = "-apple-system, BlinkMacSystemFont, 'Inter', 'Segoe UI', Roboto, system-ui, sans-serif";

  function score(el) {
    if (!el) return 0;
    var text = (el.innerText || '').replace(/\s+/g, ' ').trim();
    if (text.length < 200) return 0;
    var paragraphs = el.querySelectorAll('p').length;
    return text.length + paragraphs * 80;
  }

  function pickArticle() {
    var nodes = document.querySelectorAll('article, main, [role="main"], .post-content, .entry-content, .article-content, #content, .content, .post, .article');
    var best = document.querySelector('article') || document.querySelector('main') || null;
    var bestScore = score(best);
    for (var i = 0; i < nodes.length; i++) {
      var s = score(nodes[i]);
      if (s > bestScore) { bestScore = s; best = nodes[i]; }
    }
    if (!best || bestScore < 200) {
      var candidates = document.querySelectorAll('div, section');
      best = document.body;
      bestScore = 0;
      for (var j = 0; j < candidates.length && j < 400; j++) {
        var el = candidates[j];
        if (el.querySelector('article, main')) continue;
        var s2 = score(el);
        if (s2 > bestScore) { bestScore = s2; best = el; }
      }
    }
    return best || document.body;
  }

  function build() {
    var source = pickArticle();
    var clone = source.cloneNode(true);
    var toRemove = clone.querySelectorAll(STRIP);
    for (var i = 0; i < toRemove.length; i++) toRemove[i].remove();
    var all = clone.querySelectorAll('*');
    for (var k = all.length - 1; k >= 0; k--) {
      var e = all[k];
      if (!e.textContent || !e.textContent.trim()) { if (!/^(IMG|BR|HR)$/.test(e.tagName)) e.remove(); }
    }
    clone.querySelectorAll('a[href]').forEach(function (a) {
      var href = a.getAttribute('href');
      try { a.setAttribute('href', new URL(href, location.href).href); } catch (err) { /* keep */ }
      a.setAttribute('target', '_blank');
      a.setAttribute('rel', 'noopener');
    });
    var title = (document.querySelector('h1') && document.querySelector('h1').innerText) || document.title || location.hostname;

    var overlay = document.createElement('div');
    overlay.id = '__riven_reader';
    overlay.setAttribute('role', 'dialog');
    overlay.style.cssText = 'position:fixed;inset:0;z-index:2147483646;overflow-y:auto;' +
      '-webkit-overflow-scrolling:touch;background:rgba(241,242,246,.94);color:#15161a;' +
      'font-family:' + FONT + ';line-height:1.7;';

    var style = document.createElement('style');
    style.textContent = '#__riven_reader *{box-sizing:border-box}' +
      '#__riven_reader .rv-bar{position:sticky;top:12px;z-index:3;display:flex;align-items:center;gap:8px;' +
      'max-width:720px;margin:0 auto 8px;padding:7px 8px 7px 20px;border-radius:30px;' +
      'background:rgba(255,255,255,.72);border:1px solid rgba(255,255,255,.92);' +
      'box-shadow:0 14px 38px rgba(21,22,26,.12),inset 0 1px 0 rgba(255,255,255,.9);' +
      'backdrop-filter:blur(24px) saturate(1.5);-webkit-backdrop-filter:blur(24px) saturate(1.5);' +
      'font-family:' + FONT + '}' +
      '#__riven_reader .rv-title{flex:1;font:800 15px/1 ' + FONT + ';letter-spacing:-.02em;color:#15161a}' +
      '#__riven_reader .rv-title small{display:block;margin-top:4px;font:600 9.5px/1 ' + FONT + ';' +
      'letter-spacing:.13em;text-transform:uppercase;color:rgba(21,22,26,.48)}' +
      '#__riven_reader button.rv-tool{height:38px;min-width:42px;padding:0 13px;border-radius:19px;border:1px solid rgba(255,255,255,.95);' +
      'background:rgba(255,255,255,.78);color:#15161a;font:700 13px/1 ' + FONT + ';letter-spacing:-.01em;cursor:pointer}' +
      '#__riven_reader button.rv-tool:active{background:#e9eaf1}' +
      '#__riven_reader button.rv-close{background:#15161a;color:#fff;border-color:#15161a}' +
      '#__riven_reader .rv-paper{max-width:720px;margin:0 auto;padding:22px 24px 96px}' +
      '#__riven_reader h1.rv-h1{font:800 clamp(30px,8vw,44px)/1.06 ' + FONT + ';letter-spacing:-.045em;color:#15161a;margin:12px 0 14px}' +
      '#__riven_reader .rv-byline{font:700 10.5px/1.4 ' + FONT + ';letter-spacing:.11em;text-transform:uppercase;' +
      'color:rgba(21,22,26,.48);margin-bottom:26px}' +
      '#__riven_reader .rv-content{font:400 18px/1.72 ' + FONT + ';color:#22242b}' +
      '#__riven_reader .rv-content p{margin:0 0 1.1em}' +
      '#__riven_reader .rv-content img{max-width:100%;height:auto;border-radius:22px;display:block;margin:18px auto;box-shadow:0 18px 44px rgba(21,22,26,.14)}' +
      '#__riven_reader .rv-content a{color:#6b48d9;text-decoration-thickness:1.5px;text-underline-offset:3px}' +
      '#__riven_reader .rv-content h2,#__riven_reader .rv-content h3{color:#15161a;line-height:1.2;letter-spacing:-.035em;margin:1.5em 0 .5em;font-weight:800}' +
      '#__riven_reader .rv-content h2{font-size:26px}#__riven_reader .rv-content h3{font-size:21px}' +
      '#__riven_reader .rv-content pre{overflow:auto;background:rgba(255,255,255,.78);border:1px solid rgba(255,255,255,.92);' +
      'padding:16px;border-radius:18px;font-size:13.5px;line-height:1.55;box-shadow:0 10px 28px rgba(21,22,26,.06)}' +
      '#__riven_reader .rv-content code{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:.92em}' +
      '#__riven_reader .rv-content blockquote{margin:1.2em 0;padding:12px 18px;border-left:3px solid #7c5ce6;' +
      'background:rgba(255,255,255,.55);border-radius:0 16px 16px 0;color:rgba(21,22,26,.7)}' +
      '#__riven_reader .rv-content li{margin:.35em 0}' +
      '#__riven_reader .rv-content hr{border:0;height:1px;background:rgba(21,22,26,.1);margin:2em 0}' +
      '@media (max-width:520px){#__riven_reader .rv-paper{padding:16px 18px 80px}' +
      '#__riven_reader .rv-bar{top:8px;margin-left:8px;margin-right:8px}}';

    var bar = document.createElement('div');
    bar.className = 'rv-bar';
    var label = document.createElement('div');
    label.className = 'rv-title';
    label.textContent = 'Reader';
    var labelSub = document.createElement('small');
    labelSub.textContent = 'Riven · ' + location.hostname;
    label.appendChild(labelSub);

    function tool(text, cls, fn) {
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'rv-tool' + (cls ? ' ' + cls : '');
      b.textContent = text;
      b.addEventListener('click', fn);
      return b;
    }

    var body = document.createElement('div');
    body.className = 'rv-paper';
    var h1 = document.createElement('h1');
    h1.className = 'rv-h1';
    h1.textContent = title;
    var byline = document.createElement('div');
    byline.className = 'rv-byline';
    byline.textContent = location.hostname + '  ·  ' + new Date().toLocaleDateString();
    var content = document.createElement('div');
    content.className = 'rv-content';
    content.innerHTML = clone.innerHTML;
    body.appendChild(h1);
    body.appendChild(byline);
    body.appendChild(content);
    overlay.appendChild(style);
    overlay.appendChild(bar);
    overlay.appendChild(body);

    var fontSize = 18;
    function setSize(delta) {
      fontSize = Math.max(14, Math.min(28, fontSize + delta));
      content.style.fontSize = fontSize + 'px';
    }
    function close() {
      overlay.remove();
      document.documentElement.style.overflow = '';
      document.removeEventListener('keydown', onKey);
    }
    function onKey(ev) { if (ev.key === 'Escape') close(); }
    bar.appendChild(label);
    bar.appendChild(tool('A-', '', function () { setSize(-2); }));
    bar.appendChild(tool('A+', '', function () { setSize(2); }));
    bar.appendChild(tool('Close', 'rv-close', close));
    document.documentElement.appendChild(overlay);
    overlay.scrollTop = 0;
    document.documentElement.style.overflow = 'hidden';
    document.addEventListener('keydown', onKey);
  }

  window.__rivenReaderToggle = function () {
    var existing = document.getElementById('__riven_reader');
    if (existing) {
      existing.remove();
      document.documentElement.style.overflow = '';
      return 'closed';
    }
    build();
    return 'open';
  };
})();
