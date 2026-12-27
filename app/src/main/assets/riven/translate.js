(function () {
  if (window.__rivenTranslatePage) return;

  var SKIP_TAGS = {
    SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEXTAREA: 1, CODE: 1, PRE: 1, KBD: 1, SAMP: 1,
    SVG: 1, CANVAS: 1, IFRAME: 1, OPTION: 1, TEMPLATE: 1
  };

  function toast(text, keep) {
    var el = document.getElementById('__riven_toast');
    if (!el) {
      el = document.createElement('div');
      el.id = '__riven_toast';
      el.style.cssText = 'position:fixed;left:50%;bottom:92px;transform:translateX(-50%);' +
        'background:rgba(255,255,255,.82);color:#15161a;padding:12px 18px;border-radius:22px;' +
        'font:700 13px/1.3 -apple-system,BlinkMacSystemFont,Inter,Segoe UI,Roboto,system-ui,sans-serif;' +
        'letter-spacing:-.01em;z-index:2147483647;box-shadow:0 16px 44px rgba(21,22,26,.16),inset 0 1px 0 rgba(255,255,255,.9);' +
        'border:1px solid rgba(255,255,255,.95);backdrop-filter:blur(22px) saturate(1.5);' +
        '-webkit-backdrop-filter:blur(22px) saturate(1.5);pointer-events:none;max-width:86vw;text-align:center;';
      (document.body || document.documentElement).appendChild(el);
    }
    el.textContent = text;
    el.style.display = 'block';
    if (window.__rivenToastTimer) clearTimeout(window.__rivenToastTimer);
    window.__rivenToastTimer = setTimeout(function () {
      var t = document.getElementById('__riven_toast');
      if (t) t.style.display = 'none';
    }, keep || 2500);
  }

  function skipParent(el) {
    var p = el.parentElement;
    while (p) {
      if (SKIP_TAGS[p.tagName]) return true;
      if (p.getAttribute && p.getAttribute('translate') === 'no') return true;
      if (p.isContentEditable) return true;
      p = p.parentElement;
    }
    return false;
  }

  function collect() {
    var out = [];
    var seen = {};
    var root = document.body;
    if (!root) return out;
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
    var node;
    while ((node = walker.nextNode())) {
      if (out.length >= 90) break;
      var text = (node.nodeValue || '').trim();
      if (text.length < 2 || text.length > 1200) continue;
      if (!/[A-Za-z\u00C0-\u024F\u0400-\u04FF\u0600-\u06FF\u0900-\u097F\u3040-\u30FF\u4E00-\u9FFF\uAC00-\uD7AF]/.test(text)) continue;
      if (skipParent(node)) continue;
      if (seen[text]) continue;
      var rectOk = true;
      try {
        var pe = node.parentElement;
        if (pe && pe.offsetParent === null && getComputedStyle(pe).position !== 'fixed') rectOk = false;
      } catch (e) { /* ignore */ }
      if (!rectOk) continue;
      seen[text] = true;
      out.push({ node: node, original: node.nodeValue, text: text });
    }
    return out;
  }

  window.__rivenTranslatePage = function (lang) {
    if (window.__rivenTranslating) { toast('Translation already in progress…'); return; }
    if (window.__rivenOriginals && window.__rivenOriginals.length) window.__rivenRestore();
    var entries = collect();
    if (!entries.length) { toast('No translatable text on this page'); return; }
    window.__rivenOriginals = entries;
    window.__rivenPending = window.__rivenPending || {};
    window.__rivenByText = {};
    var texts = [];
    entries.forEach(function (e) {
      if (!window.__rivenByText[e.text]) {
        window.__rivenByText[e.text] = [];
        texts.push(e.text);
      }
      window.__rivenByText[e.text].push(e.node);
    });
    var langNames = {
      hi: 'Hindi', en: 'English', es: 'Spanish', fr: 'French', de: 'German', ar: 'Arabic',
      zh: 'Chinese', ja: 'Japanese', ko: 'Korean', ru: 'Russian', pt: 'Portuguese', id: 'Indonesian',
      bn: 'Bengali', ta: 'Tamil', te: 'Telugu', mr: 'Marathi', ur: 'Urdu', tr: 'Turkish', it: 'Italian'
    };
    window.__rivenTranslating = true;
    var reqId = 't' + Date.now();
    window.__rivenPending[reqId] = { texts: texts, lang: langNames[lang] || lang };
    toast('Translating ' + entries.length + ' text blocks…', 120000);
    if (window.RivenNative && window.RivenNative.translate) {
      window.RivenNative.translate(reqId, lang, JSON.stringify(texts));
    } else {
      window.__rivenTranslating = false;
      toast('Translation bridge unavailable');
    }
  };

  window.__rivenTranslateResult = function (reqId, resultsJson) {
    var pending = window.__rivenPending && window.__rivenPending[reqId];
    if (!pending) return;
    delete window.__rivenPending[reqId];
    var results = [];
    try { results = JSON.parse(resultsJson); } catch (e) { results = []; }
    results.forEach(function (tr, i) {
      var src = pending.texts[i];
      if (!tr || tr === src) return;
      var nodes = window.__rivenByText[src] || [];
      nodes.forEach(function (n) {
        if (n.nodeValue === n.__rivenOrig) return;
        n.nodeValue = n.nodeValue.replace(src, tr);
      });
    });
    window.__rivenTranslating = false;
    toast('Translated to ' + pending.lang);
  };

  window.__rivenRestore = function () {
    if (window.__rivenOriginals) {
      window.__rivenOriginals.forEach(function (e) {
        try { e.node.nodeValue = e.original; } catch (err) { /* node was removed */ }
      });
    }
    window.__rivenOriginals = null;
    window.__rivenTranslating = false;
    toast('Original text restored');
  };
})();
