# Home (Home 2 = «OpenTV Home») — ronda 36 · NO compilado aquí (sin Android SDK): compila `build.yml`
Siguen los DOS homes en el build (v3 «prueba» y Home 2). La unificación es un portado de funciones, de a una.

## Cambios en Home 2 (ronda 36)
- **Micrófono**: ahora reconoce DENTRO de la app (SpeechRecognizer + permiso RECORD_AUDIO, igual que el v3). Respaldo: la vía por actividad de reconocimiento. «Usar el asistente del sistema» queda apagado por defecto (clave nueva; el valor viejo se ignora).
- **Entradas**: eliminada (pantalla, navegación y alias de voz).
- **Logo**: se dibuja el original de la app (cuadrado oscuro + triángulo turquesa), no la estrella. Nombre visible: OpenTV.
- **Personalización** (Ajustes > Pantalla): temas Aurora, Atardecer, Menta, Ámbar, Océano, Rosa, Esmeralda y **Legacy** (colores originales de OpenTV: fondo 0B0F1A, superficie 151B2B, acento turquesa 4FD1C5), más «Negro puro».
- **Datos reales** (se quitaron las películas y canales de ejemplo):
  - En vivo: lista M3U (Ajustes > Contenido). Se parsea con `M3uParser` (con prueba). Sin lista, avisa cómo cargarla.
  - Seguir viendo: avance de lo que se reproduce en el player del home (se guarda al salir; retoma donde quedó).
  - Descubrir / Tendencias / Próximos estrenos: catálogo TMDB que la app ya descargó (cache); es solo información: abre un detalle, no reproduce.
  - Notificaciones de ejemplo: vacías hasta portar las reales del v3.
- Sin cambios en IPTV, DLNA, Miracast, PS3, ScreenResizer, PrefsResizeStore, Shizuku, 16:9 ni CatalogLogicTest.

## Limitaciones
- Seguir viendo NO ve lo que se mira en otras apps (Netflix, etc.): eso necesita el servicio de notificaciones del v3 (pendiente de portar).
- El player del home usa HLS/DASH solo si el módulo está en el APK (lo está por :app).
- Clon táctil AndroidTV archivado en docs/referencia (no se compila).

## Ronda 37 (app 6.12.0)
- **Dos micrófonos**: el de la barra = asistente (ejecuta comandos); el del buscador = dictado (solo escribe el texto en la búsqueda). Ruta nueva `dictate`.
- **Los tres homes dentro de la app**: cartel de bienvenida al primer uso (Legacy / Home 2 / Home 3). Se cambia en Ajustes > Sistema (Legacy), en Ajustes > Sistema > «Cambiar de home» (Home 2). Un solo ícono: Home 2 y Home 3 ya no tienen ícono propio.
- El home elegido se abre al tocar el ícono o el botón Inicio; los accesos internos de los homes (IPTV, Conexiones…) siguen abriendo la pantalla pedida sin rebotar.
- Home 2 depende de `withNova=true` (viene activado); sin él, el cartel lo marca «No incluido».

## Ronda 38: homes como "apartado visual"
- Las funciones se **portan** entre homes; no se borra ninguno. Cambiar de home no pierde funciones del otro.
- Home 3 ahora tiene la fila "Funciones de Home 2" (Descubrir, En vivo, Buscar, Asistente de voz, Personalización) que abre el Home 2 con `nova_route`.
- Home 2 ahora tiene accesos a Receptor, Perfiles, Leer notificaciones y Protector de pantalla, y muestra las notificaciones y el "Seguir viendo" de otras apps que el Home 3 lee (puente `CrossHomeBridge`, prefs `opentv_bridge`).
- Se registraron en el manifest `OpenTvNotificationService` y `OpenTvDreamService` (antes inertes). Requieren que el usuario habilite el acceso en Ajustes de Android.
- Panel de conexiones en los tres homes: sin conexión lista las formas de conectar; con conexión muestra "Conectado por…".
- El selector inicial muestra ilustraciones esquemáticas (no capturas reales) de cada home.

## Ronda 39: una sola app, homes como portada
- `FunctionHostActivity`: abre directo cualquier pantalla de función (IPTV, DLNA, Miracast, receptor…) SIN pasar por el Inicio Legacy; Atrás vuelve al home de origen. Home 2 y Home 3 usan esto.
- Panel «Funciones de OpenTV» (Legacy y Home 3) con las mismas funciones: Descubrir, En vivo, Buscar, Asistente de voz, Personalización, Perfiles, Notificaciones, Ajustes restringidos, Protector, Receptor y Cambiar de Home. Descubrir/En vivo/Buscar/Voz/Personalización están implementadas dentro del módulo Home 2 y se abren desde ahí (con Atrás al home de origen); todavía conservan el aspecto de Home 2.
- Cada conexión tiene su propio mosaico con ícono en los tres homes; se quitaron las tarjetas agrupadas del Home 2.
- Lector de notificaciones: viene desactivado y se habilita al pedirlo; en Android 13+ instalada fuera de Play hay que usar «Permitir ajustes restringidos».
