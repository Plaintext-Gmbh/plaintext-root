/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Service Worker des Mobil-Frameworks (Karte 2636), Bereich /watch/m/.
 * Im Cache liegen nur watch.css, mobil.js und die Offline-Seite, nie eine Seite mit
 * Benutzerdaten: Ein widerrufener Handy-Link oder ein geteiltes Geraet darf nichts mehr zeigen.
 * Aktionen (POST) gehen nie durch den Cache und werden offline nicht gepuffert.
 */
'use strict';

var CACHE = 'mobil-1';
var OFFLINE = './offline';

// Nur echte Antworten: eine Umleitung (Anmeldung, Seitenwaechter) darf nie in den Cache.
function echt(a) {
    return a.ok && !a.redirected;
}

self.addEventListener('install', function (e) {
    e.waitUntil(caches.open(CACHE).then(function (c) {
        return Promise.all([OFFLINE, './watch.css'].map(function (u) {
            return fetch(u).then(function (a) {
                if (!echt(a)) { throw new Error(u); }
                return c.put(u, a);
            });
        }));
    }).then(function () {
        return self.skipWaiting();
    }));
});

self.addEventListener('activate', function (e) {
    e.waitUntil(self.clients.claim());
});

self.addEventListener('fetch', function (e) {
    var r = e.request;
    if (r.method !== 'GET') { return; }
    if (r.mode === 'navigate') {
        // Immer das Netz; der Cache nur, wenn es keines gibt.
        e.respondWith(fetch(r).catch(function () { return caches.match(OFFLINE); }));
        return;
    }
    if (r.url.indexOf('/watch/m/_/') < 0) { return; }
    // Dateien mit Inhaltsmarke (?v=) aendern sich nie: zuerst aus dem Cache.
    // ponytail: alte Marken bleiben im Cache liegen (wenige KB je Release); aufraeumen erst, wenn es zaehlt.
    e.respondWith(caches.match(r).then(function (h) {
        return h || fetch(r).then(function (a) {
            if (echt(a) && r.url.indexOf('v=') > 0) {
                var k = a.clone();
                caches.open(CACHE).then(function (c) { c.put(r, k); });
            }
            return a;
        });
    }));
});
