# Create a new module

A module is a jar of its own that the shell loads at start. It brings page, menu entry, role, tables and texts, and it needs no change in the
shell. This page builds the smallest useful one, «Notizen». Every file below was built and loaded exactly like this. First get the shell running
with the [README](../README.md#start-it-in-five-minutes), including the first sign-in.

```mermaid
graph LR
    F["pom.xml, page, role,<br/>migration, texts"] --> T["mvn package<br/>tests and rules of root"]
    T --> L["start the shell<br/>with the jar"]
    L --> R["release<br/>signed registry"]
    R --> I["instance selects it<br/>and restarts"]
```

```
pom.xml                                       parent, rules of root, <modules>
plaintext-modul-notes/pom.xml                 the module
  src/main/java/ch/plaintext/notes/           NotesPage, NotesRoleProvider
  src/main/resources/
    templates/notes/notes.html
    db/migration/V<date +%s>__notes_note.sql
    i18n/plaintext-modul-notes.csv
    META-INF/plaintext/modul.yaml             written by the test
  src/test/java/ch/plaintext/notes/           NotesManifestTest
```

## 1. Two pom.xml

The root one is needed even for a single module: the rules of root look for `<modules>` to find the sources.

**Which version of root?** If unsure, the `release` in the
[list of versions](https://maven.plaintext.ch/releases/ch/plaintext/plaintext-root-parent/maven-metadata.xml). An older shell refuses the module.
The version stands in three places and must be the same everywhere: `parent`, `plaintext-root.version` and `root-min` in step 6.

`pom.xml`

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>ch.plaintext</groupId>
        <artifactId>plaintext-root-parent</artifactId>
        <version>3.210.0</version>
        <relativePath/>
    </parent>
    <artifactId>notes-parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <packaging>pom</packaging>

    <modules>
        <module>plaintext-modul-notes</module>
    </modules>

    <properties>
        <!-- must equal the parent version, otherwise it falls back to 1.0.0-SNAPSHOT -->
        <plaintext-root.version>3.210.0</plaintext-root.version>
    </properties>

    <repositories>
        <repository>
            <id>plaintext</id>
            <url>https://maven.plaintext.ch/releases</url>
        </repository>
    </repositories>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <configuration>
                    <dependenciesToScan>
                        <dependency>ch.plaintext:plaintext-root-archtests</dependency>
                    </dependenciesToScan>
                    <systemPropertyVariables>
                        <plaintext.archtests.modul-repo>true</plaintext.archtests.modul-repo>
                    </systemPropertyVariables>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

`plaintext-modul-notes/pom.xml`

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>ch.plaintext</groupId>
        <artifactId>notes-parent</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>
    <artifactId>plaintext-modul-notes</artifactId>

    <!-- the shell supplies everything the root BOM manages: scope provided -->
    <dependencies>
        <dependency>
            <groupId>ch.plaintext</groupId>
            <artifactId>plaintext-root-common</artifactId>
            <scope>provided</scope>
        </dependency>
        <dependency>
            <groupId>ch.plaintext</groupId>
            <artifactId>plaintext-root-menu</artifactId>
            <scope>provided</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-webmvc</artifactId>
            <scope>provided</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-jdbc</artifactId>
            <scope>provided</scope>
        </dependency>
        <dependency>
            <groupId>ch.plaintext</groupId>
            <artifactId>plaintext-root-testsupport</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>ch.plaintext</groupId>
            <artifactId>plaintext-root-archtests</artifactId>
            <version>${plaintext-root.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>
</project>
```

**What the shell has is `provided`.** Only libraries the shell does not have go along, and no class may exist twice.

## 2. Page and menu entry

`src/main/java/ch/plaintext/notes/NotesPage.java`, this path and all that follow are inside `plaintext-modul-notes/`:

```java
package ch.plaintext.notes;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.menu.MenuAnnotation;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/notes.html")
@MenuAnnotation(title = "Notizen", link = "notes.html", icon = "pi pi-file", order = 90,
        moduleId = "notes", menuId = "notes", roles = {"NOTES", "ADMIN", "ROOT"})
public class NotesPage {

    private final JdbcClient jdbc;
    private final PlaintextSecurity security;

    NotesPage(JdbcClient jdbc, PlaintextSecurity security) {
        this.jdbc = jdbc;
        this.security = security;
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("notes", jdbc.sql("select text from notes_note where mandat = ? order by id")
                .param(security.getMandat()).query(String.class).list());
        return "notes/notes";
    }
}
```

`src/main/resources/templates/notes/notes.html`

```html
<html xmlns:th="http://www.thymeleaf.org"
      th:replace="~{huelle/seite :: seite(${i18n.text('Notizen')}, ~{::inhalt})}">
<th:block th:fragment="inhalt">
    <div th:replace="~{huelle/bausteine :: kopf(${i18n.text('Notizen')}, null, ~{})}"></div>
    <ul>
        <li th:each="note : ${notes}" th:text="${note}"></li>
    </ul>
</th:block>
</html>
```

- **The menu entry is the access rule.** Only who sees the entry can open the page.
- **Nothing filters by tenant for you.** Pass `security.getMandat()` to every query.
- Without a button in the header write `~{}`, not `null`: with `null` the page breaks off when it is opened, and no build test notices.
- Forms, lists and dialogs: [pages with Thymeleaf and htmx](ui/THYMELEAF_PAGES.md).

## 3. Role

`src/main/java/ch/plaintext/notes/NotesRoleProvider.java`

```java
package ch.plaintext.notes;

import ch.plaintext.framework.PlaintextRole;
import ch.plaintext.framework.PlaintextRoleProvider;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class NotesRoleProvider implements PlaintextRoleProvider {

    @Override
    public Set<PlaintextRole> getDeclaredRoles() {
        return Set.of(new PlaintextRole("notes", "Notizen lesen").modul("notes"));
    }

    @Override
    public Set<String> getRoles() {
        return Set.of("notes");
    }
}
```

`admin` and `root` see the page at once, everybody else after the role was [granted](ROLE_REGISTRY.md#granting-roles).

## 4. Table and texts

`src/main/resources/db/migration/V<number>__notes_note.sql`, the number is the output of `date +%s`, see
[Flyway migrations](FLYWAY_MIGRATIONS.md):

```sql
CREATE TABLE IF NOT EXISTS notes_note (
    id BIGSERIAL PRIMARY KEY,
    text VARCHAR(500) NOT NULL,
    mandat VARCHAR(255) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_notes_note_mandat ON notes_note (mandat);
```

`src/main/resources/i18n/plaintext-modul-notes.csv`. German is the key, the file holds the other languages, see [translations](TRANSLATIONS.md):

```
defaultLabel;languageCode;translatedText
Notizen;en;Notes
Notizen;fr;Notes
Notizen;it;Note
```

## 5. Test

`src/test/java/ch/plaintext/notes/NotesManifestTest.java`

```java
package ch.plaintext.notes;

import ch.plaintext.testsupport.ModulManifestTest;

class NotesManifestTest extends ModulManifestTest {

    @Override
    protected String modul() {
        return "notes";
    }

    @Override
    protected String paket() {
        return "ch.plaintext.notes";
    }
}
```

Run both commands in the directory of the root `pom.xml`. The first jar does not contain `modul.yaml` yet, the second one does.

```bash
mvn package -Dplaintext.manifest.schreiben=true   # first time and after changes to role or menu: writes modul.yaml
mvn package                                       # checks it and runs the rules of root against the module
```

## 6. See it run

You need the shell and the database of the [README](../README.md#start-it-in-five-minutes). `mvn clean install` there has built the shell,
nothing more to build. Stop the application if it still runs, both use port 8080.

The jar goes into `cache/`, beside it `module.yaml` names it with version and checksum. That is the short way for one local jar, a real instance
selects its modules with [`auswahl.yaml`](OPTIONAL_MODULES.md#the-loader). Run the block in the clone of this repository:

```bash
JAR=/absolute/path/to/plaintext-modul-notes/target/plaintext-modul-notes-1.0.0-SNAPSHOT.jar
mkdir -p ~/notes-run/cache && cp "$JAR" ~/notes-run/cache/
cat > ~/notes-run/module.yaml <<EOF
module:
  - name: plaintext-modul-notes
    version: 1.0.0-SNAPSHOT
    sha256: $(sha256sum "$JAR" | cut -d' ' -f1)
    root-min: 3.210.0
EOF
PLAINTEXT_MODULE_VERZEICHNIS=~/notes-run PLAINTEXT_COOKIE_SECURE=false \
java -cp "$(ls plaintext-root-webapp/target/*-exec.jar):$(ls plaintext-root-lader/target/plaintext-root-lader-*.jar)" \
    ch.plaintext.lader.ModulLader
```

The start takes about 90 seconds. The log says `[modul-lader] 1 Module bereit: plaintext-modul-notes:1.0.0-SNAPSHOT`. Open
http://localhost:8080 and sign in, «Notizen» is in the menu. No user yet: [first sign-in](../README.md#first-sign-in).

The page is empty, it only reads. For a first note:

```bash
docker compose exec postgres psql -U plaintext plaintext_root \
  -c "insert into notes_note (text, mandat) values ('Hallo', 'default')"
```

**After a change** build and run the whole block again. With an old `sha256` the loader deletes the jar from `cache/`, looks for it in the
public repository and stops with 404.

## 7. Before the release

- [ ] Opened in the browser: with the role, without the role (`access-denied.html`) and as a user of another tenant.
      Create them as root on `/useradmin.html` (user icon in the header, not in the menu), tenants on `/mandate.html`
- [ ] No `application*.yml`, `bootstrap*`, `META-INF/spring/*.imports` or `spring.factories` in the jar, the loader refuses them. Beans are found
      by the scan of `ch.plaintext`
- [ ] Migrations [expand first](FLYWAY_MIGRATIONS.md#rules): the old version still runs on the same database

## 8. Connect it with other modules

Only by [publish and subscribe](CONNECTIONS.md), never directly. The contract needs root 3.208.0 or newer. This one class publishes the notes:

`src/main/java/ch/plaintext/notes/NotesSource.java`

```java
package ch.plaintext.notes;

import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.verbindung.VerbindungsAngebot;
import ch.plaintext.verbindung.VerbindungsKontext;
import ch.plaintext.verbindung.VerbindungsQuelle;
import ch.plaintext.verbindung.VerbundenesElement;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

@Component
public class NotesSource implements VerbindungsQuelle {

    private final JdbcClient jdbc;

    NotesSource(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String typ() {
        return "notes";
    }

    @Override
    public String bezeichnung() {
        return "Notizen";
    }

    @Override
    public Set<String> rollen() {
        return Set.of("NOTES", "ADMIN");
    }

    @Override
    public List<VerbindungsAngebot> angebote(String mandat, String person) {
        return List.of(new VerbindungsAngebot("all", "Notizen", FreigabeScope.MANDAT));
    }

    @Override
    public List<VerbundenesElement> elemente(String ref, VerbindungsKontext context) {
        if (!"all".equals(ref)) {
            return List.of();
        }
        return jdbc.sql("select id, text from notes_note where mandat = ? order by id").param(context.mandat())
                .query((row, n) -> new VerbundenesElement(row.getString("id"), row.getString("text"), null, null, false, false,
                        null, "notes.html", Integer.toHexString(row.getString("text").hashCode())))
                .list();
    }
}
```

- **The tenant comes from the context**, never from `PlaintextSecurity`: calendar feeds read without a signed-in user.
- **Never catch an error and return an empty list.** Empty means deleted for every subscriber.
- `FreigabeScope.MANDAT` is the widest level anybody can choose. Personal data gets `PERSOENLICH`.
- Test it with a second tenant and, for personal data, with a second person.

## Into an instance

An instance takes the module from a signed registry by its `auswahl.yaml`, see [the loader](OPTIONAL_MODULES.md#the-loader). Who runs the
registry decides how a module is signed and published there.
