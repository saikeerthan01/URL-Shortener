# URL Shortener

Shorten HTTP and HTTPS destinations, choose aliases, expire or disable links, generate downloadable QR codes and inspect click trends. The dashboard supports batches of up to 25 URLs and CSV exports. Java 21 and Spring Boot serve both the React UI and REST API on one port. Data access uses Spring JDBC with parameterized SQL. No separate frontend server is required.

## 1. First run on Windows

1. Extract the entire ZIP. Open the folder containing pom.xml in VS Code with File → Open Folder.
2. Install a [JDK 21](https://adoptium.net/temurin/releases/?version=21) if needed. In Terminal → New Terminal (PowerShell), run `java -version`. If Java isn't found, add the JDK bin folder to PATH and reopen VS Code.
3. Run `.\Start.cmd`. The ZIP contains a prebuilt JAR in target. A fresh Git checkout needs the build in section 2 first.
4. Wait for “Started Application”. Open http://localhost:8080 and click Create account. Use a test address and a unique password. No email is sent.
5. Paste https://example.org and expand the options to set an alias such as welcome. Open http://localhost:8080/s/welcome in another tab. Return to the dashboard, click Refresh and open the chart icon. The visit may take a moment to appear. Check the QR button and CSV download.
6. Stop with Ctrl+C. Local links work only on your computer. Create new links on the deployed site to share them publicly.

If port 8080 is occupied, use `java -jar target/url-shortener-1.0.jar --server.address=127.0.0.1 --server.port=8090` and open http://localhost:8090. Local accounts persist in data/ but a new local signing key is generated at startup unless JWT_SECRET is set. Sign in again after restarting.

## 2. Edit and rebuild

Install [VS Code](https://code.visualstudio.com/), [Node.js 22 or 24 LTS](https://nodejs.org/), [Git](https://git-scm.com/downloads/win) and the VS Code Extension Pack for Java. Maven Wrapper downloads Maven for you. For a fresh checkout set JAVA_HOME to the JDK directory if the wrapper cannot find Java.

| Change | File |
|---|---|
| Login, dashboard, QR, forms, CSV | ui/src.jsx |
| Colours, layout, mobile styles | ui/style.css |
| Page title | ui/index.html |
| Routes, redirects, analytics, SQL | src/main/java/dev/shortener/Links.java |
| Authentication configuration | src/main/java/dev/shortener/Application.java |
| Tables and indexes | src/main/resources/schema.sql |
| Runtime settings | src/main/resources/application.properties |
| Integration tests | src/test/java/dev/shortener/ApiTest.java |

Save edits, stop the running server, then run these commands individually from the project root.

```powershell
.\Rebuild.cmd
.\Start.cmd
```

Rebuild installs locked npm packages, runs Vite to generate static assets, tests the backend and packages the JAR. Internet access is required for dependency downloads. Do not edit generated static files. To run only backend tests use `.\mvnw.cmd test`. On macOS/Linux use `cd ui && npm ci && npm run build && cd .. && bash mvnw clean package`, then `java -jar target/url-shortener-1.0.jar --server.address=127.0.0.1`.

## 3. Databases

Choose one option. They are independent databases. Switching does not migrate data.

- **Default H2** needs no setup. The local data folder is ignored by Git. Back up this folder with the app stopped.
- **PostgreSQL** is recommended for deployment. For a local database, create a login role named shortener in pgAdmin, give it a strong password, then create database shortener with that role as owner. Use a new empty database. Run the commands below in PowerShell. Replace the password placeholder. Closing this terminal clears the session variables.
- **Docker Desktop** can start the app, PostgreSQL and Redis together. Set DB_PASSWORD and JWT_SECRET as below, then run `docker compose up --build`. Open localhost:8080. Use `docker compose down` to stop. Keep the named volume for persistence.

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/shortener'
$env:DB_USER = 'shortener'
$env:DB_PASSWORD = 'REPLACE_WITH_LOCAL_ROLE_PASSWORD'
$env:JWT_SECRET = node -p "require('crypto').randomBytes(48).toString('hex')"
.\Start.cmd
```

The app initializes accounts, links and visits at startup. Inspect them in pgAdmin under Schemas → public → Tables. For example, run `SELECT code, enabled, created FROM links ORDER BY created DESC;`. Times are Unix milliseconds. Changing CREATE TABLE IF NOT EXISTS will not change existing tables. Apply deliberate migrations when modifying an existing schema.

## 4. GitHub from VS Code

1. Open the project root, press Ctrl+Shift+G and choose Initialize Repository. Use main as the branch. If prompted for Git identity, set your own name and verified email.
2. Review changes. Include the .github and .mvn directories, wrapper scripts, Dockerfile, pom.xml, ui/package-lock.json, source and tests. Never stage passwords, .env files, local databases, target or node_modules.
3. Click + next to Changes to stage, enter “Build URL shortener with link analytics” and click Commit.
4. Use Ctrl+Shift+P → Publish to GitHub. Authorize GitHub in your browser, name the repository URL-Shortener, and choose visibility. A private repository can deploy a publicly accessible web app. For recruiter source access, make it public only after reviewing the files.
5. For an existing empty repository instead, open Ctrl+Shift+P → Git: Add Remote, paste its HTTPS URL, name it origin and choose Publish Branch. If the existing repository already contains commits, clone it first and copy the project files into that checkout without copying any .git folder.
6. Open GitHub → Actions → Build and test. On future edits, rebuild, stage, commit, then Sync Changes. The workflow runs tests. Render deploys separately.

## 5. Public deployment with Neon and Render

1. Create a [Neon](https://console.neon.tech/) project. Select Connect, pick the database and role, then get the Java/JDBC connection details. Choose a region close to the Render service. Use a dedicated database with permission to create tables.
2. Generate a signing secret once with `node -p "require('crypto').randomBytes(48).toString('hex')"`. Store the output privately. Reuse it across deployments.
3. In [Render](https://dashboard.render.com/) select New → Web Service. Connect GitHub, grant access to the repository, choose main and Docker. Leave Root Directory blank, use ./Dockerfile and leave start command unset. Check pricing before selecting a plan.
4. Add the following environment variables in Render. Do not put quotes around the values. Use the raw database password separately, outside the JDBC URL.

| Name | Value |
|---|---|
| DB_URL | jdbc:postgresql://YOUR_NEON_HOST:5432/YOUR_DATABASE?sslmode=require |
| DB_USER | Your Neon role |
| DB_PASSWORD | Your Neon role password |
| JWT_SECRET | The generated random string |
| REDIS_URL | Optional dedicated Redis URI from your provider. Use rediss:// when TLS is required. Omit entirely if unused. |

Use your actual Neon host and database, preserving provider-required JDBC parameters. The app reads PORT from Render. Never rely on H2 for public hosting. The Docker runtime expects an external database.
5. Set health check path to /api/health. Deploy. Inspect logs until the application starts. Open the assigned HTTPS URL and confirm /api/health returns {"status":"ok"}. Register your owner account promptly. Set CLOSE_SIGNUPS=true and redeploy to limit the demo to your account. For a private launch restrict access at the hosting layer during initial registration. Public short links continue to work when registration is closed.
6. Create a test link using the public dashboard, copy it, then try it on your phone over mobile data. Refresh analytics and verify that records survive a redeploy. Add the actual working URL to your portfolio. Keep the service domain stable.
7. Enable automatic deploys from main if desired. Check logs after each push. A UI 404 suggests a missing frontend build. Database startup errors usually mean an incorrect JDBC prefix, database, password, network or TLS setting. An expired session requires signing in again.

## API and design

Open /docs for Swagger UI or /v3/api-docs for JSON. POST /api/register and /api/login accept email and password. Pass the returned token as an Authorization header using Bearer followed by a space and the token. It expires after eight hours. GET and POST /api/links list and create links. Example body:

```json
{"destination":"https://example.org","alias":"example","expires":null}
```

Optional password protection is set at creation. PUT /api/links/{code} accepts destination, enabled and expires. DELETE removes the link and its visits. GET /api/links/{code}/stats?days=7 returns UTC counts. Public GET /s/{code} redirects or asks for the password. Codes are seven random Base62 characters. A unique database key and collision retries protect alias allocation. Plain repeated URLs reuse the owner's existing active unprotected link when possible. The optional Redis cache stores unprotected targets for 30 seconds. Failed invalidation can briefly leave a stale redirect. Do not share a cache between installations.

## Deployment limits

Designed as a portfolio demo. Before accepting anonymous signups at scale add email verification, account recovery, abuse reporting, destination moderation, gateway rate limits and monitoring. Only HTTP(S) syntax is checked. A valid URL can still point to an unsafe site. Never use this service to distribute sensitive credentials. Link passwords protect the redirect, not the destination itself.

Rate limits are per process. Visitors behind one proxy may share a limit. Only enable TRUST_PROXY=true when a trusted proxy appends a verified client address as the final X-Forwarded-For entry. Country defaults to Unknown. Set TRUST_COUNTRY=true only behind a trusted edge that overwrites CF-IPCountry and blocks direct origin access. Visitor estimates use a keyed hash of IP, browser agent and code. Referrer hosts and approximate browser/device data are stored. Provide an appropriate notice and retention policy. Counts can include bots. Asynchronous visits can be lost during abrupt shutdown. No throughput or latency claims have been benchmarked.
