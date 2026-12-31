# El celular como «televisión» para otras apps (análisis, ronda 37) — NO implementado
Objetivo: desde otra app (YouTube, Plex, una galería…) «enviar a la TV» al celular con OpenTV, y que OpenTV lo reconvierta para la TV vieja.
- **DLNA/UPnP MediaRenderer** (viable): OpenTV se anuncia por SSDP como «renderer»; apps con «Transmitir/Enviar a» (BubbleUPnP, VLC, Plex, galerías, Kodi…) le mandan una URL por AVTransport (SetAVTransportURI/Play). OpenTV la reproduce con ExoPlayer en una superficie y esa imagen sale por el motor IPTV (HLS 720p/1080p que la TV vieja sí decodifica). Es trabajo nuevo grande (SSDP + SOAP + player + enlazar con IPTV). Límites: solo contenido accesible por URL (sin DRM); apps de streaming comerciales (Netflix, YouTube) NO usan DLNA.
- **Chromecast (Google Cast)**: no se puede: el receptor requiere licencia/certificación de Google.
- **AirPlay**: protocolo cerrado; implementaciones abiertas existen pero son pesadas e inestables; solo iPhone/Mac.
- **Miracast como receptor (sink)**: Android no lo permite a apps normales (requiere privilegios del sistema).
Recomendación: empezar por MediaRenderer DLNA, con una prueba mínima (anunciarse y recibir una URL de VLC/BubbleUPnP), antes de conectarlo al motor IPTV.
