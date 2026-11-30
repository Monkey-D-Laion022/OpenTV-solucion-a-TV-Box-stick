# Ronda 15b (v6.10.1, PKG 06.16) – según el log de la 6.10.0 con telemetría TEL:
Hallazgos (log 92fcbe29):
- El teléfono NO es el cuello de botella: enc=60, ren=60, tarde~0, backlog 1-2, térmico 0, batería 35-39 °C.
- El cuello es el ENVÍO por red: con video real la cola de envío llega a 2-4 MB, sendMax 0,7-1,7 s, y lo realmente entregado (env) es ~2-5 Mbit/s mientras el control pide 10 Mbit/s.
- Cada descarte de la compuerta pedía un fotograma clave: cientos de peticiones/s => ráfagas de hasta 40 Mbit/s (kbps=40820) que empeoran la cola.
- PS3: red sana (anillo chico, huecos <300 ms), presentar 1,6 ms con RSX. Pero el presentador quedó trabado hasta 77 s dentro de present_img sin que venciera ningún tope (rsxTO=0 flipTO=0).
Cambios:
- Emisor: OtCongestion (tope de bitrate = 85 % de lo entregado cuando cola>256 KB o escritura>300 ms; sube +10 % cada 4 s sanos), bitrate efectivo = min(receptor, congestión); OtKeyFrameLimiter (1 petición cada 2 s); cola de envío 4 MB -> 768 KB; TEL: ahora incluye cap=.
- PS3: se quitó gcmSetWaitFlip (la GPU esperando el flip llenaba el búfer de comandos y bloqueaba al presentador); etapas finas del presentador (11 blit, 12 CPU, 13-15 flip, 16 overlay); al reiniciar el flujo vuelve al escalado RSX.
Sin verificar en hardware; Android no compilado aquí (solo las clases de proto probadas en JVM).
