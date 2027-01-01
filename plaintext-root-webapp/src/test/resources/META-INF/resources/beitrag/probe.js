// Karte 3451: Skript eines Moduls zum Punkt im Benutzermenü, für TopbarJeMandatPlaywrightIT.
document.addEventListener('click', function (e) {
    var knopf = e.target.closest('[data-pt-beitrag="probe"]');
    if (!knopf) { return; }
    var d = knopf.dataset, csrf = document.querySelector('#logoutForm input[name="_csrf"]');
    document.body.dataset.probe = [d.modul || '', d.version, d.seite, csrf && csrf.value ? 'csrf' : ''].join('|');
});
