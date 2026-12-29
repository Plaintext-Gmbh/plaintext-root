# MCP release per module and role: enforced in root, managed in a module

* **Status:** accepted
* **Date:** 2026-12-13
* **Deciders:** Daniel Marthaler (specification, Karte 2876), clau-052 (placement)

## Context

Through the shorts connector, MCP tools with admin rights were visible (roles, hard deletes, mass mail, module
architecture). Daniel's specification asks for one module view with an MCP switch per module for Root, Admin and
everyone else, a grid per tenant (Root sets the ceiling, Admin only narrows), enforcement centrally in root, and
asks to check whether the module management can be a module of its own, the shell working fully without it.

## Decision

* **Enforcement in root** (`McpWerkzeugKatalog`, plaintext-root-webapp): `tools/list` and every call ask the port
  `ch.plaintext.mcpfreigabe.McpFreigabe` with the tool's group (jar without `plaintext-` and version), on top of
  the existing rules (rights, pages of the jar, chosen capabilities).
* **Switches, grid, storage, audit and view in `plaintext-modul-modules`**, which already holds both module views
  (`module.html`, `modulauswahl.html`) since Karte 2621. It implements `McpFreigabe` and reads the tools through
  `McpWerkzeugVerzeichnis`.
* **Without the module** there is no `McpFreigabe` bean: root keeps the rules it had before. The shell works fully;
  the protection of the release then is absent, which an instance must accept knowingly (shorts, folien: load the
  module).

## Consequences

* The views are merged into one page in the module (`module.html`, menu under Root and under Admin).
* A tool registered without `@McpTool` lands in the group `ohne-gruppe` and is switched like any other.
* An instance needs root ≥ the release with the port and `plaintext-modul-modules` with the release to be protected.
* Karte 3385: an API token may be issued for some groups only; root enforces that list in the same place, on top of
  the release, so neither the release nor the token itself can widen it.
