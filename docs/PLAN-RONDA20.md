# Ronda 20 (app 6.10.5; PS3 PKG sin cambios 6.10.3 / SFO 06.18)
Resultado ronda 19: 1080p60 casi perfecto, 720p60 bien, Stremio con bajón temporal de FPS, corte al cambiar de app.
Cambios (solo teléfono):
1. TransmissionLocks: se piden WifiLock LOW_LATENCY (API>=29) y HIGH_PERF. Documentación Android: LOW_LATENCY solo actúa en primer plano y pantalla encendida; HIGH_PERF (API<34) sigue activo en segundo plano. En API 34+ HIGH_PERF se convierte en LOW_LATENCY, así que allí el límite es del sistema. Efecto NO medido en el Redmi 14C.
2. OtCongestion v3: recuerda el último tope sostenido 10 s y, tras un bache, sube un 25 % por paso (cada 2 s de calma) hasta ese tope; luego 12 %. Menos tiempo degradado tras picos de cola (Stremio, picos de 1080p60).
3. Tests: nuevo caso de recuperación rápida (todos OK en JVM).
Pendiente: causa exacta del corte al cambiar de app (no probada), telemetría cb_pct del PS3 siempre 0.

## Ronda 20 (resultados) -> app 6.10.6
Log: PS3 sana (rsxTO=0, flipTO=0, reinicios=0, presentar ~1.5 ms, anillo nunca lleno, errDec=0). Los bajones coinciden con rssi -83..-91 dBm en 5 GHz: escrituras lentas de 400-900 ms, cola hasta 784 KB y descartes del emisor (drop 1500-2800). La pantalla mostraba solo "cuadros descartados" del receptor (0) y la cola instantánea.
Un corte de ~26 s en el teléfono (TEL se detiene 6834) y reanudación tardía: causa NO probada.
Cambio: la pantalla muestra aviso de señal Wi-Fi débil (< -80 dBm) y los cuadros descartados por el emisor.

## Ronda 21 (resultados) -> app 6.10.7, PS3 6.10.4 / PKG 06.19
Log: la PS3 sana otra vez (rsxTO=0, flipTO=0). Con RSX o CPU el presentador muestra 59,9 fps en ambos: los bajones coinciden con la red, no con SELECT.
Hallazgo: cola de envío 0 KB y sendMax 3 ms mientras la PS3 recibía ~2 cuadros/s durante ~40 s => el búfer de envío del núcleo (varios MB) escondía el retraso. Búfer 529 ms con cola 499 KB en una captura.
Arranque: el tope arrancaba en 10 Mbit y colapsaba a -85 dBm; sierra 4->8->colapso en todo el log.
Cambios APP: SO_SNDBUF 192 KB; cola de salida 512 KB; OtCongestion arranca en 5 Mbit, recuerda el punto de colapso (failCap) y cerca de él sube despacio (+5 %) y lejos rápido (+25 %).
Cambios PS3: salida ordenada con botón PS (detiene presentador, espera GPU, para audio, desregistra callback, vuelca registro) y registro de TODOS los eventos sysutil (menú PS, XMB) para diagnosticar. Causa del cuelgue con botón PS NO confirmada (el log no registró la salida).

## Ronda 22 (resultados) -> app 6.10.8, PS3 6.10.5 / PKG 06.20
Botón PS: el log (eventos del sistema, agregados en 6.10.4) muestra 0x121 (XMB empieza a dibujar) y 0x131 (menú abierto) y NINGÚN cuadro presentado después; 196 s más tarde, al elegir «Salir», llegan 0x101/0x11 y la salida ordenada termina bien ("salida lista", 3 veces). Causa más probable del "cuelgue": con la imagen quieta el presentador no hacía flips, y el XMB solo se dibuja sobre cuadros que la app sigue presentando. Corrección: con menú del sistema abierto se presenta a ritmo de pantalla y en reposo se re-presenta el último cuadro cada 100 ms. Sin probar en hardware.
Señal débil: sesión Stremio -87..-90 dBm: tope clavado en el piso 1,5 Mbit, sendMax p90 ~1 s, 3423 descartes del emisor; 1080p60 PlayTV -83 dBm: fps mediano 55, tope mediano 5,7 Mbit. Es límite físico del enlace; la pantalla ahora muestra el tope REAL aplicado (antes mostraba el del controlador, 10000, aunque el tope fuera 1500).
Sesiones cortas con ts 0-22 KB = reconexiones del usuario al cambiar de resolución.
