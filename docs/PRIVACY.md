# Privacy

Offline mode (`ClientSettings.localOnly`) is **on by default**. Optional provider switches are off. In Offline mode the mod does not start service, provider, catalog, image or Mojang authentication requests. Turning Offline on prevents further sends; it cannot retract a request already sent. Local samples and cape settings work offline.

When you choose Go online or switch Offline off:

- The configured Quark's Capes service (default `https://api.emilioschwaiger.com`) is probed with `GET /v1/health` before service requests and receives catalog filters/search text, paging cursors, requested cape identifiers, and UUIDs of players whose capes are looked up. While in a world with Show others enabled, other-player website wearing references are polled in batches and legacy worn capes are polled every 2 seconds (40 ticks) via `GET /v1/capes?uuids=<uuid,...>`.
- Authenticated actions (Wear/Unwear, Link, and Publish/Unpublish) use a service bearer. To obtain it, the client requests a challenge from the site, sends the Minecraft access token, selected profile UUID and challenge server ID directly to Mojang's `https://sessionserver.mojang.com/session/minecraft/join`, then sends the username and server ID to the site. The Minecraft access token is not sent to the cape site or texture providers. The site can associate the authenticated session with your Minecraft UUID/name. Gallery reports (`POST /v1/gallery/{id}/report`) are unauthenticated and do not send a service bearer.
- Wear sends a source and cape ID. Link sends the single-use code you enter. Publishing sends the cape PNG, title and animation/model metadata. Gallery search sends your search text; unauthenticated gallery reports identify the reported cape. Published capes and website wearing references can be read by other users.
- Browse → LabyMod (the default source) is read by the client directly from LabyMod, never through the cape site: `GET https://laby.net/api/v3/search/textures/cloak?order=most_used|latest&size=20&offset=N[&input=<search text>]` once per page you open, and `GET https://texture.laby.net/<hash>.png` for each cloak thumbnail/preview you view. laby.net receives your search text, paging offset, IP address and User-Agent. Nothing is sent to laby.net about your account. Textures are held in memory only (not written to disk) and LabyMod cloaks are try-on only: they are never sent to the cape site or shown to other players. Official Minecraft capes (laby.net's `cape` list) are never requested.
- Each optional provider switch is off by default and, when enabled, receives the UUID or username needed by its API:
  - OptiFine (username): `GET http://s.optifine.net/capes/<username>.png`.
  - LabyMod (UUID): `GET https://dl.labymod.net/capes/<uuid>`, then `GET https://laby.net/api/v3/user/<uuid>/textures` and `GET https://texture.laby.net/<hash>.png`; those PNGs are cached under `config/quarkos_capes/labymod/`.
  - MinecraftCapes (UUID): `GET https://api.minecraftcapes.net/profile/<uuid>`, followed by a secondary texture fetch to the dynamic `cape_url` returned in the provider JSON (`ProviderDocs.java`).
  - Cosmetica (UUID): `GET https://api.cosmetica.cc/users/<uuid>/cape`, followed by a secondary texture fetch to the dynamic `cloak.texture` URL returned in the provider JSON (`ProviderDocs.java`).
  - Cloaks+ (username): `GET http://161.35.130.99/capes/<username>.png` (raw IP over HTTP).

The site and any directly contacted texture/provider host receive your IP address and normal HTTP headers, including `User-Agent: QuarksCapes/1.0.0 (+https://github.com/QuarkOS/quarkos-capes)`. The site may forward catalog searches to its upstream providers. Some legacy provider URLs use HTTP. The mod's source does not establish a server operator's logging or retention policy.

Settings and the selected cape are saved under `config/quarkos_capes.json` and `config/quarkos_capes/local.{png,json}`. Service bearers are held in memory. The client has no analytics endpoint. Website account registration/password handling happens on the website, outside the mod.

Code: `client/local/{ClientSettings,LocalFiles,LocalSnapshot}.java`, `client/net/{CapeCalls,CapeHttp,CatalogClient,CatalogTexture,GalleryPages,LabyGallery,LabyMark,LabySource,NetworkHosts,ProviderDocs,RefreshGate,ServiceBackoff,ServiceResponse,ServiceUrl,SiteApi}.java` under `src/main/java/dev/quarkos/capes/`.
