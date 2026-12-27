# Connections between modules

> Card 3197. The table in [Steps](#steps) says what is built and what is still a plan.

**Rule for every new link between two modules: publish and subscribe.** One module publishes its elements, another
one subscribes. The two never know each other, both only know the contract in `plaintext-root-interfaces`.

```mermaid
graph LR
    Q["Source module<br/>VerbindungsQuelle"] -->|"elements, read live"| V["Verbindungen<br/>checks access on every call"]
    V --> Z["Target module<br/>VerbindungsZiel"]
    Z -.->|"change with expected version"| V
    V -.->|"only same tenant and write access"| Q
    Q -->|"VerbindungGeaendert, a hint only"| B["PlaintextEventBus"]
    B --> Z
    P["One page: verbindungen.html"] --> V
    V --- D[("offer, subscription,<br/>history")]
```

A published element without a subscriber costs nothing: no copy, no delivery, no job. The model is
`ExternalCalendarProvider`, which stays valid. Pairs (both sides own a record, such as board card and project entry)
follow with card 3196.

## Contract (version 1)

Package `ch.plaintext.verbindung` in `plaintext-root-interfaces`:

| Type | Who | What for |
|---|---|---|
| `VerbindungsQuelle` | source module implements | `angebote`: what a person may publish. `elemente`: the current state |
| `VerbindungsZiel` | target module implements | the objects a subscription can go into, and whether they are shared |
| `Verbindungen` | `plaintext-modul-freigabe` implements, the target calls | subscriptions and their elements, access checked on every call |
| `VerbundenesElement` | data | reference, title, start, end, all day, done, description, link, version |
| `ElementAenderung` | data | new title, start, end, done; `null` = unchanged |
| `VerbindungGeaendert` | bus event of the source | a hint to read again |

- Shared everywhere: title, start, end, done. Everything else lives only in its own module.
- `VerbindungsKontext` names publisher and reader. Calendar feeds run without a login, so a source uses this value and
  never the security context.
- An offer that is part of another one (column or label of a board) names it in `gehoertZu`. The page and `list_verbindungen`
  show parts only after the whole has been chosen. Without it, an offer stands on its own.
- An offer names its widest level (`hoechstens`). Token expiry dates stay personal, whatever is chosen on the page.
  They come from `ApiTokenAblaufQuelle` in `plaintext-admin-apitoken` (card 3194), the first source inside root. Tokens of an AI connection
  are left out while it can renew them itself, that is while its right in `ki_oauth_refresh` outlasts the token (Karte 3338).
- **Empty means deleted, an exception means failing.** A source that cannot answer throws, and the target keeps what it
  shows. Otherwise a short failure would look as if every element were gone.
- **Not active is not empty.** A subscription that is paused or whose person lost the membership or the role is missing in
  `Verbindungen.abos()`. The target hides its elements and deletes nothing it stores about them.
- Methods are added only with a default.
- **Way back (card 3195), off by default.** A source that returns `aenderbar() == true` takes title, start, end and done
  through `aendere`, never a deletion. `Verbindungen.aendere` is the only place that checks access, on every call: active,
  same tenant, the publisher has opened the offer for changes, and both persons still have membership and role. The source
  compares the expected version and writes in one transaction. If anything does not fit, `AenderungAbgelehnt` is thrown and
  nothing has changed. The source records every change with the person in its own history.
- **New elements (card 3196), a second switch, off by default.** The source names the places for new elements
  (`orteFuerNeue`), the publisher picks one. `Verbindungen.anlegen` takes a new entry only if exactly one subscription in
  that object is open for it, and reports every refusal to the person inside the application. The same key never creates a
  second element, because devices repeat an entry when they miss the answer.
- Template to copy: `BeispielQuelleTest` in `plaintext-root-interfaces`.

**Without `plaintext-modul-freigabe` there are no connections and everything else runs as before.** That is a real case, not
a theoretical one: the public demos of schuetu and fwtool leave the module out on purpose, because anyone can sign in
there and could create share links. Targets therefore inject `ObjectProvider<Verbindungen>` and never require it.

### Connecting a new module

Needs root 3.208.0 or newer. Your side can be built and tested without anything else. It appears on the page as soon as the
instance runs a `plaintext-modul-freigabe` with [step 2](#steps).

1. Implement `VerbindungsQuelle` or `VerbindungsZiel` as a Spring bean.
2. Publish `VerbindungGeaendert` after a change (optional, the state is correct without it).
3. Write one test with a second person and a second tenant.
4. Nothing else, there is no list to register in.

## Levels and tenants

`FreigabeScope` is what a person chooses, `ExecutionScope` is how the bus delivers. The mapping is
`FreigabeScope.zustellung()`:

| Level | Bus |
|---|---|
| `KEINE` | nothing is published |
| `PERSOENLICH` | `PERSOENLICH` |
| `MANDAT`, also for chosen tenants | `MANDAT`, one event per tenant |
| `GLOBAL` (ROOT) | `MANDAT`, one event per subscribed tenant |

The bus delivers to exactly the level of the event: a tenant subscriber such as Flow never sees a personal one.

Chosen tenants are rows of the offer, not a new level. Passing on never widens: a subscription cannot be published.

**Access is checked on every read, not only when the connection is set up:** offer and subscription are active, the
subscriber is within the level, and both persons are still members of their tenant. That ends a connection in the
moment a membership ends, without a cleanup job. Across tenants it is always read-only.

A personal connection may only go into a calendar that is not shared. If the calendar is shared later, other readers
do not get these entries, neither on the page nor through iCal or CalDAV.

## Who may do what

| Role | Sees | May |
|---|---|---|
| Person | own connections | set up, change, pause, resume, delete |
| ADMIN | connections of the own tenants; those into another tenant grey, with the text "other tenant" | pause, resume and delete there, set up collecting connections |
| ROOT | everything | everything; reading personal content is audited |

- One service in `plaintext-modul-freigabe` checks this table. The page and the MCP tools both call it and check nothing
  themselves. Unknown and not allowed give the same answer, "not found".
- Deleting removes the connection, never an element of the source. What the target showed disappears there.
- If an ADMIN pauses, resumes or deletes, the person is told through `NotificationService` (bell in the header): what,
  which connection, by whom, why, with a link. A connection that keeps failing is reported the same way, once per
  failure. Every such change is in the audit log.

## Steps

Each step is a release of its own. Way back: switch the connection off or go back to the previous module version;
migrations only add.

| Step | Content | State |
|---|---|---|
| 1 | Contract and level mapping in root, strict delivery on the bus, tests, example source | built |
| 2 | `plaintext-modul-freigabe`: tables, one service with the access check, page and MCP tools for a person's own connections, levels person and tenant | built |
| 3 | First pair, read only: project as source, calendar as target (one bridge bean on `ExternalCalendarProvider`) | built |
| 4 | Way back from the calendar into project and board (cards 3195, 3196). Project: history with person, old and new values, and undo. Board: a comment on the card with old and new value, no undo of its own | built |
| 5 | Time tracking on the contract | not now: the calendar turns every element into a task as well, and the contract always reads everything. It keeps `ExternalCalendarProvider` |
| 6 | Chosen tenants, collecting, ADMIN and ROOT on page and MCP, notifications, audit | built |
| 7 | Graphical overview, list on phones and for screen readers. Failures and the time of the last read are not stored and therefore not shown | open |
| 8 | Pairs of board card and project entry: create one from the other, show "connected with" on both sides. A pair never changes dates by itself. Board and project as sources (cards 3195, 3196) and token expiry dates (card 3194, read only) are built | open |
| 9 | Architecture test `PlaintextVerbindungenTest`: a new `ExternalCalendarProvider` is red, the three of today stay (time tracking, appointment booking, the bridge in the calendar). A direct link through a new contract of its own is not detected | built |
