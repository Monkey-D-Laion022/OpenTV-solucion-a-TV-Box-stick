# Ronda 11 (sobre el log de la ronda 10) — 6.8.1 / PKG 06.11

## Log de la PS3 (ronda 10)
- 720p60: presentación bajó de 19–20 ms a **14–16 ms** (mejora del escalado), pero con solo 2 buffers de pantalla y vsync un cuadro que pasa de 16,7 ms espera otro vsync: de ahí 30 y 20 fps. Además se escribía sobre el buffer que podía estar mostrándose.
- Cuadros no mostrados: ~18 % (imagenes 4281 vs mostradas 3518).
- **Pausas del flujo** (sin datos del teléfono) de 1,0–1,4 s: 23 en el log. Tras cada pausa llega una ráfaga de video y audio. El video se resuelve «último gana» (salta), pero el audio descartaba lo NUEVO cuando la cola pasaba de ~166 ms: quedaba audio viejo por delante de la imagen (desfase) y cortes.
- 1080p60: el teléfono entrega ~30 fps con cola de envío de 0,7–1,9 MB y búfer 86–118 ms; la PS3 presenta en 12–13 ms (sobra). Es producción/red del teléfono.

## Cambios
1. **PS3 triple buffer** (`NFB 3`): se dibuja en el libre; tolera 33 ms de jitter por cuadro sin perder vsync y elimina el dibujo sobre el buffer visible.
2. **PS3 audio**: ante cola > ~166 ms se salta lo viejo hasta dejar ~60 ms (en lugar de descartar lo entrante). El anillo acepta hasta casi 0,5 s.
3. Versión 6.8.1, PKG 06.11.

## Lo que sigue sin resolverse (honesto)
- Las **pausas de 1–1,4 s** vienen del teléfono o del Wi‑Fi, no del receptor. Para encontrar la causa hace falta el **log del teléfono** de la misma prueba (Ajustes → diagnóstico) con `lateTicks`, `backlog`, cola de envío y reintentos; probar también con la PS3 por cable y con el teléfono a 5 GHz cerca del router.
- 1080p60 sostenido depende del codificador del Redmi 14C bajo carga.

## Otras tecnologías
- DLNA (LG): sin cambios nuevos; se mantiene el replay de GOP de la ronda 9, pendiente de confirmar. TV base más antiguo: sin fuente verificada.
- Receptor para navegadores viejos: sigue como alternativa de emergencia a evaluar con una página de sondeo; no corresponde invertir hasta estabilizar la PS3.

## Probar
PS3 720p60 y 1080p60 (con «Mantener 60 fps» activado): fps mostrados, `presentar us`, saltadas, skew, audio_dropped. Pasar opentv.log y el log del teléfono.
