# Deep links

A deep link opens one record from outside the application, typically from a mail. It selects the right tenant and the right record
instead of a list page.

```
https://<host>/deeplink?type=<target>&mandat=<tenant>&id=<record>
```

## Registering a target

A bean of type `DeepLinkTarget` is the whole integration. Tenant switch, detour over the sign-in and access checks come with it.

```java
@Component
@RequiredArgsConstructor
public class AuszahlungDeepLinkTarget implements DeepLinkTarget {

    private final AuszahlungRepository repository;

    @Override public String getType()  { return "auszahlung"; }
    @Override public String getView()  { return "auszahlungen.html"; }
    @Override public String getLabel() { return "Auszahlung"; }

    @Override
    public boolean isAccessible(String mandat, String id) {
        return repository.findById(Long.valueOf(id))
                .filter(a -> mandat.equalsIgnoreCase(a.getMandat()))
                .isPresent();
    }
}
```

An invalid or duplicate `type` and a missing or absolute `view` stop the start.

## Building a link

```java
String link = deepLinkService.buildAbsoluteLink(
        "auszahlung", auszahlung.getMandat(), String.valueOf(auszahlung.getId()));
```

Do not assemble the URL by hand. The absolute link uses `plaintext.baseurl`; `buildRelativeLink` is for links inside the application.

## Reading it on the target page

The page is opened with `?id=<record>` (another name: `getParamName()`):

```xml
<f:metadata>
    <f:viewParam name="id" value="#{auszahlungBean.deepLinkId}"/>
    <f:event type="preRenderView" listener="#{auszahlungBean.oeffneDeepLink}"/>
</f:metadata>
```

The page still loads the record **with the tenant**: the check of the link is a gate in front of the page, not a replacement for its own
filter. In a list with pages it jumps to the page with the record.

## Security model

A deep link carries **no authorisation**: no token, no signature, nothing stored. It is an address, and every call is checked from scratch
against the signed-in user, in this order. Each check fails closed.

| # | Check | Rejected when |
|---|-------|---------------|
| 1 | Authentication | anonymous → login, the target is remembered on the server only |
| 2 | Parameter shape | anything outside `[A-Za-z0-9_-]` |
| 3 | Registered type | no module owns this `type` |
| 4 | Tenant access | tenant not in `PlaintextSecurity#getAllowedMandate()` |
| 5 | Record access | `DeepLinkTarget#isAccessible` returns false or throws |

- **No cross-tenant view.** The tenant is only switched to one the user could select anyway, and switched back if check 5 fails.
- **Guessing ids does not help.** Check 5 runs on the server and does not depend on what the menu shows.
- **No open redirect.** The page comes from the registry, never from the URL. For the detour over the sign-in only the three checked
  values are kept, once, and the whole chain runs again afterwards.
- **Rejections look the same.** Every failure ends on `access-denied.html` without a reason, so nobody can probe which records exist. The
  log has the reason.
- A forced password change comes first.

*Root → `deeplinks.html`* (`ROLE_ROOT` only) lists the registered targets and builds a link for a tenant and an id.
