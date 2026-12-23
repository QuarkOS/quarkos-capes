# Status

One tree. The 15-target Fabric, Forge, and NeoForge line (including Fabric 26.3 on Java 25) and the Sol `release/v1.0.0` line at `2d3214d` are merged. `1.0.0` is the release being published to Modrinth and CurseForge.

Where the cape ports overlapped, one implementation stayed:

- 1.21.11 wave and model capes use `entityCutoutNoCull`. Other kinds stay on `armorCutoutNoCull`. A flat single-frame cape still uses the vanilla cape path.
- The fallback when another mod removes the vanilla cape layer is `MissingCapeLayer`, a `RenderLayer` that is not a `CapeLayer`. `MissingCapeHook` adds it on Fabric, Forge, and NeoForge.
- The 1.21.1 through 1.21.10 custom elytra skin uses Sol's `ElytraSkinCache` (`CapeBook.ELYTRA_SKINS`).

## Unit tests

`test` on every target (wired via `buildAll`), `-PallowLocalService=true -Prelease=true`. 85 tests each, 0 failures, 0 skips across all 15 targets (1,275 executions; Fabric 26.3 runs on Java 25). The four new tests are `ReleaseServicePolicyTest` (the service-URL guard, including the local-host override) and `PlayerCopyTest` (player-facing strings).

| Target | Tests | Result |
| --- | --- | --- |
| Fabric 1.20.1, 1.21.1, 1.21.4, 1.21.8, 1.21.11, 26.3 (Java 25) | 85 | pass |
| Forge 1.20.1, 1.21.1, 1.21.4, 1.21.8, 1.21.11 | 85 | pass |
| NeoForge 1.21.1, 1.21.4, 1.21.8, 1.21.11 | 85 | pass |

## Release jars

Built on 2026-12-23 with `./gradlew :1.21.11:test releaseAll verifyReleaseJar -Prelease=true -PserviceUrl=https://api.emilioschwaiger.com` (no `-PallowLocalService`). All 15 jars passed `verifyReleaseJar`, bake `serviceUrl=https://api.emilioschwaiger.com`, and carry the real `gradle.properties` metadata (`homepage` and `source`: `https://github.com/QuarkOS/quarkos-capes`; `issues`: `https://github.com/QuarkOS/quarkos-capes/issues`). They contain the license notices and contain no `module-info.class`, harness classes, Laby try-on classes, or shot mixins. `StoreCapture` is in the jar and stays idle unless `-Dquarkos_capes.store=true`. The Forge 1.20.1 jar rewrites method and field calls to SRG, and mixin annotations to the SRG member for that owner and descriptor (`Gui.render` is `m_280421_`, `CapeLayer.render` is `m_6494_`). The access transformer stays SRG. `dist/` is not committed. Checksums from `dist/SHA256SUMS`:

| File | SHA-256 |
| --- | --- |
| `quarkos-capes-1.0.0+fabric-1.20.1.jar` | `69659ddb56d7862505bb9a58e55cbea283252df597b03bffc5574a96aa5a111e` |
| `quarkos-capes-1.0.0+fabric-1.21.1.jar` | `e2884c9cd7255c0a6505daffcd74f5141b73ef672ab7476d128b966dcd576644` |
| `quarkos-capes-1.0.0+fabric-1.21.4.jar` | `1e1afdf66870bed52ae4e56dc618d08bb517056027faed4a103887707b1db99c` |
| `quarkos-capes-1.0.0+fabric-1.21.8.jar` | `3189729c57b1949efffa3a22ddbeb0f6e693d699d81d13470e23a34644ab6364` |
| `quarkos-capes-1.0.0+fabric-1.21.11.jar` | `a39c6f8fefa03e29f2e4da165d3702bfa6e650e75548089a00244dcdbd252a44` |
| `quarkos-capes-1.0.0+fabric-26.3.jar` | `881ce20a7c332b0e9024e5cd66ed9a23dbaae84420ed0caa12256670e38bfb44` |
| `quarkos-capes-1.0.0+forge-1.20.1.jar` | `46b1d19b4ee95d7e48f1ec5cfb29aa89e3135fd5b1d3fe8bd59cac5592d0114b` |
| `quarkos-capes-1.0.0+forge-1.21.1.jar` | `21c21c6b40e6a57700bcad2d36f5492dbe68b659f6660b9317fb60331c16de05` |
| `quarkos-capes-1.0.0+forge-1.21.4.jar` | `2100f43e935c8db484c178f39d498b941e4148d1bb892ccc868319b3c6cb782f` |
| `quarkos-capes-1.0.0+forge-1.21.8.jar` | `ecaeb7d91b98befd591d78b764973516868da6a70343c654e8d2e65d61390efa` |
| `quarkos-capes-1.0.0+forge-1.21.11.jar` | `8591a98948548ac095368590e29d7734b428775b21b085f5c282940b18ff31ee` |
| `quarkos-capes-1.0.0+neoforge-1.21.1.jar` | `ae10dea49e213178889d654b8e8af2ed195ab4fc596cd9c490ae398063199fa5` |
| `quarkos-capes-1.0.0+neoforge-1.21.4.jar` | `8a864793a402c345a886e73e11d677ba3224bcd69cfbf389afe599f2b9b7e48d` |
| `quarkos-capes-1.0.0+neoforge-1.21.8.jar` | `42365ee19dbbe2bf9a6837a1e4451f06fe59492d51891093c6fa3486a1e48859` |
| `quarkos-capes-1.0.0+neoforge-1.21.11.jar` | `f662292eeb13efeb8096bda018e428efd6d98d6e830649f8b77a9a0eeab9c124` |

## Flow harness (historical local run)

Run against a local dev server (`127.0.0.1:8787` with `CAPES_SEED=demo`, `CAPES_DEV_AUTH=true`, and a 16+ character `CAPES_DEV_AUTH_SECRET`). This section records that earlier integration test, not the production release URL. Clients were `CapeFlow`. `other-player` used the harness fake player `CapeFlowRemote` (offline UUID, signed dev complete, then `PUT /v1/me/wearing`). No `-PlinkCode`. Shots are under `out/flows/<loader>-<mc>/` (85 PNGs each). Exit 0. `CAPES_FLOWS pass=25 fail=0` on every client.

| Client | Pass | Fail | Link |
| --- | --- | --- | --- |
| Fabric 1.21.1 | 25 | 0 | PASS-SKIP |
| Fabric 1.21.11 | 25 | 0 | PASS-SKIP |
| Forge 1.21.1 | 25 | 0 | PASS-SKIP |
| Forge 1.21.11 | 25 | 0 | PASS-SKIP |
| NeoForge 1.21.11 | 25 | 0 | PASS-SKIP |

Publish, gallery search, browse, wear, unwear, the remote player, and the offline Browse "Go online" path passed. NeoForge `runClient` now forwards `CAPES_DEV_AUTH` and `CAPES_DEV_AUTH_SECRET`, the same way Fabric and Forge already did.

## Production smoke

`scripts/prod-smoke.sh` (reading the 15-target matrix exported by `./gradlew exportSmokeMatrix`, using Java 21 for 1.20.1–1.21.11 and Java 25 for unobfuscated Fabric 26.3) ran on 2026-12-23 (20:48–21:03 CET) against all 15 `dist/` jars using portablemc and the real installers, headless under Xvfb on Linux. Each client loads a flat world, wears the bundled cloak, logs `quarkos_capes prod smoke ok`, and writes a third-person shot. 15 pass, 0 fail. Every screenshot was visually checked: the bundled cloak renders on the player's back with no missing or pink-black textures. Table and shots: `docs/PROD-SMOKE.md`, `docs/prod-smoke/`.

Fabric 26.3 hung on plain Xvfb with renderer errors (`"Couldn't find matching GLX visual"` / `"Installed Vulkan doesn't implement the VK_KHR_surface extension"`), though the mod itself loaded (`quarkos_capes 1.0.0+26.3`). Rerunning with Mesa's software Vulkan driver (`lavapipe`, `llvmpipe`) passed with the cape rendered.

Earlier, the first Forge 1.20.1 boot crashed in Mixin: annotations had been rewritten with one shared name for `render` (`m_6494_`, which is `CapeLayer.render`, not `Gui.render`), and the installer jar does not load a refmap. The jar rewrite now maps each mixin target through `mcp-srg.srg` for that owner and descriptor. After that rebuild, Forge 1.20.1-47.4.29 passed.

## Two-client other-player (historical local run)

Run against a vanilla 1.21.11 dedicated server on `127.0.0.1:25599` (`online-mode=false`, flat, creative) with a local dev site on `127.0.0.1:8787`. Two portablemc processes, CapeStoreA and CapeStoreB, each loaded the Fabric 1.21.11 release jar. Wearing was seeded on the site (verdant-signal and violet-rift). Each client drew the other player's cape: the shipped frames logged 19 draws for A and 7 draws for B. `docs/store/shots/multiplayer-b.png` is A's back. `docs/store/shots/multiplayer-a.png` is B's back. No chat, no debug screen, no service URL.

## Store assets

The store icon to use is the current in-mod icon `assets/quarkos_capes/icon.png` (512×512) inside the release jars. `docs/store/icon-512.png` is an older icon (three stripes). The seven 1920×1080 frames in `docs/store/shots/` come from the Fabric 1.21.11 release jar: wardrobe, browse, wearing, elytra, shader (Iris, Sodium, Complementary Reimagined), and the two multiplayer frames. `StoreCapture` does not open Advanced, so the service URL field is not on screen.
