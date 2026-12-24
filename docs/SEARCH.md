# Global search

The search in the topbar (`⌘K`, `Ctrl+K`) asks every module that offers a `SearchProvider`. root defines the contract, the
module registers a bean, nothing else has to change. The search itself is the runtime module `plaintext-modul-search`.

```java
@Component
@RequiredArgsConstructor
public class LetterSearchProvider implements SearchProvider {
    private final LetterRepository repo;
    private final PlaintextSecurity security;

    public String providerId()  { return "letters"; }
    public String moduleTitle() { return "Briefe"; }   // same as the title of the menu entry

    public List<SearchHit> search(String q, int limit) {
        return repo.searchByMandat(security.getMandat(), q, limit).stream()
            .<SearchHit>map(l -> new SearchHitDTO(l.getTitle(), l.getDate().toString(),
                "letter.html?id=" + l.getId(), "pi pi-envelope", 10))
            .toList();
    }
}
```

- **Visibility follows the menu.** A provider is only asked when its `moduleTitle()` is a menu entry the user sees. A provider
  that belongs to no entry returns `isMenuScoped() == false` and checks the rights itself.
- **The provider filters by tenant itself**, with `PlaintextSecurity.getMandat()`.
- **The link** is written like a menu link, relative to the application. Never an absolute address or one to another host.
- A provider that fails or takes too long yields no hits and does not disturb the others. Queries have at least two characters.
