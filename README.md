# Creature Card Emitter

App Android nativa (Java, sin dependencias externas) para:

1. Leer uno o varios backups `.journal` exportados desde **Creature Journal**.
2. Elegir una criatura y **exponerla por NFC** como una tarjeta Creature Card (NDEF externo `mysteryhack.com:cc1`, 858 bytes) mediante HCE / NFC Forum Type 4 Tag.
3. Recorrer **todas las criaturas una a una** en modo cola, avanzando automáticamente cuando el móvil lector termina de leer y se separa.
4. Crear un **backup remix**: fusiona las criaturas de todos los backups cargados, elige una de las identidades de jugador disponibles (o un jugador nuevo) y, opcionalmente, marca las criaturas nuevas para esa identidad como `pending` / out-of-sync para que se sincronicen al importar el remix.

## Compilar

Requisitos:

- JDK 17 o superior (`javac`, `keytool`).
- Android SDK con `platforms;android-35` y `build-tools;35.0.0`.
  - Por ejemplo: `sdkmanager "platforms;android-35" "build-tools;35.0.0"`
- `ANDROID_HOME` apuntando al SDK (por defecto se usa `$HOME/android-sdk`).

```sh
chmod +x build.sh
./build.sh
```

El APK queda en `build/creature-emitter.apk`.

Instalar:

```sh
adb install -r build/creature-emitter.apk
```

## Uso

### Cargar backups

1. En Creature Journal: pestaña **Player** → **Journal Backup** → **Export**.
2. Copia los archivos `.journal` al móvil emisor (o ábrelos directamente desde donde estén).
3. En Creature Card Emitter pulsa **Abrir backups**.
   - En Android 11+ la primera vez pedirá **acceso a todos los archivos** (ajuste especial de Android) y abrirá la pantalla correspondiente. Es necesario porque Android no permite al selector del sistema abrir directamente `Download` y filtrar por extensión a la vez.
   - Después la app lee directamente `Download` y muestra su propia lista con selección múltiple, **filtrando solo `.journal` y `.json`**. El botón **Otro archivo...** abre el selector del sistema por si el backup está en otra carpeta.
   - Se recuerdan los backups elegidos; si un archivo no es un journal v6 válido, la app lo rechaza al cargarlo.
   - La app **no tiene permiso de Internet**; el acceso a archivos se usa solo para leer los backups.

### Exponer una criatura por NFC

1. Activa NFC en el móvil emisor y mantén la pantalla encendida.
2. Haz **tap en una criatura de la lista**: se selecciona y pasa inmediatamente a emitirse por NFC (verás el aviso “Emitiendo por NFC” y el estado verde en el panel superior). También puedes usar **Anterior** / **Siguiente**.
3. Acerca el otro móvil (con Creature Journal abierto en modo escaneo) a la parte trasera del emisor.
4. La tarjeta expuesta es el payload de 858 bytes guardado en el backup.

### Almacén local

La app tiene un almacén local persistente en su almacenamiento privado (`local_store.json`), independiente de que los archivos de backup sigan existiendo o estén disponibles:

- **Importar al almacén**: guarda la criatura seleccionada (una a una).
- **Importar todas**: importa en batch todas las criaturas cargadas actualmente.
- **Ver solo almacén local (N)**: filtra la lista para mostrar exclusivamente las criaturas guardadas en el almacén local.
- Las criaturas importadas aparecen marcadas con `· LOCAL` en la lista y `EN ALMACÉN LOCAL` en el panel de la criatura.
- El almacén local también se incluye al generar un **backup remix**.

**Importante:** el backup de Creature Journal guarda la tarjeta con la **firma a cero** (solo conserva `secret` y resto de datos). Por tanto, la app lectora mostrará la tarjeta como *unverified* / “Signature Verification Failed” salvo que tenga activada la opción **Scan unverified cards** o se confirmen los 10 toques. El `secret` sí viaja en el payload y sirve para sincronizar si el lector lo importa/escanea con esa advertencia permitida.

**Compatibilidad con el badge:** la emulación HCE del móvil es un **NDEF Type 4 Tag sobre ISO-DEP** (AID `D2760000850101`). El firmware del badge PN532 llama a `readNTAG216()` y espera una **NTAG216 física Type 2** (lectura de páginas 4–225), por lo que **no puede leer la emulación HCE del móvil**. Para el badge hay que grabar el payload en una NTAG216 física o meter el `.CRE` en su flash; el badge sí ignora la firma.

### Modo todas

Activa **Modo todas: avanzar automáticamente tras cada lectura**. Cuando el lector completa la lectura del NDEF y se separa (`onDeactivated`), el emisor pasa a la siguiente criatura de la lista ordenada. También puedes avanzar manualmente con **Anterior/Siguiente**.

### Backup remix

1. Pulsa **Backup remix**.
2. Elige la identidad del jugador que se conservará en el remix (o “Sin identidad / jugador nuevo”).
3. Marca o desmarca:
   - **Marcar como out-of-sync (pending) las criaturas nuevas para esta identidad**
     - Marcado: las criaturas que no estaban en los backups de la identidad elegida se guardan con un descubrimiento `sync: "pending"` y timestamp actual; al importar el remix en Creature Journal y pulsar Sync, la app intentará enviarlas al servidor.
     - Desmarcado: no se envían; se conservan como `counted`/no pendientes.
4. Guarda el `.journal` generado.

Reglas de fusión:

- Las criaturas se fusionan por ID (`creatureIdHex`).
- Se prefiere la tarjeta con `secret` no vacío y `verified: true`; si hay empate, la del backup de la identidad elegida.
- Se unen colecciones, notas y descubrimientos por evento.
- El bloque `player` es el de la identidad elegida (o `{}` para jugador nuevo).
- Los `settings` salen del backup de la identidad elegida (o del primer backup).
- Se recalcula `found` de cada colección.

## Limitaciones y avisos

- **No usa Internet** ni pide permisos de red; todo es local.
- En Android 11+ usa el permiso especial `MANAGE_EXTERNAL_STORAGE` únicamente para listar y leer `Download` y filtrar `.journal`/`.json`. Es una app pensada para instalación directa/GitHub, no para Google Play (que restringe ese permiso).
- La emulación HCE implementa un **NDEF Type 4 Tag** mínimo (solo lectura) con AIDs `D2760000850101` y `D2760000850100` y un único registro externo `mysteryhack.com:cc1` de 858 bytes.
- Los backups contienen **secret** de las tarjetas y la **clave de jugador**; trátalos como archivos sensibles.
- Importar un backup en Creature Journal **reemplaza todo el journal** (criaturas y jugador). Haz copia antes.
- Las criaturas reconstruidas solo desde la API pública no tienen `secret` real y el servidor rechazará su sincronización.
