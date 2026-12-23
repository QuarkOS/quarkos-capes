# Modrinth and CurseForge listing

Store listing text for **Quark's Capes** (`quarkos_capes`) 1.0.0.

## Summary

Quark's Capes is a Fabric, Forge, and NeoForge client mod for Minecraft. Fabric supports 1.20.1, 1.21.1, 1.21.4, 1.21.8, 1.21.11, and 26.3; Forge supports 1.20.1, 1.21.1, 1.21.4, 1.21.8, and 1.21.11; NeoForge supports 1.21.1, 1.21.4, 1.21.8, and 1.21.11. Pick a local cape, play a frame strip, sim cloth, or wear a cube cloak. Read public cape APIs when you turn a provider on. Share a cape through the gallery service (`https://api.emilioschwaiger.com`). Browse the website catalog, wear or unwear a cape, claim a website link code, and display other players’ website wearing references. Animated capes are free. The per-file game versions and loaders are in `docs/RELEASE.md`.

The six settings categories are My Cape, Style, Physics, Sources, Gallery, and Advanced; Browse is its own screen. Offline mode is on by default; Browse and Gallery offer Go online. See [the release checklist](docs/RELEASE-CHECKLIST.md) and [privacy disclosure](docs/PRIVACY.md).

## Required

- Minecraft matching the jar (Fabric: 1.20.1, 1.21.1, 1.21.4, 1.21.8, 1.21.11, or 26.3; Forge: 1.20.1, 1.21.1, 1.21.4, 1.21.8, or 1.21.11; NeoForge: 1.21.1, 1.21.4, 1.21.8, or 1.21.11)
- Fabric Loader 0.16.0 or newer and Fabric API, or the Forge / NeoForge build named for that jar in `docs/RELEASE.md`
- Java 21 (Java 25 for 26.3)
- Cloth Config on Fabric, Forge 1.20.1/1.21.1, and NeoForge 1.21.1 (already inside the jar; GNU LGPLv3, author shedaniel); later Forge and NeoForge builds use native settings

## Optional

- Mod Menu, if you want the mods list to open the same screen. The O key works without it.

## Embedded

- OkHttp 3.14.9 and Okio 1.17.5, Apache-2.0
- Cloth Config on Fabric, Forge 1.20.1/1.21.1, and NeoForge 1.21.1, GNU LGPLv3, not relicensed

Gson is Minecraft's own copy. Architectury is not required. GeckoLib is not required.

## Links

- Source: https://github.com/QuarkOS/quarkos-capes
- Issues: https://github.com/QuarkOS/quarkos-capes/issues
- Author: Emilio Schwaiger (QuarkOS). License: MIT.
