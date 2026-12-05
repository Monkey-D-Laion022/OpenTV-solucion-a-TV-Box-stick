# Ronda 19 (app 6.10.4, PS3 6.10.3 / PKG 06.18) – según el log de la 6.10.2
Hallazgos (log ed1fb541):
- 1080p: el teléfono codificó ~30 fps TODO el tiempo con red perfecta (cola 0, sendMax 2-6 ms, rssi -75..-80). Causa: FpsGovernor del OpenTV Link ignoraba "Mantener 60 fps" y bajó a 30 tras el arranque (enc 13-26) y no volvió a subir. 720p, con la misma red, sí dio 60 fps.
- Los kbit/s "producidos" bajos (230-280) son pantalla quieta con CBR; el tope del control (10000/6000) es un techo, no un objetivo.
- PS3: el presentador se colgó otra vez dentro de gcmSetFlip (etapa 14) tras ~4439 cuadros (3.ª vez con 4400-4900 cuadros: sospecha vuelta del búfer de comandos de 1 MiB, ~236 B/cuadro). El perro guardián lo recuperó, pero el flip inmediato no actualiza gcmGetFlipStatus: cada cuadro esperaba 100 ms (flipTO=866) => 8,8 fps y por eso el 720p "andaba muy mal" (la fuente llegaba perfecta a 60).
Cambios:
- Emisor: gobernador del Link con piso = fps pedidos (nunca baja a 30; ante sobrecarga solo recorta bitrate); TEL: incluye gov=<fps>/<causa>.
- PS3: en modo flip inmediato el ritmo se marca por tiempo (16 ms) sin esperar gcmGetFlipStatus; cola de comandos RSX 8 MiB (fallback 1 MiB) con log "cola de comandos RSX: N KiB"; telemetría cb=% (uso del búfer: si el próximo cuelgue ocurre a cb≈0-1 % tras vuelta, confirma la hipótesis).
Sin verificar en hardware; Android no compilado aquí.
