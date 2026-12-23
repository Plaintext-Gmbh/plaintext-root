/*
 * Karte 3086: Farbauswahl beim ersten Anmelden (includes/farbwahl.xhtml). Die Vorschau und das Speichern kommen aus
 * config.js; «Überspringen» und Escape lassen die Farbe der Instanz. Danach meldet pt-farbwahl-zu der Tour, dass sie starten darf.
 */
(function () {
    'use strict';
    var kasten = document.getElementById('pt-farbwahl');
    if (!kasten) { return; }
    var uebernehmen = document.getElementById('pt-farbwahl-uebernehmen');

    function zu() {
        document.removeEventListener('keydown', taste);
        kasten.remove();
        document.dispatchEvent(new Event('pt-farbwahl-zu'));
    }

    function ueberspringen() {
        vorschauFarbeEntfernen();
        var csrf = document.querySelector('input[name="_csrf"]');
        fetch('/api/preferences/farbwahl-ueberspringen', {
            method: 'POST', credentials: 'same-origin', keepalive: true,
            body: new URLSearchParams(csrf ? {_csrf: csrf.value} : {})
        }).catch(function () { /* nächster Seitenaufruf fragt noch einmal; kein Datenverlust */ });
        zu();
    }

    function taste(e) {
        if (e.key === 'Escape') { ueberspringen(); }
    }

    kasten.querySelectorAll('[data-farbe]').forEach(function (m) { m.style.backgroundColor = m.dataset.farbe; });
    kasten.addEventListener('change', function (e) {
        applyColorVariables(e.target.value, currentDarkMode);
        uebernehmen.disabled = false;
    });
    uebernehmen.addEventListener('click', function () {
        changeThemeColor(kasten.querySelector('input:checked').value);
        saveAllPendingChanges();
        zu();
    });
    document.getElementById('pt-farbwahl-ueberspringen').addEventListener('click', ueberspringen);
    document.addEventListener('keydown', taste);
    document.addEventListener('DOMContentLoaded', function () { kasten.querySelector('input').focus({preventScroll: true}); });
})();
