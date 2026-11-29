/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Karte 2590: Hell/Dunkel-Umschalter der öffentlichen Seiten (Registrieren, Bestätigen, Passwort setzen,
 * SelfServiceController). Merkt die Wahl im Cookie «plaintext-theme» wie login.js; nach der Anmeldung übernimmt
 * UserPreferencesBackingBean sie. Eigene Datei, weil die CSP kein Inline-Script erlaubt.
 */
(function () {
    'use strict';
    var knopf = document.getElementById('pt-modus');
    if (!knopf) {
        return;
    }
    knopf.addEventListener('click', function () {
        var html = document.documentElement;
        var dunkel = html.classList.contains('pt-dunkel')
            || (!html.classList.contains('pt-hell') && window.matchMedia('(prefers-color-scheme: dark)').matches);
        var neu = dunkel ? 'light' : 'dark';
        html.classList.toggle('pt-dunkel', neu === 'dark');
        html.classList.toggle('pt-hell', neu === 'light');
        html.setAttribute('data-theme', neu);
        document.cookie = 'plaintext-theme=' + neu + ';max-age=31536000;path=/;SameSite=Lax';
    });
}());
