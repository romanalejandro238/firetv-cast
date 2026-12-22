# Fire TV Cast

App Android (teléfono) para mandar video a una Fire TV / Android TV por ADB, sin depender de que
el sitio o el video tengan soporte nativo de Chromecast/DIAL. Pensada para sitios de streaming que
no ofrecen cast, y para YouTube vía [SmartTube](https://github.com/yuliskov/SmartTube).

Usa [`dadb`](https://github.com/mobile-dev-inc/dadb) para hablar ADB por red (sin cable, sin el
`adb` binario del SDK) contra una tele con la depuración ADB activada, en la misma red local.

## Qué hace

- **Navegador integrado** (pestañas, incógnito, adblock, historial de navegación con título y
  borrado uno/varios/todos) para encontrar el contenido a mandar, sin salir de la app.
- **Detección automática de contenido enviable**: mientras navegas, resuelve en segundo plano si la
  página tiene un video directo (por extensión o firma de bytes) o varios
  servidores/mirrors (patrón "Dooplay", típico de sitios tipo AnimeFLV) para elegir cuál probar; si
  es YouTube, lo detecta directo sin necesitar ese análisis.
- **Envío por ADB** a una app receptora propia en la tele (Media3 ExoPlayer, ver
  [`firetv-cast-receiver`](https://github.com/romanalejandro238/firetv-cast-receiver)) para
  contenido directo, o a **SmartTube** para YouTube.
- **Control remoto** tras enviar: play/pausa, seek (arrastrar o tocar la barra), volumen, con
  sondeo en vivo de la posición de reproducción.
- **Historial de envíos**: título resuelto (no la URL en crudo), borrado uno/varios/todos.
- **Instalación asistida** de la app receptora y de SmartTube en la tele si no están instaladas
  (abre Downloader con la URL del APK, o su ficha en la Amazon Appstore si Downloader tampoco
  está).
- **Descubrimiento de la tele** en la red local (escaneo del `/24` del teléfono buscando el puerto
  5555) y prueba de conexión con feedback real (éxito/fallo/conectando), no solo "se seleccionó".

## Por qué existe

Sitios de streaming "piratas" normalmente no tienen botón de Chromecast, y sacar el archivo de
video real a mano (DevTools, extensiones) no es viable desde un teléfono. Esta app automatiza esa
parte: navega como un navegador normal, detecta el video real (o la lista de servidores si hay
varios) y lo manda a la tele, con el mismo control remoto de cualquier app de cast.

## Stack

Kotlin, Jetpack Compose + Material3, Navigation3, MVVM manual (sin Hilt/Dagger — cada ViewModel
recibe sus dependencias por constructor), `dadb` para ADB-sobre-red, WebView para el navegador
integrado y la detección de contenido.

## Estructura del proyecto

```
app/src/main/kotlin/com/romandev/firetvcast/
├── data/     # AdbClient, AdbDeviceDiscovery, UrlResolver, *HistoryStore, TvHostStore, etc.
└── ui/
    ├── main/     # Pantalla principal: elegir tele, probar conexión, accesos
    ├── send/     # Envío + control remoto (se convierte en uno tras enviar con éxito)
    ├── browser/  # Navegador integrado: pestañas, historial, incógnito
    ├── history/  # Historial de envíos
    ├── common/   # Composables compartidos (lista de historial seleccionable)
    └── theme/    # Tema Material3 único de toda la app
```

Documentación de arquitectura más detallada (mapa del código, decisiones, bitácora de sesiones) se
mantiene por fuera de este repo, en el vault personal de quien lo desarrolla.

## Requisitos para usarla

- Una Fire TV / Android TV con **depuración ADB** activada (Ajustes > Mi Fire TV / Dispositivo >
  Opciones de desarrollador > Depuración ADB), en la misma red Wi-Fi que el teléfono.
- La primera conexión muestra en la tele un diálogo de autorización (como cualquier cliente ADB
  nuevo); hay que aceptarlo ahí, una sola vez por teléfono.
- Para contenido que no sea YouTube: la app receptora
  [`firetv-cast-receiver`](https://github.com/romanalejandro238/firetv-cast-receiver) instalada en
  la tele (la propia app ofrece instalarla si no la encuentra).
- Para YouTube: [SmartTube](https://github.com/yuliskov/SmartTube) instalado en la tele (mismo
  flujo de instalación asistida).

## Build

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Sin configuración adicional: no usa servicios de backend propios ni claves de API.

## Estado

En desarrollo activo, validado en vivo contra un teléfono Android y una Fire TV reales. Ver
releases para versiones estables.
