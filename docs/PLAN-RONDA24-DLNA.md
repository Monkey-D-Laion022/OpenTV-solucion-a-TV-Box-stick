# DLNA (revisión de código, sin log real de DLNA en esta tanda)
Flujo actual: IptvDlna → DlnaSession (GetProtocolInfo, ProfileSelector, SetAVTransportURI+Play, sondeo de estado cada 2 s, SessionSupervisor con reintentos) → el televisor pide live.ts (o index.m3u8) al IptvServer del teléfono. StreamHub ya hace repetición del último GOP al cliente nuevo y resincronización.
Hallazgo: la respuesta HTTP de live.ts no llevaba cabeceras DLNA (transferMode.dlna.org, contentFeatures.dlna.org) ni Accept-Ranges: none. Se agregaron (6.10.9). Efecto en el LG NO medido.
Límites conocidos (de rondas anteriores, no corregibles solo con código): el reproductor del LG acumula varios segundos de búfer propio (retraso); ningún perfil AVC_TS estándar declara 60 fps.
Falta para optimizar a fondo: un log de DLNA real (registro de pedidos del televisor en la pantalla IPTV: pedidos, cortes, GetTransportInfo).
Movian: pendiente de saber qué plugin/pantalla usó y qué error mostró.

## Resultado de la prueba DLNA al LG 42LB5800 (2026-12-06, Play TV Premium, 1080p60) -> app 6.10.10
Las capturas son del motor de IPTV enviando por DLNA (sesión «DLNA → [TV][LG]42LB5800-SB», TS continuo, perfil 1080p60): ese es el camino que se probó.
- Arranque: la orden SetAVTransportURI dio SocketTimeout (el LG tardó en responder); el reintento 1 de 2 funcionó y pasó a PLAYING. Con la pantalla quieta: 2 fps capturados, 60 codificados, 1741 kbit/s.
- Tras usar Play TV Premium: FPS capturados 17 (el origen real de cuadros cayó), codificador p50 29,7 ms / p99 54 ms, el gobernador bajó a 30 fps («el codificador no sostiene el ritmo») y la red recortó el bitrate a 40 %. «Mantener 60 fps» (Ajustes > Sistema, por defecto desactivado) no estaba activo.
- Lectura: el «tac-tac» coincide con cuadros reales capturados escasos (17/s) y recorte de bitrate, o sea cuello de botella del teléfono bajo carga + enlace; no hay medida del lado del LG (no informa FPS). No probado si el LG decodifica 1080p60 (la ficha técnica no lo dice).
Cambio: las cabeceras DLNA de live.ts ahora se envían SOLO si el cliente manda cabeceras *.dlna.org; apps IPTV y navegadores reciben la respuesta de antes.
