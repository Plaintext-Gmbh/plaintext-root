/* Karte 3062 (Versuch): Verhalten der Hülle templates/huelle/seite.html rund um htmx. */
(function () {
    'use strict';

    // Der Server liefert den Dialog im HTML; nur showModal() sperrt den Hintergrund und fängt den Fokus.
    function dialogeOeffnen() {
        document.querySelectorAll('dialog[data-pt-dialog]:not([open])').forEach(function (d) { d.showModal(); });
    }
    document.addEventListener('DOMContentLoaded', dialogeOeffnen);
    document.addEventListener('htmx:afterSettle', dialogeOeffnen);

    // Esc: denselben Weg gehen wie «Abbrechen», sonst zeigt die Adresse weiter auf den Dialog.
    document.addEventListener('cancel', function (e) {
        var zu = e.target.querySelector('[data-pt-schliessen]');
        if (zu) {
            e.preventDefault();
            zu.click();
        }
    }, true);

    // hx-confirm als eigener Dialog statt window.confirm.
    document.addEventListener('htmx:confirm', function (e) {
        if (!e.detail.question) {
            return;
        }
        e.preventDefault();
        var d = document.getElementById('pt-rueckfrage');
        document.getElementById('pt-frage').textContent = e.detail.question;
        d.returnValue = '';
        d.onclose = function () {
            if (d.returnValue === 'ja') {
                e.detail.issueRequest(true);
            }
        };
        d.showModal();
    });

    // Sitzung abgelaufen, kein Zugriff oder JSF-Seite: die Antwort hat kein #inhalt, also richtig dorthin gehen.
    document.addEventListener('htmx:beforeSwap', function (e) {
        var x = e.detail.xhr;
        if (x.status < 400 && x.responseText.indexOf('id="inhalt"') < 0) {
            e.detail.shouldSwap = false;
            window.location.assign(x.responseURL);
        }
    });

    function fehler(text) {
        var f = document.getElementById('pt-fehler');
        f.textContent = text;
        f.showPopover();
        setTimeout(function () { f.hidePopover(); }, 8000);
    }
    document.addEventListener('htmx:responseError', function (e) {
        fehler('Nicht ausgeführt (Fehler ' + e.detail.xhr.status + '). Bitte die Seite neu laden.');
    });
    document.addEventListener('htmx:sendError', function () { fehler('Keine Verbindung zum Server.'); });
})();
