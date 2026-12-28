# Creature Emitter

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
- Send the selected creature to a ChameleonUltra over USB OTG (NTAG216 slot upload).

## Screens

- **Inicio** — summary and shortcuts to the four main sections.
- **Emitir por NFC** — pick a card, search/filter cards, and send it to another phone.
- **Almacén local** — local database, import from loaded backups, edit/save as new.
- **Tarjetas físicas** — scan a real card or duplicate to NTAG216.
- **Backups y transferencia** — open backups, create remixes, send/receive backups over NFC.

The current UI text is Spanish. English/Spanish selection from the Android locale is still pending.

## NFC compatibility

| Reader | Phone HCE Type 4 | NTAG216 card | ChameleonUltra NTAG216 |
|---|---:|---:|---:|
| Android Creature Journal | Yes | Yes | Yes |
| Badge (PN532) | **No** | Yes | Yes |

The badge firmware uses `readNTAG216()` (Type 2 pages). It cannot read Android HCE Type 4 tags. A signed card emitted by the phone works phone-to-phone and is accepted as verified by Creature Journal. Backup cards have no signature, so another phone shows them as unverified unless "Scan unverified cards" is enabled or the 10-tap bypass is used. The badge ignores signatures.

## Build

Needs JDK 17+ and Android SDK platform 35 with build-tools 35.0.0.

```sh
export ANDROID_HOME=$HOME/android-sdk
./build.sh
```

The APK is written to `build/creature-emitter.apk`.

GitHub Actions builds the APK on every push/PR and uploads it as the `creature-emitter-apk` artifact. Pushing a tag like `v0.0.1` also attaches the APK to a GitHub Release.

## Install

```sh
adb install -r build/creature-emitter.apk
```

## Storage and permissions

- Cards and identities are stored in the app-private SQLite database `creature_emitter.db`.
- Older `local_store.json` and `identities.json` files are migrated automatically.
- The app has **no Internet permission**.
- Android 11+ asks for "All files access" only to list and read `.journal` / `.json` files in `Download`. The system file picker can be used for other folders.
- Backups can contain card secrets and player keys. Treat them as sensitive files.

## Notes

- Exported backup cards have the signature bytes set to zero; scanned cards keep them.
- A new card created with "Editar y guardar como nueva" is saved unsigned.
- Importing a backup in Creature Journal replaces the whole journal.
- `TODO.md` lists pending work: English/Spanish localization, ChameleonUltra USB OTG and BLE integration, and fixes from the adversarial review.
