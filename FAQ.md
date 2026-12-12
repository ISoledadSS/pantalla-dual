# Preguntas frecuentes

La ayuda de Pantalla Dual vive aquí, no dentro de la app. El principal es el teléfono donde corren las apps y los emuladores; el secundario es el que tiene Pantalla Dual.

- [Qué necesito](#qué-necesito)
- [Cómo activo la depuración en el principal](#cómo-activo-la-depuración-en-el-principal)
- [Cómo conecto por cable](#cómo-conecto-por-cable)
- [Cómo conecto sin cable](#cómo-conecto-sin-cable)
- [Qué hace cada modo](#qué-hace-cada-modo)
- [Cómo configuro Azahar y melonDS](#cómo-configuro-azahar-y-melonds)
- [Cómo uso el modo mando](#cómo-uso-el-modo-mando)
- [Cómo juego entre varios](#cómo-juego-entre-varios)
- [Cómo lo uso como mando en una PC](#cómo-lo-uso-como-mando-en-una-pc)
- [Cómo muevo los controles](#cómo-muevo-los-controles)
- [Puedo usar un mando físico](#puedo-usar-un-mando-físico)
- [La segunda pantalla sale chica o con barras](#la-segunda-pantalla-sale-chica-o-con-barras)
- [Cómo salgo](#cómo-salgo)
- [Cuánto retraso tiene](#cuánto-retraso-tiene)
- [Qué significa cada mensaje](#qué-significa-cada-mensaje)
- [Qué no funciona](#qué-no-funciona)
- [Cómo se actualiza](#cómo-se-actualiza)
- [Seguridad](#seguridad)

## Qué necesito

- Principal: Android 10 o superior, con la depuración USB activada. No necesita la app.
- Secundario: Android 7 o superior, con Pantalla Dual.
- Por cable: entre teléfonos recientes basta un cable USB-C a USB-C. Si alguno es más viejo, pon un adaptador OTG en el secundario y usa un cable que transmita datos.
- Sin cable: el principal necesita Android 11 o superior (depuración inalámbrica) y los dos deben estar en el mismo wifi.
- Mando Bluetooth: cada teléfono que lo use necesita Android 9 o superior y Pantalla Dual. El principal no necesita la app ni la depuración, y puede ser una PC con Bluetooth.

## Cómo activo la depuración en el principal

1. Abre Ajustes, Acerca del teléfono (en Samsung, Información de software) y toca siete veces «Número de compilación». Así aparecen las Opciones de desarrollador.
2. En Opciones de desarrollador, activa «Depuración USB».
3. En Samsung, apaga también el Bloqueador automático (Ajustes, Seguridad y privacidad): bloquea los comandos por cable.

## Cómo conecto por cable

1. Conecta los teléfonos. Con un cable USB-C a USB-C, en el secundario abre Ajustes, Dispositivos conectados, USB, y en «USB controlado por» elige «Este dispositivo». Si esa opción no aparece, usa el adaptador OTG en el secundario.
2. En Pantalla Dual deja «Conexión» en «Cable» y elige un modo.
3. La primera vez, acepta el permiso USB en el secundario y, en el principal, marca «Permitir siempre» y toca «Permitir».

## Cómo conecto sin cable

Sirve cuando el cable no puede ir en el secundario; por ejemplo, con el Moto Gamepad puesto, que tapa el puerto USB del Moto Z. Usa la depuración inalámbrica del principal, cifrada.

1. Pon los dos teléfonos en el mismo wifi. Fuera de casa, enciende el punto de acceso del secundario y conecta el principal a él.
2. En el principal, en Opciones de desarrollador, enciende «Depuración inalámbrica» y marca «Permitir siempre en esta red».
3. En Pantalla Dual elige «Inalámbrica» y toca «Emparejar con código». En el principal, dentro de Depuración inalámbrica, toca la opción de vincular el dispositivo con un código y escribe en el secundario los 6 dígitos. Esto se hace una sola vez.
4. Elige un modo: la app encuentra sola al principal.

El punto de acceso del principal no sirve: Android no enciende la depuración inalámbrica mientras el teléfono comparte su conexión.

Con Android 17, la depuración inalámbrica vuelve a encenderse sola en las redes que permitiste. En versiones anteriores se apaga al reiniciar o al cambiar de red; se enciende otra vez con su mosaico de ajustes rápidos (Opciones de desarrollador, mosaicos para desarrolladores). Si pasa una semana sin usarse, el principal olvida al secundario y hay que emparejar otra vez.

### Y si no hay depuración inalámbrica

Con Android 10 en el principal, o si el principal tiene que compartir su punto de acceso, queda «Sin depuración inalámbrica», abajo de «Emparejar con código»:

1. Con el cable conectado, toca «Preparar el principal por cable». El principal queda escuchando por la red hasta que lo reinicies.
2. Quita el cable y pon los dos en la misma red (por ejemplo, el secundario en el punto de acceso del principal).
3. Elige un modo.

Esa conexión no va cifrada: úsala solo en redes tuyas, con contraseña. «Dejar de escuchar por red» la cierra.

## Qué hace cada modo

- Modo emulador: el secundario se pone horizontal y hace de pantalla de abajo de un emulador de doble pantalla, con controles alrededor (o con el mando conectado al secundario).
- Modo mando: todo el secundario es un mando del principal, sin video, para cualquier emulador o juego que acepte mandos.
- Mando Bluetooth: lo mismo, pero el teléfono se conecta como un mando Bluetooth, sin depuración. Sirve para jugar entre varios (cada teléfono es un jugador) o como mando de una PC.
- Pantalla extendida: el secundario muestra una pantalla virtual del principal para abrir ahí cualquier app. Va en vertical u horizontal según «Orientación», en la primera página. Con ··· y luego Apps eliges qué abrir.

## Cómo configuro Azahar y melonDS

Azahar (3DS):

1. En Ajustes, Diseño, elige «Single Screen» como diseño horizontal y «Bottom Screen» para la pantalla secundaria.
2. En Ajustes, Controles, usa «Mapeo de Mando Automático» y toca A en el secundario cuando lo pida. Si tu versión no lo tiene, asigna cada botón tocándolo en el secundario.
3. En el menú del juego, apaga «Mostrar superposición de controles».

melonDS con doble pantalla (DS): elige «Internal: Top, External: Bottom», usa el diseño DS de los controles y asigna cada botón en su configuración de entrada.

En Pantalla Dual, «Emulador» cambia los controles en pantalla: 3DS (con Circle Pad y C-Stick) o DS (cruceta y botones más grandes).

## Cómo uso el modo mando

En «Mando», elige el diseño de la consola que vas a emular: 3DS, DS, Switch, N64, Game Boy Advance, Game Boy y Game Boy Color, PS1 y PS2, o PSP. El principal ve un control llamado «Pantalla Dual control virtual». En cada emulador abre su configuración de controles, elige ese control si pregunta cuál, y revisa o asigna cada botón tocándolo en el secundario. El nombre no cambia, así que la asignación queda guardada para la próxima vez.

Cada diseño ya manda lo que su emulador suele esperar:

- 3DS, DS, Switch, Game Boy y Game Boy Advance: por letra, como las consolas de Nintendo. La A de la pantalla manda A esté donde esté (en el rombo, A va a la derecha, B abajo, X arriba e Y a la izquierda); en Switch, − y + son SELECT y START.
- PS1/PS2 y PSP: ✕, ○, □ y △ llegan como los botones de abajo, derecha, izquierda y arriba de un mando de Android, que es como los leen PPSSPP, DuckStation y NetherSX2.
- N64: los botones C mueven el stick derecho, que es como RetroArch y Mupen64Plus FZ los asignan; Z llega como L2.

Por wifi, el secundario manda señales cortas cada 40 ms para que el wifi del principal no se duerma entre botón y botón. Gasta un poco más de batería.

## Cómo juego entre varios

Con el mando Bluetooth: cada amigo instala Pantalla Dual en su teléfono (Android 9 o superior) y su teléfono se vuelve un mando más del principal. No hace falta cable ni depuración, y el principal no necesita la app.

1. En el teléfono que hará de mando, elige el diseño en «Mando» (en Controles) y toca «Mando Bluetooth». Con Android 12 o superior, la primera vez pide el permiso «Dispositivos cercanos»: acéptalo. Si el Bluetooth está apagado, la app pide encenderlo.
2. La primera vez, la app pide que el teléfono sea visible por dos minutos: acepta. En la pantalla aparece su nombre Bluetooth.
3. En el principal, abre los ajustes de Bluetooth, busca ese nombre y vincúlalo. Acepta el código en los dos teléfonos. Si el aviso pregunta por contactos o mensajes, no hace falta permitirlo.
4. Listo: el principal lo ve como un mando con el nombre de ese teléfono. En los emuladores que aceptan varios jugadores (RetroArch, por ejemplo), elige en la configuración de cada jugador cuál es su mando.

Las siguientes veces basta con tocar «Mando Bluetooth»: se reconecta solo. Si se corta, toca cualquier control para reconectar, o ··· y luego «Conectar con». El secundario, en el modo mando por cable o wifi, puede ser otro jugador al mismo tiempo.

La app tiene que quedarse en pantalla: si sales de ella, Android suelta el mando y el principal lo pierde hasta que vuelvas. Algunos fabricantes quitan de sus teléfonos la función que lo hace posible; ahí la app lo avisa. En Android 8 viene apagada de fábrica, así que el Moto Z2 Play no puede: él juega con el modo mando.

Si los mandos se congelan a ratos o solo responde uno:

- Con el secundario por wifi y mandos Bluetooth a la vez, el principal reparte la misma radio entre los dos. En 2.4 GHz comparten banda y se estorban; usa una red de 5 GHz (si alguno de los teléfonos comparte su punto de acceso, configúralo en 5 GHz) o conecta el secundario por cable.
- En el emulador, cada mando tiene que estar asignado a un jugador distinto. Si dos quedan en el mismo jugador, o uno en el 3 cuando el juego es de dos, ese no responde. En Mupen64Plus FZ se asigna en su configuración de controles, por jugador.
- Si un mando se desconectó y volvió, algunos emuladores no lo reconocen hasta reasignarlo o reabrir el juego.

## Cómo lo uso como mando en una PC

Con el mando Bluetooth, una PC con Bluetooth lo vincula como cualquier mando. Hace falta un teléfono con Android 9 o superior: el Moto Z2 Play no puede.

1. En el teléfono, elige el diseño en «Mando» (en Controles) y toca «Mando Bluetooth». Acepta que sea visible.
2. En Windows, abre Configuración, Bluetooth y dispositivos, Agregar dispositivo, Bluetooth, y elige el nombre del teléfono. Confirma el código en los dos.
3. El teléfono dice «Listo» con el nombre de la PC.

Abre el modo antes de vincular. Windows decide qué usa de un aparato en el momento de vincularlo: si el teléfono ya estaba vinculado desde antes (para pasar archivos, por ejemplo), la PC no ve el mando. Quita el teléfono de la lista de Bluetooth de la PC y vincúlalo otra vez con el modo abierto.

La PC lo ve como un mando genérico, no como uno de Xbox, porque Windows reconoce los de Xbox por fabricante y modelo, y esos datos los pone el sistema del teléfono, no la app. Para probarlo, escribe `joy.cpl` en Ejecutar (Win+R): ahí se ven los botones, los dos sticks y la cruceta.

- Emuladores: lo asignan como cualquier mando en su configuración de controles.
- Juegos de Steam: en Steam, Ajustes, Mando, activa Steam Input para mandos genéricos. La primera vez pide asignar cada botón; después los juegos lo ven como un mando de Xbox.
- Juegos fuera de Steam que solo aceptan mandos de Xbox: no lo ven solos. Agrégalos a Steam como juego externo para usar lo mismo.

En el probador de Windows, A es el botón 1, B el 2, X el 4, Y el 5, L1 el 7, R1 el 8, L2 el 9, R2 el 10, Select el 11, Start el 12, Home el 13 y los clics de los sticks el 14 y el 15. El 3 y el 6 no se usan.

El movimiento no viaja en este mando: los programas de PC solo leen el giroscopio de mandos que reconocen por modelo.

## Cómo muevo los controles

En la primera página, «Mover y ajustar controles». Arriba eliges el diseño; arrastra cada control con un dedo y, sin soltarlo, usa un segundo dedo para cambiar su tamaño (o «−» y «+» con el control elegido). «Restablecer» vuelve a como venía y «Listo» termina. Se guarda solo, por diseño.

Durante una sesión, toca ··· y luego «Mover controles»: el mismo editor, para el diseño que estás usando.

## Puedo usar un mando físico

Sí. Con un mando conectado al secundario (el Moto Gamepad, uno Bluetooth o uno USB):

- En el modo emulador, el mando reemplaza a los controles en pantalla y la pantalla de abajo usa toda la altura.
- En el modo mando, sus botones también llegan al principal y se iluminan en la pantalla. Su botón Home funciona como HOME.

## La segunda pantalla sale chica o con barras

Sin controles en pantalla (porque hay un mando conectado al secundario o porque los apagaste), «Pantalla sin controles» elige su forma:

- Automática: 4:3 si hay un mando conectado, completa si no.
- 4:3: como la pantalla de abajo de 3DS y DS, con barras a los lados.
- 4:3 estirada: lo mismo, pero estirado hasta llenar la pantalla. Se ve más ancho, sin barras.
- 16:9: 1920x1080, como una pantalla Full HD, con barras a los lados si este teléfono es más alargado.
- 16:9 estirada: lo mismo, estirado hasta llenar la pantalla.
- Completa: toma la forma de este teléfono, para apps que dibujan en cualquier forma.

Si la imagen queda en un recuadro con negro alrededor, no es Pantalla Dual: siempre centra la imagen. Es la app del principal, que dibuja en un recuadro propio aunque la pantalla sea más grande. Toca ··· y luego «Recortar»: Pantalla Dual busca dónde termina el negro y agranda el recuadro hasta llenar la pantalla (estirado si elegiste una forma «estirada»). «Sin recorte» lo regresa. Si la app cambia su recuadro, por ejemplo al abrir un juego, vuelve a tocarlo.

Si el recorte deja fuera un pedazo del recuadro, prueba otra forma, como 4:3: hay apps que acomodan su recuadro según el tamaño de la pantalla, y en alguna forma no les cabe completo. Lo que no llega al secundario, el recorte no lo puede mostrar.

Si la primera página dice «Mando conectado» y no tienes ninguno, Android reportó algo de este teléfono como mando; por eso la automática eligió 4:3.

La pantalla extendida no usa esta opción: toma la forma de este teléfono, en vertical u horizontal según «Orientación».

## Cómo salgo

Con el botón Atrás del secundario o con ···, y luego «Salir». En la pantalla extendida, Atrás es el Atrás del principal; ahí sales con ···.

## Cuánto retraso tiene

Los botones llegan al principal en pocos milisegundos. La imagen tarda más, porque se captura y codifica en el principal, viaja y se decodifica en el secundario.

Por cable hay menos retraso que por wifi. Sin cable ayuda:

- Usar el punto de acceso del secundario en lugar de un módem: cada paquete cruza el aire una vez y no dos.
- Usar 5 GHz en lugar de 2.4 GHz, que está más saturada y la comparte el Bluetooth. Con mandos Bluetooth conectados al principal, 5 GHz es casi obligatorio: en 2.4 GHz se estorban y aparecen pausas en todos los mandos.

«Estadísticas», en la app, muestra cuadros por segundo, cuánto tarda cada cuadro dentro del decodificador del secundario, el bitrate, los cuadros saltados y la ida y vuelta por la red de los mensajes de control, con el máximo del último segundo. El tiempo del decodificador no es el retraso total, solo un tramo. Un máximo alto en la ida y vuelta delata las pausas del wifi.

## Qué significa cada mensaje

- «Conectado, pero sin depuración USB»: el cable está bien, pero el principal no tiene la depuración activada o la bloquea el Bloqueador automático de Samsung.
- «No encuentro el teléfono principal»: revisa que el cable transmita datos y, con USB-C a USB-C, elige «USB controlado por: Este dispositivo» en el secundario.
- «No veo al principal en la red»: enciende su depuración inalámbrica y revisa que los dos estén en el mismo wifi.
- «El teléfono principal no reconoce a este»: el principal olvidó el emparejamiento; toca otra vez «Emparejar con código».
- «Se perdió la conexión»: se cortó el cable o el wifi.
- «Este teléfono no puede ser mando Bluetooth»: tiene Android 8 o anterior, o su fabricante quitó el perfil HID Device. Ese teléfono puede usar el modo mando por cable o wifi.
- «Otra app usa el Bluetooth como mando o teclado»: Android deja que solo una app a la vez lo haga. Ciérrala y vuelve a intentar.
- «Falta vincularlo»: el principal todavía no lo vincula; sigue los pasos de «Cómo juego entre varios».
- «Falta el permiso «Dispositivos cercanos»»: Android 12 o superior lo pide para que el teléfono actúe como mando. Se da en Ajustes, Aplicaciones, Pantalla Dual, Permisos.

## Qué no funciona

- Apps con protección de captura (bancos, Netflix) se ven en negro en el secundario.
- No hay audio en el secundario: el sonido sale del principal.
- Por Bluetooth solo va el mando: el video no cabe en su ancho de banda.
- El mando Bluetooth necesita Android 9 o superior; el Moto Z2 Play, con Android 8, no puede.

## Cómo se actualiza

Desde la 0.7, al abrirse (cada seis horas como máximo) la app revisa en GitHub si hay una versión nueva. Si la hay, la primera página dice «Versión X disponible»: «Novedades» muestra qué cambió y «Actualizar» la descarga y la instala. Android siempre pide confirmar, y la primera vez pide además permitir que Pantalla Dual instale apps. Al abrirla ya actualizada, muestra una vez sus novedades.

«Buscar actualización», al final de la página, revisa en ese momento. Para que no revise sola, apaga «Buscar actualizaciones» en Avanzado.

Una versión de prueba, firmada con otra llave, no se puede actualizar así: desinstálala e instala la publicada en GitHub.

## Seguridad

- Mientras está conectado, el secundario tiene permisos de depuración sobre el principal: puede controlarlo, instalar apps y leer archivos accesibles a la depuración. El mando virtual actúa sobre la app que tenga el foco, no solo sobre el emulador.
- «Permitir siempre» deja autorizada la llave del secundario: quien lo tenga y un cable controla el principal mientras la depuración USB esté activa. Al terminar, apaga la depuración; en Samsung, vuelve a encender el Bloqueador automático. En Opciones de desarrollador, «Revocar autorizaciones de depuración USB» borra la llave.
- Con la depuración inalámbrica todo va cifrado y solo entra el teléfono emparejado; la llave vive en el Keystore del secundario y no sale de ahí. Aun así, enciéndela solo en redes tuyas y apágala cuando no la uses. Si el principal muestra un aviso de depuración o de vinculación que no esperabas, recházalo.
- «Preparar el principal por cable» deja la depuración abierta por la red, sin cifrar, hasta reiniciar el principal o tocar «Dejar de escuchar por red». Nadie lo controla sin una llave autorizada, pero alguien en la misma red podría ver la imagen.
- Internet se usa para descargar una vez el servidor de scrcpy, que se verifica con su huella SHA-256, y para las actualizaciones: la app lee un archivo de texto de las versiones publicadas en GitHub y solo instala un APK con el tamaño y el SHA-256 que ese archivo anuncia, firmado con la misma llave que la app instalada; Android vuelve a comprobar la llave y pide confirmar. GitHub ve tu dirección IP, como en cualquier descarga. Entre los teléfonos, todo va por el cable o por la red local.
- El mando Bluetooth no le da a nadie acceso al principal más allá de los botones. Se vincula confirmando un código en los dos teléfonos, y el teléfono solo se vuelve visible cuando lo pides, por dos minutos. Para quitarlo, desvincúlalo en cualquiera de los dos.
- Lo ideal es que el secundario sea un teléfono dedicado: si ya no recibe parches de seguridad, mejor que no sea tu teléfono de todos los días.
