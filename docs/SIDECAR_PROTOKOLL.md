# Plaintext sidecar protocol, version 1

A **sidecar** is a standalone container that offers a service to a Plaintext application: a WhatsApp or Signal
connection, image recognition, image conversion and the like. So that an application can find such a service, show its
state and use it without code of its own, every sidecar answers two small HTTP requests. The protocol asks for nothing
more.

The counterpart in the application is the module `plaintext-modul-sidecars`. It polls the services and shows them under
*Root → Sidecars*, where a token can be stored as well. Through MCP the module hands everything on to an LLM, and other
modules use `SidecarRegister` (`plaintext-root-interfaces`) to find a service by its **capability** instead of its
container name.

The JSON keys and the fixed values are part of the contract and are therefore German (`faehigkeiten`, `eingeschraenkt`, …).

## 1. Description: `GET /.well-known/plaintext-sidecar`

The call needs **no token** and answers within 3 seconds with `200` and `Content-Type: application/json`:

```json
{
  "protokoll": "plaintext-sidecar/1",
  "name": "fotos",
  "titel": "Photos: recognition and image conversion",
  "beschreibung": "Image vectors, keywords and faces (Immich models) as well as HEIC→JPEG without metadata.",
  "version": "1.4.0",
  "status": "ok",
  "statusText": "Models loaded",
  "auth": { "art": "bearer" },
  "teile": [
    { "name": "modell.clip", "status": "ok", "text": "ViT-B-32__openai" },
    { "name": "modell.gesichter", "status": "ok", "text": "buffalo_l" }
  ],
  "faehigkeiten": [
    {
      "id": "bild.vorschau",
      "titel": "Create a preview image",
      "beschreibung": "Converts an image (JPEG, HEIC, PNG …) into a JPEG of the requested width, with EXIF rotation and without metadata.",
      "methode": "POST",
      "pfad": "/bild/vorschau",
      "eingabe": { "inhalt": "image/*", "parameter": { "type": "object", "properties": { "breite": { "type": "integer", "minimum": 16, "maximum": 4096 } } } },
      "ausgabe": { "inhalt": "image/jpeg" },
      "auth": true,
      "mcp": false,
      "seiteneffekt": "keiner"
    }
  ],
  "doku": "https://example.com/plaintext-sidecar-fotos/readme"
}
```

| Field | Required | Meaning |
|---|---|---|
| `protokoll` | yes | Always `plaintext-sidecar/1`. A new major version gets a new number. A caller that does not know the number shows the service as «Protokoll unbekannt» and does not use it. |
| `name` | yes | Short, stable, `[a-z0-9-]{1,40}`, e.g. `whatsapp`, `signal`, `fotos`. It is the key in the registry; the token hangs on it. |
| `titel`, `beschreibung` | yes / no | For people, and for an LLM that plans. |
| `version` | yes | Version of the service (not of the protocol). |
| `status` | yes | `ok`, `eingeschraenkt` (runs, but a part is missing, e.g. WhatsApp not paired) or `fehler`. |
| `statusText` | no | One sentence on the status. |
| `auth.art` | yes | `bearer` (all capabilities with `auth: true` need `Authorization: Bearer <token>`) or `keine`. |
| `teile` | no | Partial states with `name`, `status` and `text`. |
| `faehigkeiten` | yes | List, may be empty, see section 3. |
| `doku` | no | URL of the detailed description. |

**What never belongs in the description:** tokens, passwords, phone numbers, names, message contents or internal paths.
The answer can be read without signing in.

## 2. Checking the token: `GET /.well-known/plaintext-sidecar/auth`

The call comes with `Authorization: Bearer <token>` and has exactly two answers:

- `200` with `{"gueltig": true}` for a valid token,
- `401` for a missing or wrong token. The answer must not reveal whether a token exists.

With `auth.art = keine` the call always answers `200`. The service compares in constant time (e.g.
`crypto.timingSafeEqual`, `MessageDigest.isEqual`).

## 3. Capabilities

A capability is an endpoint of the service with a **stable, dotted `id`**. Other modules and an LLM plan with this
`id`, not with the container name. If two services offer the same `id`, they are interchangeable.

| Field | Required | Meaning |
|---|---|---|
| `id` | yes | `area.activity[.detail]`, lower case, e.g. `bild.vorschau`, `gesicht.erkennen`, `nachricht.senden.whatsapp`, `kontakt.erreichbar.signal`. |
| `titel`, `beschreibung` | yes | What the capability does, what it is needed for, what it does not do. |
| `methode`, `pfad` | yes | HTTP method and path relative to the base URL, without placeholders in the path. Parameters belong in the query or the body. |
| `eingabe` | no | JSON schema of the body or the query (`parameter`). For binary data additionally `inhalt` with the media type. |
| `ausgabe` | no | JSON schema of the answer, or `inhalt` for a binary answer. |
| `auth` | yes | `true` if the token is needed. |
| `mcp` | no, default `false` | `true` allows the call through the general MCP tool `rufe_sidecar_faehigkeit`. Set it only if an LLM may trigger the capability without asking. The registry **never** calls capabilities with `seiteneffekt: aussen` through this tool, not even with `mcp: true`. |
| `seiteneffekt` | yes | `keiner` (only reads or computes), `intern` (changes state inside the service) or `aussen` (acts on the outside world, e.g. sends a message). |

## 4. How an application uses the sidecars

- **Overview:** *Root → Sidecars* shows every service with status, parts, capabilities and access (no token, token
  valid, token invalid). The token is stored there and checked against `…/auth` at once.
- **Modules:** `SidecarRegister.fuer("bild.vorschau")` returns base URL and token of a reachable service with this
  capability (status `ok` before `eingeschraenkt`, never `fehler`).
- **MCP:** `list_sidecars`, `get_sidecar` (complete description as a basis for planning),
  `find_sidecar_faehigkeit`, `pruefe_sidecar`, `registriere_sidecar`, `set_sidecar_token` (write only) and
  `rufe_sidecar_faehigkeit` (only `mcp: true` and not `aussen`). All of it only with the role ROOT; changing and
  calling additionally need `scope=ADMIN`.

## 5. Operation

- The service listens only on the application's internal container network. It needs no published port, and containers
  must not be given a Docker socket in order to discover each other.
- The operator sets the token in the service (e.g. as an environment variable) and stores the same value under
  *Root → Sidecars*. The application sends it with every call of a capability with `auth: true`.
- Which services an application knows is configured in `plaintext.sidecars` (`name=url`, comma-separated) or added by
  hand under *Root → Sidecars*. By hand only hosts from `plaintext.sidecars.erlaubte-hosts` or from the configuration
  are accepted, so that the overview does not become a tool for querying arbitrary addresses in the network.
- Repositories are named `plaintext-sidecar-<name>`.

## 6. Checklist for a new sidecar

1. `GET /.well-known/plaintext-sidecar` answers `200` without a token, with all required fields, without secrets and
   without personal data.
2. `GET /.well-known/plaintext-sidecar/auth` answers `200` with the right token and `401` with a wrong one or none.
3. Every capability with `auth: true` rejects a call without a token with `401`.
4. `status` tells the truth: whatever does not work reports `eingeschraenkt` or `fehler` with a `statusText`, not `ok`.
5. After the entry in `plaintext.sidecars` the service appears under *Root → Sidecars* with status, version and
   capabilities, and with «Token gültig» once the token has been stored.
