package dev.quarkos.capes.client.screen;

import dev.quarkos.capes.client.McBridge;
import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.local.LocalFiles;
import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.client.net.CapeHttp;
import dev.quarkos.capes.client.net.GalleryPages;
import dev.quarkos.capes.client.screen.ui.CapeTheme.Face;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static dev.quarkos.capes.client.screen.ui.CapeTheme.text;

/** Bundled and shared capes. Wearing a shared cape makes a local copy. */
public final class CapeGalleryScreen extends CapeBrowserScreen<CapeGalleryScreen.Row> {
    record Row(String sample, GalleryPages.Entry entry) { }

    private static final String[] STYLES = {"", "flat", "frames", "wave", "model"};
    private final Map<String, Component> creatorCache = new HashMap<>();
    private final Set<String> uuidCreators = new HashSet<>();
    private int style, source, lastPlayerRosterHash;
    private boolean saving, byName;
    private String copiedTitle;
    private OwnerCape cachedCape;
    private byte[] cachedPng;
    private String cachedEquippedGalleryId;
    private String cachedCopiedTitle;
    private List<Row> cachedItems;
    private String cachedEquippedSample;
    private Component cachedWearing;

    public CapeGalleryScreen(Screen parent) {
        super(parent, text("gallery.title"));
    }

    public void search(String query) { searchFor(query); }

    @Override protected boolean localOnly() { return false; }

    public List<GalleryPages.Entry> sharedEntries() {
        return items().stream().map(Row::entry).filter(java.util.Objects::nonNull).toList();
    }

    @Override protected String key(Row row) { return row.sample() == null ? "shared/" + row.entry().id() : "sample/" + row.sample(); }

    @Override
    protected Component title(Row row) {
        if (row.sample() != null) return text("sample." + row.sample());
        return Component.literal(row.entry().title() == null || row.entry().title().isBlank() ? row.entry().id() : row.entry().title());
    }

    public static boolean isUuid(String text) {
        if (text == null || text.length() != 36) return false;
        for (int i = 0; i < 36; i++) {
            char c = text.charAt(i);
            if (i == 8 || i == 13 || i == 18 || i == 23) {
                if (c != '-') return false;
            } else {
                boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!hex) return false;
            }
        }
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (!uuidCreators.isEmpty()) {
            int hash = playerRosterHash();
            if (hash != lastPlayerRosterHash) {
                lastPlayerRosterHash = hash;
                creatorCache.keySet().removeAll(uuidCreators);
                uuidCreators.clear();
            }
        }
    }

    private int playerRosterHash() {
        if (minecraft == null) return 0;
        int hash = 1;
        if (minecraft.level != null) {
            var players = minecraft.level.players();
            hash = 31 * hash + players.size();
            for (var player : players) {
                hash = 31 * hash + player.getUUID().hashCode();
                hash = 31 * hash + player.getName().getString().hashCode();
            }
        }
        var connection = minecraft.getConnection();
        if (connection != null) {
            hash = 31 * hash + connection.getOnlinePlayers().size();
        }
        return hash;
    }

    @Override
    protected Component creator(Row row) {
        if (row.sample() != null) return text("ui.bundled");
        String author = row.entry().author();
        if (author == null || author.isBlank()) return text("ui.community_creator");
        Component cached = creatorCache.get(author);
        if (cached != null) return cached;
        String trimmed = author.trim();
        Component resolved;
        if (isUuid(trimmed)) {
            if (uuidCreators.isEmpty()) {
                lastPlayerRosterHash = playerRosterHash();
            }
            uuidCreators.add(author);
            String name = McBridge.playerName(UUID.fromString(trimmed));
            resolved = name.isBlank() ? Component.literal(author) : Component.literal(name);
        } else {
            resolved = Component.literal(author);
        }
        creatorCache.put(author, resolved);
        return resolved;
    }

    private void refreshEquippedCache() {
        OwnerCape cape = OwnerCape.get();
        String galleryId = ClientSettings.get().equippedGalleryId;
        List<Row> currentItems = items();
        if (cachedWearing != null
                && cape == cachedCape
                && cape.png == cachedPng
                && Objects.equals(galleryId, cachedEquippedGalleryId)
                && Objects.equals(copiedTitle, cachedCopiedTitle)
                && currentItems == cachedItems) {
            return;
        }
        cachedCape = cape;
        cachedPng = cape.png;
        cachedEquippedGalleryId = galleryId;
        cachedCopiedTitle = copiedTitle;
        cachedItems = currentItems;
        cachedEquippedSample = null;
        if (galleryId == null && cape.png.length != 0) {
            for (String sampleId : CapeThumbs.SAMPLES) {
                if (CapeBoard.sampleOn(sampleId)) {
                    cachedEquippedSample = sampleId;
                    break;
                }
            }
        }
        Component capeName = cape.png.length == 0 ? text("site.nothing")
                : galleryId == null ? text("ui.local_cape") : text("gallery.copy");
        if (copiedTitle != null && galleryId != null) capeName = Component.literal(copiedTitle);
        for (Row row : currentItems) {
            if (equippedCached(row)) {
                capeName = title(row);
                break;
            }
        }
        cachedWearing = Component.translatable("text.quarkos_capes.site.wearing", capeName);
    }

    private boolean equippedCached(Row row) {
        return row.sample() != null ? row.sample().equals(cachedEquippedSample) : row.entry().id().equals(cachedEquippedGalleryId);
    }

    @Override
    protected boolean equipped(Row row) {
        refreshEquippedCache();
        return equippedCached(row);
    }

    @Override
    protected Component wearing() {
        refreshEquippedCache();
        return cachedWearing;
    }

    @Override
    protected List<Filter> filters() {
        String sourceKey = switch (source) {
            case 1 -> "ui.source_bundled";
            case 2 -> "ui.source_shared";
            default -> "site.all_sources";
        };
        Component kind = style == 0 ? text("site.all_kinds") : Component.translatable("text.quarkos_capes.ui.kind_style", text("style." + STYLES[style]));
        return List.of(new Filter(text(sourceKey), () -> source = (source + 1) % 3),
                new Filter(kind, () -> style = (style + 1) % STYLES.length),
                new Filter(text(byName ? "ui.sort_page_name" : "ui.sort_page_default"), () -> byName = !byName));
    }

    @Override
    protected List<Action> actions() {
        Row row = selected();
        boolean shared = row != null && row.entry() != null;
        return List.of(new Action(text("site.wear"), Face.PRIMARY, !saving && previewReady() && row != null && !equipped(row), this::wear),
                new Action(text("site.unwear"), Face.BUTTON, !saving && OwnerCape.get().png.length != 0, this::unwear),
                new Action(text("gallery.report"), Face.BUTTON, !saving && shared, this::report));
    }

    @Override
    protected void request(String query, String cursor, Consumer<Results<Row>> ready, Consumer<String> error) {
        Map<String, Row> samples = new LinkedHashMap<>();
        if (cursor.isEmpty() && source != 2) {
            String needle = query.toLowerCase(Locale.ROOT);
            for (String id : CapeThumbs.SAMPLES) {
                var row = new Row(id, null);
                String name = title(row).getString();
                if ((style == 0 || STYLES[style].equals(CapeThumbs.sample(id).style))
                        && (id.contains(needle) || name.toLowerCase(Locale.ROOT).contains(needle))) samples.put(name.trim(), row);
            }
        }
        if (source == 1 || ClientSettings.get().localOnly) {
            ready.accept(results(List.copyOf(samples.values()), null, ""));
            return;
        }
        if (!samples.isEmpty()) ready.accept(results(List.copyOf(samples.values()), null, ""));
        CapeHttp.gallery(query, STYLES[style], 20, cursor, result -> {
            List<Row> rows = merge(query, samples, result.entries());
            String status = query.isBlank() ? "" : Component.translatable("text.quarkos_capes.gallery.search_result", query, result.entries().size()).getString();
            ready.accept(results(rows, result.nextCursor(), status));
        }, note -> {
            if (samples.isEmpty()) error.accept(note);
            else if (CapeHttp.serviceIssue() == null) ready.accept(results(List.copyOf(samples.values()), null, note));
        });
    }

    private Results<Row> results(List<Row> rows, String next, String status) {
        if (byName) {
            rows = rows.stream().sorted(Comparator.comparing(row -> title(row).getString(), String.CASE_INSENSITIVE_ORDER)).toList();
        }
        return new Results<>(rows, next, status, null);
    }

    private List<Row> merge(String query, Map<String, Row> samples, List<GalleryPages.Entry> entries) {
        List<GalleryRows.Local> local = samples.keySet().stream().map(name -> new GalleryRows.Local(name, "")).toList();
        Map<String, Row> sharedById = new LinkedHashMap<>();
        List<GalleryRows.Shared> shared = new ArrayList<>();
        for (GalleryPages.Entry entry : entries) {
            Row row = new Row(null, entry);
            String name = title(row).getString().trim();
            shared.add(new GalleryRows.Shared(entry.id(), name, entry.author()));
            sharedById.putIfAbsent(entry.id(), row);
        }
        List<Row> rows = new ArrayList<>();
        for (GalleryRows.Row row : GalleryRows.visible(query, local, shared)) {
            Row item = row.id() == null ? samples.get(row.name()) : sharedById.get(row.id());
            if (item != null) rows.add(item);
        }
        return rows;
    }

    @Override
    protected boolean thumbnailCarriesPreview(Row row) {
        return true;
    }

    @Override
    protected void requestPreview(Row row, Consumer<OwnerCape> ready, Consumer<String> error) {
        if (row.sample() != null) ready.accept(CapeThumbs.sample(row.sample()));
        else CapeHttp.open(row.entry().id(), opened -> ready.accept(CapeHttp.owner(opened.detail(), opened.png())), error);
    }

    @Override
    protected void requestThumbnail(Row row, Consumer<OwnerCape> ready, Consumer<String> error) {
        requestThumbnail(row, () -> true, ready, error);
    }

    @Override
    protected void requestThumbnail(Row row, BooleanSupplier stillValid, Consumer<OwnerCape> ready, Consumer<String> error) {
        if (!stillValid.getAsBoolean()) return;
        if (row.sample() != null) ready.accept(CapeThumbs.sample(row.sample()));
        else CapeHttp.openThumbnail(row.entry().id(), stillValid, opened -> ready.accept(CapeHttp.owner(opened.detail(), opened.png())), error);
    }

    private void wear() {
        Row row = selected();
        if (row == null || saving || !previewReady() || equipped(row) || offline()) return;
        if (row.sample() != null) {
            CapeBoard.equipSample(row.sample());
            copiedTitle = null;
        } else {
            OwnerCape.set(draft().copy());
            ClientSettings.get().equippedGalleryId = row.entry().id();
            LocalFiles.markDirty();
            copiedTitle = title(row).getString();
        }
        save();
    }

    private void unwear() {
        if (saving || offline()) return;
        CapeBoard.unequipLocal();
        copiedTitle = null;
        save();
    }

    private void save() {
        saving = true;
        CapeBoard.save(message -> {
            setStatus(message);
            if (!message.equals(text("status.saving").getString())) saving = false;
            if (minecraft.screen == this) rebuild();
        });
    }

    private void report() {
        Row row = selected();
        if (row != null && row.entry() != null) CapeBoard.report(row.entry().id(), this::setStatus);
    }

    @Override
    public void removed() {
        creatorCache.clear();
        uuidCreators.clear();
        cachedWearing = null;
        cachedCape = null;
        cachedPng = null;
        cachedItems = null;
        cachedEquippedSample = null;
        super.removed();
    }
}
