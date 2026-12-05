# Ronda 20 (app 6.10.5; PS3 PKG sin cambios 6.10.3 / SFO 06.18)
Resultado ronda 19: 1080p60 casi perfecto, 720p60 bien, Stremio con bajón temporal de FPS, corte al cambiar de app.
Cambios (solo teléfono):
1. TransmissionLocks: se piden WifiLock LOW_LATENCY (API>=29) y HIGH_PERF. Documentación Android: LOW_LATENCY solo actúa en primer plano y pantalla encendida; HIGH_PERF (API<34) sigue activo en segundo plano. En API 34+ HIGH_PERF se convierte en LOW_LATENCY, así que allí el límite es del sistema. Efecto NO medido en el Redmi 14C.
2. OtCongestion v3: recuerda el último tope sostenido 10 s y, tras un bache, sube un 25 % por paso (cada 2 s de calma) hasta ese tope; luego 12 %. Menos tiempo degradado tras picos de cola (Stremio, picos de 1080p60).
3. Tests: nuevo caso de recuperación rápida (todos OK en JVM).
Pendiente: causa exacta del corte al cambiar de app (no probada), telemetría cb_pct del PS3 siempre 0.
