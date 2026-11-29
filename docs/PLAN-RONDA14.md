# Ronda 14 (sobre el log de la ronda 13) — 6.9.0 / PKG 06.14

## Lo que confirma la telemetría `red:` (PS3 6.8.3)
- **La red ya no es el problema**: hueco máximo entre lecturas del socket 30–290 ms (una sola vez 773 ms; 3,2 s al arrancar). Las pausas de 1–5 s de las rondas 11–12 desaparecieron: eran bloqueos del hilo principal de la PS3 (disco/log/decodificador) que cerraban la ventana TCP. El hilo lector las eliminó.
- El anillo de recepción rara vez pasa de 100 KB; los picos de 1–1,9 MB son fotogramas clave grandes de 1080p, no retraso.
- Audio: llega a ~49 cuadros/s (antes 42): la pérdida en origen se corrigió.
- **720p60**: llegan ~59 fps pero se muestran 40–55 (media ~48); `imagenes` − `mostradas` ≈ 1.300 cuadros decodificados y no presentados. Cuello = presentación por CPU: 14–16 ms por cuadro (copia de 8 MB a la memoria de video + escalado 1,5x) y la PPU compartida con audio/red.
- **1080p60**: tramos limpios a 60 fps (decodifica y presenta sin problema) y un tramo de ~30 s en que el teléfono entregó ~15 fps y poco audio con la red libre (anillo vacío): producción del teléfono bajo carga (Play TV Premium), no de la PS3.

## Cambios
- **PS3: escalado por hardware (RSX)**. El RSX lee el ARGB de la memoria principal (mapeada una vez con `gcmMapMainMemory`) y lo escala con filtro bilineal al framebuffer: la PPU deja de copiar 8 MB por cuadro. Coste de PPU ≈ 0; mejora la calidad del 720p→1080p (antes vecino más cercano). **SELECT** alterna RSX/CPU en vivo (por si el RSX diera una imagen incorrecta); el log registra `escalado por RSX …` al iniciar. Si el mapeo falla se usa la CPU automáticamente.
- Versión 6.9.0, PKG 06.14. Sin cambios en el teléfono salvo lo de la ronda 13.

## Riesgos honestos
- **El escalado por RSX nunca se ejecutó en una PS3** (se programó con la API de PSL1GHT sin poder probarlo). Si la imagen sale mal o negra, pulsar SELECT vuelve al camino por CPU; pasame el log.
- Si el teléfono sigue entregando pocos cuadros bajo carga (Play TV Premium), el límite es del teléfono: la captura/codificación compite con la app que se está transmitiendo.

## Probar
720p60 y 1080p60: `fps mostrados` vs `videoIn`, `presentar us` (debería bajar a ~5 ms), `imagenes−mostradas`, líneas `red:`; probar SELECT para comparar RSX vs CPU.
