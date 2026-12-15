/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.dashboard;

import ch.plaintext.DashboardTileData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Builds the list of {@link DashboardTileData} to be displayed from all visible, registered
 * tiles – analogous to the {@link ch.plaintext.boot.menu.MenuModelBuilder}.
 * <p>
 * For every tile the static metadata of the {@code @DashboardTile} annotation is taken over and
 * then dynamically enriched through every matching {@link DashboardTileDataProvider}.
 * <p>
 * Karte 2748: several providers may share one tile id (e.g. the ROOT tile «Betreiber-Sicht» of
 * rechnungen, postkonto and vertraege); all of them enrich the same tile one after another. Several
 * modules may also declare the same tile id: the first visible one (by {@code order}) is shown,
 * the others are skipped, so the shared tile appears once.
 * <p>
 * The tile and provider beans are static (registered at startup time) and are therefore resolved
 * and cached <strong>once</strong>. Per page request only the request-dependent
 * {@link TileItemImpl#isOn()} and {@link DashboardTileDataProvider#enrich} calls are still
 * evaluated.
 *
 * @author plaintext.ch
 */
@Slf4j
public class DashboardTileModelBuilder implements SmartInitializingSingleton {

    @Autowired
    private ApplicationContext applicationContext;

    /** Tiles resolved once and sorted by {@code order} (static at startup time). */
    private volatile List<TileItemImpl> cachedTiles;

    /** Providers resolved once, indexed by tile ID, several per tile (static at startup time). */
    private volatile Map<String, List<DashboardTileDataProvider>> cachedProviders;

    @Override
    public void afterSingletonsInstantiated() {
        // Resolve the beans once, after the context has fully started up.
        resolveBeans();
    }

    /**
     * Builds the visible dashboard tiles, sorted by {@code order}, enriched via providers.
     *
     * @return list of the tiles to be displayed (never {@code null})
     */
    public List<DashboardTileData> buildTiles() {
        return buildTiles(id -> true);
    }

    /**
     * Karte 1351: like {@link #buildTiles()}, but only the tiles accepted by {@code anreichern}
     * go through their {@link DashboardTileDataProvider}. The start page passes the tiles the user
     * has hidden: they are not rendered outside the edit mode, and every provider costs a query.
     * Visibility (roles, module role, tenant menu) is checked for every tile regardless — the
     * predicate decides about the work, never about the rights.
     *
     * @param anreichern accepts the tile ids to enrich; {@code null} enriches all
     * @return list of the tiles to be displayed (never {@code null})
     */
    public List<DashboardTileData> buildTiles(Predicate<String> anreichern) {
        Predicate<String> auswahl = anreichern == null ? id -> true : anreichern;
        // Fallback (e.g. in a unit test without a container lifecycle): resolve lazily if needed.
        if (cachedTiles == null) {
            resolveBeans();
        }

        if (cachedTiles.isEmpty()) {
            log.debug("Keine Dashboard-Kacheln im Spring-Context gefunden");
            return new ArrayList<>();
        }

        List<DashboardTileData> result = new ArrayList<>();
        Set<String> gezeigt = new HashSet<>();
        for (TileItemImpl item : cachedTiles) {
            // Only visible tiles (roles + tenant-specific visibility) – request-dependent;
            // a tile id declared by several modules is shown once (Karte 2748)
            if (!item.isOn() || !gezeigt.add(item.getId())) {
                continue;
            }

            DashboardTileData tile = toData(item);

            if (auswahl.test(item.getId())) {
                enrich(tile, item.getId());
            }

            // Fallback: if no actions were set but a main link exists
            if (tile.getActions().isEmpty() && item.getLink() != null && !item.getLink().isBlank()) {
                tile.getActions().add(new DashboardTileData.TileAction("Öffnen", item.getLink(), "pi pi-arrow-right"));
            }

            result.add(tile);
        }

        log.debug("Dashboard mit {} sichtbaren Kacheln aufgebaut", result.size());
        return result;
    }

    private void enrich(DashboardTileData tile, String tileId) {
        for (DashboardTileDataProvider provider : cachedProviders.getOrDefault(tileId, List.of())) {
            try {
                provider.enrich(tile);
            } catch (Exception e) {
                // A single faulty provider must not paralyse the tile or the whole dashboard
                log.error("Fehler beim Anreichern der Kachel '{}': {}", tileId, e.getMessage(), e);
            }
        }
    }

    /**
     * Resolves the static tile and provider beans once and caches them. Idempotent and
     * thread-safe: further calls (e.g. eagerly at startup and lazily from {@link #buildTiles()})
     * are no-ops.
     */
    private synchronized void resolveBeans() {
        if (cachedTiles != null) {
            return;
        }

        List<TileItemImpl> tiles =
            new ArrayList<>(applicationContext.getBeansOfType(TileItemImpl.class).values());
        // The ordering is static -> sort once up front, then only filter per request.
        tiles.sort(Comparator.comparingInt(TileItemImpl::getOrder));

        Map<String, List<DashboardTileDataProvider>> providers = new HashMap<>();
        try {
            for (DashboardTileDataProvider p :
                    applicationContext.getBeansOfType(DashboardTileDataProvider.class).values()) {
                if (p.tileId() != null) {
                    providers.computeIfAbsent(p.tileId(), id -> new ArrayList<>()).add(p);
                }
            }
        } catch (Exception e) {
            log.debug("Keine DashboardTileDataProvider verfügbar: {}", e.getMessage());
        }

        cachedProviders = providers;
        cachedTiles = tiles;
        log.debug("Dashboard-Beans aufgelöst: {} Kacheln, {} Provider", tiles.size(), providers.values().stream().mapToInt(List::size).sum());
    }

    private DashboardTileData toData(TileItemImpl item) {
        DashboardTileData tile = new DashboardTileData();
        tile.setId(item.getId());
        tile.setTitle(item.getTitle());
        tile.setIcon(item.getIcon());
        tile.setImage(item.getImage());
        tile.setOrder(item.getOrder());
        return tile;
    }
}
