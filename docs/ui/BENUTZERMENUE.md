# An entry in the user menu

A module can add an entry to the user menu (top right) of every page, with and without JSF, and open something of its own above the
page. It needs one Spring bean and one script. Without such a bean every page stays as it is. An entry that only leads to
another page needs no code: `plaintext.oberflaeche.benutzermenue` in the configuration of the instance.

```java
@Component
@RequiredArgsConstructor
class NotizBeitrag implements BenutzermenuBeitrag {
    private final PlaintextSecurity security;

    public String id()        { return "notiz"; }
    public String text()      { return "Notiz"; }              // translations in the CSV of the module
    public String icon()      { return "pi pi-comment"; }
    public String skript()    { return "/jakarta.faces.resource/notiz.js.xhtml?ln=notiz"; }   // META-INF/resources/notiz/notiz.js
    public boolean sichtbar() { return security.ifGranted("NOTIZ"); }
}
```

```js
document.addEventListener('click', function (e) {
    var knopf = e.target.closest('[data-pt-beitrag="notiz"]');
    if (!knopf) { return; }
    var d = knopf.dataset;   // d.seite "kontakte.html", d.modul "kontakte" (or ''), d.version "1.2.3"
});
```

- **Listen on `document`** and read the values at the click: after a form that leads to another page they change.
- **Page, module, version:** the page without its parameters; module and version come from the menu entry of the page. Without one
  (such as the profile) the module is empty or missing. Pages of the application itself have its version.
- **Sending:** the CSRF token is the value of `#logoutForm input[name="_csrf"]`, header `X-CSRF-TOKEN`.
- **The entry protects nothing.** The address the script calls checks the person itself. The script can be fetched without a login.
- **`sichtbar()`** is asked once per request and only with a login. If it fails, the entry is missing, the page is not; the log
  has the reason.
- Where a tenant hides the top bar, the entry stands in the footer.
- **Picture of the screen:** the headers of root allow `getDisplayMedia` on its own pages; the browser asks the person every time.
