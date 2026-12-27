(function () {
  if (window.__rivenDevtoolsHooked) return;
  window.__rivenDevtoolsHooked = true;
  var send = function (level, args) {
    try {
      if (!window.RivenNative || !window.RivenNative.log) return;
      var parts = [];
      for (var i = 0; i < args.length; i++) {
        var a = args[i];
        if (typeof a === 'string') parts.push(a);
        else if (a instanceof Error) parts.push(a.stack || a.message || String(a));
        else {
          try { parts.push(JSON.stringify(a)); } catch (e) { parts.push(String(a)); }
        }
      }
      var text = parts.join(' ');
      if (text.length > 2000) text = text.slice(0, 2000) + '…';
      window.RivenNative.log(level, text);
    } catch (e) { /* bridge unavailable */ }
  };
  ['log', 'info', 'warn', 'error', 'debug'].forEach(function (level) {
    var original = console[level];
    console[level] = function () {
      send(level === 'debug' ? 'log' : level, arguments);
      if (original) try { return original.apply(console, arguments); } catch (e) { /* ignore */ }
    };
  });
  window.addEventListener('error', function (ev) {
    var where = ev && ev.filename ? ' @ ' + ev.filename + ':' + (ev.lineno || 0) + ':' + (ev.colno || 0) : '';
    send('error', ['Uncaught ' + (ev && ev.message ? ev.message : 'error') + where]);
  });
  window.addEventListener('unhandledrejection', function (ev) {
    var r = ev ? ev.reason : '';
    send('error', ['Unhandled rejection: ' + (r && r.message ? r.message : String(r))]);
  });
})();
