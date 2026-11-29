# Ronda 12 (sobre el log de la ronda 11) — 6.8.2 / PKG 06.12

## Hallazgos del opentv.log (PS3, 6.8.1)
1. **Tope de 30 fps en 1080p**: la PS3 respondía ACCEPT con `fps=30` cuando la oferta supera 720p (`fps1080=30` por defecto y en `opentv.cfg.example`). Por eso «1080p60» salía siempre a 30 fps, con o sin «Mantener 60 fps». Era un tope del receptor, no del teléfono ni del decodificador.
2. **Audio**: el contador `sub` son bloques de audio vacíos (miles por sesión: 2.235 ≈ 12 s). El audio llega a ráfagas (Wi‑Fi/TCP) y se consumía apenas llegaba, sin colchón.
3. **Pausas del flujo** de 1,0–1,9 s cada ~10 s (7 en 70 s). Con el control de bitrate sin freno (cambios casi cada segundo y `setParameters` en un codificador de hardware MediaTek) es la causa más probable; no confirmada sin log del teléfono.
4. **Skew A/V** pasó de ±30 ms a +900 ms y se quedó: el PTS del audio capturado se contaba por muestras y, si AudioRecord descarta muestras por atraso del hilo, queda atrás del reloj del video.
5. Presentación: 14–16 ms por cuadro en 720p; con triple buffer (ronda 11) ya no hay miss de vsync por jitter.

## Cambios
- **PS3**: sin tope de fps sobre 720p (`fps1080cap=` en opentv.cfg, opcional; un `fps1080=30` viejo se ignora). Colchón de audio de ~80 ms (arranca y re‑arranca tras vaciarse), salto de audio viejo si la cola pasa de 250 ms. Versión 6.8.2, PKG 06.12.
- **Teléfono**: control de bitrate espaciado (mín. 8 informes entre cambios suaves/subidas, 3 entre bajadas fuertes); PTS del audio capturado reanclado al reloj cuando el atraso pasa de 150 ms; «Mantener 60 fps» (ronda 10).
- Pruebas JVM: StreamHub, protocolo/adaptación (incluye test nuevo de espaciado) y «Mantener 60 fps» en verde (27).

## Riesgos honestos
- **1080p60 sobre la PS3 no estaba probado de verdad** (siempre se pidió 30). Ahora llegará 60: el decodificador cellVdec puede no sostener nivel 4.2 a 60 fps. Mirar `errDec`, `AUDONE`, `veredicto` y `fps mostrados`; si falla, `fps1080cap=30` en opentv.cfg lo vuelve al comportamiento anterior.
- Las pausas por Wi‑Fi pueden seguir: si persisten, hace falta el log del teléfono y probar la PS3 por cable.
- El código Android no se compiló aquí (sin SDK Android).

## Probar
PS3 1080p60 y 720p60, con y sin «Mantener 60 fps»: `fps mostrados`, `presentar us`, `sub` (debe bajar mucho), `skew`, `pausas>1s`.
