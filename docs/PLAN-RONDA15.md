# Ronda 15 (v6.10.0, PKG 06.15)
Causa encontrada en el log de la ronda 14:
- Congelamiento de ~30 s del presentador (mostradas clavadas en 4916 mientras videoIn subía): `wait_finish` esperaba 33000 x usleep(30); usleep en la PS3 duerme >=1 ms, así que el "tope de 1 s" era ~30 s. Ahora los topes son en tiempo real (RSX 60 ms, flip 100 ms); 3 esperas RSX seguidas => vuelve a CPU.
- Pérdida de imágenes por el buzón de 1 sola imagen (73 % mostradas vs decodificadas en 720p): ahora cola FIFO (NPIC 6, QMAX 3), 1 imagen por vsync, colchón de hasta 40 ms.
- Presentador con prioridad 800 (antes 1001, igual que el hilo principal).
- Telemetría nueva: línea `presentador:` (etapa, edad, cola, rsxTO, flipTO) y líneas `TEL:` enviadas por el teléfono cada segundo (trama DIAG 0x33): enc, ren, kbps, cola de envío, sendMax/lentas/hueco del socket, tarde, backlog, audio, térmico, temperatura batería.
- Hallazgo del lado del teléfono (sin resolver): en la ráfaga de 720p el audio y el video del teléfono caen juntos (~10/s) y luego llegan a 68/s: indica que el teléfono/Wi‑Fi deja de entregar. Las líneas TEL: dirán si es el socket (sendMax/hueco), el codificador (enc/tarde/backlog) o térmico.
Sin verificar en hardware; el código Android no se compiló aquí.
