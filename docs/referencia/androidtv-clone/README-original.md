# Android TV Home — Clon Táctil en Kotlin (Jetpack Compose)

Clon limpio y modular en **Kotlin + Jetpack Compose (Material 3)** de **Android TV Home** (`com.google.android.tvlauncher` v7.7.15-968255986-f), adaptado con soporte **táctil completo** para ejecutarse en teléfonos Android o integrarse dentro de otra aplicación.

## Origen e inspección (REA)
Extraído e inspeccionado a partir del bundle `androidtv.apkm` (`base.apk` + splits de idioma y densidad):
- **Paquete original**: `com.google.android.tvlauncher` (`minSdk 29`, `targetSdk 36`, 149 clases propias + Leanback).
- **Paleta y recursos**: colores reales extraídos de `resources.arsc` (`#0F0F0F`, `#202124`, `#212121`, `#E8EAED`, `#10A0E4`, `#E4332D`), textos en español de `split_config.es.apk` e ícono original `ic_launcher.png`.

## Estructura del proyecto

```text
app/src/main/
├── AndroidManifest.xml                  # Launcher táctil para móvil
├── res/
│   ├── mipmap-xxxhdpi/ic_launcher.png   # Ícono original extraído del bundle
│   └── values/{colors,strings,themes}.xml
└── java/com/clone/androidtv/
    ├── MainActivity.kt                  # Entry point + TvLauncherRoot
    ├── model/TvModels.kt                # Modelos de pestañas, apps, canales, EPG, ajustes
    ├── data/
    │   ├── TvLauncherState.kt           # TvLauncherViewModel + repositorio reactivo
    │   └── DeviceAppsManager.kt         # Carga y lanzamiento real vía PackageManager
    └── ui/
        ├── theme/{Color,Theme}.kt       # Paleta Material 3 oscura de Android TV
        ├── components/
        │   ├── TopBar.kt                # Barra superior, reloj, cuenta y pestañas deslizables
        │   ├── FeaturedCarousel.kt      # Carrusel hero con swipe (HorizontalPager)
        │   ├── FavoriteAppsRow.kt       # Fila de apps favoritas con reordenamiento táctil
        │   └── ChannelRowSection.kt     # Filas de canales con menú contextual por toque largo
        ├── screens/
        │   ├── HomeScreen.kt            # Inicio (Carrusel + Favoritas + Seguir viendo + Canales)
        │   ├── DiscoverScreen.kt        # Descubrir con filtros por género y grilla táctil
        │   ├── LiveEpgScreen.kt         # Guía TV en directo (EPG) con scroll sincronizado
        │   ├── AppsScreen.kt            # Apps TV, apps reales del dispositivo y Play Store
        │   ├── LibraryScreen.kt         # Mi lista y compras/alquileres
        │   ├── EntityDetailsScreen.kt   # Detalle de película/serie, reparto y acciones
        │   └── FullScreenPlayerScreen.kt# Reproductor Media3 ExoPlayer táctil (doble toque ±10s)
        └── sheets/
            └── SidePanels.kt            # BottomSheets: Buscar, Entradas, Notificaciones, Ajustes, Cuentas, Onboarding, Tutorial y QR
```

## Soporte táctil implementado
- **Navegación por pestañas y scroll**: barra superior deslizable horizontalmente (`Inicio`, `Descubrir`, `En directo`, `Aplicaciones`, `Biblioteca`) con transiciones `Crossfade`.
- **Carrusel**: gestos de deslizamiento lateral (`HorizontalPager`) con auto-avance y botones táctiles.
- **Apps favoritas y canales**: toque corto para abrir/ver detalles; **pulsación larga** para reordenar apps favoritas, añadir/quitar de *Mi lista*, mover canales arriba/abajo u ocultarlos.
- **Guía EPG en directo**: scroll horizontal sincronizado entre la línea de tiempo y todos los canales; toque en cualquier bloque para sintonizar.
- **Reproductor a pantalla completa**: toque simple para mostrar/ocultar controles, **doble toque** izquierda/derecha para retroceder o avanzar 10s y barra deslizante (`Slider`).
- **Paneles laterales adaptados a móvil**: `ModalBottomSheet` táctiles para Entradas (HDMI/Cast), Notificaciones (descartar individual o borrar todo), Búsqueda instantánea, Ajustes y Selector de cuentas.

## Cómo compilar o integrar
- **Compilar APK de depuración**: abrir en Android Studio o ejecutar `gradle assembleDebug` (requiere Android SDK 35 y JDK 17).
- **Integrar en otra app**: puedes importar el paquete `com.clone.androidtv` y renderizar directamente el composable `TvLauncherRoot(viewModel)` dentro de tu propia navegación o `Activity`.
