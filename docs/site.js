(function () {
  var BASES = ['https://blind-b81m.onrender.com', 'https://blind-b8lm.onrender.com'];
  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function load(cb) {
    var i = 0;
    (function tryNext() {
      if (i >= BASES.length) return cb(null);
      var base = BASES[i++];
      fetch(base + '/api/site', { cache: 'no-store' })
        .then(function (r) { if (!r.ok) throw new Error('bad'); return r.json(); })
        .then(function (d) { cb(d); })
        .catch(tryNext);
    })();
  }
  window.BHSite = { load: load, esc: esc };
  document.addEventListener('DOMContentLoaded', function () {
    load(function (data) {
      if (!data) return;
      var L = document.getElementById('site-links');
      if (L && data.links && data.links.length) {
        L.innerHTML = '<h2>Links</h2>' + data.links.map(function (x) {
          return '<p><a href="' + esc(x.url) + '" rel="noopener" target="_blank">' + esc(x.name) + '</a></p>';
        }).join('');
      }
      var P = document.getElementById('site-pages');
      if (P && data.pages && data.pages.length) {
        P.innerHTML = '<h2>More</h2>' + data.pages.map(function (x) {
          return '<p><a href="page.html?slug=' + encodeURIComponent(x.slug) + '">' + esc(x.title) + '</a></p>';
        }).join('');
      }
    });
  });
})();
