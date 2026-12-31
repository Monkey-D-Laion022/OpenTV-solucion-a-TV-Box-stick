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
