/* Karte 3159: Verhalten der Hülle templates/huelle/seite.html rund um htmx: Dialog, Rückfrage, Datum, Auswahl mit Suchfeld. */
(function () {
    'use strict';

    // Der Server liefert den Dialog im HTML; nur showModal() sperrt den Hintergrund und fängt den Fokus.
    function dialogeOeffnen() {
        document.querySelectorAll('dialog[data-pt-dialog]:not([open])').forEach(function (d) {
            d.showModal();
            // Ohne das stünde der Fokus auf dem ✕.
            var erstes = d.querySelector('[autofocus], input:not([type=hidden]):not([hidden]), select:not([hidden]), textarea');
            if (erstes) { erstes.focus(); }
        });
    }

    // Auswahl mit Suchfeld: das select bleibt im Formular und trägt den Wert, davor steht ein Suchfeld mit Liste.
    // shortcut: alle Einträge kommen mit der Seite, ab einigen Tausend auf eine Suche am Server umstellen
    function norm(s) { return s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim(); }
    function suchfeld(sel, i) {
        var huelle = document.createElement('span'), ein = document.createElement('input'), liste = document.createElement('ul');
        var treffer = [], aktiv = -1, basis = (sel.id || sel.name || 'pt') + '-suche' + i;
        huelle.className = 'pt-auswahl';
        ein.type = 'text';
        ein.id = basis;
        ein.autocomplete = 'off';
        ein.required = sel.required;
        sel.required = false;
        liste.id = basis + '-liste';
        liste.hidden = true;
        liste.setAttribute('role', 'listbox');
        Object.entries({role: 'combobox', 'aria-autocomplete': 'list', 'aria-expanded': 'false', 'aria-controls': liste.id})
            .forEach(function (a) { ein.setAttribute(a[0], a[1]); });
        if (sel.labels[0]) { sel.labels[0].htmlFor = ein.id; }
        if (sel.getAttribute('aria-label')) { ein.setAttribute('aria-label', sel.getAttribute('aria-label')); }
        sel.before(huelle);
        huelle.append(ein, liste, sel);
        sel.hidden = true;

        function zeigeWahl() { ein.value = sel.value ? sel.selectedOptions[0].text : ''; }
        function zu() {
            liste.hidden = true;
            ein.setAttribute('aria-expanded', 'false');
            ein.removeAttribute('aria-activedescendant');
        }
        function markiere(n) {
            aktiv = Math.max(0, Math.min(n, treffer.length - 1));
            Array.prototype.forEach.call(liste.children, function (li, k) { li.setAttribute('aria-selected', String(k === aktiv)); });
            if (liste.children[aktiv]) {
                ein.setAttribute('aria-activedescendant', liste.children[aktiv].id);
                liste.children[aktiv].scrollIntoView({block: 'nearest'});
            }
        }
        function auf(suche) {
            treffer = Array.prototype.filter.call(sel.options, function (o) { return norm(o.text).indexOf(norm(suche)) >= 0; }).slice(0, 100);
            liste.replaceChildren.apply(liste, treffer.map(function (o, k) {
                var li = document.createElement('li');
                li.id = basis + '-' + k;
                li.setAttribute('role', 'option');
                li.textContent = o.text;
                return li;
            }));
            if (!treffer.length) {
                var leer = document.createElement('li');
                leer.textContent = document.body.dataset.ptKeineTreffer;
                liste.append(leer);
            }
            liste.hidden = false;
            ein.setAttribute('aria-expanded', 'true');
            markiere(suche ? 0 : Math.max(0, treffer.indexOf(sel.selectedOptions[0])));
        }
        function waehle(o) {
            if (o) {
                sel.value = o.value;
                sel.dispatchEvent(new Event('change', {bubbles: true}));
            }
            zeigeWahl();
            zu();
        }
        ein.addEventListener('input', function () { auf(ein.value); });
        ein.addEventListener('click', function () { if (liste.hidden) { ein.select(); auf(''); } });
        ein.addEventListener('change', function (e) { e.stopPropagation(); });
        // Nicht aus der Liste gewählt: leeres Feld heisst «keine Wahl», sonst gilt wieder die bisherige.
        ein.addEventListener('blur', function () {
            waehle(!ein.value.trim() && sel.value ? sel.querySelector('option[value=""]') : null);
        });
        ein.addEventListener('keydown', function (e) {
            var offen = !liste.hidden;
            if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
                e.preventDefault();
                if (offen) { markiere(aktiv + (e.key === 'ArrowDown' ? 1 : -1)); } else { auf(''); }
            } else if (e.key === 'Enter' && offen) {
                e.preventDefault();
                waehle(treffer[aktiv]);
            } else if (e.key === 'Escape' && offen) {
                e.preventDefault(); // schliesst nur die Liste, nicht den Dialog
                waehle(null);
            }
        });
        // mousedown statt click: der Klick käme erst nach blur.
        liste.addEventListener('mousedown', function (e) {
            e.preventDefault();
            var k = Array.prototype.indexOf.call(liste.children, e.target);
            if (treffer[k]) { waehle(treffer[k]); }
        });
        zeigeWahl();
    }

    function aufbereiten() {
        document.querySelectorAll('select[data-pt-suche]:not([hidden])').forEach(suchfeld);
        dialogeOeffnen();
    }
    document.addEventListener('DOMContentLoaded', aufbereiten);
    document.addEventListener('htmx:afterSettle', aufbereiten);

    // Sichtbare Fläche für .pt-dialog: Tastatur und Browserleisten verkleinern auf dem Telefon nur den visualViewport.
    function sicht(e) {
        var v = window.visualViewport, html = document.documentElement, feld = document.activeElement;
        var hoehe = v.height * v.scale; // mal scale: Zoomen mit zwei Fingern soll den Dialog nicht verkleinern
        // Tastatur im Querformat lässt fast nichts übrig: Dialog gross lassen, der Browser schiebt das Feld ins Bild.
        if (hoehe < 200) {
            html.style.removeProperty('--pt-sicht-hoehe');
            html.style.removeProperty('--pt-sicht-oben');
            return;
        }
        html.style.setProperty('--pt-sicht-hoehe', hoehe + 'px');
        html.style.setProperty('--pt-sicht-oben', (v.scale > 1.01 ? 0 : v.offsetTop) + 'px');
        if (e && e.type === 'resize' && feld && feld.closest('.pt-dialog')) { feld.scrollIntoView({block: 'nearest'}); }
    }
    sicht();
    ['resize', 'scroll'].forEach(function (n) { window.visualViewport.addEventListener(n, sicht); });

    // Datum: Text TT.MM.JJJJ, der Kalender des Browsers füllt ihn.
    document.addEventListener('click', function (e) {
        var knopf = e.target.closest('[data-pt-kalender]');
        if (!knopf) { return; }
        var text = knopf.parentNode.querySelector('input[type=text]'), kalender = knopf.parentNode.querySelector('input[type=date]');
        var t = /^(\d{1,2})\.(\d{1,2})\.(\d{4})$/.exec(text.value.trim());
        kalender.value = t ? t[3] + '-' + t[2].padStart(2, '0') + '-' + t[1].padStart(2, '0') : '';
        kalender.onchange = function () {
            text.value = kalender.value.split('-').reverse().join('.');
            text.dispatchEvent(new Event('change', {bubbles: true}));
        };
        kalender.showPicker();
    });

    // Einstellungen: config.js bringt die Funktionen, in config.xhtml ruft sie onchange auf.
    document.addEventListener('change', function (e) {
        var f = {menuMode: window.changeMenuMode, darkMode: window.changeDarkMode, inputStyle: window.changeInputStyle}[e.target.name];
        if (f && e.target.closest('#config-form')) { window.handleChange(e.target.name, e.target.value, f); }
    });

    // Neuer Mandant: ohne Parameter neu laden, eine Id in der Adresse gehört noch dem alten.
    document.addEventListener('htmx:afterRequest', function (e) {
        if (e.detail.elt.name === 'mandat' && e.detail.successful) { window.location.assign(window.location.pathname); }
    });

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
        // Link auf eine andere Seite: ganz laden, sonst blieben Menümarkierung und Tour der alten stehen.
        var a = e.detail.elt;
        if (a.tagName === 'A' && e.detail.verb === 'get' && a.pathname !== window.location.pathname) {
            e.preventDefault();
            window.location.assign(a.href);
            return;
        }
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
        var x = e.detail.xhr, id = e.detail.target.id;
        if (x.status < 400 && (id === 'inhalt' || id === 'pt-glocke') && x.responseText.indexOf('id="' + id + '"') < 0) {
            e.detail.shouldSwap = false;
            if (id === 'inhalt') { window.location.assign(x.responseURL); }
        }
    });

    function fehler(text) {
        var f = document.getElementById('pt-fehler');
        f.textContent = text;
        f.showPopover();
        setTimeout(function () { f.hidePopover(); }, 8000);
    }
    document.addEventListener('htmx:responseError', function (e) {
        fehler(document.body.dataset.ptFehler + ' (' + e.detail.xhr.status + ')');
    });
    document.addEventListener('htmx:sendError', function () { fehler(document.body.dataset.ptOffline); });
})();
