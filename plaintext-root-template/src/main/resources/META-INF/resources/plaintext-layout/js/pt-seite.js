/* Karte 3159: Verhalten der Hülle templates/huelle/seite.html rund um htmx: Dialog, Rückfrage, Datum, Auswahl mit Suchfeld, Kopieren. */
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
        ein.placeholder = (sel.querySelector('option[value=""]') || {text: ''}).text; // was ohne Wahl gilt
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
        ablauf();
        dialogeOeffnen();
    }
    document.addEventListener('DOMContentLoaded', aufbereiten);
    // Karte 3451: ein Formular kann auf eine andere Seite führen, die Kopfzeile bleibt dabei stehen; ihre Modulpunkte sollen die neue kennen.
    document.addEventListener('htmx:afterSettle', function () {
        var neu = document.getElementById('inhalt').dataset;
        document.querySelectorAll('[data-pt-beitrag]').forEach(function (k) {
            ['modul', 'version', 'seite'].forEach(function (n) { k.dataset[n] = neu[n] || ''; });
        });
    });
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
        // Karte 3448: verlangt ist die eigene id des Ziels und, bei jedem Teil der Seite (auch ohne id, etwa tbody), #inhalt.
        var x = e.detail.xhr, ziel = e.detail.target, ids = [ziel.id, ziel.closest('#inhalt') && 'inhalt'];
        if (x.status < 400 && ids.some(function (id) { return id && x.responseText.indexOf('id="' + id + '"') < 0; })) {
            e.detail.shouldSwap = false;
            if (ziel.id !== 'pt-glocke') { window.location.assign(x.responseURL); }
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

    // Gültigkeit in Tagen (Felder «dauer» und «tage»): das freie Feld gilt nur bei «frei», darunter steht der Tag des Ablaufs.
    function ablauf() {
        document.querySelectorAll('[data-pt-ablauf]').forEach(function (text) {
            var f = text.closest('form'), wahl = f.querySelector('[name=dauer]:checked'), tage = f.elements.tage, frei = !!wahl && wahl.value === 'frei';
            tage.closest('[data-pt-frei]').hidden = !frei;
            tage.disabled = !frei; // sonst hielte ein verstecktes, ungültiges Feld das Formular auf
            var t = new Date();
            t.setDate(t.getDate() + Number(frei ? tage.value : wahl && wahl.value));
            text.hidden = !wahl || (frei && !(tage.value && tage.checkValidity()));
            text.textContent = text.dataset.ptAblauf.replace('%1',
                [t.getDate(), t.getMonth() + 1].map(function (n) { return String(n).padStart(2, '0'); }).join('.') + '.' + t.getFullYear());
        });
    }
    document.addEventListener('input', function (e) {
        ablauf();
        // Suche in einer Liste von Kästchen; gewählte bleiben sichtbar.
        if (e.target.matches('[data-pt-filter]')) {
            e.target.parentNode.querySelectorAll('.pt-haken').forEach(function (l) {
                l.hidden = norm(l.textContent).indexOf(norm(e.target.value)) < 0 && !l.querySelector(':checked');
            });
        }
    });
    document.addEventListener('keydown', function (e) {
        if (e.key === 'Enter' && e.target.matches('[data-pt-filter]')) { e.preventDefault(); }
    });

    // Kopieren: data-pt-kopie nennt die id des Elements mit dem Text. Ohne https fehlt navigator.clipboard, dann der alte Weg.
    document.addEventListener('click', function (e) {
        var knopf = e.target.closest('[data-pt-kopie]');
        if (!knopf) { return; }
        var quelle = document.getElementById(knopf.dataset.ptKopie);
        function fertig() { knopf.querySelector('span').textContent = knopf.dataset.ptKopiert; }
        function markiert() {
            window.getSelection().removeAllRanges();
            if (quelle.select) { quelle.select(); } else { window.getSelection().selectAllChildren(quelle); }
            if (document.execCommand('copy')) { fertig(); }
        }
        if (navigator.clipboard) {
            navigator.clipboard.writeText(quelle.value || quelle.textContent).then(fertig, markiert);
        } else { markiert(); }
    });

    // Passwortfeld: Auge und Stärke. shortcut: Länge und Zeichenarten, kein Wörterbuch; nur Anzeige, der Server lehnt danach nichts ab.
    document.addEventListener('click', function (e) {
        var knopf = e.target.closest('[data-pt-auge]');
        if (!knopf) { return; }
        var feld = document.getElementById(knopf.dataset.ptAuge), zeigen = feld.type === 'password';
        feld.type = zeigen ? 'text' : 'password';
        knopf.setAttribute('aria-pressed', zeigen);
    });
    document.addEventListener('input', function (e) {
        var anzeige = e.target.id && document.querySelector('[data-pt-staerke="' + CSS.escape(e.target.id) + '"]');
        if (!anzeige) { return; }
        var w = e.target.value, punkte = w.length * 5 + [/[a-z]/, /[A-Z]/, /\d/, /[^A-Za-z0-9]/].filter(function (r) { return r.test(w); }).length * 8;
        var stufe = punkte < 60 ? 1 : punkte < 90 ? 2 : 3;
        anzeige.hidden = !w;
        anzeige.style.setProperty('--pt-stufe', stufe);
        anzeige.querySelector('small').textContent = anzeige.dataset.ptStufen.split(';')[stufe - 1];
    });

    // Dateifeld mit data-pt-max-mb: eine zu grosse Datei gar nicht erst senden; der Server bräche die Verbindung ohne Meldung ab.
    document.addEventListener('change', function (e) {
        if (!e.target.matches('input[type="file"][data-pt-max-mb]')) { return; }
        var datei = e.target.files[0];
        e.target.setCustomValidity(datei && datei.size > e.target.dataset.ptMaxMb * 1024 * 1024 ? e.target.dataset.ptZuGross : '');
        e.target.reportValidity();
    });
})();
