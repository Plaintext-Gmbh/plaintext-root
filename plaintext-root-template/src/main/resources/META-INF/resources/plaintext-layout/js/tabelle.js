/* Karte 3446: einstellbare Tabelle (templates/huelle/tabelle.html). Ziehen, Tasten und Filter füllen nur die Formulare der Vorlage und
   schicken sie ab, gerechnet und gespeichert wird auf dem Server. Alles delegiert, die Seite wird nach jeder Änderung ausgetauscht. */
(function () {
    'use strict';
    var warten = null, breite = null, gezogen = null;

    function tabelle(e) { return e.target.closest ? e.target.closest('[data-pt-ts]') : null; }
    function einstellen(t) { return t.querySelector('[data-pt-ts-einstellen]'); }
    // Welche Griffe im Tabellenkopf wirken: beide, solange der Bereich offen ist.
    function griffe(t) { return t.querySelector('.pt-ts-panel').open; }
    function anwenden() {
        document.querySelectorAll('[data-pt-ts]').forEach(function (t) {
            // Am Telefon fällt eine leere Angabe samt Titel weg. «:empty» sieht den Leerraum aus den Vorlagen als Inhalt.
            t.querySelectorAll('tbody td[data-titel]').forEach(function (td) {
                td.classList.toggle('pt-ts-leer', !td.textContent.trim() && !td.querySelector('button, input, select, a, i, img'));
            });
            t.querySelectorAll('thead th').forEach(function (th) {
                th.draggable = griffe(t) && !!zeile(t, th.dataset.spalte).querySelector('[name=reihe]');
            });
        });
    }
    function zeile(t, spalte) {
        return Array.prototype.find.call(t.querySelectorAll('.pt-ts-liste > li'), function (li) { return li.dataset.spalte === spalte; });
    }
    document.addEventListener('DOMContentLoaded', anwenden);
    document.addEventListener('htmx:afterSettle', anwenden);
    document.addEventListener('toggle', function (e) {
        if (e.target.matches('.pt-ts-panel')) { anwenden(); }
        if (e.target.matches('.pt-ts-popover')) { filterliste(e); }
    }, true);

    document.addEventListener('submit', function (e) {
        var t = tabelle(e);
        if (t && e.target.elements.offen) { e.target.elements.offen.value = griffe(t); }
        if (e.target.matches('[data-pt-ts-filter]')) { clearTimeout(warten); warten = null; }
    }, true);
    document.addEventListener('change', function (e) {
        var f = e.target.form;
        if (f && f.matches('[data-pt-sofort]')) { f.requestSubmit(); }
    });

    // Mehrere Spalten sortieren: Klick oder Eingabetaste mit Ctrl, Cmd oder Shift.
    document.addEventListener('click', function (e) {
        var knopf = e.target.closest('.pt-ts-sort');
        if (knopf) { knopf.form.elements.dazu.value = e.ctrlKey || e.metaKey || e.shiftKey; }
    }, true);

    // Textfilter: kurz warten. Wer beim Eintreffen einer Antwort schon weitertippt, verliert nichts: diese Antwort fällt weg.
    document.addEventListener('input', function (e) {
        if (!e.target.matches('[data-pt-ts-text]')) { return; }
        var f = e.target.form;
        clearTimeout(warten);
        warten = setTimeout(function () { f.requestSubmit(); }, 350);
    });
    document.addEventListener('htmx:beforeSwap', function (e) {
        if (warten && e.detail.target.id === 'inhalt') { e.detail.shouldSwap = false; }
    });

    // Auswahlfilter: unter dem Knopf öffnen, beim Schliessen anwenden, falls sich etwas geändert hat.
    function stand(p) { return Array.prototype.map.call(p.querySelectorAll(':checked'), function (k) { return k.value; }).join('\n'); }
    function filterliste(e) {
        var p = e.target;
        if (e.newState === 'open') {
            var r = document.getElementById(p.id + '-knopf').getBoundingClientRect();
            p.style.left = Math.max(8, Math.min(r.left, window.innerWidth - p.offsetWidth - 8)) + 'px';
            p.style.top = Math.max(8, Math.min(r.bottom, window.innerHeight - p.offsetHeight - 8)) + 'px';
            p.dataset.vorher = stand(p);
            p.querySelector('input').focus();
        } else if (p.isConnected && p.dataset.vorher !== stand(p)) {
            tabelle(e).querySelector('[data-pt-ts-filter]').requestSubmit();
        }
    }

    // Reihenfolge: Pfeile im Bereich, Ziehen im Tabellenkopf. Beides ordnet die Liste um.
    document.addEventListener('click', function (e) {
        var knopf = e.target.closest('[data-pt-schritt]');
        if (!knopf) { return; }
        var li = knopf.closest('li'), vor = knopf.dataset.ptSchritt === '-1', nachbar = vor ? li.previousElementSibling : li.nextElementSibling;
        if (!nachbar) { return; }
        if (vor) { nachbar.before(li); } else { nachbar.after(li); }
        knopf.focus(); // das Umhängen nimmt ihm den Fokus
        knopf.closest('form').requestSubmit();
    });
    document.addEventListener('dragstart', function (e) {
        var th = e.target.closest && e.target.closest('[data-pt-ts] th[draggable=true]');
        if (!th) { return; }
        if (breite) { e.preventDefault(); return; }
        gezogen = th;
        e.dataTransfer.effectAllowed = 'move';
        e.dataTransfer.setData('text/plain', th.dataset.spalte);
    });
    function ziel(e) {
        var th = gezogen && e.target.closest && e.target.closest('th[draggable=true]');
        return th && th !== gezogen && th.parentNode === gezogen.parentNode ? th : null;
    }
    document.addEventListener('dragover', function (e) { if (ziel(e)) { e.preventDefault(); } });
    document.addEventListener('drop', function (e) {
        var th = ziel(e);
        if (!th) { return; }
        e.preventDefault();
        var t = tabelle(e), was = zeile(t, gezogen.dataset.spalte), wo = zeile(t, th.dataset.spalte);
        if (gezogen.compareDocumentPosition(th) & Node.DOCUMENT_POSITION_FOLLOWING) { wo.after(was); } else { wo.before(was); }
        gezogen = null;
        einstellen(t).requestSubmit();
    });
    document.addEventListener('dragend', function () { gezogen = null; });

    // Breite ziehen: die Spalte folgt dem Zeiger, das Feld im Bereich trägt den Wert.
    document.addEventListener('pointerdown', function (e) {
        var griff = e.target.closest('[data-pt-ts-griff]');
        if (!griff) { return; }
        e.preventDefault();
        var t = tabelle(e), th = griff.closest('th'), feld = zeile(t, th.dataset.spalte).querySelector('input[type=number]');
        breite = {t: t, x: e.clientX, feld: feld, von: Number(feld.value), spalte: t.querySelectorAll('col')[th.cellIndex], sicht: th.offsetWidth, summe: parseInt(t.querySelector('table').style.getPropertyValue('--pt-ts-breite'), 10)};
        griff.setPointerCapture(e.pointerId);
    });
    document.addEventListener('pointermove', function (e) {
        if (!breite) { return; }
        var neu = Math.max(44, Math.min(2000, Math.round(breite.von + e.clientX - breite.x))), mehr = neu - breite.von;
        breite.feld.value = neu;
        breite.spalte.style.width = breite.sicht + mehr + 'px';
        if (breite.summe) { breite.t.querySelector('table').style.setProperty('--pt-ts-breite', breite.summe + mehr + 'px'); }
    });
    ['pointerup', 'pointercancel'].forEach(function (n) {
        document.addEventListener(n, function (e) {
            var b = breite, liste = e.target.closest && e.target.closest('.pt-ts-liste');
            breite = null;
            if (b && Number(b.feld.value) !== b.von) { einstellen(b.t).requestSubmit(); }
            // Höhe der Liste: der Browser schreibt sie beim Ziehen an das Element.
            if (liste && liste.style.height && liste.style.height !== liste.dataset.hoehe) {
                var f = liste.closest('form');
                f.elements.hoehe.value = Math.round(liste.offsetHeight);
                liste.dataset.hoehe = liste.style.height;
                f.requestSubmit();
            }
        });
    });
    // Ausgangswert merken, damit ein Klick in die Liste nichts speichert.
    document.addEventListener('pointerdown', function (e) {
        var liste = e.target.closest('.pt-ts-liste');
        if (liste) { liste.dataset.hoehe = liste.style.height; }
    }, true);
})();
