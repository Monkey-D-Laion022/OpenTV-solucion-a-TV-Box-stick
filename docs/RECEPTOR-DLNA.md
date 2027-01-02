# Receptor DLNA de OpenTV (ronda 38, app 6.13.0)

OpenTV se anuncia en la red como **pantalla DLNA (UPnP MediaRenderer)**. Cuando otra app del celular (VLC, BubbleUPnP, Plex, Jellyfin, "Transmitir" de algunas apps) busca pantallas, aparece "OpenTV (modelo)". OpenTV recibe la URL del video, lo reproduce y, si querés, lo **re-emite a una tele vieja** que no lo soportaría.

## Qué NO es
No es Chromecast, AirPlay ni Miracast receptor. Las apps que solo usan esos protocolos (YouTube/Netflix con Cast propio, AirPlay) no ven a OpenTV. Solo apps que transmiten por DLNA/UPnP con una URL http(s).

## Piezas (carpeta `app/.../receiver/`)
- `SsdpAdvertiser` + `SsdpMessages`: anuncio y respuesta a búsquedas (multicast 239.255.255.250:1900).
- `ReceiverHttpServer` + `ReceiverXml`: descripción, SCPD y control SOAP (AVTransport, RenderingControl, ConnectionManager) y eventos. Solo acepta clientes de red privada.
- `ReceiverCore`: máquina de estados (SetAVTransportURI, Play, Pause, Stop, Seek, volumen…).
- `ReceiverPlayer`: ExoPlayer que reproduce lo recibido.
- `ReceiverService`: servicio en primer plano (notificación "Apagar receptor"). Arranca solo al abrir OpenTV; con "Mantener visible con OpenTV cerrada" sigue activo.
- `ReceiverActivity`: pantalla del receptor (controles, motor de salida, TV destino, calidad, sincronía de audio).

## Motores de salida
1. **Automático**: transmisión activa → pantalla del celular; TV DLNA elegida → re-emitir; pantalla externa → externa; si no, celular.
2. **Pantalla del celular**: se ve en el celular (y se puede transmitir con los motores de siempre).
3. **Pantalla externa**: cable/pantalla secundaria (Presentation).
4. **Re-emitir a TV vieja**: ExoPlayer decodifica → H.264 (720p/1080p) + AAC → TS por HTTP → `DlnaController.play` a la tele. Reutiliza la cadena ya probada de la proyección DLNA.

## Qué probar (nada de esto está verificado en hardware)
1. Abrir OpenTV; en VLC/BubbleUPnP (otro celular o el mismo) buscar renderers: debe aparecer "OpenTV".
2. Enviar un mp4 por http: debe reproducirse en el celular (motor celular).
3. En la pantalla del receptor elegir la tele LG y motor "Re-emitir": comprobar imagen, sonido y sincronía (ajustar ± en "sincronía de audio").
4. Pausa, seek, volumen desde la app emisora.
5. Cerrar OpenTV: con "Mantener visible" activado debe seguir apareciendo.

## Límites conocidos
- Sincronía de audio aproximada (adelanto por defecto 300 ms, ajustable).
- Tras un seek puede quedar audio viejo unos segundos en re-emisión.
- Solo http/https; DRM no funciona.
- Permiso `CHANGE_WIFI_MULTICAST_STATE` y MulticastLock; algunos routers/AP filtran multicast.
- La compilación en Android no fue probada aquí: la API de audio de Media3 (TeeAudioProcessor) se escribió sin poder verificarla.
