/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.jsf;

import ch.plaintext.arch.StabileApi;
import com.sun.faces.facelets.component.UIRepeat;
import jakarta.faces.component.UIComponent;
import jakarta.faces.component.UIData;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import org.primefaces.component.api.UITree;

/**
 * Zentraler Auslesepunkt fuer den Zeilenschluessel, den {@code pt:zeilenAktion} und
 * {@code pt:deleteButton} render-zeitfest als Request-Parameter mitschicken (Karte 3173).
 *
 * <p><b>Warum.</b> Eine Tabellen-Zeilenaktion wird beim Klick serverseitig ueber den
 * Zeilenindex gegen die aktuelle Liste aufgeloest — bei zwei Tabs und geaenderter Liste
 * trifft der Klick den falschen Eintrag, auch beim Loeschen. Der Schluessel hier kommt
 * dagegen aus dem zu Renderzeit gebackenen {@code f:param} und bleibt beim Klick stabil.</p>
 *
 * <p><b>Sicherheitsbedingung (Entscheid Daniel, 3173).</b> Die Nummer kommt aus dem Browser
 * und ist faelschbar. Die ById-Methode des Beans sucht den Eintrag deshalb nur in der Liste,
 * die der Benutzer sehen darf (Mandant, Rechte) — nie direkt per findById. Nicht gefunden:
 * nichts tun und Meldung zeigen ({@link #fehltMeldung()}).</p>
 *
 * <p>Null-sicher ausserhalb einer JSF-Anfrage (Tests, Hintergrundjobs): {@code null}.</p>
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@StabileApi("Zeilenschluessel fuer pt:zeilenAktion / pt:deleteButton")
public final class ZeilenSchluessel {

    /** Fester Parametername, den pt:zeilenAktion und pt:deleteButton mit key=... belegen. */
    public static final String PARAM = "ptZeilenSchluessel";

    private ZeilenSchluessel() {
    }

    /**
     * Der Schluessel der angeklickten Zeile als Text, {@code null} wenn der Request keinen
     * (oder einen leeren) traegt.
     */
    public static String text() {
        FacesContext faces = FacesContext.getCurrentInstance();
        if (faces == null) {
            return null;
        }
        faces.getAttributes().put(PARAM, Boolean.TRUE);
        String wert = faces.getExternalContext().getRequestParameterMap().get(PARAM);
        return wert == null || wert.isBlank() ? null : wert.strip();
    }

    /** Hat in dieser Anfrage jemand nach dem Schluessel gefragt? Wenn nicht, lief die Zeilenaktion nicht. */
    public static boolean gelesen(FacesContext faces) {
        return faces.getAttributes().containsKey(PARAM);
    }

    /**
     * Der Schluessel als {@link Long}, {@code null} wenn er fehlt oder nicht numerisch ist.
     * Fuer Zeilen, deren Schluessel eine Datenbank-Id ist.
     */
    public static Long id() {
        String wert = text();
        if (wert == null) {
            return null;
        }
        try {
            return Long.valueOf(wert);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Stimmt der mitgeschickte Schluessel mit diesem Eintrag ueberein? Null-sicher. */
    public static boolean ist(Object schluesselDesEintrags) {
        String wert = text();
        return wert != null && schluesselDesEintrags != null && wert.equals(String.valueOf(schluesselDesEintrags));
    }

    /**
     * Standard-Verhalten bei «Schluessel nicht in der sichtbaren Liste» (Sicherheitsbedingung):
     * nichts tun, eine Meldung zeigen und {@code validationFailed} setzen — Seiten, die per
     * {@code oncomplete} weiterleiten oder einen Dialog oeffnen, pruefen
     * {@code args.validationFailed} und bleiben sonst auf dem alten Eintrag stehen. Ausserhalb
     * einer JSF-Anfrage bleibt die Meldung ein No-op, der Aufrufer tut in jedem Fall nichts.
     *
     * <p>Kam der Klick aus einer Zeile (Tabelle, Baum, {@code ui:repeat}), laedt {@code update} die Liste neu.
     * Kam er aus einem Dialog oder einer Leiste, wird nichts neu gezeichnet: Dort stuende sonst der Eintrag des
     * anderen Tabs samt dessen Nummer, und der zweite Klick traefe ihn.</p>
     */
    public static void fehltMeldung() {
        FacesContext faces = FacesContext.getCurrentInstance();
        FacesMessages.warn("Eintrag nicht gefunden, die Liste hat sich geändert. Bitte neu laden.");
        if (faces != null) {
            faces.validationFailed();
            PartialViewContext teil = faces.getPartialViewContext();
            if (teil != null && teil.isPartialRequest() && !teil.isRenderAll() && ausserhalbEinerListe(faces)) {
                teil.getRenderIds().clear(); // die Meldung selbst kommt ueber p:autoUpdate
            }
        }
    }

    /** Ohne laufende Komponente ist die Zeile verschwunden (ZeileWegListener), dann soll die Liste neu laden. */
    private static boolean ausserhalbEinerListe(FacesContext faces) {
        UIComponent c = UIComponent.getCurrentComponent(faces);
        if (c == null) {
            return false;
        }
        while (c != null && !(c instanceof UIData) && !(c instanceof UITree) && !(c instanceof UIRepeat)) {
            c = c.getParent();
        }
        return c == null;
    }
}
