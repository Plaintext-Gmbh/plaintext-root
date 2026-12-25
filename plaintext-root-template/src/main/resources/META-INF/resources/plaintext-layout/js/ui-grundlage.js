/*
 * Karte 1548 — UI 2: das bisschen Verhalten der Muster aus layout.css.
 *
 * pt:filter: der Knopf «Filter» (nur mobil sichtbar) klappt die Filter seiner .pt-filter auf und
 * zu. Angebunden ueber das data-Attribut und EINEN Listener am document statt onclick am Knopf:
 * kein Inline-JavaScript (PlaintextInlineJsVertragTest), und der Listener gilt auch fuer Knoepfe,
 * die eine Ajax-Antwort spaeter einsetzt.
 */
(function () {
    'use strict';

    document.addEventListener('click', function (e) {
        var knopf = e.target.closest ? e.target.closest('[data-pt-filter-umschalten]') : null;
        if (!knopf) {
            return;
        }
        e.preventDefault();
        var filter = knopf.closest('.pt-filter');
        if (!filter) {
            return;
        }
        var offen = filter.classList.toggle('pt-filter-offen');
        knopf.setAttribute('aria-expanded', offen ? 'true' : 'false');
    });
})();

/*
 * Karte 3208: Einfuegen in ein Zahlenfeld mit Dezimalpunkt. AutoNumeric kennt das Komma nur beim Tippen und machte aus
 * «1250,50» 125050 und aus «1.250,50» 1.25. Der letzte Trenner gilt darum als Dezimalzeichen, ausser er kommt mehrmals
 * vor (1.250.000) oder das Feld ist ganzzahlig und er trennt Dreiergruppen (1.250).
 */
(function () {
    'use strict';

    function lies(text, ganzzahlig) {
        // «Fr. 1250.-»: der Punkt der Abkuerzung und der Strich am Ende gehoeren nicht zur Zahl.
        var zahl = text.replace(/[a-z]+\.?/gi, '').replace(/[^\d.,-]/g, '').replace(/(.)-+/g, '$1');
        var teile = zahl.split(zahl.lastIndexOf(',') > zahl.lastIndexOf('.') ? ',' : '.');
        if (teile.length !== 2 || (ganzzahlig && /^-?\d{1,3}([.,]\d{3})+$/.test(zahl))) {
            return zahl.replace(/[.,]/g, '');
        }
        return teile[0].replace(/[.,]/g, '') + '.' + teile[1];
    }

    document.addEventListener('paste', function (e) {
        var feld = window.AutoNumeric && e.clipboardData && e.target.closest && e.target.closest('.ui-inputnumber')
            ? AutoNumeric.getAutoNumericElement(e.target) : null;
        if (!feld || feld.getSettings().decimalCharacter !== '.') {
            return;
        }
        var text = e.clipboardData.getData('text/plain');
        var zahl = lies(text, Number(feld.getSettings().decimalPlaces) === 0);
        if (zahl === text || !/\d/.test(zahl)) {
            return;
        }
        e.preventDefault();
        e.stopImmediatePropagation();
        var daten = new DataTransfer();
        daten.setData('text/plain', zahl);
        e.target.dispatchEvent(new ClipboardEvent('paste', {clipboardData: daten, bubbles: true, cancelable: true}));
    }, true);
})();
