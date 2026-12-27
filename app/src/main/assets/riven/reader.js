(function () {
  if (window.__rivenReaderToggle) return;

  var STRIP = 'script,style,noscript,template,iframe,object,embed,form,button,input,select,textarea,' +
    'nav,header,footer,aside,svg,canvas,video,audio,[aria-hidden="true"],[role="navigation"],[role="banner"],' +
    '.advertisement,.ad-banner,.ads,.newsletter,.social-share,.comments,#comments,.sidebar';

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
      // Fallback: body minus chrome, choose largest text block parent.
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
    // Drop link-only lists and empty blocks.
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
      '-webkit-overflow-scrolling:touch;background:#0f1424;color:#e6e9f5;' +
      'font-family:Georgia,"Noto Serif",serif;line-height:1.75;';

    var bar = document.createElement('div');
    bar.style.cssText = 'position:sticky;top:0;z-index:2;display:flex;align-items:center;gap:10px;' +
      'padding:10px 16px;background:#0f1424ee;border-bottom:1px solid #26315a;backdrop-filter:blur(8px);' +
      'font-family:system-ui,sans-serif;';
    var label = document.createElement('div');
    label.textContent = 'RIVEN READER';
    label.style.cssText = 'flex:1;font:700 12px/1 system-ui,sans-serif;letter-spacing:.14em;color:#8fa5ff;';
    function tool(text, fn) {
      var b = document.createElement('button');
      b.textContent = text;
      b.style.cssText = 'background:#1c2647;color:#e6e9f5;border:1px solid #2e3b6b;border-radius:8px;' +
        'padding:7px 11px;font:600 13px system-ui,sans-serif;';
      b.addEventListener('click', fn);
      return b;
    }
    var body = document.createElement('div');
    body.style.cssText = 'max-width:760px;margin:0 auto;padding:20px 20px 80px;font-size:18px;';
    var h1 = document.createElement('h1');
    h1.textContent = title;
    h1.style.cssText = 'font:700 26px/1.3 Georgia,serif;margin:8px 0 18px;color:#ffffff;';
    var byline = document.createElement('div');
    byline.textContent = location.hostname + '  ·  ' + new Date().toLocaleDateString();
    byline.style.cssText = 'font:500 12px system-ui,sans-serif;color:#8d97bd;margin-bottom:22px;letter-spacing:.03em;';
    var content = document.createElement('div');
    content.innerHTML = clone.innerHTML;
    var style = document.createElement('style');
    style.textContent = '#__riven_reader img{max-width:100%;height:auto;border-radius:10px;display:block;margin:14px auto}' +
      '#__riven_reader p{margin:0 0 1.05em}' +
      '#__riven_reader a{color:#8fa5ff}' +
      '#__riven_reader h1,#__riven_reader h2,#__riven_reader h3{color:#fff;line-height:1.3;margin:1.4em 0 .5em;font-family:Georgia,serif}' +
      '#__riven_reader pre{overflow:auto;background:#182040;padding:12px;border-radius:8px;font-size:14px;line-height:1.5}' +
      '#__riven_reader blockquote{border-left:3px solid #4f7cff;margin:1em 0;padding:.2em 1em;color:#c3cae6}' +
      '#__riven_reader li{margin:.3em 0}';
    body.appendChild(h1);
    body.appendChild(byline);
    body.appendChild(content);
    overlay.appendChild(style);
    overlay.appendChild(bar);
    overlay.appendChild(body);

    var fontSize = 18;
    function setSize(delta) {
      fontSize = Math.max(14, Math.min(28, fontSize + delta));
      body.style.fontSize = fontSize + 'px';
    }
    function close() {
      overlay.remove();
      document.documentElement.style.overflow = '';
      document.removeEventListener('keydown', onKey);
    }
    function onKey(ev) { if (ev.key === 'Escape') close(); }
    bar.appendChild(label);
    bar.appendChild(tool('A-', function () { setSize(-2); }));
    bar.appendChild(tool('A+', function () { setSize(2); }));
    bar.appendChild(tool('Close', close));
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
