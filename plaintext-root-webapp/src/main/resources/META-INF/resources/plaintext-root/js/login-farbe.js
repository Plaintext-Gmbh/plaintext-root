/*
 * Copyright (C) plaintext.ch, 2026.
 *
 * Anmeldeseiten (login.xhtml, login-totp.xhtml): übernimmt die in der Anwendung eingestellte Farbe
 * aus dem Cookie für Knopf und Links. Ohne Einstellung gelten die Vorgaben im CSS der Seite.
 */
// Weiss, solange der Kontrast nach WCAG 4.5:1 erreicht, sonst Schwarz (wie ThemeColorProvider.schriftAuf).
function schriftAuf(r, g, b) {
    var k = [r, g, b].map(function(c) {
        c = c / 255;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    });
    return 1.05 / (0.2126 * k[0] + 0.7152 * k[1] + 0.0722 * k[2] + 0.05) >= 4.5 ? '#ffffff' : '#000000';
}

(function () {
    function cookie(name) {
        var m = document.cookie.match('(?:^|; *)' + name + '=([^;]*)');
        return m ? decodeURIComponent(m[1]) : null;
    }
    // Farben und Rückfall der gestrichenen Varianten wie ThemeColorProvider.
    var farben = {'green': '#2E7D32', 'blue': '#2196F3', 'orange': '#FF9800'};
    var rueckfall = {
        'turquoise': 'blue', 'purple': 'blue', 'avocado': 'green', 'lime': 'green',
        'red': 'orange', 'crimson': 'orange', 'yellow': 'orange'
    };
    var name = cookie('plaintext-color');
    var hex = name === 'custom' ? cookie('plaintext-custom-color') : farben[rueckfall[name] || name];
    if (!/^#[0-9a-f]{6}$/i.test(hex || '')) {
        return;
    }
    var stil = document.documentElement.style;
    stil.setProperty('--login-farbe', hex);
    stil.setProperty('--login-farbe-dunkel', 'color-mix(in srgb, ' + hex + ' 50%, white)');
    stil.setProperty('--login-schrift', schriftAuf(parseInt(hex.slice(1, 3), 16),
        parseInt(hex.slice(3, 5), 16), parseInt(hex.slice(5, 7), 16)));
})();
