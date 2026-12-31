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

## Ronda 26 (DLNA al LG, informe del 2026-12-08) -> app 6.10.11
Sin log adjunto: análisis con las 5 capturas y el código.
1. 720p60 salía en 1080p30: `preferRemembered` ponía primero el formato que ya había funcionado en ese televisor (el genérico 1080p30) y `onOffer` cambiaba el preset del canal, pisando el perfil elegido. Verificado con prueba (con perfil 720p60 y 1080p30 recordado: antes 1080p30, ahora 720p60). Además la orden SetAVTransportURI/Play usa 20 s de espera (el LG daba SocketTimeout a los 6 s aunque ejecutaba la orden; el reintento reiniciaba el flujo).
2. Teléfono lento / codificador 24-33 ms p50 con picos de 51 ms a 60 fps (presupuesto 16,6 ms): el codificador de hardware del Redmi 14C trabaja al límite en 1080p60; el bucle de dibujo (FramePump) ya es mínimo (un clear + un cuadrilátero por cuadro). El aviso de «27 s sin cuadros» coincide con una congelación del teléfono entero (las medidas de ese mismo cuadro son contradictorias: 60 fps codificados y último cuadro hace 27 s). Causa NO determinada sin log; no se cambió el motor.

## Ronda 27 (DLNA al LG, 720p60 con Play TV Premium) -> app 6.10.12
Capturas: gobernador a 30 fps por «dibujado (GPU o bomba) no llega», 149-154 tics atrasados, codificador p50 31-34 ms con picos 92-128 ms, enlace al 75 %. «Mantener 60 fps» (Ajustes > Sistema) está desactivado por defecto: con él el gobernador no baja de 60.
Cambio: el contexto EGL de la bomba pide prioridad ALTA de GPU (EGL_IMG_context_priority) si el equipo la ofrece; el resultado se muestra en la pantalla («Prioridad de GPU: ALTA concedida / no concedida / no ofrecida») para saber si el Redmi 14C la concede. El codificador ya usaba prioridad de tiempo real. Sin medir en hardware; el motor es compartido con IPTV (efecto esperado: neutro o mejor).

## Ronda 28 (2026-12-09)
- REVERTIDO el cambio de prioridad de GPU (EGL_IMG_context_priority) de la ronda 27: `FramePump.kt` y `CapturePipeline.kt` quedan idénticos a la ronda 26. IPTV no se toca.
- Revisado el ZIP "Ronda27" de rea (DeepSeek, base 6.10.11). No se incorporó nada de Android/DLNA/Miracast: sus cambios atacan hipótesis (SSDP, TRANSITIONING infinito, cabeceras por User-Agent, puerto RTP) y no los síntomas medidos (encoder/GPU saturados, governor a 30 fps).
  Además su cambio en ProfileSelector quitaría el respaldo 1080p30 del perfil genérico, y su `liveClients` marcaría como corte una sesión HLS.
- Incorporado solo `audio_shutdown()` del receptor PS3 (cierre ordenado de audio antes de salir al XMB; el hilo de audio usa espera de 20 ms, el join no puede colgarse). PKG 6.10.6, compila y verifica; sin probar en consola.

## Ronda 29 (2026-12-09) — Miracast 1080p60 forzado
- M3 real del LG 42LB5800-SB (diagnóstico del usuario): `wfd_video_formats: 40 00 01 08 00019CFF ...` → perfiles CBP+CHP (máscara 3), **solo nivel 4.1** (máscara 0x08), CEA sin el bit 8 (1080p60); 53 modos declarados, ninguno 1080p60.
- Hasta ahora «Forzar 1080p60» pedía siempre el nivel 4.2 (0x10), que el LG no declara. Ahora pide el nivel más alto que el televisor SÍ declara (0x08 en el LG). Es un experimento: el SPS del flujo sigue diciendo 4.2 y el LG puede ignorarlo o rechazarlo. Si lo rechaza en M4, vuelve solo al mejor modo declarado (720p60).
- Prueba JVM aislada con el M3 real: forzado → 1920x1080p60 nivel 0x8. Tests de WfdSourceTest actualizados/agregado. No tocado: IPTV, DLNA, PS3.

## Ronda 30 (2026-12-09) — Miracast 1080p60 confirmado en el LG + «Audio solo en TV»
- Prueba física (ronda 29, LG 42LB5800-SB, «Forzar 1080p60» con nivel 4.1): M4 aceptado 1920x1080p60, SETUP/PLAY OK, 155 s sin cortes, 0 errores de envío, codificación ≈60,0 fps promedio (59,5–62,9). El usuario vio en el LG «1920x1080, 60 Hz», sin retraso apreciable. Los diagnósticos confirman lo que ENVÍA el teléfono; lo que muestra el LG lo juzga la vista (el televisor no informa FPS).
- Nuevo: `WfdSourceStreamer` usa `SoloTvAudio` (mismo interruptor que IPTV/Link): silencia el teléfono mientras el audio suena en el televisor y restaura el volumen al cortar. Botón en la pantalla Wi‑Fi Display (modo transmitir). Sin compilar Compose/Android aquí.

## Ronda 31 (2026-12-12) — Miracast: selector de calidad y telemetría
- Informe físico (ronda 30): Miracast forzado 1080p60 con sonido funciona y el audio solo suena en el TV, pero «anda medio tildado» y el usuario sospecha ≤30 fps reales. No hay medición del lado del televisor.
- Nuevo `WfdQuality` (Automática, 1080p60 forzado, 720p60, 1080p30, 720p30, 480p30): se traduce a los parámetros que ya tenía `WfdFormatChooser` (tope, fluidez, forzado); sin lógica de negociación nueva. Verificado con el M3 real del LG: AUTO→720p60, FORZADO→1080p60 nivel 4.1, HD60→720p60, FHD30→1080p30, HD30→720p30, SD30→480p.
- Telemetría en el registro cada 5 s: mínimo de cuadros/s codificados por segundo, segundos por debajo de 50, pico de Mbit/s enviados, cola del codificador y tics atrasados. Solo lectura; no cambia la transmisión.
- NO se cambió el bitrate ni el envío RTP (sin pacing): primero hay que saber si el tildado viene del teléfono (codificador), de la red (UDP sin retransmisión) o del decodificador del LG.

## Ronda 32 (2026-12-12) — Miracast: medir y no amplificar pérdidas
- Datos físicos (LG 42LB5800-SB, ronda 31): 1080p60 forzado: codificación 56–58 fps promedio, mínimos por segundo de 23–40 en algunos tramos, cola del codificador con saltos a 16–21 cuadros, tics atrasados 1→161 en 85 s, bitrate medio ≈9 Mbit/s con picos 8–17,8 (pedido 10). 720p60: 59–62 fps, tics atrasados ≈0, pico de cola a 21 cuadros una vez; picos 6–10 Mbit/s. El teléfono sostiene ~60 fps en 720p60; el tildado visible apunta a la radio/red o al televisor.
- Hipótesis (NO confirmada): Wi‑Fi Direct y la conexión al router comparten la radio del teléfono (router a −85 dBm); `send()` UDP se bloquea durante esos huecos y el codificador acumula cola.
- Cambios (solo Miracast; IPTV/DLNA/PS3 intactos): (1) telemetría: envíos UDP lentos (≥10 ms) y el peor, pedidos M7 de cuadro clave del TV y cuántos se atienden; (2) los pedidos de cuadro clave se atienden como máximo uno cada 1,5 s (evita ráfagas de cuadros clave en cascada); (3) aviso en pantalla: desconectar el Wi‑Fi del router durante Miracast.
- Sin tocar bitrate ni pacing RTP hasta ver esas mediciones.

## Ronda 33 (2026-12-26) — Miracast: cierre de etapa (solo código WFD)
- M4 declara como «nativo» el modo realmente elegido (antes 00 = 640x480p60). Hipótesis para el «720p 50 Hz» del OSD del LG; NO verificado: si sigue en 50 Hz, es del OSD/región del televisor.
- 1080p60 forzado: bitrate limitado a 6 Mbit/s solo en el camino WFD (el preset compartido con IPTV no se toca).
- Si la captura termina (pantalla apagada/bloqueada, tubería caída), se cierra la sesión Miracast con aviso en vez de quedar sin video.
- La pantalla de Miracast mantiene la pantalla encendida mientras dura la sesión.
- IPTV, DLNA, PS3 y archivos compartidos (FramePump, CapturePipeline, IptvPreset) sin cambios.

## Ronda 34 (2026-12-26) — PS3: variantes (ver docs/PS3-VARIANTES.md)
- PKG 6.10.7 (SFO 06.21): el modo HTTP (△) pedía `/live.ts` sin el código del servidor IPTV (404); ahora usa `path=` de opentv.cfg (por defecto `/tv`).
- Plugin Movian en `receivers/ps3/movian-plugin/opentv/`; guía de prueba DLNA contra «Movian Media Center».
- Sin cambios en Android.

## Ronda 35 (2026-12-30) — base 33+34, app 6.10.19; ambos homes siguen; clon archivado (ver docs/HOME-UNIFICADO.md)

## Ronda 36 (2026-12-31) — Home 2: micrófono, sin Entradas, logo, temas/Legacy, datos reales (ver docs/HOME-UNIFICADO.md). App 6.11.0.
