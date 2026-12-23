# 2. System context

![System context](kontext.drawio.svg)

| Neighbour | Direction | What |
|---------|----------|-----|
| User, admin, root (browser) | in | JSF pages of the application, protected by menu roles and the Page Access Guard |
| MCP clients | in | MCP tools with an API token (scopes, roles, MCP release) |
| Applications | consume | parent POM and libraries |
| Runtime modules (jars) | runtime | the loader checks signature and sha256 and loads them before the start |
| PostgreSQL | read/write | JPA, migrations with Flyway |
| OIDC provider | out | sign-in ([security/LOGIN_PATHS.md](security/LOGIN_PATHS.md)) |
| Secret store | read | secrets, never in the settings |
| Maven and module registry | out/in | releases out, module jars in |

The diagram carries its own model and can be edited in draw.io.
