package dev.quarkos.capes.client.net;

import java.util.List;

/**
 * Single-source manifest of external hosts and service endpoint paths contacted by the client
 * when online mode is enabled. Every host listed in {@link #HOSTS} must be documented in
 * {@code docs/PRIVACY.md}.
 */
public final class NetworkHosts {
    public static final String DEFAULT_SERVICE_HOST = "https://api.emilioschwaiger.com";
    public static final String MOJANG_SESSION_HOST = "https://sessionserver.mojang.com";
    public static final String OPTIFINE_HOST = "http://s.optifine.net";
    public static final String LABY_DL_HOST = "https://dl.labymod.net";
    public static final String LABY_WEB_HOST = "https://laby.net";
    public static final String LABY_TEXTURE_HOST = "https://texture.laby.net";
    public static final String MINECRAFTCAPES_HOST = "https://api.minecraftcapes.net";
    public static final String COSMETICA_HOST = "https://api.cosmetica.cc";
    public static final String CLOAKSPLUS_HOST = "http://161.35.130.99";

    public static final String MOJANG_SESSION_JOIN = MOJANG_SESSION_HOST + "/session/minecraft/join";
    public static final String OPTIFINE_CAPES = OPTIFINE_HOST + "/capes/";
    public static final String LABY_EQUIPPED = LABY_DL_HOST + "/capes/";
    public static final String LABY_CLOAK_SEARCH = LABY_WEB_HOST + "/api/v3/search/textures/cloak";
    public static final String LABY_CLOAK_CREDIT = LABY_WEB_HOST + "/cloaks/";
    public static final String LABY_USER_TEXTURES = LABY_WEB_HOST + "/api/v3/user/";
    public static final String LABY_TEXTURE_FILE = LABY_TEXTURE_HOST + "/";
    public static final String MINECRAFTCAPES_PROFILE = MINECRAFTCAPES_HOST + "/profile/";
    public static final String COSMETICA_USERS = COSMETICA_HOST + "/users/";
    public static final String CLOAKSPLUS_CAPES = CLOAKSPLUS_HOST + "/capes/";

    public static final String SERVICE_HEALTH_PATH = "/v1/health";
    public static final String SERVICE_CHALLENGE_PATH = "/v1/auth/challenge";
    public static final String SERVICE_COMPLETE_PATH = "/v1/auth/complete";
    public static final String SERVICE_SESSION_PATH = "/v1/auth/session";
    public static final String SERVICE_CAPES_PATH = "/v1/capes";
    public static final String SERVICE_CAPES_BATCH_PREFIX = "/v1/capes?uuids=";
    public static final String SERVICE_GALLERY_PATH = "/v1/gallery";

    /** Every hardcoded external host origin that the client can contact when online. */
    public static final List<String> HOSTS = List.of(
            DEFAULT_SERVICE_HOST,
            MOJANG_SESSION_HOST,
            OPTIFINE_HOST,
            LABY_DL_HOST,
            LABY_WEB_HOST,
            LABY_TEXTURE_HOST,
            MINECRAFTCAPES_HOST,
            COSMETICA_HOST,
            CLOAKSPLUS_HOST
    );

    private NetworkHosts() {
    }
}
