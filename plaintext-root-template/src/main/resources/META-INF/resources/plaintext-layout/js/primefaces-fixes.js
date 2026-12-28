/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Globale PrimeFaces-Korrekturen, die auf JEDER Seite JEDER Anwendung gebraucht werden.
 *
 * WARUM ALS EIGENE DATEI (Welle 4, CSP ohne 'unsafe-inline'):
 * Der Code stand als Inline-<script> im <h:head> von includes/template.xhtml. Solange auch nur
 * ein Inline-Block existiert, muss die Content-Security-Policy script-src 'unsafe-inline'
 * fuehren — und damit laeuft auch jedes eingeschleuste <script>. Die CSP ist dann kein
 * XSS-Schutz, sondern Dekoration. Muster im Bestand: plaintext-layout/js/config.js.
 */

// Globaler Fix (alle Apps): Datum-only p:datePicker schliesst nach Auswahl automatisch.
// PrimeFaces 15 schliesst den Popup-Picker nur, wenn focusOnSelect=true ist — Default ist
// false (datepicker.js), daher blieb der Chooser offen. Die eingebaute Auto-Close-Bedingung
// schliesst Zeit-Picker (showTime), Range/Multiple- und Inline-Picker bereits selbst aus;
// focusOnSelect=true ist damit fuer ALLE Picker sicher und laesst nur Datum-only-Single-
// Popups zusaetzlich automatisch schliessen. Zentral, damit jede App per root-Release profitiert.
(function() {
    function patchDatePicker(DP) {
        if (!DP || !DP.prototype || DP.prototype.__ptAutoClose) return;
        DP.prototype.__ptAutoClose = true;
        var origInit = DP.prototype.init;
        DP.prototype.init = function(cfg) {
            if (cfg) { cfg.focusOnSelect = true; }
            origInit.call(this, cfg);
        };
    }
    function tryPatch() {
        if (window.PrimeFaces && PrimeFaces.widget && PrimeFaces.widget.DatePicker) {
            patchDatePicker(PrimeFaces.widget.DatePicker);
            return true;
        }
        return false;
    }
    try {
        if (window.PrimeFaces && PrimeFaces.widget && !tryPatch()) {
            // Widget noch nicht geladen: beim spaeteren Definieren patchen (per Setter).
            var _dp;
            Object.defineProperty(PrimeFaces.widget, 'DatePicker', {
                configurable: true, enumerable: true,
                get: function() { return _dp; },
                set: function(v) { _dp = v; patchDatePicker(v); }
            });
        }
    } catch (e) { /* defensiv: Fallback ueber ready/pfAjaxComplete unten */ }
    if (window.$) {
        $(document).ready(tryPatch);
        $(document).on('pfAjaxComplete', tryPatch);
    }
})();

// Fix PrimeFaces dialog accessibility issue: remove focus before hiding.
//
// Der Guard auf window.$ ist beim Auslagern dazugekommen: der Block stand vorher als
// Inline-<script> im <h:head> und rief $(document).ready() ungeprueft auf. Fehlt jQuery zu
// diesem Zeitpunkt, wirft die Zeile — und ein Wurf auf oberster Ebene beendet den Lauf der
// ganzen Datei (belegt fuer config.js in Karte 938). Der erste Block oben prueft window.$
// bereits; hier fehlte die Pruefung nur.
if (window.$) {
$(document).ready(function() {
    var observer = new MutationObserver(function(mutations) {
        mutations.forEach(function(mutation) {
            if (mutation.type === 'attributes' && mutation.attributeName === 'aria-hidden') {
                var dialog = $(mutation.target);
                if (dialog.attr('aria-hidden') === 'true') {
                    var focusedElement = dialog.find(':focus');
                    if (focusedElement.length > 0) {
                        focusedElement.blur();
                    }
                }
            }
        });
    });

    function observeDialogs() {
        $('div[role="dialog"]').each(function() {
            observer.observe(this, {
                attributes: true,
                attributeFilter: ['aria-hidden']
            });
        });
    }

    observeDialogs();

    $(document).on('pfAjaxComplete', function() {
        observeDialogs();
    });
});
}

// Karte 1421 (Daniel, 04.10.2026): Die Woche beginnt in ALLEN Kalendern ALLER Apps am Montag,
// unabhaengig von der Sprache. PrimeFaces 15 holt den ersten Wochentag ueber
// PrimeFaces.getLocaleSettings(userLocale) (datepicker.js, configureLocale); locale-de.js hat
// firstDayOfWeek 1, locale-en.js aber 0 = Sonntag. Wer die App auf Englisch nutzt, sah den
// Sonntag zuerst. Statt jede Locale einzeln zu kennen, setzt dieser Umschlag den Wert fuer jede
// zurueckgegebene Einstellung. Er laeuft vor den Widgets (diese Datei steht im <h:head>).
(function() {
    try {
        if (window.PrimeFaces && typeof PrimeFaces.getLocaleSettings === 'function' && !PrimeFaces.__ptMontag) {
            PrimeFaces.__ptMontag = true;
            var original = PrimeFaces.getLocaleSettings;
            PrimeFaces.getLocaleSettings = function() {
                var einstellungen = original.apply(this, arguments);
                if (!einstellungen) {
                    return einstellungen;
                }
                // Kopie statt Aenderung: die Locale-Daten von PrimeFaces bleiben unberuehrt.
                var kopie = {};
                for (var schluessel in einstellungen) {
                    kopie[schluessel] = einstellungen[schluessel];
                }
                kopie.firstDayOfWeek = 1;
                return kopie;
            };
        }
    } catch (e) {
        // Ohne PrimeFaces (Fehlerseite) gibt es nichts zu korrigieren.
    }
})();

// Karte 3243: every confirmation opens with «No» focused, so that the Enter key does not confirm by accident.
// PrimeFaces focuses the first button, which is «Yes». Patched on the widget, so dialogs a module brings along follow too.
if (window.$) {
    $(document).ready(function() {
        var dialog = window.PrimeFaces && PrimeFaces.widget && PrimeFaces.widget.ConfirmDialog;
        if (!dialog) return;
        var original = dialog.prototype.applyFocus;
        dialog.prototype.applyFocus = function() {
            var nein = this.jq.find('.ui-confirmdialog-no:visible:enabled').first();
            if (nein.length) { nein.trigger('focus'); } else { original.call(this); }
        };
    });
}

// Karte 3377: abgewiesene Ajax-Anfragen dem Benutzer melden, statt nichts zu zeigen.
// Befund (Karte 3375): reicht ein Formular mehr als 1000 Felder, antwortet Tomcat mit HTTP 400
// — ohne Koerper, ohne PrimeFaces-XML. Der Benutzer sieht nichts, die Änderung ist verloren.
// pfAjaxError ist das jQuery-Ereignis, das PrimeFaces fuer genau diesen Fall ausloest
// (Beschreibung in config.js, Karte 430). 401 laesst der Session-Timeout-Mechanismus aus.
//
// Rate-limit 30 s: bei p:poll trifft die Ablehnung sonst alle paar Sekunden ein und ein
// Growl pro Treffer wuerde die Seite unlesbar machen. Rückfall ohne Growl ist console.error
// statt alert() — ein alert bei p:poll sperrte die Seite dauerhaft.
if (window.$) {
    var ptLetzteAbgewieseneMeldung = 0;
    $(document).on('pfAjaxError', function(event, xhr) {
        var status = xhr && xhr.status;
        if (status !== 400 && status !== 403 && status !== 500) return;
        var jetzt = Date.now();
        if (jetzt - ptLetzteAbgewieseneMeldung < 30000) return;
        ptLetzteAbgewieseneMeldung = jetzt;
        var meldung = 'Die Anfrage wurde vom Server abgewiesen (HTTP ' + status + '). '
                + 'Die letzte Änderung ist möglicherweise nicht gespeichert. '
                + 'Seite neu laden und erneut versuchen.';
        var growl = window.PrimeFaces && window.PF && PF('globalGrowl');
        if (growl && growl.renderMessage) {
            growl.renderMessage({summary: 'Anfrage abgewiesen', detail: meldung, severity: 'error'});
        } else if (window.console) {
            console.error(meldung);
        }
    });
}
