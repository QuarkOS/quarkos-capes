package dev.quarkos.capes.client.net;

import dev.quarkos.capes.client.local.ClientSettings;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Shared outbound offline, scheme, credential, and host allowlist guard for OkHttp
 * and remote-supplied asset URLs. Never logs or embeds tokens, credentials, or response bodies.
 */
public final class OutboundGuard {
    public static final String MOJANG_HOST = "sessionserver.mojang.com";
    public static final Set<String> LABY_HOSTS = Set.of("laby.net", "texture.laby.net", "dl.labymod.net");
    public static final Set<String> OPTIFINE_HOSTS = Set.of("s.optifine.net");
    public static final Set<String> MINECRAFTCAPES_HOSTS = Set.of(
            "api.minecraftcapes.net", "cdn.minecraftcapes.net", "minecraftcapes.net");
    public static final Set<String> COSMETICA_HOSTS = Set.of(
            "api.cosmetica.cc", "textures.cosmetica.cc", "cdn.cosmetica.cc", "cosmetica.cc");
    public static final Set<String> CLOAKSPLUS_HOSTS = Set.of("161.35.130.99");

    public static final class OfflineException extends IOException {
        public OfflineException() {
            super("offline mode is enabled");
        }
    }

    public static final class BlockedRequestException extends IOException {
        public BlockedRequestException(String reason) {
            super(reason);
        }
    }

    private OutboundGuard() {
    }

    public static Interceptor interceptor(Runnable onAllowed) {
        return chain -> {
            check(chain.request().url());
            if (onAllowed != null) {
                onAllowed.run();
            }
            return chain.proceed(chain.request());
        };
    }

    public static void checkOnline() throws OfflineException {
        if (ClientSettings.get().localOnly) {
            throw new OfflineException();
        }
    }

    public static void check(HttpUrl url) throws IOException {
        checkOnline();
        if (url == null) {
            throw new BlockedRequestException("missing outbound URL");
        }
        if (!url.username().isEmpty() || !url.password().isEmpty()) {
            throw new BlockedRequestException("embedded credentials are not allowed");
        }
        if (!isAllowedOutbound(url.toString(), ClientSettings.get())) {
            throw new BlockedRequestException("blocked outbound request to " + url.scheme() + "://" + url.host());
        }
    }

    public static boolean isAllowedOutbound(String url, ClientSettings settings) {
        URI uri = parseHttpUri(url);
        if (uri == null || settings == null) {
            return false;
        }
        if (ServiceUrl.sameOrigin(url, settings.baseUrl)) {
            return true;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = effectivePort(uri, scheme);
        if ("https".equals(scheme) && port == 443) {
            if (MOJANG_HOST.equals(host) || LABY_HOSTS.contains(host)) {
                return true;
            }
            return allowedProviderHttpsHost(host, settings);
        }
        if ("http".equals(scheme) && port == 80) {
            return allowedProviderHttpHost(host, settings);
        }
        return false;
    }

    /** Validates catalog/wearing textureUrl values before caching or fetching. */
    public static boolean validTextureUrl(String url, String serviceBase) {
        URI uri = parseHttpUri(url);
        if (uri == null) {
            return false;
        }
        ClientSettings settings = ClientSettings.get();
        if (ServiceUrl.sameOrigin(url, serviceBase) || ServiceUrl.sameOrigin(url, settings.baseUrl)) {
            return true;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        int port = effectivePort(uri, scheme);
        if (!"https".equals(scheme) || port != 443) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return LABY_HOSTS.contains(host) || allowedProviderHttpsHost(host, settings);
    }

    /** Validates provider document image URLs against provider-specific HTTPS hosts. */
    public static boolean validProviderAssetUrl(String provider, String url) {
        URI uri = parseHttpUri(url);
        if (uri == null || provider == null) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        int port = effectivePort(uri, scheme);
        if (!"https".equals(scheme) || port != 443) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "minecraftcapes" -> MINECRAFTCAPES_HOSTS.contains(host);
            case "cosmetica" -> COSMETICA_HOSTS.contains(host);
            default -> false;
        };
    }

    private static boolean allowedProviderHttpsHost(String host, ClientSettings settings) {
        if (settings.enableOptifine && OPTIFINE_HOSTS.contains(host)) {
            return true;
        }
        if (settings.enableMinecraftCapesMod && MINECRAFTCAPES_HOSTS.contains(host)) {
            return true;
        }
        if (settings.enableCosmetica && COSMETICA_HOSTS.contains(host)) {
            return true;
        }
        return settings.enableCloaksPlus && CLOAKSPLUS_HOSTS.contains(host);
    }

    private static boolean allowedProviderHttpHost(String host, ClientSettings settings) {
        if (settings.enableOptifine && OPTIFINE_HOSTS.contains(host)) {
            return true;
        }
        return settings.enableCloaksPlus && CLOAKSPLUS_HOSTS.contains(host);
    }

    private static URI parseHttpUri(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return null;
            }
            if (uri.getHost() == null || uri.getRawUserInfo() != null) {
                return null;
            }
            int port = uri.getPort();
            if (port < -1 || port > 65535) {
                return null;
            }
            return uri;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static int effectivePort(URI uri, String scheme) {
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equals(scheme) ? 443 : 80);
    }
}
