# DLNA (revisión de código, sin log real de DLNA en esta tanda)
Flujo actual: IptvDlna → DlnaSession (GetProtocolInfo, ProfileSelector, SetAVTransportURI+Play, sondeo de estado cada 2 s, SessionSupervisor con reintentos) → el televisor pide live.ts (o index.m3u8) al IptvServer del teléfono. StreamHub ya hace repetición del último GOP al cliente nuevo y resincronización.
Hallazgo: la respuesta HTTP de live.ts no llevaba cabeceras DLNA (transferMode.dlna.org, contentFeatures.dlna.org) ni Accept-Ranges: none. Se agregaron (6.10.9). Efecto en el LG NO medido.
Límites conocidos (de rondas anteriores, no corregibles solo con código): el reproductor del LG acumula varios segundos de búfer propio (retraso); ningún perfil AVC_TS estándar declara 60 fps.
Falta para optimizar a fondo: un log de DLNA real (registro de pedidos del televisor en la pantalla IPTV: pedidos, cortes, GetTransportInfo).
Movian: pendiente de saber qué plugin/pantalla usó y qué error mostró.
