# Privacy

Offline mode (`ClientSettings.localOnly`) is **on by default**. Optional provider switches are off. In Offline mode the mod does not start service, provider, catalog, image or Mojang authentication requests. Turning Offline on prevents further sends; it cannot retract a request already sent. Local samples and cape settings work offline.

When you choose Go online or switch Offline off:

- The configured Quark's Capes service (default `https://api.emilioschwaiger.com`) receives catalog filters/search text, paging cursors, requested cape identifiers, and UUIDs of players whose capes are looked up. Other-player website wearing references are polled in batches while in a world with Show others enabled.
- Authenticated actions (Wear/Unwear, Link, Publish/Unpublish and reports) use a service bearer. To obtain it, the client requests a challenge from the site, sends the Minecraft access token, selected profile UUID and challenge server ID directly to Mojang's `sessionserver.mojang.com/session/minecraft/join`, then sends the username and server ID to the site. The Minecraft access token is not sent to the cape site or texture providers. The site can associate the authenticated session with your Minecraft UUID/name.
- Wear sends a source and cape ID. Link sends the single-use code you enter. Publishing sends the cape PNG, title and animation/model metadata. Gallery search sends your search text; reports identify the reported cape. Published capes and website wearing references can be read by other users.
- Browse → LabyMod (the default source) is read by the client directly from LabyMod, never through the cape site: `GET https://laby.net/api/v3/search/textures/cloak?order=most_used|latest&size=20&offset=N[&input=<search text>]` once per page you open, and `GET https://texture.laby.net/<hash>.png` for each cloak thumbnail/preview you view. laby.net receives your search text, paging offset, IP address and User-Agent. Nothing is sent to laby.net about your account. Textures are held in memory only (not written to disk) and LabyMod cloaks are try-on only: they are never sent to the cape site or shown to other players. Official Minecraft capes (laby.net's `cape` list) are never requested.
- Each optional provider receives the UUID or username needed by its API: OptiFine and Cloaks+ use usernames; LabyMod, MinecraftCapes and Cosmetica use UUIDs. Only hosts for enabled providers are permitted by the client's outbound HTTP guard:
  - OptiFine: `s.optifine.net`
  - LabyMod (other players): `GET https://dl.labymod.net/capes/<uuid>`, then `GET https://laby.net/api/v3/user/<uuid>/textures` and `GET https://texture.laby.net/<hash>.png`; those PNGs are cached under `config/quarkos_capes/labymod/`.
  - MinecraftCapes: `api.minecraftcapes.net` and texture CDN hosts `cdn.minecraftcapes.net`, `minecraftcapes.net` (HTTPS only).
  - Cosmetica: `api.cosmetica.cc` and texture CDN hosts `textures.cosmetica.cc`, `cdn.cosmetica.cc`, `cosmetica.cc` (HTTPS only).
  - Cloaks+: `161.35.130.99`

The site and any directly contacted texture/provider host receive your IP address and normal HTTP headers, including `User-Agent: QuarksCapes/1.0.0 (+https://github.com/QuarkOS/quarkos-capes)`. The client enforces Offline mode and this host/scheme allowlist at the OkHttp transport layer, including across redirect hops, and cancels active HTTP calls when Offline mode is switched on. The site may forward catalog searches to its upstream providers. Some legacy provider URLs use HTTP. The mod's source does not establish a server operator's logging or retention policy.

Settings and the selected cape are saved under `config/quarkos_capes.json` and `config/quarkos_capes/local.{png,json}`. Service bearers are held in memory. The client has no analytics endpoint. Website account registration/password handling happens on the website, outside the mod.

Code: `client/local/{ClientSettings,LocalFiles,LocalSnapshot}.java`, `client/net/{CapeCalls,CapeHttp,SiteApi,CatalogClient}.java` under `src/main/java/dev/quarkos/capes/`.
