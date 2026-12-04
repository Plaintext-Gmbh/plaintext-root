/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Mobil-Framework (Karten 1355/1387/2635/2636), WATCH-UI-GUIDE.md Abschnitt 7. CSP: ohne eval.
 */
(function () {
    'use strict';

    var SCHWELLE_MS = 550;   // wie watch.js

    // Karte 2636: Offline-Seite (sw.js), Bereich /watch/m/
    var sw = document.currentScript;
    if (sw && navigator.serviceWorker) {
        sw = sw.src.replace(/mobil\.js.*/, '');
        navigator.serviceWorker.register(sw + 'sw.js', {scope: sw + '../'}).catch(function () {});
    }

    function el(id) {
        return document.getElementById(id);
    }

    function melde(text, fehler) {
        var m = el('m-meldung');
        if (!m) { return; }
        m.textContent = text || '';
        m.hidden = !text;
        m.classList.toggle('w-card-warn', !!fehler);
    }

    // Laufende Zeit (data-laeuft), unabhaengig von der Uhr des Telefons.
    function ticke() {
        var l = document.querySelectorAll('[data-laeuft]');
        for (var i = 0; i < l.length; i++) {
            var e = l[i];
            e.t0 = e.t0 || Date.now();
            var s = Number(e.getAttribute('data-laeuft')) + Math.floor((Date.now() - e.t0) / 1000);
            var m = Math.floor(s / 60);
            var t = Math.floor(m / 60) + ':' + ('0' + (m % 60)).slice(-2);
            if (e.textContent !== t) { e.textContent = t; }
        }
    }
    window.setInterval(ticke, 15000);
    document.addEventListener('visibilitychange', ticke);

    // Karte 2635: Wirkung vor der Antwort zeigen; liefert die Statuszeile ('' = nichts).
    function sofort(form, knopf) {
        var zeile = form.closest('.w-entry');
        if (zeile && form.closest('.w-confirm')) {
            zeile.hidden = true;
            return 'Wird gelöscht …';
        }
        if (!knopf) { return ''; }
        if (knopf.classList.contains('w-chip')) { knopf.classList.add('w-chip-an'); }
        return (knopf.querySelector('.w-aktion-wort') || knopf).textContent.trim() + ' …';
    }

    function sende(form, knopf) {
        if (form.getAttribute('aria-busy') === 'true') { return; }   // Doppeltipp
        var daten = new URLSearchParams(new FormData(form));
        if (knopf && knopf.name) { daten.append(knopf.name, knopf.value); }
        var ziel = (knopf && knopf.getAttribute('formaction')) || form.getAttribute('action');
        var inhalt = el('m-inhalt');
        var vorher = inhalt.innerHTML;
        var text = sofort(form, knopf);
        if (text) { melde(text, false); }
        form.setAttribute('aria-busy', 'true');
        fetch(ziel, {method: 'POST', body: daten, headers: {'Accept': 'application/json'}}).then(function (r) {
            if (!r.ok || (r.headers.get('content-type') || '').indexOf('json') < 0) {
                // Sitzung ab, Link widerrufen, CSRF
                window.location.reload();
                return null;
            }
            return r.json();
        }).then(function (a) {
            if (!a) { return; }
            inhalt.innerHTML = a.inhalt;   // Stand des Servers gilt
            melde(a.meldung, !a.ok);
            ticke();
        }).catch(function () {
            // nie selbst wiederholen (Doppelbuchung)
            if (text) { inhalt.innerHTML = vorher; }
            melde('Keine Verbindung. Nochmals tippen.', true);
        }).then(function () {
            form.removeAttribute('aria-busy');
        });
    }

    function mobil(form) {
        return form && form.hasAttribute && form.hasAttribute('data-mobil') && window.fetch;
    }

    document.addEventListener('submit', function (e) {
        if (mobil(e.target)) {
            e.preventDefault();
            sende(e.target, e.submitter);
        }
    });

    document.addEventListener('change', function (e) {
        var form = e.target.form;
        if (mobil(form) && form.hasAttribute('data-mobil-auto')) {
            sende(form, null);
        }
    });

    // Rueckfrage beim Loeschen
    document.addEventListener('click', function (e) {
        var t = e.target.closest ? e.target.closest('[data-frage],[data-zu]') : null;
        var frage = t ? el(t.getAttribute('data-frage') || t.getAttribute('data-zu')) : null;
        if (!frage) { return; }
        e.preventDefault();
        frage.hidden = t.hasAttribute('data-zu') ? true : !frage.hidden;
    });

    // Langer Druck: Uebersicht
    var uhr, lang = false;

    function abbrechen() {
        uhr = window.clearTimeout(uhr);
    }

    document.addEventListener('pointerdown', function (e) {
        var k = e.target.closest ? e.target.closest('[data-lang-ziel]') : null;
        lang = false;
        abbrechen();
        if (!k) { return; }
        uhr = window.setTimeout(function () {
            uhr = null;
            lang = true;
            if (navigator.vibrate) { navigator.vibrate(15); }
            window.location.assign(k.getAttribute('data-lang-ziel'));
        }, SCHWELLE_MS);
    });
    ['pointerup', 'pointercancel'].forEach(function (n) {
        document.addEventListener(n, abbrechen);
    });
    document.addEventListener('click', function (e) {
        if (lang && e.target.closest && e.target.closest('[data-lang-ziel]')) {
            lang = false;
            e.preventDefault();
        }
    }, true);
}());
