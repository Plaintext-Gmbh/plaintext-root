---
layout: default
title: Roles
---

# Roles

A menu entry has two responsible parties. **root decides which modules a tenant has, admin decides who may use them.** Whoever
mixes them up looks for a missing page in the wrong place.

## The four filters at a glance

An entry is visible, and its page can be opened, when all four say yes:

| # | Filter | Set where | Who gets past it |
|---|--------|--------|--------|
| 1 | Role | `@MenuAnnotation(roles = …)` | nobody; under `plaintext.menu.access-policy: STRICT` `root`, and `admin` outside the *Root* branch |
| 2 | Module role | `plaintext.menu.module-roles`, *Root → Module* | `admin` and `root`, unless the module is strict |
| 3 | Module enabled | *Root → Module* | nobody |
| 4 | Tenant | *Root → Menuesteuerung* | `root`, only inside the *Root* branch, so that root cannot lock itself out of the page that corrects the list |

**Page missing?** *Root → Menue-Diagnose* shows every entry with the four filters and the reason for each no. While impersonating it
shows the view of the other user.

## Declaring roles

A module declares its roles with one bean. root collects them and offers them in the user administration and in the role assignment.

```java
@Component
public class MeinModulRoleProvider implements PlaintextRoleProvider {

    @Override
    public Set<PlaintextRole> getDeclaredRoles() {
        return Set.of(new PlaintextRole("terminal", "Terminal-Sitzungen im Browser bedienen")
                .modul("terminal")
                .art(RollenArt.ZUGANG)        // ZUGANG | BEARBEITEN | ADMIN | TECHNISCH
                .ohneUmgehung(true));         // admin and root need the role too
    }

    @Override
    public Set<String> getRoles() {
        return getDeclaredRoles().stream().map(PlaintextRole::name).collect(Collectors.toSet());
    }
}
```

- Only name and description are mandatory. `admin`, `ADMIN` and `ROLE_admin` are the same role; the first description wins.
- A role stored on a user but declared by nobody stays visible and selectable.
- `ROLE_SYSTEM` is deliberately not declared. It is the technical role of cron and event bus, and nobody can grant it.

## Module roles

An application can demand a role for a whole module. Without it, menu entry, tile and page do not exist for the user. This is
configuration and not module code, because the same module runs in several applications.

```yaml
plaintext:
  menu:
    module-roles:
      wiki: wiki              # only ROLE_WIKI sees the wiki
      postkonto: finanzen     # several modules may share one role
      rechnungen: finanzen
    strenge-module-roles: [terminal]   # admin and root need the role too
    ohne-root-umgehung: []             # only root needs it too
    ohne-admin-umgehung: []            # only admin needs it too
```

- **The key** is the `moduleId` of the menu entry, shown in *Root → Module* and in the startup log. Without a `moduleId` it is the id
  of the top menu entry. An unknown key is reported as a warning.
- **Entries inherit** the keys of their parent menu. If several modules bring a parent menu with the same title, an entry follows the one of
  its own module; without one it inherits from all of them. So a module that hangs its page under a shared menu brings that menu along.
- **The file is the default.** At the first start its values go to the settings; afterwards *Root → Module* decides.
- **The role is declared automatically**, a provider is not needed.
- **After the deployment** nobody holds a new role yet. Until it is granted, only `admin` and `root` see the module.
- **Before making a module strict**, grant the role to everybody who needs it, yourself included. Otherwise it is closed for all, and
  only the configuration opens it again. A strict module without an entry requires the role of the same name.

## Tenant lists

*Root → Menuesteuerung* keeps a whitelist or a blacklist per tenant. An entry is `modul:wiki` (the module with all submenus) or a
menu title such as `Wiki | Projekte` (exactly this entry). A renamed entry no longer matches: in a blacklist it no longer hides,
in a whitelist it silently disappears. The startup log lists such dead entries.

A module that shares something with another tenant shows its menus there with `MenueListe.einblenden`; only ROOT may, and no role is
granted.

## Granting roles

`PrivilegedRoleRules` decides for the user administration and the role assignment alike:

| Role | admin may newly grant it |
|------|-----------------------|
| module roles, `user` | yes |
| `admin`, `root` | no, admin could lift its own restriction |
| operator roles | no, they act across all tenants |
| `PROPERTY_*` and every role with `mandat` in its name | no, it reaches beyond the own tenant |

Accounts with `root` or an operator role are edited and deleted by root only. A role that was already granted stays.

### On a page of a module

A module can give and take its own role on a page of its own, for example in its settings:

```java
rollenVergabe.setze(meinRoleProvider, "notiz", username, true);   // RollenVergabe and the provider bean are injected
```

Only ROOT may, and not while acting as somebody else. The role must be declared by this provider and by no other module; privileged
roles are refused. All other roles of the account stay, and the change is logged like one in the user administration. A refusal is a
`RollenVergabe.Abgelehnt` with a message for the person. The change reaches the session at the next sign-in.

## Reading roles from outside

`GET /api/root/rollen[?modul=…]` and the MCP tool `list_roles` (`plaintext-modul-role-assignment`) list every role the instance knows,
for ADMIN and ROOT or an API token of such an account. For tokens add the path to `plaintext.mcp.bearer-filter.url-patterns`.

| `quelle` | Meaning |
|---|---|
| `deklariert` | declared by a provider |
| `module-roles` | required by a module role, not declared |
| `menu-auto` | `ROLE_MENU_<menuId>` under `access-policy: STRICT` |
| `menu-annotation` | named in `@MenuAnnotation(roles)`, not declared |
| `bestand` | held by users, required by nothing loaded: a candidate for cleaning up |

`vergeben` counts the users with the role, names are never returned, and OIDC groups are not counted. Background:
[ADR 0010](adr/0010-rollenbedarf-lesbar.md).

## Manifest

Every module jar can carry `META-INF/plaintext/modul.yaml` with its roles, menu entries and property prefixes. The file is written and
checked by a test:

```java
class MyModulManifestTest extends ModulManifestTest {   // ch.plaintext.testsupport
    @Override protected String modul() { return "files"; }
    @Override protected String paket() { return "ch.plaintext.files"; }
}
```

The test is red when a role, menu default or prefix changed; `mvn test -Dplaintext.manifest.schreiben=true` rewrites the file. Without
Spring, `java -jar plaintext-root-lader.jar --rollen a.jar b.jar` lists the roles of jars.

## Removing a tenant

*Root → Mandate → Aus Verwaltung entfernen* deletes only the menu configuration of the tenant, not its data. Deleting a customer tenant
with its data is the job of `plaintext-admin-loeschung`. When you search for data of a tenant: membership exists twice (role property
`PROPERTY_MANDAT_<NAME>` and table `user_mandate`), and tenant names are not consistent in upper and lower case: always compare case-insensitively (`findByMandatIgnoreCase`).
