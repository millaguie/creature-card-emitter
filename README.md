# Creature Emitter 0.99.0

Android app for Creature Cards. It reads `.journal` backups, manages a local card vault, scans real NTAG216 cards, verifies signatures and emits cards over NFC.

## Features

- Read one or more Creature Journal `.journal` backups from `Download`.
- Store cards and player identities in a local SQLite database.
- Scan physical NTAG216 cards: read the full 888-byte user memory and store the 858-byte payload, including the 48-byte signature.
- Verify the signature with ECDSA P-192 / SHA-256 and the official MysteryHack public key.
- Show `FIRMA VÁLIDA`, `FIRMA INVÁLIDA` or `SIN FIRMA`.
- Emit the selected card from the phone as an NDEF Type 4 tag over NFC.
- Emit all cards one by one in queue mode.
- Write a full copy (888 bytes) to a blank NTAG216 card.
- Create a remix backup from several backups with one chosen player identity.
- Rename saved identities.
- Edit a creature and save it as a new unsigned card.
- Send or receive a backup over NFC between two Creature Emitter phones.
- Configure up to 3 quick actions on the Home screen (default: scan an NFC card).
- Send the selected creature to a ChameleonUltra over USB OTG or Bluetooth LE (NTAG216 slot upload).
- English and Spanish UI, selected automatically from the Android system locale.

## Screens

- **Inicio** — summary and shortcuts to the four main sections.
- **Emitir por NFC** — pick a card, search/filter cards, and send it to another phone.
- **Almacén local** — local database, import from loaded backups, edit/save as new.
- **Tarjetas físicas** — scan a real card or duplicate to NTAG216.
- **Backups y transferencia** — open backups, create remixes, send/receive backups over NFC.

The app follows the Android system language: Spanish when the system locale is Spanish, English otherwise.

## NFC compatibility

| Reader | Phone HCE Type 4 | NTAG216 card | ChameleonUltra NTAG216 |
|---|---:|---:|---:|
| Android Creature Journal | Yes | Yes | Yes |
| Badge (PN532) | **No** | Yes | Yes |

The badge firmware uses `readNTAG216()` (Type 2 pages). It cannot read Android HCE Type 4 tags. A signed card emitted by the phone works phone-to-phone and is accepted as verified by Creature Journal. Backup cards have no signature, so another phone shows them as unverified unless "Scan unverified cards" is enabled or the 10-tap bypass is used. The badge ignores signatures.

## Problems and limits

- **Phone → badge over NFC does not work.** Android HCE only emulates ISO-DEP Type 4 tags. The badge's PN532 calls `readNTAG216()` and expects Type 2 NTAG216 memory pages. The badge may detect the phone, but the read fails.
- **To use the badge, the card must be an NTAG216 Type 2.** Use a blank NTAG216 card written by the app, or a ChameleonUltra emulating an NTAG216 slot.
- **ChameleonUltra always uses a slot.** The device has 8 slots; it cannot emulate a card without loading it into one. The app reads the slots first and shows their type/name; overwriting a used slot asks for confirmation. A slot can be reserved for emulation, or backed up/restored later.
- **ChameleonUltra needs its own NFC field.** Once the slot is uploaded and active, the Chameleon emulates the card with its own antenna; the badge reads the Chameleon, not the phone. The phone is only used to configure it over USB OTG or BLE.
- **USB OTG needs a host-capable phone and cable.** The app needs permission to access the USB device. If the device is not found, check the OTG cable and that the Chameleon is connected to the phone, not the computer.
- **ChameleonUltra over BLE needs Bluetooth permissions.** On Android 12+ the app asks for Nearby devices (Bluetooth scan/connect); on older Android it asks for Location, which Android requires for BLE scanning. Press the Chameleon button to wake it and keep it near the phone while the app scans. The default firmware exposes the Nordic UART Service without pairing; if BLE pairing was enabled on the device, disable it or pair the device first.
- **ChameleonUltra must be in tag (emulator) mode.** The app switches it to emulator mode, sets the slot to NTAG216, uploads pages 0–225 (header + 888 bytes), activates the slot and saves it to flash. Pages 226–230 (AUTH0/PWD/config) are left at the firmware factory defaults; LF emulation in that slot is disabled. The slot stays on the Chameleon so the badge can read it even if the phone disconnects.
- **Phone-to-phone NFC only verifies signed cards.** The official Creature Journal checks the ECDSA P-192 signature. Backups exported by the official app have zeroed signatures; scanned physical cards keep their signature. Unsigned or invalid cards are still saved by this app, but another phone marks them as unverified unless "Scan unverified cards" or the 10-tap bypass is used.
- **The badge ignores signatures.** It accepts a Type 2 NTAG216 card with valid NDEF data even if the ECDSA signature is zero or invalid.
- **Imported backups replace the journal.** In Creature Journal, import replaces all creatures and player data. Export a backup first.
- **Backups contain secrets and player keys.** Do not share them. NFC backup transfer uses a random 6-digit session code generated by the sender; the receiver must enter that code before the sender authorizes the transfer (five wrong attempts block it). The code is never sent in the NFC metadata.
- **Older Android storage:** on Android 9 and older, received backups are saved inside the app's external files folder rather than the public Downloads folder.
- **Bluetooth confirmation:** the app asks before connecting to a discovered Bluetooth device and verifies the Chameleon model/firmware handshake before uploading card data. A malicious nearby BLE device advertising as Chameleon cannot be silently trusted.

## Build

Needs JDK 17+ and Android SDK platform 35 with build-tools 35.0.0.

```sh
export ANDROID_HOME=$HOME/android-sdk
./build.sh
```

The APK is written to `build/creature-emitter.apk`.

GitHub Actions builds the APK on every push/PR and uploads it as the `creature-emitter-apk` artifact. Pushing a tag like `v0.99.0` also attaches the APK to a GitHub Release.

For release signing, configure GitHub Actions secrets `RELEASE_KEYSTORE_B64` (base64 of a keystore), `RELEASE_KEYSTORE_PASS`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASS`. Tagged `v*` builds fail if any of these secrets are missing, and the tag must match `android:versionName` in `app/AndroidManifest.xml`. `build.sh` accepts the corresponding `RELEASE_KEYSTORE`, `RELEASE_KEYSTORE_PASS`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASS` environment variables; local non-tag builds fall back to a debug keystore created once in `build/debug.keystore`.

## Install

```sh
adb install -r build/creature-emitter.apk
```

## Storage and permissions

- Cards and identities are stored in the app-private SQLite database `creature_emitter.db`.
- Older `local_store.json` and `identities.json` files are migrated automatically.
- The app has **no Internet permission**.
- Android 11+ asks for "All files access" only to list and read `.journal` / `.json` files in `Download`. The system file picker can be used for other folders (restricted on some stores).
- Backups can contain card secrets and player keys. Treat them as sensitive files.

## Notes

- Exported backup cards have the signature bytes set to zero; scanned cards keep them.
- A new card created with "Editar y guardar como nueva" is saved unsigned.
- Importing a backup in Creature Journal replaces the whole journal.
- `TODO.md` lists any remaining pending work.
