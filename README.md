# Pantalla Dual

[![Compilar y probar](https://github.com/ISoledadSS/pantalla-dual/actions/workflows/build.yml/badge.svg)](https://github.com/ISoledadSS/pantalla-dual/actions/workflows/build.yml)

Convierte un teléfono Android viejo en la segunda pantalla de otro, por cable USB o por wifi. Pensada para emuladores de doble pantalla (Azahar para 3DS, melonDS con doble pantalla para DS), con controles físicos virtuales en la pantalla de abajo o con el mando que tenga conectado (como el Moto Gamepad), y también como pantalla extendida para cualquier app.

## Descargar

Los APK firmados están en [Releases](https://github.com/ISoledadSS/pantalla-dual/releases), cada uno con su SHA-256. Los que genera la integración continua en cada cambio van firmados con una llave de prueba: sirven para probar, pero no se instalan encima de una versión publicada.

## Papeles

- Principal: el teléfono donde corren las apps y los emuladores. Android 10 o superior. No necesita esta app, solo la depuración USB activada.
- Secundaria: el teléfono con esta app. Android 7 o superior, con USB OTG y decodificador H.264 por hardware (todos los razonables lo tienen).

En términos USB los papeles van al revés de lo que sugiere el nombre: la secundaria es el anfitrión (host) del bus y habla ADB, y la principal es el dispositivo. Entre teléfonos recientes basta un cable USB-C a USB-C: los dos puertos pueden cambiar de papel (USB Power Delivery), y en la secundaria se elige en Ajustes, Dispositivos conectados, USB, «USB controlado por: Este dispositivo». Si esa opción no aparece, como en teléfonos más viejos, el adaptador OTG en la secundaria fuerza el papel de anfitrión.

## Cómo funciona

1. La secundaria abre la interfaz de depuración USB de la principal (o, sin cable, un socket TCP hacia ella) y habla ADB directamente, sin computadora. La llave RSA de autorización vive en el Android Keystore de la secundaria y no sale de ahí.
2. Copia a la principal el servidor oficial de scrcpy 5.0.1 (Apache 2.0, Genymobile). La app lo descarga una sola vez desde GitHub y solo lo acepta si su SHA-256 coincide con el publicado por scrcpy (`764eb6f7...c536`).
3. El servidor crea una pantalla virtual en la principal. Las apps corren en la principal; la secundaria recibe video H.264, lo decodifica por hardware y devuelve los toques.

## Modos

- Pantalla extendida: vertical, con el teclado de la principal en la segunda pantalla y un menú para abrir apps ahí.
- Modo emulador: horizontal y sin barras del sistema, para que el emulador mande ahí la pantalla de abajo. En Azahar: Ajustes, Diseño, «Single Screen» como diseño horizontal y «Bottom Screen» para la pantalla secundaria. En el fork de melonDS: «Internal: Top, External: Bottom».

## Sin cable

Para cuando el cable no puede ir en la secundaria. El caso que lo motivó: el Moto Gamepad tapa el puerto USB-C del Moto Z, y el puerto del propio mando solo carga.

1. Con el cable conectado, elige «Inalámbrica» en Conexión y toca «Preparar el principal por cable». La app hace lo mismo que `adb tcpip 5555`: el adbd de la principal se reinicia escuchando también en el puerto 5555, hasta que la reinicies. Antes anota sus direcciones (`ip -4 -o addr show`), las de su punto de acceso y su wifi.
2. Quita el cable, enciende el punto de acceso de la principal y conecta la secundaria a esa red, o pon las dos en el mismo wifi.
3. Elige un modo. La secundaria prueba primero las direcciones anotadas que caen en su propia subred, luego su puerta de enlace (en el punto de acceso de la principal, la puerta de enlace es la principal) y al final las demás.

El socket va atado a la red wifi con `Network.bindSocket`: un punto de acceso sin datos móviles no tiene internet, y Android mandaría la conexión por los datos móviles de la secundaria. La llave RSA es la misma que por cable, así que la principal no vuelve a pedir permiso. Por wifi el video va a 6 Mbps en lugar de 8, y si la secundaria pierde el wifi la sesión se cierra en vez de quedarse congelada. Si el cable sigue conectado, la app lo usa aunque esté elegido «Inalámbrica». «Dejar de escuchar por red» equivale a `adb usb`, por cable o por la misma red.

Es ADB clásico sobre TCP, no la depuración inalámbrica de Android 11, que va cifrada con TLS y se empareja con un código; esa todavía no está implementada.

## Controles

Con «Controles en pantalla» activado, el modo emulador pone la pantalla de abajo en 4:3 al centro (1120x840 en una pantalla de 1920x1080) y los controles alrededor:

- Diseño 3DS: L, ZL, Circle Pad y cruceta a la izquierda; ZR, R, ABXY y C-Stick a la derecha; SELECT, menú y START debajo.
- Diseño DS: L y una cruceta más grande a la izquierda; R y ABXY a la derecha; SELECT, menú y START debajo.

La principal no recibe toques simulados sino un mando HID real: la app arranca un segundo servidor scrcpy, solo de control y ligado a la pantalla principal, y crea un dispositivo en `/dev/uhid`. Va en un servidor aparte porque en Android 15 o superior scrcpy asocia sus dispositivos HID a la pantalla que sirve; asociado a la pantalla virtual, los botones irían a la ventana de la pantalla de abajo, que no acepta foco, y Android los descartaría.

El dispositivo no declara vendor ni product id (0000:0000), así que Android aplica `Generic.kl`: A, B, X, Y, L1, R1, L2, R2, SELECT y START llegan como `KEYCODE_BUTTON_*`; el Circle Pad como `AXIS_X/AXIS_Y`, el C-Stick como `AXIS_Z/AXIS_RZ` y la cruceta como `AXIS_HAT_X/AXIS_HAT_Y`. Es lo que espera el «Mapeo de Mando Automático» de Azahar con distribución Nintendo (A a la derecha): un toque en A y queda todo asignado. En melonDS cada botón se asigna en su configuración de entrada.

Cada dedo pertenece a la zona donde tocó primero: el que empieza en la pantalla de abajo sigue siendo un toque para el juego, y el que empieza en un control puede deslizarse (de L a ZL, por las direcciones de la cruceta, o entre dos botones del rombo para pulsar ambos).

### Mando físico

Con un mando conectado a la secundaria (el Moto Gamepad, uno Bluetooth o uno USB), el modo emulador oculta los controles en pantalla, pone la pantalla de abajo en 4:3 a toda la altura (1440x1080 en una pantalla de 1920x1080) y manda los botones, sticks, gatillos y cruceta del mando a la principal por el mismo mando HID. La página de inicio dice qué mando detectó. Durante la sesión la app se queda con esos eventos, así que B no hace de Atrás ni A de toque en la secundaria. El botón Home o Modo, si Android lo entrega a la app, abre el menú; si el sistema lo usa para ir al inicio, al volver a Pantalla Dual la sesión sigue.

El primer stick va a `AXIS_X/AXIS_Y` y el segundo a `AXIS_Z/AXIS_RZ` (o `AXIS_RX/AXIS_RY` si el mando no reporta Z). Los gatillos analógicos cuentan como L2 y R2 pasada la mitad. La zona muerta es la que declara el propio mando, con un mínimo de 8 %. Si además quedan controles en pantalla (un mando conectado a media sesión), los dos se combinan: botones sumados y, en cada eje, el valor más alejado del centro.

## Latencia

Hay dos caminos con retrasos distintos. Los botones van del toque al mando HID de la principal en unos pocos milisegundos; lo que más pesa ahí es la pantalla táctil de la secundaria, que en teléfonos viejos tarda decenas de milisegundos en reportar el toque. La pantalla de abajo, en cambio, recorre captura, codificación, USB, decodificación y presentación, y es donde la app puede ayudar:

- El servidor de scrcpy ya pide al codificador prioridad de tiempo real y salida de un cuadro a la vez.
- La app reescribe el SPS de H.264 para declarar que no hay reordenamiento de cuadros (`bitstream_restriction_flag = 1`, `max_num_reorder_frames = 0`, `max_dec_frame_buffering = max_num_ref_frames`). Sin eso, muchos decodificadores por hardware retienen varios cuadros antes de mostrar el primero. El cliente oficial de scrcpy logra lo mismo con la bandera de bajo retraso de FFmpeg, que no existe en MediaCodec.
- Configura el decodificador con `KEY_LOW_LATENCY` de Android 11 y las claves de baja latencia de Qualcomm (`picture-order` para Snapdragon viejos y `low-latency` para los nuevos), Exynos, Kirin, Amlogic y MediaTek, de la más arriesgada a la más simple: se usa la primera configuración que el decodificador acepta. Los nombres de las claves son los que usa Moonlight en producción.

Con «Estadísticas de video» activado, la pantalla indica cuadros por segundo, cuánto tiempo pasa cada cuadro dentro del decodificador, el bitrate, el decodificador y el modo de baja latencia que aceptó. Si el tiempo de decodificación es de varios cuadros enteros (33 ms o más a 60 fps), ese decodificador está reteniendo cuadros.

## Compilar

Sin Gradle, con paquetes de Ubuntu 24.04 (o WSL en Windows):

```
sudo apt-get install aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 openjdk-21-jdk-headless
./build.sh
```

Si no hay llave de publicación, `build.sh` crea una de prueba en `keystore/debug.jks`. La carpeta `keystore/` está en `.gitignore` y nunca debe subirse.

## Publicar una versión

La llave de publicación es la identidad de la app: Android solo instala una actualización firmada con la misma llave. Se crea una vez y se respalda fuera del repositorio (por ejemplo, en un gestor de contraseñas); si se pierde, nadie puede actualizar las instalaciones existentes.

```
mkdir -p keystore && chmod 700 keystore
head -c 24 /dev/urandom | base64 > keystore/pass.txt && chmod 600 keystore/pass.txt
keytool -genkeypair -keystore keystore/release.jks -storetype PKCS12 -alias pantalladual \
  -keyalg RSA -keysize 3072 -validity 9125 -dname "CN=Pantalla Dual" \
  -storepass:file keystore/pass.txt -keypass:file keystore/pass.txt
base64 -w0 keystore/release.jks
```

En Windows, desde PowerShell y con el `keytool` de un JDK (Android Studio trae uno en `jbr\bin`); la última línea deja el `.jks` en base64 en el portapapeles:

```
mkdir keystore
$b = New-Object byte[] 24; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
[Convert]::ToBase64String($b) | Set-Content -NoNewline keystore\pass.txt
keytool -genkeypair -keystore keystore\release.jks -storetype PKCS12 -alias pantalladual `
  -keyalg RSA -keysize 3072 -validity 9125 -dname "CN=Pantalla Dual" `
  -storepass:file keystore\pass.txt -keypass:file keystore\pass.txt
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path keystore\release.jks))) | Set-Clipboard
```

`keystore/` está en `.gitignore`. Si el historial del portapapeles de Windows está activo (Win+V), borra esas entradas después de pegarlas.

Para publicar desde GitHub, guarda en el entorno `release` del repositorio (Settings, Environments) los secretos `KEYSTORE_BASE64` (el `.jks` en base64) y `KEYSTORE_PASSWORD` (contenido de `pass.txt`). Luego, en Actions, «Publicar versión», «Run workflow» con la versión (por ejemplo `v0.5`); empujar una etiqueta con ese nombre hace lo mismo. El flujo `release.yml` corre las pruebas en la JVM, comprueba que la versión coincida con `versionName` de `AndroidManifest.xml`, compila, firma, publica el APK con su SHA-256 en Releases y borra la llave del runner. Antes de cada versión, sube `versionCode` y `versionName`.

## Pruebas

`test/` contiene un adbd simulado que verifica la autorización RSA como lo hace adbd, la copia de archivos, el arranque de los dos servidores, el video, los mensajes de control y UHID, la lista de apps y la consulta de versión de la principal, también sobre un socket TCP como el modo sin cable, con sus servicios `tcpip:` y `usb:`. Además recorre el descriptor HID como un analizador, simula toques sobre la geometría de los dos diseños, lee la salida de `ip -4 -o addr show`, ordena las direcciones donde buscar a la principal y traduce un mando físico al reporte HID.

```
javac -d build/jvm $(find src/io/github/isoledadss/dualscreen/adb src/io/github/isoledadss/dualscreen/scrcpy src/io/github/isoledadss/dualscreen/pad src/io/github/isoledadss/dualscreen/video test -name '*.java')
java -cp build/jvm io.github.isoledadss.dualscreen.test.SelfTest
```

`tools/test_sps.py` compara la reescritura del SPS con FFmpeg: codifica flujos con libx264 (Baseline, Main, High con matrices de cuantización y HRD, 4:4:4, 10 bits, entrelazado, recorte y color, cabeceras repetidas), les quita el VUI o la restricción, aplica la corrección y verifica que la imagen decodificada sea idéntica y que cada campo del SPS sea el esperado. Necesita `ffmpeg` con libx264.

## Seguridad

- Mientras está conectada, la secundaria tiene permisos de depuración sobre la principal: puede instalar apps, leer archivos accesibles a ADB y controlarla. El mando virtual actúa sobre la app que tenga el foco, no solo sobre el emulador.
- «Permitir siempre» deja autorizada la llave de la secundaria: quien tenga ese teléfono y un cable controla la principal mientras la depuración USB esté activa. Apágala al terminar (en Samsung, vuelve a encender el Bloqueador automático). En Opciones de desarrollador, «Revocar autorizaciones de depuración USB» borra la llave.
- Sin cable, la principal acepta conexiones ADB en el puerto 5555 de todas sus redes, sin cifrar, hasta que se reinicie o se toque «Dejar de escuchar por red» (apagar la depuración USB también la cierra). Nadie la controla sin una llave autorizada: ante una llave nueva, la principal pide permiso en pantalla, y si no fuiste tú hay que rechazarlo. Pero quien esté en la misma red puede ver el video y los toques que viajan. Úsalo en el punto de acceso de la principal, con contraseña WPA2 o WPA3, y no en redes públicas. Escucha también en los datos móviles; casi todos los operadores bloquean conexiones entrantes, pero la defensa real es la llave.
- El permiso de Internet se usa para descargar el servidor de scrcpy, verificado por SHA-256, y para la conexión sin cable, que no sale de la red local.
- La secundaria ideal es un teléfono dedicado: si ya no recibe parches de seguridad, mejor que no sea tu teléfono de todos los días.

## Límites conocidos

- Apps con protección de captura (bancos, Netflix) se ven en negro en la segunda pantalla.
- Sin audio por la secundaria: el sonido sale de la principal.
- La principal necesita Android 10 para la pantalla virtual. El mando HID puede fallar en versiones viejas por permisos de `/dev/uhid`; la app lo avisa.
- Sin cable hay más retraso que por cable, y depende de la señal. Después de reiniciar la principal hay que prepararla otra vez por cable.

## Contribuir

Cada push y pull request pasa por `build.yml`: pruebas en la JVM, la comparación del SPS contra FFmpeg y la compilación del APK. Un cambio que rompa alguna de las tres no se integra. Para reportar un problema de latencia, incluye lo que muestra «Estadísticas de video» y el modelo de los dos teléfonos.

## Créditos

- [scrcpy](https://github.com/Genymobile/scrcpy) (Apache 2.0): servidor que corre en la principal y protocolo de control. Ver `NOTICE`.
- [Barlow](https://github.com/jpt/barlow) (SIL Open Font License 1.1): la tipografía de la app, en `assets/fuentes/`, con su licencia en `licencias/Barlow-OFL.txt`.
- Las claves de baja latencia por fabricante se tomaron de lo que documenta [Moonlight para Android](https://github.com/moonlight-stream/moonlight-android); no se copió su código.

## Licencia

Apache 2.0, ver `LICENSE` y `NOTICE`. Copyright 2026 ISoledadSS.
