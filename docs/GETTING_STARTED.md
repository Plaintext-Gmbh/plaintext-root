# Getting Started

This guide walks you through setting up and running Plaintext Root for the first time.

## Prerequisites

| Tool | Version | Installation |
|------|---------|-------------|
| Java | 21+ (CI: 25) | [SDKMAN](https://sdkman.io/): `sdk install java 25-open` |
| Maven | 3.9+ | [Download](https://maven.apache.org/download.cgi) |
| Docker/Podman | Latest | [Docker](https://docs.docker.com/get-docker/) |
| Git | Latest | [Download](https://git-scm.com/) |

## Step 1: Clone the Repository

```bash
git clone https://github.com/Plaintext-Gmbh/plaintext-root.git
cd plaintext-root
```

## Step 2: Start the Database

The project includes a `compose.yaml` for a local PostgreSQL instance:

```bash
docker compose up -d
```

This starts PostgreSQL on port **5434** with:
- Database: `plaintext_root`
- Username: `plaintext`
- Password: `plaintext`

## Step 3: Build the Project

```bash
mvn clean install -DskipTests
```

This builds all modules and installs them to your local Maven repository.

## Step 4: Run the Application

```bash
mvn spring-boot:run -pl plaintext-root-webapp
```

Or build and run as JAR:

```bash
java -jar plaintext-root-webapp/target/plaintext-root-webapp-*-exec.jar
```

The application starts at **http://localhost:8080**.

## Step 5: First Login

On the first start Flyway creates the schema. A fresh installation has **no user**: the root user is only created when the setup of
the tenant `default` allows it, and its random password is shown nowhere, not in the log either. On a local development database:

1. Allow the root user, then restart the application. It creates `root@root.root`.

```bash
docker compose exec postgres psql -U plaintext plaintext_root \
  -c "insert into setup_config (mandat, root_user_enabled) values ('default', true)"
```

2. Create a BCrypt hash of a password of your own, for example with `htpasswd -nBC 12 "" | tr -d ':\n'` (it asks for the
   password), and store it:

```bash
docker compose exec postgres psql -U plaintext plaintext_root \
  -c "update my_user_entity set password='<hash>' where username='root@root.root'"
```

The application asks for a new password at the first login. Where mail and the reset link are set up, «Passwort vergessen» does the
same. The ways to sign in are described in [Login paths](security/LOGIN_PATHS.md).

## Project Structure

- `plaintext-root-*`: the framework. `plaintext-root-webapp` is the runnable shell.
- `plaintext-admin-*`: admin modules.
- `.woodpecker/`: CI pipelines. `compose.yaml`: development database on port 5434.

What each module is for: [Module reference](MODULE_REFERENCE.md).

## Configuration

### Database

Override the database connection in `application.yml` or via environment variables:

```bash
export SPRING_DATASOURCE_URL=jdbc:postgresql://myhost:5432/mydb
export SPRING_DATASOURCE_USERNAME=myuser
export SPRING_DATASOURCE_PASSWORD=mypassword
```

### Theme

The default theme is the open-source Plaintext template. To customize:

1. **Dark/Light Mode**: Toggle via the gear icon in the top bar
2. **Menu Layout**: Horizontal or Sidebar
3. **Color Theme**: Green, Blue, Orange or a custom color

## Adding a New Page

1. Create a `.xhtml` file in `src/main/resources/META-INF/resources/`:

```xml
<ui:composition template="/includes/template.xhtml"
    xmlns="http://www.w3.org/1999/xhtml"
    xmlns:ui="jakarta.faces.facelets"
    xmlns:h="jakarta.faces.html">

    <ui:define name="content">
        <h:form id="fm">
            <input type="hidden" name="_csrf" value="#{_csrf.token}"/>
            <h1>My New Page</h1>
        </h:form>
    </ui:define>
</ui:composition>
```

2. Create a menu item:

```java
@MenuAnnotation(title = "My Page", link = "mypage.html", parent = "Admin",
        icon = "pi pi-star", order = 200, roles = {"ADMIN"})
public class MyPageMenu {
}
```

3. After a restart the page appears in the menu. The same entry decides who may open it
   ([page access guard](security/PAGE_ACCESS_GUARD.md)). For the layout of the page see the [UI foundation](ui/UI_GRUNDLAGE.md).

## Running Tests

```bash
# All tests
mvn test

# Single module
mvn test -pl plaintext-root-menu

# Skip tests for faster builds
mvn install -DskipTests
```

## Next Steps

- Read the [Architecture Documentation](ARCHITECTURE.md)
- Check [open issues](https://github.com/Plaintext-Gmbh/plaintext-root/issues) for contribution opportunities
- See [CONTRIBUTING.md](../CONTRIBUTING.md) for contribution guidelines
