package dev.quarkos.capes.client.render;

import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.sim.CapeModelJson;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
//? if >=1.21.11 {
import net.minecraft.core.ClientAsset;
import net.minecraft.world.entity.player.PlayerSkin;
//?} else if >=1.21 {
/*import net.minecraft.client.resources.PlayerSkin;
*///?}

/** Picks what to draw. Our accepted cape wins over a provider image. */
public final class CapeBook {
    public enum Kind {
        NONE, QUAD, CLOTH, MODEL
    }

    public record Choice(
            Kind kind,
            Identifier texture,
            boolean vertical,
            int frames,
            int frameWidth,
            int frameHeight,
            int[] delays,
            boolean animate,
            String modelJson
    ) {
    }

    public record Remote(String style, boolean animateFrames, int frameCount, int frameWidth, int frameHeight, int[] delays, String modelJson, String status) {
    }

    private record RemoteChoice(Remote remote, CapeTextures.Image image, Choice choice) { }

    private static final Map<UUID, String> REMOTE_SOURCES = new ConcurrentHashMap<>();
    public static void remoteSource(UUID id, String source) { REMOTE_SOURCES.put(id, source); }
    private static final Map<UUID, Remote> REMOTE = new ConcurrentHashMap<>();
    private static final Map<UUID, RemoteChoice> REMOTE_CHOICES = new ConcurrentHashMap<>();
    private static final Map<UUID, String> PROVIDER = new ConcurrentHashMap<>();
    private static final Map<UUID, String> PROVIDER_SOURCES = new ConcurrentHashMap<>();
    private static final Map<Identifier, Choice> PROVIDER_CHOICES = new java.util.LinkedHashMap<>(128, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Identifier, Choice> entry) { return size() > 128; }
    };
    private static final Map<Identifier, Choice> VANILLA_CHOICES = new java.util.LinkedHashMap<>(128, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Identifier, Choice> entry) { return size() > 128; }
    };
    private static final Map<Identifier, Choice> BOX_CHOICES = new java.util.LinkedHashMap<>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Identifier, Choice> entry) { return size() > 256; }
    };
    private static final Choice[] LOCAL_CHOICES = new Choice[4];
    private static final int[] STILL = {100};
    private static final Choice NONE = new Choice(Kind.NONE, null, false, 1, 64, 32, STILL, false, null);
    private static final Map<UUID, String> TEXTURE_KEYS = new ConcurrentHashMap<>();
    public static final ElytraSkinCache ELYTRA_SKINS = new ElytraSkinCache();
    public static final ElytraSkinCache CAPE_SKINS = new ElytraSkinCache();
    //? if >=1.21.11 {
    private static final Map<Identifier, ClientAsset.ResourceTexture> RESOURCE_TEXTURES = new java.util.LinkedHashMap<>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Identifier, ClientAsset.ResourceTexture> entry) { return size() > 256; }
    };

    public static ClientAsset.ResourceTexture resourceTexture(Identifier id) {
        if (id == null) return null;
        synchronized (RESOURCE_TEXTURES) {
            ClientAsset.ResourceTexture cached = RESOURCE_TEXTURES.get(id);
            if (cached != null) return cached;
            ClientAsset.ResourceTexture created = new ClientAsset.ResourceTexture(id, id);
            RESOURCE_TEXTURES.put(id, created);
            return created;
        }
    }

    public static PlayerSkin capeSkin(UUID player, PlayerSkin base, Identifier cape) {
        return CAPE_SKINS.get(player, base, cape, CapeBook::withCape);
    }

    public static PlayerSkin elytraSkin(UUID player, PlayerSkin base, Identifier elytra) {
        return ELYTRA_SKINS.get(player, base, elytra, CapeBook::withElytra);
    }

    private static PlayerSkin withCape(PlayerSkin base, Identifier cape) {
        return new PlayerSkin(base.body(), resourceTexture(cape), base.elytra(), base.model(), base.secure());
    }

    private static PlayerSkin withElytra(PlayerSkin base, Identifier elytra) {
        return new PlayerSkin(base.body(), base.cape(), resourceTexture(elytra), base.model(), base.secure());
    }
    //?} else if >=1.21 {
    /*public static PlayerSkin capeSkin(UUID player, PlayerSkin base, Identifier cape) {
        return CAPE_SKINS.get(player, base, cape, CapeBook::withCape);
    }

    private static PlayerSkin withCape(PlayerSkin base, Identifier cape) {
        return new PlayerSkin(base.texture(), base.textureUrl(), cape, base.elytraTexture(), base.model(), base.secure());
    }
    *///?}
    public static boolean preview;
    /** Actual GUI render scope; the draft flag also stays set while the world renders. */
    public static boolean renderingPreview;
    /** GUI extraction is submitted later on 1.21.11, after the scope has ended. */
    public static Object previewState;
    /** When the picker is open, true shows the cape from behind. */
    public static boolean previewBack = true;
    public static OwnerCape draft;
    public static int draws;
    private static final boolean WATCH_DRAWS = Boolean.getBoolean("quarkos_capes.harness")
            || Boolean.getBoolean("quarkos_capes.store");
    private static final Map<UUID,Integer> DRAWN = new ConcurrentHashMap<>();
    private static final Map<UUID,Integer> PREVIEW_DRAWN = new ConcurrentHashMap<>();
    private static final Map<UUID,Integer> PREVIEW_FRAME = new ConcurrentHashMap<>();
    public static void drawn(UUID id, Identifier texture, boolean preview) {
        drawn(id, texture, preview, 0);
    }
    static void drawn(UUID id, Identifier texture, boolean preview, int frame) {
        boolean gui = preview || renderingPreview || CapeRenderPass.guiDepth > 0;
        boolean shadow = CapeRenderPass.shadow();
        if (!CapeRenderPass.worldDraw(gui, shadow)) {
            if (WATCH_DRAWS && gui && !shadow) {
                PREVIEW_DRAWN.merge(id, 1, Integer::sum);
                PREVIEW_FRAME.put(id, frame);
            }
            return;
        }
        draws++;
        if (WATCH_DRAWS) DRAWN.merge(id, 1, Integer::sum);
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null && player.getUUID().equals(id)) CapeLayerWatch.local(texture);
    }
    public static int draws(UUID id) { return DRAWN.getOrDefault(id,0); }
    public static int previewDraws(UUID id) { return PREVIEW_DRAWN.getOrDefault(id, 0); }
    public static int previewFrame(UUID id) { return PREVIEW_FRAME.getOrDefault(id, -1); }
    public static void resetDraws() { draws=0; DRAWN.clear(); PREVIEW_DRAWN.clear(); PREVIEW_FRAME.clear(); }

    private CapeBook() {
    }

    public static void remote(UUID id, Remote meta) {
        REMOTE_CHOICES.remove(id);
        if (meta == null) {
            String key = TEXTURE_KEYS.remove(id);
            if (key != null) CapeTextures.clear(key);
            REMOTE.remove(id);
            REMOTE_SOURCES.remove(id);
        } else {
            REMOTE.put(id, meta);
        }
    }

    public static Remote remote(UUID id) {
        return REMOTE.get(id);
    }

    public static void provider(UUID id, String key) {
        if (key == null) {
            String old = PROVIDER.remove(id);
            PROVIDER_SOURCES.remove(id);
            if (old != null) CapeTextures.clear(old);
        } else {
            String old = PROVIDER.put(id, key);
            if (old != null && !old.equals(key)) CapeTextures.clear(old);
        }
    }

    public static void provider(UUID id, String key, String source) {
        provider(id, key);
        if (key == null || source == null) {
            PROVIDER_SOURCES.remove(id);
        } else {
            PROVIDER_SOURCES.put(id, source);
        }
    }

    private static CapeTextures.Image providerImage(UUID id) {
        String source = PROVIDER_SOURCES.get(id);
        if (source != null && !ClientSettings.get().providerEnabled(source)) return null;
        String key = PROVIDER.get(id);
        return key == null ? null : CapeTextures.get(key);
    }

    public static Choice local(OwnerCape cape, CapeTextures.Image image) {
        if (cape == null || image == null) {
            return none();
        }
        return fromOwner(cape, image);
    }

    public static Choice other(UUID id, Identifier vanillaCape, boolean showVanilla) {
        ClientSettings settings = ClientSettings.get();
        if (settings.localOnly || !settings.showOthers) {
            return none();
        }
        Remote remote = REMOTE.get(id);
        String remoteKey = TEXTURE_KEYS.get(id);
        CapeTextures.Image ours = remoteKey == null ? null : CapeTextures.get(remoteKey);
        if (remote != null && "accepted".equals(remote.status) && ours != null
                && (!"labymod".equals(REMOTE_SOURCES.get(id)) || settings.enableLabyMod)) {
            RemoteChoice cached = REMOTE_CHOICES.get(id);
            if (cached != null && cached.remote == remote && cached.image == ours) {
                return cached.choice;
            }
            Choice choice = fromRemote(remote, ours);
            REMOTE_CHOICES.put(id, new RemoteChoice(remote, ours, choice));
            return choice;
        }
        String providerKey = PROVIDER.get(id);
        CapeTextures.Image provider = providerImage(id);
        if (provider != null) {
            if (provider.capeBox()) {
                return vanillaBox(providerKey, provider);
            }
            synchronized (PROVIDER_CHOICES) {
                Choice found = PROVIDER_CHOICES.get(provider.id());
                if (found != null) return found;
                int frames = Math.max(1, provider.frames());
                int[] delays = new int[frames];
                java.util.Arrays.fill(delays, 100);
                int frameHeight = provider.vertical() ? provider.width() / 2 : provider.height();
                Choice choice = new Choice(Kind.CLOTH, provider.id(), provider.vertical(), frames, provider.width(), frameHeight, delays, provider.vertical(), null);
                PROVIDER_CHOICES.put(provider.id(), choice);
                return choice;
            }
        }
        if (showVanilla && vanillaCape != null) {
            synchronized (VANILLA_CHOICES) {
                Choice found = VANILLA_CHOICES.get(vanillaCape);
                if (found != null) return found;
                Choice choice = new Choice(Kind.QUAD, vanillaCape, false, 1, 64, 32, STILL, false, null);
                VANILLA_CHOICES.put(vanillaCape, choice);
                return choice;
            }
        }
        return none();
    }

    public static Identifier elytraFor(UUID id, boolean local) {
        if (!ClientSettings.get().enableElytraTexture) {
            return null;
        }
        if (local) {
            CapeDraw.syncLocal();
            CapeTextures.Image image = CapeTextures.get("local");
            return image != null && image.elytra() ? image.id() : null;
        }
        if (ClientSettings.get().localOnly || !ClientSettings.get().showOthers) return null;
        String remoteKey = TEXTURE_KEYS.get(id);
        CapeTextures.Image ours = remoteKey == null ? null : CapeTextures.get(remoteKey);
        if (ours != null && ours.elytra() && (!"labymod".equals(REMOTE_SOURCES.get(id)) || ClientSettings.get().enableLabyMod)) {
            return ours.id();
        }
        String providerKey = PROVIDER.get(id);
        CapeTextures.Image provider = providerImage(id);
        return provider != null && provider.elytra() ? provider.id() : null;
    }

    public static String textureKey(UUID id) {
        return TEXTURE_KEYS.computeIfAbsent(id, value -> "remote/" + value);
    }

    /**
     * One frame of a vanilla cape atlas. The cape layer draws it, so the hang,
     * the swing, and the front, back, and edges stay the vanilla ones.
     */
    public static Choice vanillaBox(String key, CapeTextures.Image image) {
        int count = Math.max(1, image.frames());
        int frame = count > 1 ? (int) Math.floorMod(System.currentTimeMillis() / 100L, count) : 0;
        Identifier texture = CapeTextures.frame(key, frame);
        int frameHeight = image.vertical() ? image.width() / 2 : image.height();
        if (texture == null) {
            return new Choice(Kind.QUAD, null, false, 1, image.width(), frameHeight, STILL, false, null);
        }
        synchronized (BOX_CHOICES) {
            Choice found = BOX_CHOICES.get(texture);
            if (found != null && found.frameWidth() == image.width() && found.frameHeight() == frameHeight) {
                return found;
            }
            Choice choice = new Choice(Kind.QUAD, texture, false, 1, image.width(), frameHeight, STILL, false, null);
            BOX_CHOICES.put(texture, choice);
            return choice;
        }
    }

    private static Choice fromOwner(OwnerCape cape, CapeTextures.Image image) {
        Kind kind = switch (cape.style) {
            case "wave" -> Kind.CLOTH;
            case "model" -> Kind.MODEL;
            default -> Kind.QUAD;
        };
        int frames = Math.max(1, cape.frameCount);
        Identifier texture = image.id();
        synchronized (LOCAL_CHOICES) {
            for (int i = 0; i < LOCAL_CHOICES.length; i++) {
                Choice c = LOCAL_CHOICES[i];
                if (c != null
                        && c.kind() == kind
                        && Objects.equals(c.texture(), texture)
                        && c.frames() == frames
                        && c.frameWidth() == cape.frameWidth
                        && c.frameHeight() == cape.frameHeight
                        && c.delays() == cape.frameDelayMs
                        && c.animate() == cape.animateFrames
                        && Objects.equals(c.modelJson(), cape.modelJson)) {
                    if (i > 0) {
                        System.arraycopy(LOCAL_CHOICES, 0, LOCAL_CHOICES, 1, i);
                        LOCAL_CHOICES[0] = c;
                    }
                    return c;
                }
            }
            Choice created = new Choice(kind, texture, false, frames, cape.frameWidth, cape.frameHeight, cape.frameDelayMs, cape.animateFrames, cape.modelJson);
            System.arraycopy(LOCAL_CHOICES, 0, LOCAL_CHOICES, 1, LOCAL_CHOICES.length - 1);
            LOCAL_CHOICES[0] = created;
            return created;
        }
    }

    private static Choice fromRemote(Remote remote, CapeTextures.Image image) {
        Kind kind = switch (remote.style) {
            case "wave" -> Kind.CLOTH;
            case "model" -> Kind.MODEL;
            default -> Kind.QUAD;
        };
        return new Choice(kind, image.id(), image.vertical(), Math.max(1, remote.frameCount), remote.frameWidth, remote.frameHeight, remote.delays, remote.animateFrames, remote.modelJson);
    }

    public static List<CapeModelJson.Cube> cubes(Choice choice) {
        if (choice.modelJson == null) {
            return List.of();
        }
        try {
            return CapeModelJson.parse(choice.modelJson, Math.max(1, choice.frameWidth), Math.max(1, choice.frameHeight));
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    public static Choice none() { return NONE; }

    static void clearTextureCaches() {
        synchronized (BOX_CHOICES) { BOX_CHOICES.clear(); }
        //? if >=1.21.11 {
        synchronized (RESOURCE_TEXTURES) { RESOURCE_TEXTURES.clear(); }
        //?}
    }

    public static void forget(UUID id) {
        ELYTRA_SKINS.forget(id);
        CAPE_SKINS.forget(id);
        REMOTE_CHOICES.remove(id);
        DRAWN.remove(id);
        PREVIEW_DRAWN.remove(id);
        PREVIEW_FRAME.remove(id);
        REMOTE.remove(id);
        REMOTE_SOURCES.remove(id);
        PROVIDER_SOURCES.remove(id);
        String remoteKey = TEXTURE_KEYS.remove(id);
        if (remoteKey != null) CapeTextures.clear(remoteKey);
        String providerKey = PROVIDER.remove(id);
        if (providerKey != null) CapeTextures.clear(providerKey);
    }

    public static void clearProviders() {
        for (String key : PROVIDER.values()) CapeTextures.clear(key);
        PROVIDER.clear(); PROVIDER_SOURCES.clear();
        synchronized (PROVIDER_CHOICES) { PROVIDER_CHOICES.clear(); }
        synchronized (BOX_CHOICES) { BOX_CHOICES.clear(); }
    }

    public static void clearPlayers() {
        ELYTRA_SKINS.clear();
        CAPE_SKINS.clear();
        REMOTE_CHOICES.clear();
        for (UUID id : TEXTURE_KEYS.keySet()) forget(id);
        for (UUID id : PROVIDER.keySet()) forget(id);
        REMOTE.clear();
        REMOTE_SOURCES.clear();
        PROVIDER_SOURCES.clear();
        PREVIEW_FRAME.clear();
        synchronized (PROVIDER_CHOICES) { PROVIDER_CHOICES.clear(); }
        synchronized (VANILLA_CHOICES) { VANILLA_CHOICES.clear(); }
        synchronized (LOCAL_CHOICES) { java.util.Arrays.fill(LOCAL_CHOICES, null); }
        clearTextureCaches();
        CapeDraw.clearPools();
    }
}
