(function () {
  if (document.getElementById('riven-ext-badge')) return;
  var host = location.hostname;
  var key = 'visits_' + host;
  function render(count) {
    var badge = document.createElement('div');
    badge.id = 'riven-ext-badge';
    badge.innerHTML = '<b>Riven</b> extension active &middot; visits: ' + count;
    badge.title = 'Installed by Riven Extension Manager';
    badge.addEventListener('click', function () { badge.remove(); });
    (document.body || document.documentElement).appendChild(badge);
  }
  try {
    if (window.chrome && chrome.storage && chrome.storage.local) {
      chrome.storage.local.get([key], function (data) {
        var next = ((data && data[key]) || 0) + 1;
        var patch = {};
        patch[key] = next;
        chrome.storage.local.set(patch, function () { render(next); });
      });
    } else {
      render(1);
    }
  } catch (e) {
    render(1);
  }
})();
