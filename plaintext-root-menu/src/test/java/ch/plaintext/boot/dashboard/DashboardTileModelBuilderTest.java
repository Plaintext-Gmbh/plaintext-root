/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.dashboard;

import ch.plaintext.DashboardTileData;
import ch.plaintext.MenuVisibilityProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardTileModelBuilderTest {

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private MenuVisibilityProvider menuVisibilityProvider;

    private DashboardTileModelBuilder builder;

    @BeforeEach
    void setUp() {
        builder = new DashboardTileModelBuilder();
        ReflectionTestUtils.setField(builder, "applicationContext", applicationContext);
    }

    private TileItemImpl tile(String id, String title, int order, String link) {
        TileItemImpl t = new TileItemImpl();
        t.setId(id);
        t.setTitle(title);
        t.setOrder(order);
        t.setLink(link);
        return t;
    }

    @Test
    void shouldHideTileWhenCoupledMenuTitleIsHidden() {
        // Coupling: tile with an explicit menuTitle -> the provider hides exactly that title
        TileItemImpl coupled = tile("biel", "Lauftage", 10, "bieler-map.html");
        coupled.setMenuTitle("Lauftage");
        coupled.setMenuVisibilityProvider(menuVisibilityProvider);
        when(menuVisibilityProvider.isMenuVisible("Lauftage")).thenReturn(false);

        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of("t1", coupled));
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class)).thenReturn(Map.of());

        assertTrue(builder.buildTiles().isEmpty(),
            "Kachel muss ausgeblendet werden, wenn ihr gekoppelter Menü-Titel ausgeblendet ist");
    }

    @Test
    void shouldResolveBeansOnlyOnceAcrossMultipleBuilds() {
        TileItemImpl t = tile("x", "X", 1, "ziel.html");
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of("t1", t));
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class)).thenReturn(Map.of());

        builder.buildTiles();
        builder.buildTiles();
        builder.buildTiles();

        // The static bean sets are cached -> only a single getBeansOfType call per type
        verify(applicationContext, times(1)).getBeansOfType(TileItemImpl.class);
        verify(applicationContext, times(1)).getBeansOfType(DashboardTileDataProvider.class);
    }

    @Test
    void afterSingletonsInstantiatedShouldPrewarmCache() {
        TileItemImpl t = tile("x", "X", 1, "ziel.html");
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of("t1", t));
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class)).thenReturn(Map.of());

        builder.afterSingletonsInstantiated();
        List<DashboardTileData> result = builder.buildTiles();

        assertEquals(1, result.size());
        // The cache was filled at startup -> buildTiles does not resolve again
        verify(applicationContext, times(1)).getBeansOfType(TileItemImpl.class);
    }

    @Test
    void shouldReturnEmptyWhenNoTiles() {
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of());
        assertTrue(builder.buildTiles().isEmpty());
    }

    @Test
    void shouldSortByOrderAndFilterHiddenTiles() {
        TileItemImpl visibleB = tile("b", "B", 20, null);
        TileItemImpl visibleA = tile("a", "A", 10, null);

        TileItemImpl hidden = tile("h", "Hidden", 5, null);
        hidden.setMenuVisibilityProvider(menuVisibilityProvider);
        when(menuVisibilityProvider.isMenuVisible("Hidden")).thenReturn(false);

        Map<String, TileItemImpl> beans = new LinkedHashMap<>();
        beans.put("t1", visibleB);
        beans.put("t2", visibleA);
        beans.put("t3", hidden);

        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(beans);
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class)).thenReturn(Map.of());

        List<DashboardTileData> result = builder.buildTiles();

        assertEquals(2, result.size(), "Versteckte Kachel muss herausgefiltert werden");
        assertEquals("A", result.get(0).getTitle());
        assertEquals("B", result.get(1).getTitle());
    }

    @Test
    void shouldAddDefaultActionFromLinkWhenNoProvider() {
        TileItemImpl t = tile("x", "X", 1, "ziel.html");
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of("t1", t));
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class)).thenReturn(Map.of());

        List<DashboardTileData> result = builder.buildTiles();

        assertEquals(1, result.size());
        assertEquals(1, result.get(0).getActions().size());
        assertEquals("ziel.html", result.get(0).getActions().get(0).getLink());
    }

    @Test
    void shouldEnrichTileViaMatchingProvider() {
        TileItemImpl t = tile("biel", "Lauftage", 1, "bieler-map.html");
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of("t1", t));

        DashboardTileDataProvider provider = new DashboardTileDataProvider() {
            @Override
            public String tileId() {
                return "biel";
            }

            @Override
            public void enrich(DashboardTileData tile) {
                tile.setStatusText("Aktiver Lauf: Biel");
                tile.getActions().add(new DashboardTileData.TileAction("Zur Karte", "bieler-map.html"));
            }
        };
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class))
            .thenReturn(Map.of("p1", provider));

        List<DashboardTileData> result = builder.buildTiles();

        assertEquals(1, result.size());
        assertEquals("Aktiver Lauf: Biel", result.get(0).getStatusText());
        // The provider already set an action -> no additional default
        assertEquals(1, result.get(0).getActions().size());
        assertEquals("Zur Karte", result.get(0).getActions().get(0).getLabel());
    }

    private static DashboardTileDataProvider anhaenger(String tileId, String teil) {
        return new DashboardTileDataProvider() {
            @Override
            public String tileId() {
                return tileId;
            }

            @Override
            public void enrich(DashboardTileData tile) {
                if (teil == null) {
                    throw new IllegalStateException("kaputt");
                }
                tile.setStatusText(tile.getStatusText() == null ? teil : tile.getStatusText() + " · " + teil);
            }
        };
    }

    @Test
    void shouldEnrichSharedTileWithAllProvidersAndShowItOnce() {
        // Karte 2748: three modules declare the same ROOT tile and each brings a provider
        TileItemImpl rechnungen = tile("betreiber-sicht", "Betreiber-Sicht", 31, "rechnungen.html");
        TileItemImpl postkonto = tile("betreiber-sicht", "Betreiber-Sicht", 31, "postkonto.html");
        TileItemImpl vertraege = tile("betreiber-sicht", "Betreiber-Sicht", 31, "vertraege.html");
        Map<String, TileItemImpl> tiles = new LinkedHashMap<>();
        tiles.put("t1", rechnungen);
        tiles.put("t2", postkonto);
        tiles.put("t3", vertraege);
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(tiles);
        Map<String, DashboardTileDataProvider> providers = new LinkedHashMap<>();
        providers.put("p1", anhaenger("betreiber-sicht", "Rechnungen"));
        providers.put("p2", anhaenger("betreiber-sicht", null));
        providers.put("p3", anhaenger("betreiber-sicht", "Verträge"));
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class)).thenReturn(providers);

        List<DashboardTileData> result = builder.buildTiles();

        assertEquals(1, result.size(), "gleiche Kachel-Id nur einmal");
        // the faulty provider in between does not stop the others
        assertEquals("Rechnungen · Verträge", result.get(0).getStatusText());
    }

    @Test
    void shouldNotFailWhenProviderThrows() {
        TileItemImpl t = tile("boom", "Boom", 1, null);
        when(applicationContext.getBeansOfType(TileItemImpl.class)).thenReturn(Map.of("t1", t));

        DashboardTileDataProvider provider = new DashboardTileDataProvider() {
            @Override
            public String tileId() {
                return "boom";
            }

            @Override
            public void enrich(DashboardTileData tile) {
                throw new RuntimeException("absichtlicher Fehler");
            }
        };
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class))
            .thenReturn(Map.of("p1", provider));

        List<DashboardTileData> result = builder.buildTiles();

        assertEquals(1, result.size(), "Fehlerhafter Provider darf das Dashboard nicht abbrechen");
    }
    /**
     * Karte 1351: ausgeblendete Kacheln werden nicht angereichert (keine Abfrage fuer eine
     * Kachel, die niemand sieht) — sie bleiben aber in der Liste, denn das Praedikat entscheidet
     * ueber die Arbeit, nie ueber die Rechte.
     */
    @Test
    void shouldSkipEnrichmentForRejectedIdsButKeepTheTile() {
        TileItemImpl sichtbar = tile("a", "A", 1, "a.html");
        TileItemImpl versteckt = tile("b", "B", 2, "b.html");
        when(applicationContext.getBeansOfType(TileItemImpl.class))
            .thenReturn(Map.of("t1", sichtbar, "t2", versteckt));

        java.util.List<String> angereichert = new java.util.ArrayList<>();
        DashboardTileDataProvider pa = provider("a", angereichert);
        DashboardTileDataProvider pb = provider("b", angereichert);
        when(applicationContext.getBeansOfType(DashboardTileDataProvider.class))
            .thenReturn(Map.of("pa", pa, "pb", pb));

        List<DashboardTileData> result = builder.buildTiles(id -> !"b".equals(id));

        assertEquals(List.of("a", "b"), result.stream().map(DashboardTileData::getId).toList());
        assertEquals(List.of("a"), angereichert, "nur a darf angereichert werden");
        assertEquals("Status a", result.get(0).getStatusText());
        assertNull(result.get(1).getStatusText());

        // Positivkontrolle: ohne Praedikat laufen beide Provider.
        angereichert.clear();
        builder.buildTiles();
        assertEquals(2, angereichert.size());
    }

    private static DashboardTileDataProvider provider(String id, java.util.List<String> protokoll) {
        return new DashboardTileDataProvider() {
            @Override
            public String tileId() {
                return id;
            }

            @Override
            public void enrich(DashboardTileData tile) {
                protokoll.add(id);
                tile.setStatusText("Status " + id);
            }
        };
    }
}
