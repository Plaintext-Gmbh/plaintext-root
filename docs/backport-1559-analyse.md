# History: backport of Draw.io, presentation and files (card 1559)

> **Historical, as of 21 October 2026.** This analysis prepared the move of three functions from another application into
> root and plaintext-app. The work is finished; the document is kept as the reasoning behind the ports listed below.
> Class names of the application modules are not maintained here. Current modules:
> [MODULE_REFERENCE.md](MODULE_REFERENCE.md).

The analysis belonged to four pull requests:

| Part | Repository | Content |
|---|---|---|
| A | plaintext-root | port `LinkTokenStore` with a JPA default |
| B | plaintext-root | module `plaintext-root-files`, port `DateiSpeicher` |
| C | plaintext-app | Draw.io with the additional functions, port for the diagram store |
| D | plaintext-app | presentation with the additional functions, extension point for slide sets |

## What already existed, and why that changed the plan

- **A token mechanism.** Share links without a sign-in (card 1476) already stored tokens only as SHA-256, with expiry,
  revocation and a counter. Draw.io and presentation used them.
- **A file port.** `ch.plaintext.ablagen.DateiAblage` (cards 1406, 1475) already covered Nextcloud, Git and folders.

This led to three decisions:

1. **No third token mechanism.** `LinkTokenStore` is a narrow port whose default implementation uses the same table as the
   share links (same token format, same hash, same counter). It differs from `FreigabeQuelle` only in that the object is a
   text key (file path, title) instead of a database id, and in that it can be replaced as a bean.
2. **`DateiSpeicher` is deliberately smaller than `DateiAblage`.** Files only needs to upload, download, check, list and
   delete, plus a flag telling whether the store cleans up by itself.
3. **C and D are mergers, not rewrites.** Functions that only the application modules had (tenant, several stores with
   roles, image export without a browser, PDF export) must not be lost.

## Ports

| Port | Lives in | Default |
|---|---|---|
| `ch.plaintext.linktoken.LinkTokenStore` | `plaintext-root-interfaces` | JPA, table `freigabe_link`, in `plaintext-modul-freigabe` |
| `ch.plaintext.files.DateiSpeicher` | `plaintext-root-interfaces` | file system below `plaintext.files.verzeichnis` |
| diagram store, slide-set source | plaintext-app | the application's own stores |

## Retention of files

`DateiSpeicher#raeumtSelbstAuf()` tells whether the store deletes old files itself. If it is `false` (default for the file
system), a cron of the module cleans up after `plaintext.files.frist` (default 21 days).

## Tokens in plaintext or as a hash

Root shows a link only when it is created, because only the hash is stored. The port allows both variants:
`LinkToken#token()` may be `null`; user interfaces then show that the link was visible only on creation.
