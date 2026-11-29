# Ronda 13 (sobre el log de la ronda 12) — 6.8.3 / PKG 06.13

## Log (PS3 6.8.2)
- 1080p60 sin tope: ~50 fps promedio de llegada, muestra casi todo (presentar 12–16 ms), 0 errores de decodificación. Mejor que 720p.
- 720p60: flujo irregular, pausas de 2–4,9 s, 8–40 fps mostrados.
- Pausas del flujo: 1,5–4,9 s (8 en 90 s). `sub` (bloques de audio vacíos) sigue subiendo; el audio llega a ~42 cuadros/s en vez de 46,9 (se pierde ~10 % en origen).
- El teléfono reporta producción de hasta 15 Mbit/s con control de 4,5: ráfagas (un clave por segundo a 1080p60).

## Cambios
- **PS3**: hilo lector de red con anillo de 4 MB y SO_RCVBUF de 512 KB (el decodificador/audio/dibujo ya no cierran la ventana TCP); registro en disco asíncrono (antes abría/cerraba 2 archivos por línea en el hilo de red); línea nueva `red: hueco max entre lecturas del socket … anillo max … lleno …` en el log para saber de qué lado están las pausas.
- **Teléfono (OpenTV Link)**: un clave cada 3 s en vez de 1 s; audio capturado con prioridad de audio y búfer de ~0,5 s.

## Cómo leer el próximo log
- `hueco max` alto con anillo casi vacío → la pausa viene del teléfono/Wi‑Fi.
- `anillo lleno` > 0 o anillo grande → el consumidor de la PS3 es lento.

## Límites
- Sin ver el log del teléfono no puedo asegurar el origen de las pausas; esta ronda agrega la telemetría para decidirlo.
- Android no se compiló aquí; PS3 no se probó en consola.
