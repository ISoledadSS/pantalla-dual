# Pantalla Dual

[![Compilar y probar](https://github.com/ISoledadSS/pantalla-dual/actions/workflows/build.yml/badge.svg)](https://github.com/ISoledadSS/pantalla-dual/actions/workflows/build.yml)

Convierte un teléfono Android viejo en la segunda pantalla de otro, o en su mando, por cable USB o por wifi. Pensada para emuladores de doble pantalla (Azahar para 3DS, melonDS con doble pantalla para DS), con controles físicos virtuales en la pantalla de abajo o con el mando que tenga conectado (como el Moto Gamepad), como mando completo para cualquier emulador o juego, y también como pantalla extendida para cualquier app. Con Android 9 o superior, cualquier teléfono con la app se vuelve además un mando Bluetooth de la principal, sin cable ni depuración: uno por jugador, para jugar entre varios, o el mando de una PC.

## Apoyar

Si Pantalla Dual te sirve, puedes apoyar su desarrollo en [Ko-fi](https://ko-fi.com/isoledadss).

## Ayuda

Cómo conectar los teléfonos, configurar los emuladores, qué significa cada mensaje y las notas de seguridad están en [Preguntas frecuentes](FAQ.md). La app no trae explicaciones: su enlace «Ayuda» abre esa página.

## Descargar

Los APK firmados están en [Releases](https://github.com/ISoledadSS/pantalla-dual/releases), cada uno con su SHA-256. Los que genera la integración continua en cada cambio van firmados con una llave de prueba: sirven para probar, pero no se instalan encima de una versión publicada.

## Papeles

- Principal: el teléfono donde corren las apps y los emuladores. Android 10 o superior. No necesita esta app, solo la depuración USB activada.
- Secundaria: el teléfono con esta app. Android 7 o superior, con USB OTG y decodificador H.264 por hardware (todos los razonables lo tienen).
- Mando Bluetooth: cualquier teléfono con esta app y Android 9 o superior. La principal solo lo vincula por Bluetooth: para eso no necesita la app ni la depuración. También puede ser una PC con Bluetooth.

En términos USB los papeles van al revés de lo que sugiere el nombre: la secundaria es el anfitrión (host) del bus y habla ADB, y la principal es el dispositivo. Entre teléfonos recientes basta un cable USB-C a USB-C: los dos puertos pueden cambiar de papel (USB Power Delivery), y en la secundaria se elige en Ajustes, Dispositivos conectados, USB, «USB controlado por: Este dispositivo». Si esa opción no aparece, como en teléfonos más viejos, el adaptador OTG en la secundaria fuerza el papel de anfitrión.

## Cómo funciona

1. La secundaria abre la interfaz de depuración USB de la principal (o, sin cable, un socket TCP hacia ella) y habla ADB directamente, sin computadora. La llave RSA de autorización vive en el Android Keystore de la secundaria y no sale de ahí.
2. Copia a la principal el servidor oficial de scrcpy 5.0.1 (Apache 2.0, Genymobile). La app lo descarga una sola vez desde GitHub y solo lo acepta si su SHA-256 coincide con el publicado por scrcpy (`764eb6f7...c536`).
3. El servidor crea una pantalla virtual en la principal. Las apps corren en la principal; la secundaria recibe video H.264, lo decodifica por hardware y devuelve los toques. En el modo mando no hay pantalla virtual ni video: solo el mando HID (ver «Controles»).
4. El mando Bluetooth no usa nada de lo anterior: ni ADB ni servidor. El teléfono se presenta por Bluetooth como un mando cualquiera (ver «Mando Bluetooth»).

## Modos

- Pantalla extendida: vertical u horizontal («Orientación», en la primera página), con el teclado de la principal en la segunda pantalla y un menú para abrir apps ahí.
- Modo emulador: horizontal y sin barras del sistema, para que el emulador mande ahí la pantalla de abajo. En Azahar: Ajustes, Diseño, «Single Screen» como diseño horizontal y «Bottom Screen» para la pantalla secundaria. En el fork de melonDS: «Internal: Top, External: Bottom».
- Modo mando: la secundaria entera es un mando para la principal, sin video, con cualquier emulador o juego que acepte mandos. Sirve también con el Moto Gamepad puesto: la secundaria y su mando se vuelven un control inalámbrico de la principal.
- Mando Bluetooth: lo mismo, pero como mando Bluetooth, sin depuración ni servidor. Cada teléfono que lo usa es un jugador más; la secundaria en el modo mando puede ser otro al mismo tiempo. También sirve como mando de una PC.

## Sin cable

Para cuando el cable no puede ir en la secundaria. El caso que lo motivó: el Moto Gamepad tapa el puerto USB-C del Moto Z, y el puerto del propio mando solo carga.

### Depuración inalámbrica

Con la principal en Android 11 o superior, la app usa la depuración inalámbrica de Android, la misma de `adb pair` y `adb connect`, cifrada:

1. Las dos en el mismo wifi. Fuera de casa, el punto de acceso lo pone la secundaria y la principal se conecta a él. Al revés no se puede: Android solo enciende la depuración inalámbrica cuando el teléfono está conectado a un wifi como cliente, y compartir su propia conexión no cuenta.
2. En la principal, Opciones de desarrollador, «Depuración inalámbrica», y «Permitir siempre en esta red».
3. En la app, Conexión «Inalámbrica» y «Emparejar con código»; en la principal, la opción de vincular el dispositivo con un código. Se hace una vez.
4. Elige un modo: la app busca a la principal por mDNS (`_adb-tls-connect._tcp`, con el nombre que dio al emparejarse) y se conecta.

Cómo está hecho:

- Emparejamiento, como `pairing_connection` de AOSP: TLS 1.3 en el que ningún lado revisa el certificado del otro; 64 bytes exportados de esa sesión (etiqueta `adb-label` con su NUL) se suman al código; SPAKE2 sobre edwards25519 con los puntos M y N y la corrección del escalar de BoringSSL; HKDF-SHA256 y AES-128-GCM para intercambiar la llave pública de la secundaria y el GUID de la principal. Con un código equivocado el descifrado falla y la principal no guarda nada. Mezclar la sesión TLS en el código impide reenviar el emparejamiento por otro canal.
- Conexión: después del CNXN, adbd pide STLS; la app contesta STLS y hace TLS 1.3 presentando su certificado, y adbd compara la llave con las que conoce.
- TLS 1.3 viene de [Conscrypt](https://github.com/google/conscrypt) (BoringSSL), incluido en el APK porque Android lo trae a partir de la versión 10 y la secundaria puede ser anterior. `tools/deps.sh` lo descarga de Maven Central y solo lo acepta con su SHA-256. Se reemplaza una clase de métricas que usa una lambda, `StatsLogImpl`, por una que no registra nada (`third_party/conscrypt`): dx no puede convertir lambdas para minSdk 24.
- La llave de la depuración inalámbrica vive en el Android Keystore, aparte de la de USB: TLS 1.3 firma con RSA-PSS, Conscrypt hace el relleno PSS y le pide al Keystore la operación RSA sin relleno. La llave nunca sale del Keystore.
- La búsqueda por mDNS pregunta desde el puerto 5353, para que respondan al grupo, y desde un puerto propio, al que RFC 6762 responde por unicast. Mantiene un `MulticastLock` mientras busca.

La implementación de SPAKE2 y del emparejamiento es propia, en Java. `tools/cruce_aosp/cruce_aosp.sh` compila BoringSSL y el código de emparejamiento y TLS de AOSP en commits fijos y prueba contra ellos el cliente de la app: los mismos mensajes SPAKE2 con aleatoriedad fija, emparejamiento con el código correcto y con uno equivocado, y conexión con una llave autorizada y con una desconocida. Esos vectores también están en las pruebas de cada build.

Android 17 vuelve a encender la depuración inalámbrica en las redes de confianza; en versiones anteriores se apaga al reiniciar o al cambiar de red, y se enciende con su mosaico de ajustes rápidos. Si una llave pasa una semana sin usarse, la principal la olvida y hay que emparejar otra vez.

### Preparar por cable, sin cifrar

Cuando la depuración inalámbrica no se puede usar (la principal compartiendo su punto de acceso, o con Android 10), queda el ADB clásico sobre TCP, en «Sin depuración inalámbrica»:

1. Con el cable conectado, toca «Preparar el principal por cable». La app hace lo mismo que `adb tcpip 5555`: el adbd de la principal se reinicia escuchando también en el puerto 5555, hasta que la reinicies. Antes anota sus direcciones (`ip -4 -o addr show`), las de su punto de acceso y su wifi.
2. Quita el cable, enciende el punto de acceso de la principal y conecta la secundaria a esa red, o pon las dos en el mismo wifi.
3. Elige un modo. Si la principal no aparece emparejada, la secundaria prueba primero las direcciones anotadas que caen en su propia subred, luego su puerta de enlace (en el punto de acceso de la principal, la puerta de enlace es la principal) y al final las demás.

«Dejar de escuchar por red» equivale a `adb usb`, por cable o por la misma red.

En los dos casos, el socket va atado a la red wifi con `Network.bindSocket` cuando la principal está en esa subred: un wifi sin internet haría que Android mandara la conexión por los datos móviles de la secundaria. Por wifi el video va a 6 Mbps en lugar de 8, y si la secundaria pierde el wifi la sesión se cierra en vez de quedarse congelada. Si el cable sigue conectado, la app lo usa aunque esté elegido «Inalámbrica».

Mientras dura una sesión inalámbrica, la secundaria toma los candados de wifi de alto rendimiento (`WIFI_MODE_FULL_HIGH_PERF`, y `WIFI_MODE_FULL_LOW_LATENCY` desde Android 10), como Moonlight, para que su radio no ahorre energía entre paquetes. En el modo mando, sin video que mantenga ocupado el wifi de la principal, la app repite el último reporte del mando cada 40 ms cuando no hubo otro: el wifi de la principal no se duerme entre botón y botón, y un reporte repetido no cambia nada del lado de la principal.

El retraso por wifi depende de la red. El punto de acceso de la secundaria es mejor que un módem: cada paquete cruza el aire una vez en lugar de dos. Y 5 GHz suele ir mejor que 2.4 GHz, más saturada y compartida con Bluetooth. Las pausas breves que aparecen de vez en cuando suelen ser del propio wifi (ahorro de energía, búsquedas de redes en segundo plano o interferencia); después de una, la app muestra el cuadro más nuevo en lugar de ponerse al día cuadro por cuadro.

## Controles

Con «Controles en pantalla» activado, el modo emulador pone la pantalla de abajo en 4:3 al centro (1120x840 en una pantalla de 1920x1080) y los controles alrededor. «Emulador» elige el diseño:

- 3DS: L, ZL, Circle Pad y cruceta a la izquierda; ZR, R, ABXY y C-Stick a la derecha; SELECT, menú y START debajo.
- DS: L y una cruceta más grande a la izquierda; R y ABXY a la derecha; SELECT, menú y START debajo.

El modo mando y el mando Bluetooth usan toda la pantalla, y «Mando» elige de qué consola. Los diseños de sticks ponen los controles sobre el arco que recorre cada pulgar, con el menú al centro del borde de arriba:

- 3DS: Circle Pad arriba y cruceta más adentro; ABXY arriba y un C-Stick pequeño más adentro; L, ZL, ZR y R arriba; SELECT, HOME y START en medio.
- DS: una cruceta grande y ABXY; L y R arriba; SELECT y START abajo.
- Switch: stick izquierdo arriba y cruceta más adentro; ABXY arriba y stick derecho más adentro; L, ZL, ZR y R arriba; −, HOME y + en medio; L3 y R3 en las esquinas de abajo.
- N64: stick arriba y cruceta más adentro; los cuatro botones C, B y una A grande a la derecha; L, Z y R arriba; START en medio.
- Game Boy Advance: cruceta, A y B en diagonal como en la consola, L y R arriba, SELECT y START abajo.
- Game Boy y Game Boy Color: lo mismo, sin L ni R.
- PS1/PS2 (DualShock): cruceta arriba y stick izquierdo más adentro; △ ○ ✕ □ arriba y stick derecho más adentro; L1, L2, R2 y R1 arriba; SELECT, HOME y START; L3 y R3.
- PSP: cruceta arriba y el stick debajo; △ ○ ✕ □; L y R; SELECT, HOME y START.

Si hay un mando físico conectado, sus botones también llegan a la principal y se iluminan en la pantalla; ahí su botón Home es HOME para la principal, y el menú se abre con ··· o con Atrás.

### Mover y ajustar

«Mover y ajustar controles» abre el editor sin conectar nada: arriba el diseño, que se elige de una lista, «−», «+», «Restablecer» y «Listo», y debajo la pantalla completa a escala, con las mismas proporciones, para que lo que se ve sea lo que queda. Un dedo arrastra un control; un segundo dedo cambia su tamaño, o «−» y «+» lo cambian de 10 % en 10 %. Durante una sesión, ··· y luego «Mover controles» abre el mismo editor encima, con la principal recibiendo el mando suelto mientras tanto.

Cada control se guarda por diseño en las preferencias (`editado_<diseño>`) como su centro en fracciones del ancho y del alto de la pantalla y su escala frente al tamaño de fábrica (de 0.5 a 2), así que sirve en otra resolución. Al calcular el diseño, cada control va primero a su lugar de fábrica y luego al del usuario, siempre dentro de la pantalla; la pantalla de abajo no se mueve. Un control dibujado bajo el dedo gana el toque aunque esté encima de la pantalla de abajo; fuera de lo dibujado, la pantalla tiene prioridad sobre el margen con que los controles atrapan los dedos cercanos.

La principal no recibe toques simulados sino un mando HID real: la app arranca un segundo servidor scrcpy, solo de control y ligado a la pantalla principal, y crea un dispositivo en `/dev/uhid`. Va en un servidor aparte porque en Android 15 o superior scrcpy asocia sus dispositivos HID a la pantalla que sirve; asociado a la pantalla virtual, los botones irían a la ventana de la pantalla de abajo, que no acepta foco, y Android los descartaría.

El dispositivo no declara vendor ni product id (0000:0000), así que Android aplica `Generic.kl`: A, B, X, Y, L1, R1, L2, R2, SELECT, START, MODE (HOME), THUMBL (L3) y THUMBR (R3) llegan como `KEYCODE_BUTTON_*`; el Circle Pad o stick izquierdo como `AXIS_X/AXIS_Y`, el C-Stick o stick derecho como `AXIS_Z/AXIS_RZ` y la cruceta como `AXIS_HAT_X/AXIS_HAT_Y`.

Lo que manda cada botón sigue lo que cada familia de emuladores espera de fábrica; en cualquiera se puede reasignar después:

- 3DS, DS, Switch, Game Boy y Game Boy Advance, por letra: la A manda `BUTTON_A` esté donde esté. Es lo que espera el «Mapeo de Mando Automático» de Azahar con distribución Nintendo (A a la derecha): un toque en A y queda todo asignado.
- PS1/PS2 y PSP, por posición, como PPSSPP, DuckStation y NetherSX2 leen un mando Android: ✕ manda `BUTTON_A`, ○ `BUTTON_B`, □ `BUTTON_X` y △ `BUTTON_Y`.
- N64: A manda `BUTTON_A`, B `BUTTON_X` y Z `BUTTON_L2`, y los botones C empujan el stick derecho hasta el tope (dos a la vez, en diagonal), como los asignan RetroArch y Mupen64Plus FZ.

Cada dedo pertenece a la zona donde tocó primero: el que empieza en la pantalla de abajo sigue siendo un toque para el juego, y el que empieza en un control puede deslizarse (de L a ZL, por las direcciones de la cruceta, o entre dos botones del rombo para pulsar ambos).

### Mando físico

Con un mando conectado a la secundaria (el Moto Gamepad, uno Bluetooth o uno USB), el modo emulador oculta los controles en pantalla, pone la pantalla de abajo en 4:3 a toda la altura (1440x1080 en una pantalla de 1920x1080; «Pantalla sin controles» lo cambia, ver abajo) y manda los botones, sticks, gatillos y cruceta del mando a la principal por el mismo mando HID. La página de inicio dice qué mando detectó. Durante la sesión la app se queda con esos eventos, así que B no hace de Atrás ni A de toque en la secundaria. El botón Home o Modo, si Android lo entrega a la app, abre el menú; si el sistema lo usa para ir al inicio, al volver a Pantalla Dual la sesión sigue.

«Pantalla sin controles» decide la forma de la pantalla virtual cuando el modo emulador no tiene controles en pantalla (por un mando conectado o por haberlos apagado). Lo que la principal dibuja en ella depende de esa forma, porque es la pantalla que la principal cree tener:

- Automática: 4:3 con un mando conectado, la forma completa de la secundaria sin él. Es lo de antes.
- 4:3: como la pantalla de abajo de 3DS y DS, a toda la altura y con barras a los lados.
- 4:3 estirada: la misma pantalla de 4:3, estirada a lo ancho hasta llenar la secundaria. Deforma la imagen, pero no deja barras; los toques se reparten sobre lo estirado, así que siguen cayendo donde se ve.
- 16:9: siempre 1920x1080, como una pantalla Full HD, sea cual sea la secundaria; con barras a los lados si la secundaria es más alargada.
- 16:9 estirada: la misma, estirada hasta llenar la secundaria.
- Completa: la pantalla virtual toma la forma de la secundaria (16:9, 20:9...). Sirve cuando la app de la principal sabe dibujar en cualquier forma.

Cuando la pantalla virtual se muestra más grande o más chica que sus píxeles (1920x1080 en una secundaria de 2756x1268 crece 1.17 veces), su densidad se ajusta en la misma proporción. Así las apps de la principal tienen tantos dp como esta pantalla: lo que cabe en la secundaria cabe en la virtual, y el texto sale del tamaño de siempre.

Pantalla Dual siempre centra la imagen, así que el negro alrededor de un recuadro lo dibuja la app de la principal. Hay lanzadores que dibujan su segunda pantalla en un recuadro propio, más chico que la pantalla virtual, y pintan el resto de negro, sea cual sea la forma. Para ellos está «Recortar», en el menú ··· del modo emulador sin controles y de la pantalla extendida: copia el cuadro que se ve en ese momento, busca dónde termina el negro y agranda lo de adentro hasta llenar la secundaria, estirado si la forma es «estirada» y con su propia forma si no. Lo que queda fuera de la pantalla es negro, y los toques siguen cayendo donde se ve. «Sin recorte» lo quita. El recorte dura hasta salir o hasta que el video cambie de tamaño; si la app mueve su recuadro (al abrir un juego, por ejemplo), se vuelve a tocar.

El primer stick va a `AXIS_X/AXIS_Y` y el segundo a `AXIS_Z/AXIS_RZ` (o `AXIS_RX/AXIS_RY` si el mando no reporta Z). Los gatillos analógicos cuentan como L2 y R2 pasada la mitad. La zona muerta es la que declara el propio mando, con un mínimo de 8 %. Si además quedan controles en pantalla (un mando conectado a media sesión), los dos se combinan: botones sumados y, en cada eje, el valor más alejado del centro.

## Mando Bluetooth

Para jugar entre varios, o con una PC: cada teléfono con la app y Android 9 o superior se vuelve un mando Bluetooth de la principal, como uno de tienda. No hay depuración, ni servidor de scrcpy, ni cable. La principal no necesita la app: lo vincula desde sus ajustes de Bluetooth y lo ve como un mando más, con el nombre Bluetooth de ese teléfono, así que en cada emulador se asigna a un jugador. La principal también puede ser una PC con Bluetooth.

- Usa el perfil HID Device de Android (`BluetoothHidDevice`, Android 9) con el mismo reporte de 11 bytes que el mando por UHID. El descriptor solo agrega el Report ID 1: botones, ejes y cruceta son los mismos, y sirven los mismos diseños y la misma asignación.
- En Android 12 o superior, la primera vez Android pide el permiso «Dispositivos cercanos» (`BLUETOOTH_CONNECT` para actuar como mando y `BLUETOOTH_ADVERTISE` para hacerse visible). Hasta Android 11 se concede al instalar.
- La primera vez, la app pide al sistema dejar el teléfono visible dos minutos; la principal lo busca, lo vincula y los dos confirman el código. Si la principal no conecta el mando por su cuenta después de vincularlo, la app lo conecta desde su lado. Las siguientes veces se reconecta sola al anfitrión que recuerda el sistema (su «cable virtual»), sin guardar direcciones propias. Si se pierde la conexión, tocar un control la intenta otra vez, como al despertar un mando; ··· y luego «Conectar con» conecta a mano con un teléfono o una PC ya vinculados.
- Android deja que una sola app a la vez actúe como mando o teclado Bluetooth, y solo mientras está en pantalla: si la app sale de la pantalla, el sistema la suelta y la principal ve que el mando se va; al volver, la app lo toma de nuevo y se reconecta. Por eso la pantalla no se apaga en este modo.
- Sale como máximo un reporte cada 16 ms (unos 60 por segundo, un cuadro de un juego a 60 Hz), siempre el estado más nuevo (los intermedios se descartan en lugar de hacer fila). Más reportes no llegarían antes al juego y ocuparían aire: en la principal, el Bluetooth comparte la radio con el wifi de 2.4 GHz. El último se repite 60 ms después, porque un reporte perdido en el aire dejaría un botón apretado, y luego cada segundo mientras hay conexión: tras 5 segundos sin datos, la pila Bluetooth de Android pasa el enlace de un mando a un modo de ahorro (sniff) más lento, y el siguiente botón esperaría. Con «Estadísticas», la pantalla dice cuántos reportes salieron en el último segundo.
- Lo que la principal mande al mando (reportes de salida, por ejemplo) no se lee: se responde y se descarta.
- Una PC lo toma como mando genérico. En Windows es un dispositivo DirectInput con los botones del 1 al 16 en el orden del reporte, los sticks en X/Y y Z/Rz y la cruceta como POV; para eso la cruceta declara su rango en grados (0 a 315, con unidad de grados), que es lo que Windows usa para convertirla en ángulos. Linux, y por eso Android, solo lee su rango lógico. En Linux, la pila lo traduce a los mismos códigos de mando que en Android.
- No sale como mando de Xbox (XInput): Windows reconoce esos por fabricante y modelo, que en un mando Bluetooth vienen del registro Device ID del teléfono, y `BluetoothHidDevice` solo deja poner nombre, descripción, proveedor, subclase y descriptor. Para un juego que solo acepta mandos de Xbox, Steam Input para mandos genéricos lo presenta como uno. Por lo mismo no lleva movimiento: los programas de PC solo leen el giroscopio de mandos que reconocen por modelo.
- Windows decide qué servicios de un aparato usa en el momento de vincularlo. Si la PC vinculó el teléfono cuando el modo no estaba abierto, no ve el mando, y la app no puede conectarlo: hay que quitar el teléfono de la lista de Bluetooth de la PC y vincularlo de nuevo con el modo abierto. La app lo recuerda cuando no logra conectar.
- Algunos fabricantes quitan el perfil HID Device del sistema; ahí la app lo dice y este modo no está disponible. Android 8 lo trae, pero apagado de fábrica y sin API pública, así que en la práctica una app no puede usarlo.
- Con mandos Bluetooth y la secundaria por wifi a la vez, la principal reparte su radio entre los dos. En 2.4 GHz comparten banda y pueden aparecer pausas en ambos mandos; en una red de 5 GHz (la del módem, o el punto de acceso de quien lo comparta, configurado en 5 GHz) casi desaparecen. Por cable, la secundaria no usa la radio.
- `android.jar` de la API 23, contra el que compila `build.sh`, no trae esas clases de Android 9: se compila contra declaraciones suyas en `stubs/`, que no entran al APK, así que el teléfono usa las propias. Las firmas y constantes son las de la lista de la API pública de Android 9 (`api/current.txt` de AOSP, `android-9.0.0_r1`). La app no toca esas clases en versiones anteriores.

## Latencia

Hay dos caminos con retrasos distintos. Los botones van del toque al mando HID de la principal en unos pocos milisegundos; lo que más pesa ahí es la pantalla táctil de la secundaria, que en teléfonos viejos tarda decenas de milisegundos en reportar el toque. La pantalla de abajo, en cambio, recorre captura, codificación, USB, decodificación y presentación, y es donde la app puede ayudar:

- El servidor de scrcpy ya pide al codificador prioridad de tiempo real y salida de un cuadro a la vez.
- La app reescribe el SPS de H.264 para declarar que no hay reordenamiento de cuadros (`bitstream_restriction_flag = 1`, `max_num_reorder_frames = 0`, `max_dec_frame_buffering = max_num_ref_frames`). Sin eso, muchos decodificadores por hardware retienen varios cuadros antes de mostrar el primero. El cliente oficial de scrcpy logra lo mismo con la bandera de bajo retraso de FFmpeg, que no existe en MediaCodec.
- Configura el decodificador con `KEY_LOW_LATENCY` de Android 11 y las claves de baja latencia de Qualcomm (`picture-order` para Snapdragon viejos y `low-latency` para los nuevos), Exynos, Kirin, Amlogic y MediaTek, de la más arriesgada a la más simple: se usa la primera configuración que el decodificador acepta. Los nombres de las claves son los que usa Moonlight en producción.
- En los decodificadores de Qualcomm pide el reloj al máximo (`KEY_OPERATING_RATE` en `Short.MAX_VALUE`) en lugar de prioridad de tiempo real, como Moonlight, que vio fallar a algunos con las dos cosas juntas; en la familia Snapdragon 765/750 (placa `lito`) se queda con la prioridad.
- Muestra solo el cuadro decodificado más nuevo: si salen varios juntos (después de una pausa del wifi, por ejemplo), los anteriores se descartan sin mostrarse. Y lo entrega con la hora actual (`releaseOutputBuffer(índice, System.nanoTime())`): con las marcas de tiempo del propio video, que empiezan en cero, la pantalla las toma por inválidas y muestra cada cuadro en fila, uno por refresco, así que un retraso acumulado no se recupera mientras sigan llegando cuadros. Con la hora actual, si llega otro cuadro antes del siguiente refresco, se muestra ese y el anterior se descarta. Es lo que hace Moonlight en su modo de menor latencia.
- Los hilos de video corren con la prioridad de la pantalla (`THREAD_PRIORITY_DISPLAY`).

Con «Estadísticas» activado, la pantalla indica cuadros por segundo, cuánto tiempo pasa cada cuadro dentro del decodificador, el bitrate, los cuadros saltados, el decodificador y el modo de baja latencia que aceptó, y la ida y vuelta por la red de los mensajes de control (de la secundaria a la principal y de regreso, con el máximo del último segundo). Si el tiempo de decodificación es de varios cuadros enteros (33 ms o más a 60 fps), los cuadros se están acumulando en algún punto. En el modo mando solo aparece la ida y vuelta: la mitad, más o menos, es lo que tarda un botón en llegar, y un máximo alto delata las pausas del wifi. En el mando Bluetooth, los reportes enviados en el último segundo.

## Actualizaciones

Cada versión publicada lleva `actualizacion.txt`, escrito por `tools/actualizacion.sh`: unas líneas `clave=valor` (versión, `versionCode`, nombre, tamaño y SHA-256 del APK, `minSdkVersion`), una línea en blanco y las notas de `notas/vX.Y.md`. Como siempre se sube con ese nombre, el de la versión más nueva está en `releases/latest/download/actualizacion.txt`, sin pasar por la API de GitHub.

- Al abrirse, cada seis horas como máximo y solo en la primera página, la app descarga ese archivo (64 KB como máximo) y lo valida campo por campo: la etiqueta y el nombre del APK tienen que corresponder a la versión, porque van en la dirección de descarga. Si el `versionCode` es mayor que el instalado y el teléfono cumple el `minSdkVersion`, la página ofrece la versión.
- «Actualizar» descarga el APK de esa etiqueta (no de `latest`, que podría cambiar a media descarga) y lo acepta solo si tiene el tamaño y el SHA-256 anunciados, el mismo paquete, el `versionCode` anunciado y la misma llave de firma que la app instalada. Android compara la llave otra vez al instalar; la comprobación previa solo da un mensaje más claro.
- Lo instala con una sesión de `PackageInstaller`. Una app instalada desde un archivo no puede actualizarse sin que el usuario confirme, así que el sistema muestra su pantalla de instalación. La respuesta llega por un `PendingIntent` a un receptor protegido con un permiso de firma propio: otras apps no pueden fingirla, y además la app solo abre la pantalla de confirmación si corresponde a la sesión que creó y pertenece a una app del sistema.
- `build.sh` copia `notas/vX.Y.md` dentro del APK como `assets/novedades.md`. La primera vez que corre una versión después de una actualización (`lastUpdateTime` posterior a `firstInstallTime`), la app las muestra una vez; después de una instalación nueva, no.
- Las peticiones van con un `User-Agent` propio, sin el modelo del teléfono.

## Versión de Android de destino

La app declara Android 16 (`targetSdkVersion` 36). Play Protect avisa al instalar una app que apunta a más de dos versiones por debajo de la del teléfono; con la 28 de antes, los teléfonos recientes mostraban que la app «fue creada para una versión anterior». Apuntar a Android 16 trae estas reglas, que la app cumple:

- Los `PendingIntent` que el sistema llena (el permiso USB y el resultado de una instalación) se declaran mutables y van a un destino explícito, este paquete.
- Los receptores registrados en tiempo de ejecución son privados (`RECEIVER_NOT_EXPORTED`): solo los alcanzan el sistema y la propia app. El de las instalaciones además exige el permiso de firma propio.
- El permiso de Bluetooth se pide en tiempo de ejecución desde Android 12 («Dispositivos cercanos»); `BLUETOOTH` y `BLUETOOTH_ADMIN` quedan solo hasta Android 11.
- Desde Android 11, una app solo ve las apps que declara: el `<queries>` del manifiesto declara la acción de confirmar instalaciones, para que la revisión de que esa pantalla es del sistema siga funcionando.
- Desde Android 15 la ventana ocupa la pantalla completa, detrás de las barras: la primera página se aparta de las barras y del recorte de la cámara. Las sesiones ya eran de pantalla completa; ahora llegan también a la zona del recorte. Los controles quedan lejos de los bordes cortos, y si alguno cae bajo la cámara de algún teléfono se mueve con «Mover y ajustar controles».
- En Android 16, Atrás ya no llega por `onBackPressed()` sino por `OnBackInvokedCallback`. La app lo toma durante las sesiones y los editores, y lo suelta en la primera página, donde Atrás sale de la app como en cualquier otra.

No apunta a Android 17 (37) todavía: ahí el acceso a la red local pasa a necesitar un permiso en tiempo de ejecución, y el modo inalámbrico tendría que pedirlo.

## Compilar

Sin Gradle, con paquetes de Ubuntu 24.04 (o WSL en Windows):

```
sudo apt-get install aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 openjdk-21-jdk-headless curl zip unzip
./build.sh
```

`build.sh` llama a `tools/deps.sh`, que descarga Conscrypt de Maven Central y lo rechaza si su SHA-256 no es el escrito en el script. Las clases más nuevas que ese `android.jar` no trae (las del mando Bluetooth, de Android 9, y las del gesto Atrás, de Android 13) se compilan contra declaraciones en `stubs/`, y `build.sh` falla si alguna terminara dentro del APK. Los métodos nuevos de clases que sí existen se llaman por reflexión, solo en las versiones que los tienen.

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

Para publicar desde GitHub, guarda en el entorno `release` del repositorio (Settings, Environments) los secretos `KEYSTORE_BASE64` (el `.jks` en base64) y `KEYSTORE_PASSWORD` (contenido de `pass.txt`). Luego, en Actions, «Publicar versión», «Run workflow» con la versión (por ejemplo `v0.6`); empujar una etiqueta con ese nombre hace lo mismo. El flujo `release.yml` corre las pruebas en la JVM, comprueba que la versión coincida con `versionName` de `AndroidManifest.xml`, compila, firma, publica en Releases el APK con su SHA-256 y `actualizacion.txt`, y borra la llave del runner. Antes de cada versión, sube `versionCode` y `versionName`, y escribe sus notas en `notas/vX.Y.md`: son las de la página de Releases, las que la app muestra antes de actualizar y las que muestra una vez después (si no existe, GitHub arma las de la página con los commits y la app no muestra nada).

## Pruebas

`test/` contiene un adbd simulado que verifica la autorización RSA como lo hace adbd, la copia de archivos, el arranque de los dos servidores, el video, los mensajes de control y UHID, la lista de apps y la consulta de versión de la principal, también sobre un socket TCP como el modo sin cable, con sus servicios `tcpip:` y `usb:`, y dentro de TLS 1.3 como la depuración inalámbrica (con una llave emparejada, con una desconocida y sin identidad). Empareja contra un servidor en Java que sigue el protocolo de AOSP, con el código correcto y con uno equivocado, y compara los mensajes SPAKE2 y el cifrado del emparejamiento con vectores sacados de BoringSSL y AOSP. Además recorre los descriptores HID como un analizador (el de UHID y el de Bluetooth, que debe ser el mismo más su Report ID), simula toques sobre la geometría de todos los diseños (que nada se encime ni se salga de la pantalla en varios tamaños), lee la salida de `ip -4 -o addr show`, interpreta respuestas mDNS, ordena las direcciones donde buscar a la principal, traduce un mando físico al reporte HID, valida `actualizacion.txt` (también lo que escribe `tools/actualizacion.sh`, y que rechace etiquetas, nombres, hashes y tamaños fuera de lugar) y lee las notas como las muestra la app. `tools/cruce_aosp/cruce_aosp.sh` hace la prueba contra el código real de AOSP y BoringSSL (ver «Sin cable»).

```
./tools/deps.sh
CP=build/deps/conscrypt-openjdk-uber-2.10.0.jar
javac -cp $CP -d build/jvm $(find src/io/github/isoledadss/dualscreen/adb src/io/github/isoledadss/dualscreen/scrcpy src/io/github/isoledadss/dualscreen/pad src/io/github/isoledadss/dualscreen/video src/io/github/isoledadss/dualscreen/update test -name '*.java')
java -cp build/jvm:$CP io.github.isoledadss.dualscreen.test.SelfTest
```

`tools/test_sps.py` compara la reescritura del SPS con FFmpeg: codifica flujos con libx264 (Baseline, Main, High con matrices de cuantización y HRD, 4:4:4, 10 bits, entrelazado, recorte y color, cabeceras repetidas), les quita el VUI o la restricción, aplica la corrección y verifica que la imagen decodificada sea idéntica y que cada campo del SPS sea el esperado. Necesita `ffmpeg` con libx264.

## Seguridad

- Mientras está conectada, la secundaria tiene permisos de depuración sobre la principal: puede instalar apps, leer archivos accesibles a ADB y controlarla. El mando virtual actúa sobre la app que tenga el foco, no solo sobre el emulador.
- «Permitir siempre» deja autorizada la llave de la secundaria: quien tenga ese teléfono y un cable controla la principal mientras la depuración USB esté activa. Apágala al terminar (en Samsung, vuelve a encender el Bloqueador automático). En Opciones de desarrollador, «Revocar autorizaciones de depuración USB» borra la llave.
- Con la depuración inalámbrica todo va cifrado con TLS 1.3 y la principal solo acepta llaves emparejadas o autorizadas. La autenticación va en un solo sentido: la principal comprueba a la secundaria, pero no al revés, porque adbd crea una llave TLS nueva cada vez que arranca y el propio adb de Google acepta cualquiera. Un equipo que se hiciera pasar por la principal en tu red no podría controlarla ni ver su pantalla, pero sí mostrarte una imagen falsa y recibir tus toques. Úsala en redes tuyas y apágala cuando no la uses. Si la principal muestra un aviso de depuración o de vinculación que no esperabas, recházalo.
- Preparada por cable, la principal acepta conexiones ADB en el puerto 5555 de todas sus redes, sin cifrar, hasta que se reinicie o se toque «Dejar de escuchar por red» (apagar la depuración USB también la cierra). Nadie la controla sin una llave autorizada: ante una llave nueva, la principal pide permiso en pantalla, y si no fuiste tú hay que rechazarlo. Pero quien esté en la misma red puede ver el video y los toques que viajan. Úsalo en el punto de acceso de la principal, con contraseña WPA2 o WPA3, y no en redes públicas. Escucha también en los datos móviles; casi todos los operadores bloquean conexiones entrantes, pero la defensa real es la llave.
- El permiso de Internet se usa para descargar el servidor de scrcpy, verificado por SHA-256, para las actualizaciones y para la conexión sin cable, que no sale de la red local.
- Las actualizaciones confían en lo mismo que una descarga a mano desde Releases: la cuenta de GitHub del proyecto y la llave de publicación. Quien controlara la cuenta podría publicar una versión firmada por el flujo `release.yml`, así que la cuenta necesita autenticación de dos factores (de preferencia con llave de seguridad o passkey). Lo que la app añade es que el usuario no tiene que comprobar el SHA-256 a mano, y que Android sigue pidiendo confirmación. «Buscar actualizaciones» apaga la revisión.
- El mando Bluetooth no da ningún acceso a la principal más allá de sus botones. Se vincula con la confirmación de un código en los dos aparatos; si el aviso de vinculación pregunta además por contactos o mensajes, no hace falta permitirlo, porque el mando no los usa. El teléfono se vuelve visible solo cuando lo pide la app (o «Hacer visible»), por dos minutos y con el permiso del sistema, y la app no busca dispositivos ni pide ubicación. Como el otro mando, actúa sobre la app que tenga el foco en la principal. Para quitarlo, basta desvincularlo en cualquiera de los dos aparatos.
- La secundaria ideal es un teléfono dedicado: si ya no recibe parches de seguridad, mejor que no sea tu teléfono de todos los días.

## Límites conocidos

- Apps con protección de captura (bancos, Netflix) se ven en negro en la segunda pantalla.
- Sin audio por la secundaria: el sonido sale de la principal.
- La principal necesita Android 10 para la pantalla virtual. El mando HID puede fallar en versiones viejas por permisos de `/dev/uhid`; la app lo avisa.
- Sin cable hay más retraso que por cable, y depende de la señal.
- La depuración inalámbrica no funciona mientras la principal comparte su punto de acceso; ahí queda «Preparar el principal por cable», que hay que repetir después de cada reinicio.
- La conexión cifrada no se ha probado todavía en un Moto Z2 Play con Android 8: Conscrypt firmando con una llave del Keystore depende de cómo cada fabricante implementó el Keymaster.
- Por Bluetooth solo va el mando. El video no cabe: Bluetooth da unos pocos Mbps en el mejor caso y ADB no viaja por él.
- El mando Bluetooth necesita Android 9 en el teléfono que lo usa (el Moto Z2 Play, con Android 8, no puede) y que el fabricante haya dejado el perfil HID Device. Se suelta si la app sale de la pantalla.
- Con mandos Bluetooth en la principal, el modo inalámbrico en 2.4 GHz puede tener pausas: mejor 5 GHz (ver «Mando Bluetooth»).

## Contribuir

Cada push y pull request pasa por `build.yml`: pruebas en la JVM, la comparación del SPS contra FFmpeg y la compilación del APK. Un cambio que rompa alguna de las tres no se integra. Para reportar un problema de latencia, incluye lo que muestra «Estadísticas» y el modelo de los dos teléfonos.

## Créditos

- [scrcpy](https://github.com/Genymobile/scrcpy) (Apache 2.0): servidor que corre en la principal y protocolo de control. Ver `NOTICE`.
- [Barlow](https://github.com/jpt/barlow) (SIL Open Font License 1.1): la tipografía de la app, en `assets/fuentes/`, con su licencia en `licencias/Barlow-OFL.txt`.
- [Conscrypt](https://github.com/google/conscrypt) (Apache 2.0), con BoringSSL: TLS 1.3 para la depuración inalámbrica. Avisos en `licencias/Conscrypt-NOTICE.txt`; el APK lleva las licencias en `assets/licencias/`.
- El emparejamiento sigue el protocolo de adb en AOSP y la variante de SPAKE2 de BoringSSL (los dos Apache 2.0); el código Java es propio.
- Las claves de baja latencia por fabricante, el reloj al máximo en Qualcomm, la forma de presentar los cuadros y los candados de wifi siguen lo que hace [Moonlight para Android](https://github.com/moonlight-stream/moonlight-android); no se copió su código.

## Licencia

Apache 2.0, ver `LICENSE` y `NOTICE`. Copyright 2026 ISoledadSS.
