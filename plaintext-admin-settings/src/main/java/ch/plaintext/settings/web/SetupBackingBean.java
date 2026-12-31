/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.SystemMailAccount;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Fehlt;
import ch.plaintext.anmeldung.AnmeldeWege.PasskeyPruefung;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.PasswortWegAusEvent;
import ch.plaintext.settings.RootUserToggleEvent;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.entity.BrandingLogo;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.BrandingService;
import ch.plaintext.settings.service.SetupConfigService;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.primefaces.event.FileUploadEvent;
import org.primefaces.model.file.UploadedFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * <h2>Why field injection stays here (java:S6813, card 1273)</h2>
 *
 * <p>This bean is <b>session-scoped and serializable</b> — the one case in which constructor
 * injection is the wrong answer. On a deserialization <b>no constructor runs</b>: a service
 * field set only through the
 * constructor stays {@code null} forever, and being {@code final} nothing can set it afterwards,
 * not even the context. A {@code NotSerializableException} would thereby turn into a permanent
 * {@code NullPointerException} (cards 915/1246). Field injection ({@code @Autowired}, not
 * {@code final}) lets the context refill the field after a deserialization — that is the house
 * rule, and {@code PlaintextSessionBeanSerialisierbarTest} enforces it as a build-breaking
 * guard.</p>
 *
 * <p>{@code java:S6813} demands the exact opposite at these fields, so both cannot hold at once.
 * The guard wins: it protects against a defect that is silent and permanent, the rule protects a
 * style. The suppression sits on the class because every injected service of such a bean falls
 * under the house rule — card 1273 carries the measurement and the decision.</p>
 */
@Component
@Scope("session")
@Getter
@Setter
@Slf4j
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public class SetupBackingBean implements Serializable {
    private static final String LIGHT = "light";
    private static final String DARK = "dark";
    private static final String SPEICHERN_FEHLGESCHLAGEN = "Speichern fehlgeschlagen";

    // Feldinjektion, nicht Konstruktorinjektion (Karte 1269). Diese Bohne ist session-scoped und
    // serialisierbar: bei einer Deserialisierung laeuft KEIN Konstruktor. Als `final` gesetzte
    // Dienste blieben danach dauerhaft null, und final liesse sich auch nachtraeglich nicht mehr
    // setzen — aus einer NotSerializableException wuerde eine dauerhafte NullPointerException
    // (Karten 915/1246). Ueber @Autowired fuellt der Kontext die Felder nach dem Aufwachen wieder.
    // Das ist die Hausregel; java:S6813 gilt hier bewusst nicht.
    @Autowired
    private transient BrandingService brandingService;
    @Autowired
    private transient SetupConfigService setupConfigService;
    @Autowired
    private transient ISettingsService settingsService;
    @Autowired
    private transient PlaintextSecurity security;
    @Autowired
    private transient ApplicationContext applicationContext;
    @Autowired
    private transient BrandingBean brandingBean;

    // Branding fields
    private String footerText;
    private boolean showVersion;
    private boolean showRootVersion;
    private boolean showBuildTimestamp;

    private Integer lightLogoWidth = 180;
    private Integer lightLogoHeight = 40;
    private Integer darkLogoWidth = 180;
    private Integer darkLogoHeight = 40;

    private boolean hasLightLogo;
    private boolean hasDarkLogo;
    private transient String lightLogoPreview;
    private transient String darkLogoPreview;

    private boolean i18nEnabled;
    private String i18nIcon;

    // Login settings fields
    private boolean oidcAutoRedirectEnabled;
    private Long oidcAutoRedirectConfigId;
    private boolean passwordManagementEnabled = true;
    // SECURITY (card 306): the preset for a NEW setup configuration is OFF; existing
    // configurations overwrite this while loading (config.isRootUserEnabled()).
    private boolean rootUserEnabled = false;
    // Karte 3388: for the whole application, like the ways of the login page; «E-Mail-Adresse» is the one switch for the mail
    private boolean selfRegistrationEnabled = false;
    private boolean passwordResetLinkEnabled = false;
    private boolean totpEnabled = false;
    private Long systemMailAccountId;
    // Karte 3388: the ways of the login page; passwordManagementEnabled is the third
    private boolean emailLoginEnabled = false;
    private boolean oidcLoginEnabled = true;
    private boolean passkeyLoginEnabled = false;
    /** The ways of the login page and the two switches below them, as the page names them. */
    private enum Schalter {
        PASSWORT, EMAIL, OIDC, PASSKEY, REGISTRIERUNG, RESET;

        /** {@code null} for the two switches that belong to a way. */
        Weg weg() {
            return this == REGISTRIERUNG || this == RESET ? null : Weg.valueOf(name());
        }
    }

    // Karte 3425: the switch ROOT just tried to switch on, the fields beside its switch, and an address that waits for «Trotzdem»
    private Schalter versucht;
    private String passkeyEingabe;
    private Long mailkontoWahl;
    /** Karte 3426: the page was opened with a mail account; it unfolds the section and says that nothing is stored yet. */
    private boolean mailkontoVorgewaehlt;
    private PasskeyPruefung passkeyRueckfrage;

    // Card 627: recording of the session information. Preset ON — a setup page that shows
    // "off" before loading would silently switch it off on save.
    private boolean sessionTrackingEnabled = true;
    private boolean menueAlphabetisch;

    /** Optional: supplied by the app (plaintext-z-mailbox); null when the app/mailbox is not present. */
    @Autowired(required = false)
    private transient SystemMailSender systemMailSender;

    /** Karte 3388: refuses switches that would leave nobody a way in, and says what a way lacks (Karte 3425). */
    @Autowired(required = false)
    private transient AnmeldeWege anmeldeWege;

    /** Karte 3425: the accounts a way does not count for although it is on, read together with the switches. */
    private List<AnmeldeWege.Konto> ohnePasskey = List.of();
    private List<AnmeldeWege.Konto> ohneEmail = List.of();

    /** Karte 3156: on such an instance the e-mail way is always on, the switch only shows it. */
    @Value("#{'${plaintext.login.art:}' == 'email-code'}")
    private boolean emailCode;

    /**
     * preRenderView listener (session-scoped instead of @ViewScoped): sets the role, locks out non-ROOT
     * (redirect) and loads the data FRESH on every page call (GET). The isPostback guard prevents
     * the reload on every Ajax postback. Replaces the former @PostConstruct init() + checkAccess().
     */
    public void onLoad() {
        if (!isRoot()) {
            umleitenAuf("index.html");
            return;
        }
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (ctx != null && ctx.isPostback()) {
            return;
        }
        loadData();
        waehleVor(ctx == null ? null : ctx.getExternalContext().getRequestParameterMap().get("mailkonto"));
    }

    /**
     * Karte 3426: {@code ?mailkonto=<id>} chooses the system mail account in the form, nothing is stored. An id that is not in the
     * selection has no effect.
     */
    private void waehleVor(String id) {
        mailkontoVorgewaehlt = id != null && systemMailSender != null
                && systemMailSender.listGlobalAccounts().stream().anyMatch(a -> id.equals(String.valueOf(a.id())));
        if (mailkontoVorgewaehlt) {
            systemMailAccountId = Long.valueOf(id);
            mailkontoWahl = systemMailAccountId;
        }
    }

    /** Checked on every call: the bean lives in the session, and an ADMIN opens the page of the tenant as well (Karte 3340). */
    public boolean isRoot() {
        return security.ifGranted("ROLE_ROOT");
    }

    /** Karte 3340: the former pages «Settings» and «Startseite» lead here. */
    public void umleiten() {
        umleitenAuf("setup.html");
    }

    static void umleitenAuf(String seite) {
        FacesContext faces = FacesContext.getCurrentInstance();
        try {
            faces.getExternalContext().redirect(faces.getExternalContext().getRequestContextPath() + "/" + seite);
            faces.responseComplete();
        } catch (java.io.IOException e) {
            log.error("Redirect failed", e);
        }
    }

    /** {@code true} and a message, unless the caller is ROOT: a section that is not rendered is no protection. */
    private boolean verweigert() {
        if (isRoot()) {
            return false;
        }
        addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Nur ROOT darf das ändern");
        return true;
    }

    void loadData() {
        String mandat = security.getMandat();

        // Branding settings
        footerText = brandingService.getFooterText(mandat);
        showVersion = brandingService.isShowVersion(mandat);
        showRootVersion = brandingService.isShowRootVersion(mandat);
        showBuildTimestamp = brandingService.isShowBuildTimestamp(mandat);

        i18nEnabled = brandingService.isI18nEnabled(mandat);
        i18nIcon = brandingService.getI18nIcon(mandat);

        brandingService.getLogo(mandat, LIGHT).ifPresent(logo -> {
            hasLightLogo = true;
            lightLogoWidth = logo.getLogoWidth();
            lightLogoHeight = logo.getLogoHeight();
            lightLogoPreview = buildDataUri(logo);
        });

        brandingService.getLogo(mandat, DARK).ifPresent(logo -> {
            hasDarkLogo = true;
            darkLogoWidth = logo.getLogoWidth();
            darkLogoHeight = logo.getLogoHeight();
            darkLogoPreview = buildDataUri(logo);
        });

        SetupConfig app = setupConfigService.appweit();
        sessionTrackingEnabled = app.isSessionTrackingEnabled();
        menueAlphabetisch = Boolean.TRUE.equals(settingsService.getBoolean(SettingsKeys.MENUE_ALPHABETISCH, SettingsKeys.MANDAT_GLOBAL));
        oidcAutoRedirectEnabled = app.isOidcAutoRedirectEnabled();
        oidcAutoRedirectConfigId = app.getOidcAutoRedirectConfigId();
        rootUserEnabled = app.isRootUserEnabled();
        totpEnabled = app.isTotpEnabled();
        systemMailAccountId = app.getSystemMailAccountId();
        versucht = null;
        ladeWege();
    }

    /** Karte 3425: the switches show what works, not what is stored; the fields beside them start fresh. */
    private void ladeWege() {
        passwordManagementEnabled = wirkt(Schalter.PASSWORT);
        emailLoginEnabled = wirkt(Schalter.EMAIL);
        oidcLoginEnabled = wirkt(Schalter.OIDC);
        passkeyLoginEnabled = wirkt(Schalter.PASSKEY);
        selfRegistrationEnabled = wirkt(Schalter.REGISTRIERUNG);
        passwordResetLinkEnabled = wirkt(Schalter.RESET);
        passkeyEingabe = anmeldeWege == null ? "" : anmeldeWege.passkeyVorschlag();
        passkeyRueckfrage = null;
        mailkontoWahl = null;
        mailkontoVorgewaehlt = false;
        ohnePasskey = ausgenommen(Weg.PASSKEY, passkeyLoginEnabled);
        ohneEmail = ausgenommen(Weg.EMAIL, emailLoginEnabled);
    }

    /** Names of accounts of all tenants: only for ROOT, and only while the way is on. */
    private List<AnmeldeWege.Konto> ausgenommen(Weg weg, boolean an) {
        return an && anmeldeWege != null && isRoot() ? anmeldeWege.ausgenommen(weg) : List.of();
    }

    private boolean gespeichert(Schalter s) {
        return switch (s) {
            case REGISTRIERUNG -> setupConfigService.appweit().isSelfRegistrationEnabled();
            case RESET -> setupConfigService.appweit().isPasswordResetLinkEnabled();
            default -> anmeldeWege != null && anmeldeWege.gespeichert(s.weg());
        };
    }

    /** Registration and password link send a mail, so they lack what the e-mail way lacks. */
    private Fehlt fehlt(Schalter s) {
        return anmeldeWege == null ? null : anmeldeWege.fehlt(s.weg() == null ? Weg.EMAIL : s.weg());
    }

    private boolean wirkt(Schalter s) {
        return s.weg() == null ? gespeichert(s) && fehlt(s) == null : anmeldeWege != null && anmeldeWege.wirkt(s.weg());
    }

    /**
     * Karte 3425: a switch of the login page counts at once, without «Speichern». What lacks something is not switched on;
     * {@link #hinweis} then says at the switch what is missing.
     */
    public void schalte(String name) {
        Schalter s = Schalter.valueOf(name);
        boolean an = switch (s) {
            case PASSWORT -> passwordManagementEnabled;
            case EMAIL -> emailLoginEnabled;
            case OIDC -> oidcLoginEnabled;
            case PASSKEY -> passkeyLoginEnabled;
            case REGISTRIERUNG -> selfRegistrationEnabled;
            case RESET -> passwordResetLinkEnabled;
        };
        versucht = null;
        if (an && fehlt(s) != null) {
            versucht = s;
            ladeWege();
            return;
        }
        speichere(s, an, setupConfigService.getSystemMailAccountId());
    }

    /** Switches off what is stored as on and waits for what it lacks. */
    public void vergiss(String name) {
        versucht = null;
        speichere(Schalter.valueOf(name), false, setupConfigService.getSystemMailAccountId());
    }

    /** «Speichern und einschalten» beside a switch that lacks the mail account. */
    public void mitMailkonto(String name) {
        Schalter s = Schalter.valueOf(name);
        if (mailkontoWahl == null) {
            versucht = s;
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Bitte ein Mailkonto auswählen.");
            return;
        }
        if (speichere(s, true, mailkontoWahl)) {
            systemMailAccountId = setupConfigService.getSystemMailAccountId();
        }
    }

    /**
     * «Speichern und einschalten» beside the passkey switch, and changing the address later. When the page is open under
     * another host or passkeys would stop working, nothing is saved before ROOT has confirmed exactly this address.
     */
    public void passkeyMitAdresse(boolean trotzdem) {
        if (verweigert()) {
            return;
        }
        try {
            PasskeyPruefung p = anmeldeWege.pruefePasskeyAdresse(passkeyEingabe);
            if ((p.andereSeite() || p.betroffen() > 0) && !(trotzdem && p.equals(passkeyRueckfrage))) {
                passkeyRueckfrage = p;
                versucht = Schalter.PASSKEY;
                return;
            }
            settingsService.setSetting(SettingsKeys.LOGIN_PASSKEY_ADRESSE, SettingsKeys.MANDAT_GLOBAL, p.origin(), "STRING",
                    "Address the passkeys of this instance are bound to");
        } catch (IllegalStateException e) {
            versucht = Schalter.PASSKEY;
            passkeyRueckfrage = null;
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
            return;
        }
        versucht = null;
        speichere(Schalter.PASSKEY, true, setupConfigService.getSystemMailAccountId());
    }

    private boolean speichere(Schalter s, boolean an, Long mailkonto) {
        if (verweigert()) {
            return false;
        }
        boolean gespeichert = false;
        try {
            anmeldeWege.pruefeSchalter(s == Schalter.PASSWORT ? an : anmeldeWege.gespeichert(Weg.PASSWORT),
                    s == Schalter.EMAIL ? an : anmeldeWege.gespeichert(Weg.EMAIL),
                    s == Schalter.OIDC ? an : anmeldeWege.gespeichert(Weg.OIDC), mailkonto);
            if (s == Schalter.PASSWORT && !an) {
                applicationContext.publishEvent(new PasswortWegAusEvent());
            }
            setupConfigService.speichereAppweit(security.getMandat(), config -> {
                config.setSystemMailAccountId(mailkonto);
                switch (s) {
                    case PASSWORT -> config.setPasswordManagementEnabled(an);
                    case EMAIL -> config.setEmailLoginEnabled(an);
                    case OIDC -> config.setOidcLoginEnabled(an);
                    case PASSKEY -> config.setPasskeyLoginEnabled(an);
                    case REGISTRIERUNG -> config.setSelfRegistrationEnabled(an);
                    case RESET -> config.setPasswordResetLinkEnabled(an);
                }
            });
            gespeichert = true;
            versucht = null;
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, an ? "Eingeschaltet, gilt ab sofort." : "Ausgeschaltet, gilt ab sofort.");
        } catch (IllegalStateException e) {
            // Karte 3388: refused; the switches show what counts
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
        } catch (Exception e) {
            log.error("Error saving switch {}", s, e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
        ladeWege();
        return gespeichert;
    }

    /** What is missing ({@link Fehlt}), when ROOT just tried to switch it on or it is stored as on; else {@code null}. */
    public String hinweis(String name) {
        Schalter s = Schalter.valueOf(name);
        Fehlt fehlt = s == versucht || gespeichert(s) || s == Schalter.EMAIL && emailCode ? fehlt(s) : null;
        return fehlt == null ? null : fehlt.name();
    }

    /** Stored as on, but something is missing: it opens by itself as soon as that is there. */
    public boolean wartet(String name) {
        Schalter s = Schalter.valueOf(name);
        return gespeichert(s) && fehlt(s) != null;
    }

    /** The chosen account was deleted or deactivated in the mailbox. */
    public boolean isMailkontoWeg() {
        Long id = setupConfigService.getSystemMailAccountId();
        return id != null && systemMailSender != null
                && systemMailSender.listGlobalAccounts().stream().noneMatch(a -> id.equals(a.id()));
    }

    public void aenderePasskeyAdresse() {
        versucht = Schalter.PASSKEY;
    }

    /** The way works and ROOT wants another address. */
    public boolean isPasskeyAendern() {
        return versucht == Schalter.PASSKEY && passkeyLoginEnabled && !isPasskeyAdresseFest();
    }

    /** The address comes from the configuration: shown, not editable. */
    public boolean isPasskeyAdresseFest() {
        return anmeldeWege != null && anmeldeWege.passkeyAdresseFest();
    }

    /** Karte 3388 (Teil 2): the address passkeys are bound to, null when not configured (then the way stays off). */
    public String getPasskeyAdresse() {
        return anmeldeWege == null ? null : anmeldeWege.passkeyAdresse();
    }

    /** Karte 3388: one menu for «Ohne Login-Seite direkt zum Anbieter»: null = off, else the provider. */
    public Long getOidcAutoRedirect() {
        return oidcAutoRedirectEnabled ? oidcAutoRedirectConfigId : null;
    }

    public void setOidcAutoRedirect(Long configId) {
        oidcAutoRedirectEnabled = configId != null;
        oidcAutoRedirectConfigId = configId;
    }

    public boolean isEmailCode() {
        return emailCode;
    }

    public boolean isNotzugang() {
        return anmeldeWege != null && anmeldeWege.notzugang();
    }

    /** The way {@code weg} (PASSWORT, EMAIL, OIDC) is the only usable one and must stay on. */
    public boolean letzterWeg(String weg) {
        return anmeldeWege != null && anmeldeWege.nutzbar().equals(java.util.EnumSet.of(AnmeldeWege.Weg.valueOf(weg)));
    }

    // === Logo methods ===

    public void handleLightLogoUpload(FileUploadEvent event) {
        handleLogoUpload(event, LIGHT);
    }

    public void handleDarkLogoUpload(FileUploadEvent event) {
        handleLogoUpload(event, DARK);
    }

    private void handleLogoUpload(FileUploadEvent event, String theme) {
        if (verweigert()) {
            return;
        }
        UploadedFile file = event.getFile();
        if (file == null || file.getContent() == null || file.getContent().length == 0) {
            addMessage(FacesMessage.SEVERITY_WARN, FacesMessages.TITEL_WARNUNG, "Keine Datei ausgewählt");
            return;
        }

        try {
            Integer width = LIGHT.equals(theme) ? lightLogoWidth : darkLogoWidth;
            Integer height = LIGHT.equals(theme) ? lightLogoHeight : darkLogoHeight;

            brandingService.saveLogo(
                    security.getMandat(), theme,
                    file.getContent(), file.getContentType(), file.getFileName(),
                    width, height
            );

            if (LIGHT.equals(theme)) {
                hasLightLogo = true;
                lightLogoPreview = datenUrl(file.getContentType(), Base64.getEncoder().encodeToString(file.getContent()));
            } else {
                hasDarkLogo = true;
                darkLogoPreview = datenUrl(file.getContentType(), Base64.getEncoder().encodeToString(file.getContent()));
            }

            refreshBrandingBean();
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG,
                    (theme.equals(LIGHT) ? "Light" : "Dark") + "-Logo hochgeladen");
        } catch (IllegalArgumentException e) {
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
        } catch (Exception e) {
            log.error("Error uploading logo", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Upload fehlgeschlagen");
        }
    }

    public void deleteLightLogo() {
        if (verweigert()) {
            return;
        }
        try {
            brandingService.deleteLogo(security.getMandat(), LIGHT);
            hasLightLogo = false;
            lightLogoPreview = null;
            lightLogoWidth = 180;
            lightLogoHeight = 40;
            refreshBrandingBean();
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Light-Logo gelöscht");
        } catch (Exception e) {
            log.error("Error deleting light logo", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Löschen fehlgeschlagen");
        }
    }

    public void deleteDarkLogo() {
        if (verweigert()) {
            return;
        }
        try {
            brandingService.deleteLogo(security.getMandat(), DARK);
            hasDarkLogo = false;
            darkLogoPreview = null;
            darkLogoWidth = 180;
            darkLogoHeight = 40;
            refreshBrandingBean();
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Dark-Logo gelöscht");
        } catch (Exception e) {
            log.error("Error deleting dark logo", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Löschen fehlgeschlagen");
        }
    }

    public void saveI18nSettings() {
        if (verweigert()) {
            return;
        }
        try {
            brandingService.saveI18nSettings(security.getMandat(), i18nEnabled, i18nIcon);
            refreshBrandingBean();
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Spracheinstellungen gespeichert");
        } catch (Exception e) {
            log.error("Error saving i18n settings", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
    }

    public void saveFooterSettings() {
        if (verweigert()) {
            return;
        }
        try {
            brandingService.saveFooterSettings(security.getMandat(),
                    footerText, showVersion, showRootVersion, showBuildTimestamp);
            refreshBrandingBean();
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Footer-Einstellungen gespeichert");
        } catch (Exception e) {
            log.error("Error saving footer settings", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
    }

    public void saveLightLogoDimensions() {
        saveDimensions(LIGHT, lightLogoWidth, lightLogoHeight);
    }

    public void saveDarkLogoDimensions() {
        saveDimensions(DARK, darkLogoWidth, darkLogoHeight);
    }

    private void saveDimensions(String theme, Integer width, Integer height) {
        if (verweigert()) {
            return;
        }
        try {
            String mandat = security.getMandat();
            brandingService.getLogo(mandat, theme).ifPresent(logo -> {
                logo.setLogoWidth(width);
                logo.setLogoHeight(height);
                brandingService.updateLogoDimensions(logo);
            });
            refreshBrandingBean();
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Dimensionen gespeichert");
        } catch (Exception e) {
            log.error("Error saving logo dimensions", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
    }

    // === Login settings ===

    public void saveLoginSettings() {
        if (verweigert()) {
            return;
        }
        try {
            if (anmeldeWege != null) {
                anmeldeWege.pruefeSchalter(anmeldeWege.gespeichert(Weg.PASSWORT), anmeldeWege.gespeichert(Weg.EMAIL),
                        anmeldeWege.gespeichert(Weg.OIDC), systemMailAccountId);
            }
            boolean bisher = setupConfigService.appweit().isRootUserEnabled();
            if (bisher != rootUserEnabled && !schalteRootUser()) {
                rootUserEnabled = bisher;
                return;
            }
            setupConfigService.speichereAppweit(security.getMandat(), config -> {
                config.setOidcAutoRedirectEnabled(oidcAutoRedirectEnabled);
                config.setOidcAutoRedirectConfigId(oidcAutoRedirectConfigId);
                config.setRootUserEnabled(rootUserEnabled);
                config.setTotpEnabled(totpEnabled);
                config.setSystemMailAccountId(systemMailAccountId);
            });
            ladeWege(); // the mail account decides about the e-mail way
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Login-Einstellungen gespeichert");
        } catch (IllegalStateException e) {
            // Karte 3388: refused; the switches show what is stored
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
            loadData();
        } catch (Exception e) {
            log.error("Error saving login settings", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
    }


    /** Karte 3243: before anything is changed, because deleting the last open ROOT account is refused. */
    private boolean schalteRootUser() {
        try {
            applicationContext.publishEvent(new RootUserToggleEvent(this, rootUserEnabled));
            return true;
        } catch (IllegalStateException e) {
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
            return false;
        }
    }

    /**
     * Card 627: a save path of its own for the session switch. Deliberately not carried along in
     * {@link #saveLoginSettings()} — recording is not a login mechanism, and a shared button
     * would tie the two areas to each other. Karte 3388: for the whole application, every row.
     */
    public void saveSessionSettings() {
        if (verweigert()) {
            return;
        }
        try {
            setupConfigService.speichereAppweit(security.getMandat(), config -> config.setSessionTrackingEnabled(sessionTrackingEnabled));
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Sitzungs-Einstellungen gespeichert");
        } catch (Exception e) {
            log.error("Error saving session settings", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
    }

    /** Karte 3435: read by the menu on every page, so it holds at once. */
    public void saveMenuSettings() {
        if (verweigert()) {
            return;
        }
        try {
            settingsService.setSetting(SettingsKeys.MENUE_ALPHABETISCH, SettingsKeys.MANDAT_GLOBAL, String.valueOf(menueAlphabetisch),
                    "BOOLEAN", "Menüs alphabetisch sortieren (Root, Einstellungen)");
            addMessage(FacesMessage.SEVERITY_INFO, FacesMessages.TITEL_ERFOLG, "Gespeichert, das Menü folgt ab der nächsten Seite.");
        } catch (Exception e) {
            log.error("Error saving menu settings", e);
            addMessage(FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, SPEICHERN_FEHLGESCHLAGEN);
        }
    }

    /** Selection options for the GLOBAL system mail accounts (value = accountId); only the "-- Auswählen --" placeholder when none exists. */
    public List<SelectItem> getSystemMailAccounts() {
        List<SelectItem> items = new ArrayList<>();
        items.add(new SelectItem(null, "-- Auswählen --"));
        if (systemMailSender != null) {
            for (SystemMailAccount a : systemMailSender.listGlobalAccounts()) {
                items.add(new SelectItem(a.id(), a.name() + " (" + a.emailAddress() + ")"));
            }
        }
        return items;
    }

    /** {@code true} when at least one GLOBAL system mail account exists (otherwise show a hint). */
    public boolean isSystemMailAccountAvailable() {
        return systemMailSender != null && !systemMailSender.listGlobalAccounts().isEmpty();
    }

    // === Helpers ===

    private String buildDataUri(BrandingLogo logo) {
        return datenUrl(logo.getContentType(), logo.getImageData());
    }

    private void refreshBrandingBean() {
        // Since the bean lives in the same module, the former reflection
        // via the ApplicationContext is no longer needed.
        try {
            brandingBean.refresh();
        } catch (RuntimeException e) {
            log.debug("Could not refresh BrandingBean: {}", e.getMessage());
        }
    }

    private void addMessage(FacesMessage.Severity severity, String summary, String detail) {
        FacesMessages.meldung(severity, summary, detail);
    }

    private static String datenUrl(String contentType, String base64) {
        return "data:" + contentType + ";base64," + base64;
    }
}
