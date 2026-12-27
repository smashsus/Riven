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
  el.style.cssText = 'position:fixed;left:14px;bottom:84px;z-index:2147483000;' +
    'background:rgba(255,255,255,.82);color:#15161a;border:1px solid rgba(255,255,255,.95);' +
    'border-radius:20px;padding:10px 16px;font:700 12px/1.4 Inter,system-ui,sans-serif;' +
    'letter-spacing:-.01em;box-shadow:0 14px 38px rgba(21,22,26,.14);' +
    'backdrop-filter:blur(22px) saturate(1.5);-webkit-backdrop-filter:blur(22px) saturate(1.5);cursor:pointer;';
  el.addEventListener('click', function () { el.remove(); });
  (document.body || document.documentElement).appendChild(el);
})();
