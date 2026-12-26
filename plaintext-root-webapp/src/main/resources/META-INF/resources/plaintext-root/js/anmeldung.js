/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Karte 3156: Anmeldung per E-Mail. Ohne JavaScript funktionieren alle Formulare, hier kommt nur Bequemlichkeit dazu:
 * sechs Ziffern senden den Code ab, der Link aus der E-Mail meldet im selben Browser direkt an, und «Nochmals senden» wartet 30 Sekunden.
 */
(function () {
    'use strict';
    var code = document.getElementById('code');
    if (code) {
        var gesendet = false;
        var pruefen = function () {
            if (!gesendet && code.value.replace(/\D/g, '').length === 6) {
                gesendet = true; // Autofill feuert mehrfach, jeder Aufruf zählte als Versuch
                code.form.requestSubmit();
            }
        };
        code.addEventListener('input', pruefen);
        code.addEventListener('change', pruefen); // manches Autofill meldet nur das
    }
    var knopf = document.getElementById('nochmals');
    if (knopf) {
        var text = knopf.textContent, sekunden = 30;
        var zeigen = function () {
            knopf.disabled = sekunden > 0;
            knopf.textContent = sekunden > 0 ? knopf.dataset.warten + ' ' + sekunden : text;
        };
        zeigen();
        var uhr = setInterval(function () {
            sekunden--;
            zeigen();
            if (sekunden <= 0) { clearInterval(uhr); }
        }, 1000);
    }
    // Doppelklick: der zweite Aufruf träfe auf einen schon eingelösten Code
    document.addEventListener('submit', function (e) {
        if (e.target.dataset.unterwegs) { e.preventDefault(); return; }
        e.target.dataset.unterwegs = '1';
    });
    window.addEventListener('pageshow', function (e) {
        if (e.persisted) { document.querySelectorAll('form').forEach(function (f) { delete f.dataset.unterwegs; }); }
    });
    var sofort = document.querySelector('form[data-sofort]');
    if (sofort) { sofort.requestSubmit(); }
}());
