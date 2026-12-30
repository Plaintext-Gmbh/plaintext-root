/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Karte 3388 (Teil 2): Passkeys im Browser. Zwei Knoepfe, beide ueber data-Attribute verdrahtet, kein Inline-JS
 * (CSP ohne 'unsafe-inline'):
 *   [data-pt-passkey="anmelden"]  auf der Login-Seite: Challenge holen, navigator.credentials.get, Antwort an
 *                                 POST /login/webauthn; der Server baut die Sitzung und leitet weiter.
 *   [data-pt-passkey="erstellen"] auf der Profilseite: Optionen holen, navigator.credentials.create, Antwort mit
 *                                 dem Namen an POST /webauthn/register, dann Seite neu laden.
 * Das CSRF-Token steht am Knopf (data-pt-csrf), die Texte fuer Fehler auch (uebersetzt vom Server). Die Knoepfe
 * werden per Delegation am Dokument gefunden, weil die Profilseite sie nach einem Ajax-Update neu rendert.
 * Startet der Knopf mit data-pt-auto="true" (gemerkter Weg), laeuft die Anmeldung sofort; verlangt der Browser
 * einen Klick, bleibt der Knopf stehen.
 */
(function () {
    'use strict';

    // Die Profilseite bringt die Datei mit ihrem Dialog: nach jedem Austausch durch htmx liefe sie sonst nochmals und fragte doppelt.
    if (window.ptPasskey) { return; }
    window.ptPasskey = true;

    function b64url(buf) {
        var s = '';
        new Uint8Array(buf).forEach(function (b) { s += String.fromCharCode(b); });
        return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    }

    function bytes(s) {
        s = String(s).replace(/-/g, '+').replace(/_/g, '/');
        while (s.length % 4) { s += '='; }
        return Uint8Array.from(atob(s), function (c) { return c.charCodeAt(0); });
    }

    function post(knopf, pfad, body) {
        return fetch((knopf.getAttribute('data-pt-context') || '') + pfad, {
            method: 'POST',
            credentials: 'same-origin',
            headers: {'Content-Type': 'application/json', 'X-CSRF-TOKEN': knopf.getAttribute('data-pt-csrf') || ''},
            body: body === undefined ? undefined : JSON.stringify(body)
        });
    }

    function hinweis(knopf, text) {
        var ziel = document.getElementById(knopf.getAttribute('data-pt-hinweis') || 'passkey-hinweis');
        if (ziel) {
            ziel.textContent = text;
            ziel.hidden = !text;
        }
    }

    function antwortTeil(cred) {
        return {
            id: cred.id,
            rawId: b64url(cred.rawId),
            type: cred.type,
            authenticatorAttachment: cred.authenticatorAttachment || null,
            clientExtensionResults: cred.getClientExtensionResults ? cred.getClientExtensionResults() : {}
        };
    }

    async function anmelden(knopf) {
        var optionen = await (await post(knopf, '/webauthn/authenticate/options')).json();
        optionen.challenge = bytes(optionen.challenge);
        (optionen.allowCredentials || []).forEach(function (c) { c.id = bytes(c.id); });
        var cred = await navigator.credentials.get({publicKey: optionen});
        var r = cred.response;
        var body = antwortTeil(cred);
        body.response = {
            clientDataJSON: b64url(r.clientDataJSON),
            authenticatorData: b64url(r.authenticatorData),
            signature: b64url(r.signature),
            userHandle: r.userHandle ? b64url(r.userHandle) : null
        };
        var antwort = await post(knopf, '/login/webauthn', body);
        if (!antwort.ok) {
            throw new Error('Server ' + antwort.status);
        }
        // der Server antwortet mit der Weiterleitung des Login-Erfolgs; fetch ist ihr schon gefolgt
        window.location.href = antwort.redirected ? antwort.url : (knopf.getAttribute('data-pt-context') || '') + '/index.html';
    }

    async function erstellen(knopf) {
        var feld = document.getElementById(knopf.getAttribute('data-pt-name') || '');
        var name = feld && feld.value.trim() ? feld.value.trim() : (knopf.getAttribute('data-pt-vorgabe') || 'Passkey');
        var optionen = await (await post(knopf, '/webauthn/register/options')).json();
        optionen.challenge = bytes(optionen.challenge);
        optionen.user.id = bytes(optionen.user.id);
        (optionen.excludeCredentials || []).forEach(function (c) { c.id = bytes(c.id); });
        var cred = await navigator.credentials.create({publicKey: optionen});
        var r = cred.response;
        var credential = antwortTeil(cred);
        credential.response = {
            clientDataJSON: b64url(r.clientDataJSON),
            attestationObject: b64url(r.attestationObject),
            transports: r.getTransports ? r.getTransports() : []
        };
        var antwort = await post(knopf, '/webauthn/register', {publicKey: {credential: credential, label: name}});
        if (!antwort.ok) {
            throw new Error('Server ' + antwort.status);
        }
        window.location.reload();
    }

    async function ausfuehren(knopf) {
        if (!window.PublicKeyCredential) {
            hinweis(knopf, knopf.getAttribute('data-pt-kein-browser') || '');
            return;
        }
        knopf.disabled = true;
        hinweis(knopf, '');
        try {
            if (knopf.getAttribute('data-pt-passkey') === 'erstellen') {
                await erstellen(knopf);
            } else {
                await anmelden(knopf);
            }
        } catch (e) {
            // Abbruch, kein passender Passkey, Server 401/403: ein Satz, die Knoepfe bleiben
            hinweis(knopf, knopf.getAttribute('data-pt-fehler') || '');
            knopf.disabled = false;
        }
    }

    document.addEventListener('click', function (e) {
        var knopf = e.target.closest ? e.target.closest('[data-pt-passkey]') : null;
        if (knopf) {
            e.preventDefault();
            ausfuehren(knopf);
        }
    });

    document.addEventListener('DOMContentLoaded', function () {
        var auto = document.querySelector('[data-pt-passkey="anmelden"][data-pt-auto="true"]');
        if (auto) {
            ausfuehren(auto);
        }
    });
})();
