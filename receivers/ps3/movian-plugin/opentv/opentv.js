// Plugin Movian "OpenTV" (ronda 33). NO verificado en hardware: escrito contra la API ecmascript de Movian (page.Route, service.create, settings, http.request).
// Lista el canal IPTV de OpenTV y lo reproduce. Entradas: HLS, TS directo y MP4, para comprobar cuál anda mejor en la PS3.
(function(plugin) {
  var plugin_info = plugin.getDescriptor();
  var PREFIX = plugin_info.id;
  var service = require('movian/service');
  var settings = require('movian/settings');
  var http = require('movian/http');

  var s = new settings.createSettings(plugin_info.title, plugin.path + 'icon.png', plugin_info.synopsis);
  s.createString('base', 'Dirección de OpenTV (la que muestra la app en IPTV)', 'http://192.168.1.2:8080/token', function(v) { service.base = v; });
  service.base = s.base || 'http://192.168.1.2:8080/token';
  service.create(plugin_info.title, PREFIX + ':start', 'video', true, plugin.path + 'icon.png');

  function base() { return String(service.base || '').replace(/\/+$/, ''); }

  function item(page, title, url) {
    page.appendItem('videoparams:' + JSON.stringify({
      title: title, sources: [{ url: url }], no_subtitle_scan: true, canonicalUrl: PREFIX + ':' + url
    }), 'video', { title: title });
  }

  plugin.addURI(PREFIX + ':start', function(page) {
    page.type = 'directory';
    page.metadata.title = 'OpenTV';
    page.loading = false;
    var b = base();
    if (!/^https?:\/\/.+/.test(b)) { page.error('Falta la dirección de OpenTV en Ajustes del plugin.'); return; }
    var found = 0;
    try { // intenta leer la lista que publica la app (plain.m3u: sin atributos)
      var txt = http.request(b + '/plain.m3u', { debug: false }).toString();
      var lines = txt.split(/\r?\n/), name = null;
      for (var i = 0; i < lines.length; i++) {
        var l = lines[i].replace(/^\s+|\s+$/g, '');
        if (l.indexOf('#EXTINF') === 0) name = l.substring(l.lastIndexOf(',') + 1);
        else if (l && l.charAt(0) !== '#') { item(page, name || l, l); found++; name = null; }
      }
    } catch (e) { /* sin lista: se usan las fijas */ }
    if (!found) {
      item(page, 'OpenTV · HLS', b + '/index.m3u8');
      item(page, 'OpenTV · TS directo', b + '/live.ts');
      item(page, 'OpenTV · MP4', b + '/live.mp4');
    }
  });
})(this);
