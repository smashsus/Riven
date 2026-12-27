// ==UserScript==
// @name         Riven Demo Userscript
// @version      1.0.0
// @description  Shows a small Riven badge on example.com pages.
// @match        https://example.com/*
// @run-at       document_idle
// @grant        none
// ==/UserScript==

(function () {
  if (document.getElementById('riven-userscript-badge')) return;
  var el = document.createElement('div');
  el.id = 'riven-userscript-badge';
  el.textContent = 'Riven userscript running';
  el.style.cssText = 'position:fixed;left:14px;bottom:72px;z-index:2147483000;' +
    'background:#4f7cff;color:#fff;border-radius:14px;padding:9px 14px;' +
    'font:700 12px/1.4 system-ui,sans-serif;box-shadow:0 8px 24px rgba(0,0,0,.3);cursor:pointer;';
  el.addEventListener('click', function () { el.remove(); });
  (document.body || document.documentElement).appendChild(el);
})();
