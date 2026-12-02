# Ronda 18 (app 6.10.3, PS3 6.10.2 / PKG 06.17) – según el log de la 6.10.1
Hallazgos (log 760b3693):
- Señal Wi‑Fi del teléfono muy débil: 5745 MHz pero rssi -82 a -93 dBm (el "433 Mbps" es nominal). Para 1080p60 hace falta mejor que -65 dBm. Explica sendMax de 4-5 s, cortes y pausas del flujo.
- Con rssi ~-80 y cola vacía el enlace sostuvo 4,5-8,8 Mbit/s: el control de congestión funcionó, pero un solo corte hundía el tope hasta el piso (800 kbit/s) => imagen degradada.
- Presentador colgado de nuevo (mostradas clavadas en 4415 durante 40 s), ahora con etapa=14, es decir DENTRO de gcmSetFlip (ni siquiera quitando gcmSetWaitFlip). rsxTO=0 flipTO=0.
Cambios:
- PS3: perro guardián del presentador (si una etapa dura >1,5 s se abandona el hilo y se crea otro que presenta con gcmSetFlipImmediate + escalado CPU; máx. 3 reinicios; log "presentador colgado..." y contador reinicios=).
- Emisor: OtCongestion v2 (capacidad = pico entregado en 10 s con cola; un corte puntual baja solo 15 %; piso 1,5 Mbit/s; sube +12 % cada 3 s sanos).
Sin verificar en hardware; Android no compilado aquí (proto probado en JVM).
