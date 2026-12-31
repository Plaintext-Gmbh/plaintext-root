/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.I18nProvider;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import lombok.extern.slf4j.Slf4j;
import org.primefaces.model.menu.DefaultMenuModel;
import org.primefaces.model.menu.MenuElement;
import org.primefaces.model.menu.MenuModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import java.text.CollationKey;
import java.text.Collator;
import java.util.*;
import java.util.function.Supplier;

/**
 * Builder for creating PrimeFaces MenuModel from annotated menu items
 */
@Slf4j
public class MenuModelBuilder {

    /** Title of a module's settings page; sorted last in its menu by {@link #rang(MenuItemImpl)}. */
    static final String TITEL_EINSTELLUNGEN = "Einstellungen";
    /** Title of the script entry (plaintext-modul-skripte, {@code SkriptAnmeldung}); the only entry below «Einstellungen». */
    static final String TITEL_SKRIPTE = "Skripte";
    /** The Admin menu of root is a framework menu like Root, not a module menu. */
    private static final String ADMIN_MENU_TITLE = "Admin";
    /** Always on top of the menu, in this order (Karte 3435); by menuId, which a placement with another title keeps. */
    private static final List<String> RAHMEN = List.of("home", "root", "admin");

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired(required = false)
    private I18nProvider i18nProvider;

    @Autowired(required = false)
    private ISettingsService einstellungen;

    private MenuLinkZiel menuLinkZiel;

    @Autowired(required = false)
    void setMenuLinkZiel(MenuLinkZiel menuLinkZiel) {
        this.menuLinkZiel = menuLinkZiel;
    }

    /**
     * Creates a language supplier that reads the current user's language preference.
     * Uses ApplicationContext to lazily resolve the session-scoped UserPreferencesBackingBean.
     */
    private Supplier<String> createLanguageSupplier() {
        return () -> {
            try {
                Object bean = applicationContext.getBean("userPreferencesBackingBean");
                if (bean != null) {
                    java.lang.reflect.Method method = bean.getClass().getMethod("getLanguage");
                    return (String) method.invoke(bean);
                }
            } catch (Exception e) {
                log.debug("Could not resolve user language, using default 'de': {}", e.getMessage());
            }
            return "de";
        };
    }

    /**
     * Creates a PrimefacesMenuItem with i18n support injected.
     */
    private PrimefacesMenuItem createMenuItem(AbstractMenuItem item, Supplier<String> langSupplier) {
        PrimefacesMenuItem menuItem = new PrimefacesMenuItem(item);
        if (menuLinkZiel != null) {
            menuItem.setUrl(menuLinkZiel.anzeigeLink(item.getCommand()));
        }
        if (i18nProvider != null) {
            menuItem.setI18nProvider(i18nProvider);
            menuItem.setLanguageSupplier(langSupplier);
        }
        return menuItem;
    }

    /**
     * Creates a PrimefacesSubmenu with i18n support injected.
     */
    private PrimefacesSubmenu createSubmenu(AbstractMenuItem item, Supplier<String> langSupplier) {
        PrimefacesSubmenu submenu = new PrimefacesSubmenu(item);
        if (i18nProvider != null) {
            submenu.setI18nProvider(i18nProvider);
            submenu.setLanguageSupplier(langSupplier);
        }
        return submenu;
    }

    /**
     * Build a MenuModel from all registered MenuItemImpl beans
     * @return the constructed MenuModel
     */
    public MenuModel buildMenuModel() {
        DefaultMenuModel menuModel = new DefaultMenuModel();
        Supplier<String> langSupplier = createLanguageSupplier();

        // Get all MenuItemImpl beans from Spring context
        Map<String, MenuItemImpl> menuBeans = applicationContext.getBeansOfType(MenuItemImpl.class);
        List<MenuItemImpl> allMenuItems = new ArrayList<>(menuBeans.values());

        if (allMenuItems.isEmpty()) {
            log.warn("No menu items found in Spring context");
            return menuModel;
        }

        // Filter only visible items
        // sichtbar=false (plaintext.menu.platzierung): not in the menu, the page stays reachable.
        // moduleRoleSichtbar=false (Karte 2390 Teil 2, <key>.zugriff.sichtbar=false): hidden from
        // menu and tiles only, also for ROOT/ADMIN, the page stays reachable by link.
        List<MenuItemImpl> onItems = allMenuItems.stream()
            .filter(MenuItemImpl::isOn)
            .filter(MenuItemImpl::isSichtbar)
            .filter(MenuItemImpl::isModuleRoleSichtbar)
            .toList();
        // A created group without a visible child would render as a dead leaf.
        List<MenuItemImpl> visibleItems = onItems.stream()
            .filter(item -> !item.isGruppe() || hasChildren(item.getTitle(), onItems))
            .toList();

        if (visibleItems.isEmpty()) {
            log.warn("No visible menu items found");
            return menuModel;
        }

        // Sort by rank, then order: «Einstellungen» last in its module menu, «Skripte» below it (Karte 3396)
        visibleItems = new ArrayList<>(visibleItems);
        visibleItems.sort(Comparator.comparingInt(MenuModelBuilder::rang).thenComparingInt(MenuItemImpl::getOrder));

        // Guard the menu titles against duplicates: the hierarchy below is built exclusively
        // with the title as the map key. Two items with the same title would silently overwrite
        // each other in submenuMap/itemMap and destroy the hierarchy - in the worst case the same
        // submenu object gets attached more than once (nested submenu/ELException that crashes
        // every logged-in page). Therefore the first occurrence per title (lowest order) is kept
        // deterministically and every further duplicate is discarded with a WARN.
        visibleItems = deduplicateByTitle(visibleItems);

        // Build hierarchy using two-pass algorithm
        Map<String, PrimefacesSubmenu> submenuMap = new HashMap<>();
        Map<String, MenuItemImpl> itemMap = new HashMap<>();

        // First pass: Create all menu items and submenus, register them by title
        for (MenuItemImpl item : visibleItems) {
            itemMap.put(item.getTitle(), item);

            // If item has children, create a submenu for it
            if (hasChildren(item.getTitle(), visibleItems)) {
                PrimefacesSubmenu submenu = createSubmenu(item, langSupplier);
                submenuMap.put(item.getTitle(), submenu);
                log.debug("Created submenu: {}", item.getTitle());
            }
        }

        // Second pass: Build the hierarchy by adding items to their parents
        for (MenuItemImpl item : visibleItems) {
            String parent = item.getParent();

            if (parent == null || parent.trim().isEmpty()) {
                // Root level item
                menuModel.getElements().add(element(item, submenuMap, langSupplier));
                log.debug("Added root element: {}", item.getTitle());
            } else {
                // Child item - find parent submenu
                PrimefacesSubmenu parentSubmenu = submenuMap.get(parent);

                if (parentSubmenu == null) {
                    meldeFehlendesElternmenue(parent, item, allMenuItems);
                    continue;
                }

                parentSubmenu.getElements().add(element(item, submenuMap, langSupplier));
                log.debug("Added '{}' to parent '{}'", item.getTitle(), parent);
            }
        }

        ordne(menuModel.getElements(), langSupplier);

        // Runs on every page request of every user (MenuBean is view-scoped) — debug like the
        // individual steps above, otherwise it hides real INFO messages in the operations log.
        log.debug("Built menu model with {} top-level elements", menuModel.getElements().size());
        return menuModel;
    }

    /**
     * Karte 3396 (Entscheid Daniel, 30.12.2026): within a module menu the settings page «Einstellungen» stands last
     * and only «Skripte» (the entry of plaintext-modul-skripte) below it, whatever {@code order} the module or a
     * placement gives them. Decided on the untranslated title, which is the i18n key, so it holds in every language
     * and for the entries of the script modules too. The framework menus Root and Admin keep their plain order, for the
     * top level see {@link #ordne}. The matching name rule is {@code einstellungsseiteHeisstEinstellungen} in plaintext-root-archtests.
     */
    static int rang(MenuItemImpl item) {
        String parent = item == null ? null : item.getParent();
        if (parent == null || parent.isBlank() || item.isUnderRootMenu() || ADMIN_MENU_TITLE.equals(parent)) {
            return 0;
        }
        return switch (item.getTitle()) {
            case TITEL_EINSTELLUNGEN -> 1;
            case TITEL_SKRIPTE -> 2;
            default -> 0;
        };
    }

    /**
     * Karte 3435 (Daniel, 31.12.2026): Home, Root, Admin always on top. The rest keeps its order or, if ROOT switched it on,
     * goes by the title as shown. Runs on the finished model, so the choice among duplicate titles stays the same.
     */
    void ordne(List<MenuElement> oben, Supplier<String> sprache) {
        if (einstellungen != null && Boolean.TRUE.equals(
                einstellungen.getBoolean(SettingsKeys.MENUE_ALPHABETISCH, SettingsKeys.MANDAT_GLOBAL))) {
            String lang = sprache.get();
            alphabetisch(oben, Collator.getInstance(Locale.forLanguageTag(lang == null ? "de" : lang)));
        }
        oben.sort(Comparator.comparingInt(e -> rahmenPlatz(eintrag(e))));
    }

    /** All levels except below Home, Root and Admin; {@link #rang} still puts «Einstellungen» and «Skripte» last. */
    private static void alphabetisch(List<MenuElement> elemente, Collator collator) {
        Map<MenuElement, CollationKey> titel = new IdentityHashMap<>(); // translated once each, not per comparison
        for (MenuElement e : elemente) {
            titel.put(e, collator.getCollationKey(
                    e instanceof PrimefacesSubmenu s ? s.getLabel() : String.valueOf(((PrimefacesMenuItem) e).getValue())));
            if (e instanceof PrimefacesSubmenu s && rahmenPlatz(eintrag(e)) == RAHMEN.size()) {
                alphabetisch(s.getElements(), collator);
            }
        }
        elemente.sort(Comparator.comparingInt((MenuElement e) -> rang(eintrag(e))).thenComparing(titel::get));
    }

    private static int rahmenPlatz(MenuItemImpl item) {
        int platz = item == null ? -1 : RAHMEN.indexOf(item.getEffectiveMenuId());
        return platz < 0 ? RAHMEN.size() : platz;
    }

    /** {@code null} for an entry that does not come from the registry; it belongs to the rest. */
    private static MenuItemImpl eintrag(MenuElement e) {
        return e instanceof PrimefacesSubmenu s ? s.getMenuItem() : ((PrimefacesMenuItem) e).getMenuItem();
    }

    /** The submenu registered in the first pass for an item with children, otherwise a plain menu item. */
    private MenuElement element(MenuItemImpl item, Map<String, PrimefacesSubmenu> submenuMap,
                                Supplier<String> langSupplier) {
        PrimefacesSubmenu submenu = submenuMap.get(item.getTitle());
        return submenu != null ? submenu : createMenuItem(item, langSupplier);
    }

    private boolean hasChildren(String title, List<MenuItemImpl> visibleItems) {
        return visibleItems.stream()
            .anyMatch(item -> title.equals(item.getParent()));
    }

    /**
     * Reports a child that stands there without a parent container — distinguishing the two
     * cases that previously both went out as WARN (Card 521).
     *
     * <p><b>The parent menu exists but is not visible.</b> That is <i>normal operation</i>, not an
     * error: a child may be reachable more broadly than its parent menu. Examples from the
     * framework: {@code API Token} and {@code Benachrichtigungen} declare
     * {@code roles={"USER","ADMIN","ROOT"}} but hang under {@code Admin} (ADMIN only) resp.
     * {@code Root} (ROOT only) — so for a normal user the parent menu is invisible while the child
     * is visible. The same arises when a module is disabled or a menu is hidden for a tenant while
     * the child is not. Such a child cannot be rendered in a hierarchical menu; skipping it is
     * right — it is simply nothing one would have to warn about.
     *
     * <p><b>The parent menu exists nowhere.</b> That is a genuine configuration error (typo in
     * {@code parent}, removed parent menu) and stays a WARN — the page is then reachable via the
     * menu for <i>nobody</i>.
     *
     * <p><b>Why this matters:</b> in plaintext-app eight entries of the first case produced
     * <b>1218 WARN lines per day — 79 % of all warnings of the application</b> (Card 521, measured
     * in Graylog over 24 h). A warning that is always there stops being read; real warnings drown
     * in it.
     *
     * @param parent       title of the parent menu being looked for
     * @param item         the child that could not be attached
     * @param allMenuItems <b>all</b> registered menu items, including the invisible ones — only
     *                     that way can "invisible" be told apart from "does not exist"
     */
    private void meldeFehlendesElternmenue(String parent, MenuItemImpl item,
                                           List<MenuItemImpl> allMenuItems) {
        boolean existiert = allMenuItems.stream()
                .anyMatch(kandidat -> parent.equals(kandidat.getTitle()));
        if (existiert) {
            log.debug("Parent submenu '{}' exists but is not visible for the current user/mandate "
                    + "- skipping item '{}'", parent, item.getTitle());
            return;
        }
        log.warn("Parent submenu '{}' does not exist for item '{}' - skipping. The item is "
                + "unreachable via the menu for EVERY user; fix the parent title in its "
                + "@MenuAnnotation or add the missing parent menu.", parent, item.getTitle());
    }

    /**
     * Removes menu items whose title would corrupt the title-keyed hierarchy, while allowing leaf
     * items to share a title across different parents.
     * <p>
     * The hierarchy builder resolves a child's {@code parent} link by the parent's <em>title</em>
     * (see {@link #buildMenuModel()}: {@code submenuMap} / {@code hasChildren} are keyed by title).
     * Two distinct rules follow from that:
     * <ul>
     *   <li><b>Container titles</b> (titles referenced as a {@code parent} somewhere) must be
     *       globally unique. A duplicate makes the parent lookup ambiguous and can nest a submenu
     *       into itself (ELException crashing every logged-in page), so duplicates are dropped,
     *       lowest order wins.</li>
     *   <li><b>Leaf titles</b> are never used as a lookup key, so the same leaf title under
     *       <em>different</em> parents is safe (e.g. "Karte" under both "Wanderungen" and "Lauftage",
     *       each pointing at its own page). These must NOT be dropped - the previous global dedup
     *       silently hid distinct pages from the menu. Only an exact {@code parent+title} duplicate
     *       (the same entry registered twice) is collapsed, lowest order wins.</li>
     * </ul>
     * The incoming list is already sorted by order, so "first occurrence" is deterministic. Each
     * dropped duplicate is logged at WARN so the offending module can be fixed.
     *
     * @param sortedItems visible menu items, sorted by order
     * @return the items with corrupting/exact duplicates removed, preserving order
     */
    private List<MenuItemImpl> deduplicateByTitle(List<MenuItemImpl> sortedItems) {
        Set<String> containerTitles = collectContainerTitles(sortedItems);

        Set<String> seenContainers = new HashSet<>();          // container titles already kept
        Map<String, MenuItemImpl> seenLeaves = new HashMap<>(); // parent+title -> kept leaf
        List<MenuItemImpl> result = new ArrayList<>();
        for (MenuItemImpl item : sortedItems) {
            if (containerTitles.contains(item.getTitle())) {
                keepContainerUnlessDuplicate(item, seenContainers, result);
            } else {
                keepLeafUnlessDuplicate(item, seenLeaves, result);
            }
        }
        return result;
    }

    /** Titles referenced as a {@code parent} somewhere - the only titles that must stay unique. */
    private static Set<String> collectContainerTitles(List<MenuItemImpl> sortedItems) {
        Set<String> containerTitles = new HashSet<>();
        for (MenuItemImpl item : sortedItems) {
            String parent = item.getParent();
            if (parent != null && !parent.trim().isEmpty()) {
                containerTitles.add(parent);
            }
        }
        return containerTitles;
    }

    /**
     * Keeps the first occurrence of a container title and drops (with WARN) every later duplicate,
     * which would otherwise make the title-keyed parent lookup ambiguous. Lowest order wins because
     * the incoming list is sorted by order.
     */
    private void keepContainerUnlessDuplicate(MenuItemImpl item, Set<String> seenContainers,
                                              List<MenuItemImpl> result) {
        String title = item.getTitle();
        if (seenContainers.add(title)) {
            result.add(item);
            return;
        }
        MenuItemImpl kept = result.stream()
                .filter(i -> title.equals(i.getTitle()))
                .findFirst().orElse(item);
        log.warn("Duplicate menu container title '{}' detected (ignored item: parent='{}', "
                + "order={}; kept item: parent='{}', order={}). A title used as a parent "
                + "must be globally unique - rename the offending menu item to avoid a "
                + "corrupted menu hierarchy.",
            title, item.getParent(), item.getOrder(), kept.getParent(), kept.getOrder());
    }

    /**
     * Keeps the first leaf per {@code parent+title} and drops (with WARN) only an exact duplicate,
     * so the same leaf title stays allowed under different parents.
     */
    private void keepLeafUnlessDuplicate(MenuItemImpl item, Map<String, MenuItemImpl> seenLeaves,
                                         List<MenuItemImpl> result) {
        String title = item.getTitle();
        String leafKey = (item.getParent() == null ? "" : item.getParent()) + "\u0000" + title;
        MenuItemImpl kept = seenLeaves.putIfAbsent(leafKey, item);
        if (kept == null) {
            result.add(item);
            return;
        }
        log.warn("Duplicate menu item '{}' under parent '{}' detected (ignored order={}; "
                + "kept order={}). The same menu entry is registered more than once.",
            title, item.getParent(), item.getOrder(), kept.getOrder());
    }
}
