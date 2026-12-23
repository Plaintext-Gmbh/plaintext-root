/*
 * Karte 2714: gefuehrte Tour, gleich fuer alle Module (shorts, slides, ...).
 *
 * Ein Modul markiert Elemente seiner Seite mit pt:data-tour="<Text aus dem eigenen Sprach-Bundle>" und optional
 * pt:data-tour-nr="<Reihenfolge>". Ist das Element unsichtbar oder traegt es data-tour-mitte, erscheint der Schritt
 * mittig (z. B. Willkommen). Beim ersten Besuch einer Seite mit Schritten startet die Tour von selbst (gemerkt im
 * localStorage je Pfad); der Knopf «Tour» unten links startet sie wieder. Texte nur ueber textContent (kein HTML).
 *
 * Karte 2792 (Entscheid Daniel): Angemeldete merken das serverseitig je Person (meta pt-tour aus dem Template, Ablage in
 * den Benutzer-Einstellungen). Endet eine Tour (Fertig, ×, Escape), sind Touren fuer diese Person aus: Knopf sofort weg,
 * auch nach Neuladen und in anderen Browsern. Wieder einschalten: Benutzer-Einstellungen, «Touren anzeigen».
 *
 * Karte 2924: Touren rein per Konfiguration. Das Template setzt je konfiguriertem Schritt ein
 * <meta name="pt-tour-schritt" data-tour data-tour-nr data-tour-ziel="<CSS-Selektor>">; der Schritt zeigt auf das
 * erste passende Element, ohne Treffer (oder ohne Selektor) erscheint er mittig.
 */
(function () {
    'use strict';

    var TEXTE = {
        de: {tour: 'Tour', weiter: 'Weiter', zurueck: 'Zurück', fertig: 'Fertig', schliessen: 'Tour beenden', von: 'von'},
        en: {tour: 'Tour', weiter: 'Next', zurueck: 'Back', fertig: 'Done', schliessen: 'End tour', von: 'of'},
        fr: {tour: 'Visite', weiter: 'Suivant', zurueck: 'Retour', fertig: 'Terminé', schliessen: 'Terminer la visite', von: 'sur'},
        it: {tour: 'Tour', weiter: 'Avanti', zurueck: 'Indietro', fertig: 'Fatto', schliessen: 'Termina il tour', von: 'di'}
    };
    var t = TEXTE[(document.documentElement.lang || 'de').slice(0, 2)] || TEXTE.de;
    var schluessel = 'pt-tour:' + location.pathname;
    var schritte = [], nr = 0, blase = null, ziel = null;
    var server = document.querySelector('meta[name="pt-tour"]'); // fehlt ohne Anmeldung

    function ausMelden() {
        server.content = 'aus';
        document.querySelectorAll('.pt-tour-knopf').forEach(function (k) { k.remove(); });
        var csrf = document.querySelector('input[name="_csrf"]');
        var daten = new URLSearchParams({aus: 'true'});
        if (csrf) { daten.append('_csrf', csrf.value); }
        fetch('/api/preferences/tour', {method: 'POST', body: daten, credentials: 'same-origin'})
            .catch(function () { /* naechster Seitenaufruf zeigt den Knopf wieder; kein Datenverlust */ });
    }

    // Das Element, auf das ein Schritt zeigt, oder null (mittig): konfigurierter Selektor oder das Element selbst.
    function zielVon(el) {
        if (el.hasAttribute('data-tour-mitte')) { return null; }
        var sel = el.getAttribute('data-tour-ziel');
        if (el.hasAttribute('data-tour-ziel')) {
            try { el = sel ? document.querySelector(sel) : null; } catch (e) { el = null; /* ungueltiger Selektor */ }
        }
        return el && el.getClientRects().length > 0 ? el : null;
    }

    function knopf(text, aktion, klasse) {
        var b = document.createElement('button');
        b.type = 'button';
        b.className = 'pt-tour-aktion ' + (klasse || '');
        b.textContent = text;
        b.addEventListener('click', aktion);
        return b;
    }

    function ende() {
        if (ziel) { ziel.classList.remove('pt-tour-ziel'); ziel = null; }
        if (blase) { blase.remove(); blase = null; }
        document.removeEventListener('keydown', taste);
        if (server) { ausMelden(); return; }
        try { localStorage.setItem(schluessel, '1'); } catch (e) { /* privater Modus: Tour kommt wieder */ }
    }

    function taste(e) {
        if (e.key === 'Escape') { ende(); } else if (e.key === 'ArrowRight') { zeige(nr + 1); } else if (e.key === 'ArrowLeft') { zeige(nr - 1); }
    }

    function platziere(el) {
        blase.classList.toggle('pt-tour-mitte', !el);
        blase.style.top = blase.style.left = '';
        if (!el) { return; }
        var r = el.getBoundingClientRect(), h = blase.offsetHeight, w = blase.offsetWidth;
        var oben = r.bottom + 12 + h <= window.innerHeight ? r.bottom + 12 : Math.max(8, r.top - 12 - h);
        blase.style.top = Math.round(oben) + 'px';
        blase.style.left = Math.round(Math.min(Math.max(8, r.left), window.innerWidth - w - 8)) + 'px';
    }

    function zeige(i) {
        if (i < 0 || i >= schritte.length) { if (i >= schritte.length) { ende(); } return; }
        nr = i;
        if (ziel) { ziel.classList.remove('pt-tour-ziel'); }
        var el = schritte[i];
        ziel = zielVon(el);
        if (!blase) {
            blase = document.createElement('div');
            blase.className = 'pt-tour-blase';
            blase.setAttribute('role', 'dialog');
            blase.setAttribute('aria-live', 'polite');
            document.body.appendChild(blase);
            document.addEventListener('keydown', taste);
        }
        blase.replaceChildren();
        var p = document.createElement('p');
        p.textContent = el.getAttribute('data-tour');
        var fuss = document.createElement('div');
        fuss.className = 'pt-tour-fuss';
        var zaehler = document.createElement('span');
        zaehler.textContent = (i + 1) + ' ' + t.von + ' ' + schritte.length;
        fuss.appendChild(zaehler);
        if (i > 0) { fuss.appendChild(knopf(t.zurueck, function () { zeige(nr - 1); }, 'pt-tour-zweit')); }
        var vor = knopf(i === schritte.length - 1 ? t.fertig : t.weiter, function () { zeige(nr + 1); });
        fuss.appendChild(vor);
        var zu = knopf('×', ende, 'pt-tour-zu');
        zu.setAttribute('aria-label', t.schliessen);
        zu.title = t.schliessen;
        blase.append(zu, p, fuss);
        if (ziel) {
            ziel.classList.add('pt-tour-ziel');
            ziel.scrollIntoView({block: 'center', behavior: 'instant'});
        }
        platziere(ziel);
        vor.focus();
    }

    function start() {
        schritte = Array.prototype.slice.call(document.querySelectorAll('[data-tour]'))
            .filter(function (el) { return el.getAttribute('data-tour'); })
            .map(function (el, i) { return {el: el, i: i, n: parseFloat(el.getAttribute('data-tour-nr'))}; })
            .sort(function (a, b) { return (isNaN(a.n) ? 1e9 : a.n) - (isNaN(b.n) ? 1e9 : b.n) || a.i - b.i; })
            .map(function (s) { return s.el; });
        if (schritte.length) { zeige(0); }
    }

    document.addEventListener('DOMContentLoaded', function () {
        if (!document.querySelector('[data-tour]') || (server && server.content === 'aus')) { return; }
        var k = knopf(t.tour, function () { if (!blase) { start(); } }, 'pt-tour-knopf');
        k.setAttribute('aria-haspopup', 'dialog');
        document.body.appendChild(k);
        var gesehen = false;
        try { gesehen = !server && localStorage.getItem(schluessel) === '1'; } catch (e) { /* ohne Speicher: zeigen */ }
        if (gesehen) { return; }
        // Karte 3086: nie zwei Dialoge zugleich, die Farbauswahl beim ersten Anmelden geht vor.
        if (document.getElementById('pt-farbwahl')) {
            document.addEventListener('pt-farbwahl-zu', function () { setTimeout(start, 600); }, {once: true});
        } else {
            setTimeout(start, 600);
        }
    });
    window.addEventListener('resize', function () { if (blase) { platziere(ziel); } });
})();
