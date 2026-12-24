# New modules use Thymeleaf and htmx, existing pages stay on PrimeFaces

* **Status:** accepted
* **Date:** 2026-12-23
* **Deciders:** Daniel (23.12.2026; Karte 3062, foundation Karte 3159)
* **Informed:** consumers of plaintext-root

## Context

All pages are JSF with PrimeFaces. A trial rebuilt the page of one module with Thymeleaf and htmx next to the JSF page
(Karte 3062), in the same application, with the same menu, rights and colours.

## Decision

1. New modules build their pages with Thymeleaf and htmx. Existing pages are not converted.
2. root supplies frame, header, building blocks and rules ([guide](../ui/THYMELEAF_PAGES.md)). htmx is part of the jar.
3. The server always answers with a whole page, htmx exchanges the content. Modules write no fragments and no JavaScript.
4. A page has one address ending in `.html` and a menu entry with `moduleId`, because the page access guard relies on both.

## Consequences

- Two frames exist until the last JSF page is gone: whoever changes the JSF header changes `templates/huelle/kopfzeile.html` too.
- The icon font and jQuery of the frame still come from the PrimeFaces jar.
