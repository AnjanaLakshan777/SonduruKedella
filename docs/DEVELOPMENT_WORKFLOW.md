# Development Workflow

## Repository Layout
- backend/: Spring Boot Maven application.
- frontend/: existing React application.
- docs/: persistent project documentation.
- compose.yaml: local Docker Compose configuration.
- .env: local, untracked environment configuration.
- .env.example: tracked template without secrets.

## Environment Variables
Read .env.example for required variable names. Keep actual development credentials in the root .env file and never commit it. Claude Code is authorized to edit .env when required for implementation, but must preserve valid existing credentials unless a change is necessary. Do not print secrets, include them in logs, or copy them into documentation. Ask before rotating credentials that may already be in use.

Optional, with defaults, so not in .env.example: `AGREEMENTS_STORAGE_DIR` (default `data/agreements`, relative to the working directory; compose sets `/app/data/agreements`), `AGREEMENTS_MAX_SIZE` (default `20MB`) and `AGREEMENTS_MAX_REQUEST_SIZE` (default `21MB`). Raise the last two together.

Optional security settings, with defaults. `.env.example` was not changed when they were added (owner instruction for that task), so they are listed here:

| Variable | Default | Meaning |
| --- | --- | --- |
| `SESSION_COOKIE_SECURE` | `true` (compose: `false`) | Session and XSRF cookies only over HTTPS. Must be `true` in any deployment. |
| `SESSION_TIMEOUT` | `30m` | Idle time before a session ends. |
| `CORS_ALLOWED_ORIGINS` | empty (compose: `http://localhost:${FRONTEND_PORT}`) | Exact frontend origins, comma separated, that may call the API with cookies. Never `*`. |
| `LOGIN_MAX_FAILURES_PER_USERNAME` | `5` | Failed sign-ins per username per window. |
| `LOGIN_MAX_FAILURES_PER_ADDRESS` | `20` | Failed sign-ins per client address per window. |
| `LOGIN_FAILURE_WINDOW` | `15m` | The throttle window. |
| `BOOTSTRAP_SUPER_ADMIN_USERNAME` | none | One-time first Super Admin (see below). |
| `BOOTSTRAP_SUPER_ADMIN_PASSWORD` | none | One-time first Super Admin. Remove it after the first start. |
| `BOOTSTRAP_SUPER_ADMIN_EMAIL` | none | One-time first Super Admin (required with the other two). |
| `BOOTSTRAP_SUPER_ADMIN_DISPLAY_NAME` | `Super Admin` | Optional. |

## Authentication setup
The API needs a signed-in user for everything except `POST /api/v1/auth/login`, `GET /api/v1/auth/csrf` and `GET /actuator/health`. The roles, sign-in flow, sessions, CSRF and CORS are described in ARCHITECTURE.md, "Authentication and Authorization".

### First Super Admin (one time)
No account exists after the migrations, and nothing creates one by default. To create the first Super Admin:
1. Choose a username (3 to 50 characters: letters, digits, `.`, `-`, `_`), an email and a password of at least 12 characters. Don't reuse a password from elsewhere, and never write it into code, docs or commits.
2. Add `BOOTSTRAP_SUPER_ADMIN_USERNAME`, `BOOTSTRAP_SUPER_ADMIN_EMAIL` and `BOOTSTRAP_SUPER_ADMIN_PASSWORD` (optionally `BOOTSTRAP_SUPER_ADMIN_DISPLAY_NAME`) to the root `.env`, or set them as environment variables of the backend in a deployment.
3. Start (or restart) the backend: `docker compose up -d --build backend`, or run it locally. The log says `Created the first Super Admin account "<username>"`. The password is never logged.
4. Remove `BOOTSTRAP_SUPER_ADMIN_PASSWORD` from `.env` or the environment, and restart if you like.

The variables can also be given for a single start without touching `.env`. Compose reads the shell environment first:
`BOOTSTRAP_SUPER_ADMIN_USERNAME=… BOOTSTRAP_SUPER_ADMIN_EMAIL=… BOOTSTRAP_SUPER_ADMIN_PASSWORD=… docker compose up -d --build backend`. After the account exists, run `docker compose up -d backend` without them, so the password is no longer in the container's environment.

How it behaves:
- It only runs while no `SUPER_ADMIN` row exists at all, disabled ones included. Once one exists, the settings are ignored on every start: no second account, no password reset, nothing overwritten.
- If only some of the three variables are set, or the username, email or password breaks the rules, or the username or email already belongs to another account, the backend refuses to start and says which. The message never contains the values.
- With neither set and no Super Admin, the backend starts and logs a warning that nobody can manage users.
- Lost the only Super Admin password? Another Super Admin can reset it (`PUT /api/v1/users/{id}/password`). If there is none, an operator with database access must decide deliberately. The bootstrap will not run again, by design, and there is no reset endpoint.

### Managing accounts (Super Admin)
Every write needs the session cookie and the `X-XSRF-TOKEN` header.
- Create an Admin: `POST /api/v1/users` `{"username":"…","displayName":"…","email":"…","password":"…"}` (all required). `role` defaults to `ADMIN`; `"role":"SUPER_ADMIN"` creates another Super Admin. Give the person their password directly; they should change it with `PUT /api/v1/auth/me/password`. The new user must set their own password on their first sign-in: until then only `GET /api/v1/auth/me` (`mustChangePassword: true`), `PUT /api/v1/auth/me/password` and sign-out work.
- Deactivate or reactivate: `PUT /api/v1/users/{id}/status` `{"enabled":false,"version":N}`. Deactivation ends that user's sessions at once and blocks sign-in.
- Role and permissions: `PUT /api/v1/users/{id}/role` `{"role":"ADMIN","pages":["LABOUR","REPORTS"],"version":N}`, or `{"role":"CUSTOM","roleName":"Supervisor","pages":["LABOUR"],"version":N}`, or `{"role":"SUPER_ADMIN","version":N}` (no name, no pages). `POST /api/v1/users` takes the same `role`, `roleName` and `pages`; an Admin gets every page when `pages` is left out. A new role or name ends that user's sessions; new pages apply on their next request.
- Reset a forgotten password: `PUT /api/v1/users/{id}/password` `{"newPassword":"…"}`. Returns 204; the password is never echoed. That user's sessions end.
- Edit the username, name and email: `PUT /api/v1/users/{id}` `{"username":"…","displayName":"…","email":"…","version":N}`. The email is required; `username` is optional (left out = unchanged). A new username must follow the username rule and not be taken in any case (409); it ends that user's sessions, so they sign in again with it. A Super Admin may edit their own details here.
- List and view: `GET /api/v1/users?q=&role=&enabled=&page=&size=&sort=`, and `GET /api/v1/users/{id}`.
- Nobody can change their own role or status, or reset their own password, here. The last active Super Admin can't be demoted or deactivated.

### Trying it with curl (local, plain HTTP)
```
curl -c jar -b jar http://localhost:8080/api/v1/auth/csrf
TOKEN=$(awk '$6=="XSRF-TOKEN"{print $7}' jar)
curl -c jar -b jar -H "X-XSRF-TOKEN: $TOKEN" -H "Content-Type: application/json" \
     -d '{"username":"<your-username-or-email>","password":"<your-password>"}' http://localhost:8080/api/v1/auth/login
curl -b jar http://localhost:8080/api/v1/auth/me
```
The login response sets a new `XSRF-TOKEN` cookie. Read it from the jar again before the next POST or PUT.

### Deployment checklist
The production setup (`compose.prod.yaml`, `Dockerfile.web`, `deploy/Caddyfile`) and its steps are in [DEPLOYMENT.md](DEPLOYMENT.md). It already covers the points below.
- HTTPS everywhere, `SESSION_COOKIE_SECURE=true` (the default).
- `CORS_ALLOWED_ORIGINS` set to the real frontend origin, or empty if the frontend is served from the same origin as the API.
- Bootstrap password removed from the environment once the first Super Admin exists.
- One backend instance, or sticky sessions plus a shared session store (not built). Sessions and the sign-in throttle are in memory.
- Behind a reverse proxy set `FORWARD_HEADERS_STRATEGY=native` (`server.forward-headers-strategy`; default `none`). Without it the per-address throttle sees only the proxy's address. The production compose sets it.

## Docker Commands
Validate configuration:
  docker compose config --quiet

Start services:
  docker compose up -d --build

Check services:
  docker compose ps

View service logs:
  docker compose logs --tail=100

Follow backend logs:
  docker compose logs -f backend

Stop services without deleting persistent volumes:
  docker compose down

Do not use docker compose down -v as routine cleanup. It deletes both persistent volumes: `postgres_data` (the database) and `agreement_files` (uploaded agreement PDFs). Never delete persistent data without explicit approval and a confirmed backup. Back the two volumes up together, because agreement rows point at files in `agreement_files`.

The backend image must be rebuilt (`docker compose up -d --build backend`) before the agreement endpoints work in Docker. The image creates the writable `/app/data/agreements` directory that the volume mounts over.

## Backend Commands (Windows PowerShell)
From the backend directory:
  .\mvnw.cmd test
  .\mvnw.cmd clean package

Use commands appropriate to the actual project and verify the available Maven goals and configuration before assuming they work.

## Frontend Commands
Inspect frontend/package.json and use the package manager matching the existing lockfile. Do not replace the lockfile or install a second package manager without approval.

From `frontend/`: `npm run build` (typecheck + production build), `npm run typecheck`, and `npm test` (Vitest, `vitest run`; unit tests next to the code as `*.test.ts`). The tests need no backend or database.

### Sample data (development only)
`frontend/scripts/seed-dev-data.ts` loads `frontend/scripts/business-data.ts` into the development database through the real REST API, so every business rule runs. It is not a migration and never runs on its own; don't point it at production.
- The data is a year of made-up but realistic business in the Anuradhapura area, from 1 December 2025 to 5 December 2026 (extended from 3 November on 2026-12-05):
  - 12 clients and 13 projects;
  - about 190 supplier invoices with FIFO stock issues;
  - Monday-to-Saturday attendance for 14 workers, with holidays, overtime and advances. The last two overtime entries are waiting for approval;
  - weekly wages paid up to the week of 23 Nov; the week of 30 Nov is still owed;
  - commissions, a write-off and a delay deduction.
- It is deterministic (fixed random seed), and it keeps its own stock count, so no issue takes more than the store holds.
- It needs the backend running and a Super Admin created through the bootstrap above. It signs in as that user, sets their name and email if given, and creates one Admin if asked to and that Admin doesn't exist yet.
- The repository is public, so the users' details come from the environment only, never from the script or the docs:
  - required: `SEED_SUPER_ADMIN_USERNAME`, `SEED_SUPER_ADMIN_PASSWORD`;
  - `SEED_ADMIN_USERNAME`, `SEED_ADMIN_PASSWORD`, `SEED_ADMIN_EMAIL` together, to create an Admin. Leave all three out to keep the users as they are;
  - optional: `SEED_SUPER_ADMIN_NAME`, `SEED_SUPER_ADMIN_EMAIL`, `SEED_ADMIN_NAME`, and `SEED_API` (default `http://localhost:8080`).
- Set those variables, then run `npx tsx scripts/seed-dev-data.ts` from `frontend/`.
- `tsconfig.scripts.json` type-checks `scripts/` with the Node types, and `npm run typecheck` includes it.
- It expects empty business tables. To reload, follow these steps in order:
  1. Back up the database (`pg_dump`) and the agreement files.
  2. `TRUNCATE … RESTART IDENTITY` every table except `app_users`, `security_events`, the settings tables and `flyway_schema_history`.
  3. Run the script.
- Things the API can't do, so a reload needs them afterwards:
  - A completed project's `actualCompletion` is the day the script runs. Set the real dates with SQL (see IMPLEMENTATION_STATUS.md, 2026-11-03). The delay deduction already uses the dataset's completion date.
  - Activity entries carry the run date.
- `src/data/seed.ts` is a separate, smaller demo set. Only the unit tests use it, through `createSeed()` and the store's `reset()`.
- History:
  - The first load (the old demo set) was on 2026-10-30.
  - On 2026-11-03 the owner had the development data reset and reloaded with this dataset. Users, security events, settings and the Flyway history were kept, and a `pg_dump` and the agreement files were taken first.
  - On 2026-12-05 the dataset was extended to 5 December 2026 and loaded once into a fresh local database to check it. The development database still holds the November load.

## Before Every Change
1. Inspect the relevant source and Git status.
2. Understand existing behavior.
3. Implement the smallest complete change.
4. Add or update tests.
5. Run relevant tests and builds.
6. Report what was verified and what was not.
7. Update implementation status and relevant documentation.

## Secrets and Destructive Operations
Do not commit .env or print its values. Do not run destructive database operations, remove volumes, reset migrations, or delete user files without explicit authorization.

## API and Database Changes
Keep API contracts compatible with the existing frontend or explicitly document required frontend changes. Add new Flyway migrations for schema changes. Never claim a migration or endpoint works unless it has been tested.

Pending migrations are applied by Flyway when the backend starts. `V2__suppliers_active.sql`, `V3__inventory_ledger_additions.sql`, `V4__inventory_fifo_cost_layers.sql`, `V5__users_roles_and_security_events.sql` and `V6__commission_voids_and_guards.sql` have not been applied to the development database yet; they run, in order, on the next backend start or rebuild. V5 adds the user roles and `security_events`. Existing users become `ADMIN`, and it stops (applying nothing) if two usernames differ only in case. After V5, nobody can use the API until a user exists: provision the first Super Admin (see "Authentication setup"). V6 adds commission voids and freezes confirmed arrangements; it stops (applying nothing) if a project has two live arrangements for the same recipient and role. V2 to V4 are additive (new columns with defaults or NULLs, new constraints, indexes, tables and triggers), so existing data is kept. V4 also inserts one FIFO layer per material that holds stock, and refuses to run, applying nothing, if any material's stock ledger does not reconcile (see DATABASE.md, "FIFO migration of existing data"). Before applying any migration to the development database, test it on a throwaway PostgreSQL 17 database, both fresh and with representative data.
## Backend Tests
Run the tests with JDK 25 against a throwaway PostgreSQL 17 container, never the development database. Point `DB_HOST`, `DB_PORT`, `POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD` at the container; environment variables override `.env`. Some integration tests commit for real (`integration/database/*`) and delete only the rows they created. `RevenueConcurrencyIntegrationTest`, `ExpenseConcurrencyIntegrationTest`, `InventoryConcurrencyIntegrationTest` and `PayrollConcurrencyIntegrationTest` briefly disable `trg_client_payments_guard`, `trg_expense_payments_guard`, `trg_stock_movements_immutable`, `trg_stock_cost_allocations_immutable` and the payroll guards (`trg_payroll_payments_guard`, `trg_payroll_lines_immutable`, `trg_payroll_line_costs_immutable`, `trg_advance_recoveries_immutable`, `trg_salary_advances_guard`) during their own cleanup, because those rows cannot otherwise be deleted. `UserAdministrationConcurrencyIntegrationTest` does the same with `trg_security_events_immutable`, deleting only the `sectest-*` users it created and their events. `CommissionConcurrencyIntegrationTest` lifts `trg_commission_payments_guard` and `trg_commission_arrangements_guard` to delete its own `COMTEST-*` project's commission rows. That is another reason these tests must never run against a database whose data matters.

Security tests sign in for real (`support.TestUsers`): they create users with a test-only password in the throwaway database, and call `POST /api/v1/auth/login`. Tests that only need "some Admin" use `@WithMockUser(roles = "ADMIN")`. Tests that fail sign-ins on purpose use a random client address, because the sign-in throttle is shared by the whole test context. Spring's `csrf()` test helper replaces the CSRF filter's token store for the rest of the context; `AuthApiIntegrationTest` puts the real cookie store back before testing the real cookie-to-header flow.

## Code Quality (SonarQube, local)
`mvn verify` also writes a JaCoCo coverage report to `backend/target/site/jacoco/jacoco.xml` (and `index.html` for a browser). SonarQube reads it from there by default.

To analyse the backend on a local SonarQube server (http://localhost:9000):
1. Start a throwaway PostgreSQL 17 container and point the `DB_*` / `POSTGRES_*` variables at it, exactly as for the backend tests above. Without that the tests run against the development database.
2. Put the SonarQube token in the `SONAR_TOKEN` environment variable. Never put it in the command line history, the repo, the docs or CI files.
3. From `backend/`, with JDK 25:
   ```
   mvn clean verify org.sonarsource.scanner.maven:sonar-maven-plugin:sonar -Dsonar.projectKey=Sonduru-Kedella-Backend "-Dsonar.projectName=Sonduru Kedella Backend" -Dsonar.host.url=http://localhost:9000
   ```

Reviewed and safe (mark them "Safe" in SonarQube rather than changing the code):
- `java:S2077` in `AuditQueries` and `ReportQueries`: the SQL is built only from fixed strings in the code, and every value is a named parameter.
- `java:S3330` in `SecurityConfig`: the CSRF cookie must be readable by JavaScript (the SPA sends it back as a header). The session cookie stays HttpOnly.
