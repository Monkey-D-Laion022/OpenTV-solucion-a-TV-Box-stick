# PS3 — variantes (ronda 33). NADA de esto está verificado en una PS3.

## A. PKG propio (OpenTV Receptor 6.10.7, SFO 06.21) — reproductor IPTV propio
Hallazgo: el PKG ya traía un modo «HTTP» (botón △, necesita `opentv.cfg`) que lee el canal IPTV del teléfono, pero pedía `/live.ts` a secas y el servidor IPTV solo responde bajo `/<código>/` (acceso corto = `/tv`). Siempre daba 404. Ahora pide `<path>/live.ts`.
`opentv.cfg` en `/dev_hdd0/game/OPENTV001/USRDIR/` (texto):
```
host=IP_DEL_CELULAR
port=8080
path=/tv
```
(`path` por defecto es `/tv`; con acceso largo usá `/CODIGO`; el puerto y el código salen en OpenTV > IPTV.) Después: abrir el PKG, △. Es el mismo decodificador y el mismo TS que el modo Link; no agrega ganancia de rendimiento, solo evita el emparejado cifrado.
Sin cambios de decodificación respecto de 6.10.6 (cierre ordenado de audio de la ronda 28 incluido).

## B. Movian «Movian Media Center» como destino DLNA (sin código nuevo)
Qué se sabe: Movian publica UPnP MediaRenderer:2 (AVTransport, RenderingControl, ConnectionManager). Prueba:
1. PS3 y celular en la misma Wi‑Fi/red; abrir Movian (queda escuchando).
2. OpenTV > DLNA: buscar dispositivos; debería aparecer «Movian Media Center». Elegir **720p60** y transmitir.
3. Mirar si Movian abre el video y si hay audio. Anotar el log de DLNA de OpenTV (SetAVTransportURI/Play y respuestas).
Riesgos: Movian pide URLs con tipo MIME conocido; OpenTV DLNA ofrece TS/MP4 en vivo (live.ts/live.mp4); si no reproduce, el log dirá cuál SOAP falló. Es solo una prueba: no se cambió el DLNA (está cerrado).

## C. Plugin Movian «OpenTV» (carpeta `receivers/ps3/movian-plugin/opentv/`)
Lista el canal IPTV de OpenTV (lee `/plain.m3u`; si falla, usa HLS/TS/MP4 fijos). Ver su README. Escrito contra la API ecmascript de Movian sin poder probarlo; solo consume las URL que IPTV ya publica (no toca IPTV).

## D. Variante extra: Movian como reproductor puro con `plain.m3u`
Si el plugin C no carga, Movian suele poder abrir directamente una URL: `http://IP:PUERTO/tv/live.ts` desde su «Abrir URL». Mismo flujo, sin plugin.

## Orden de prueba sugerido (una sola ronda)
B (1 min) → D → C → A. Si B o D andan, A y C son innecesarios.
