# Deployment

How to run Sonduru Kedella Finance on a server. Local development is in
[DEVELOPMENT_WORKFLOW.md](DEVELOPMENT_WORKFLOW.md); this file is only about production.

## What runs

`compose.prod.yaml` starts three containers on one private network:

| Container | Image | Reachable from outside | Job |
| --- | --- | --- | --- |
| `web` | `Dockerfile.web` (Caddy 2.10) | yes, ports 80 and 443 | Serves the built React app, gets and renews the HTTPS certificate, sends `/api/*` to the backend |
| `backend` | `Dockerfile.backend` (Spring Boot, JRE 25) | no | The API. Runs the Flyway migrations on start |
| `postgres` | `postgres:17-alpine` | no | The database |

- The app and the API share one origin (`https://DOMAIN` and `https://DOMAIN/api/v1`), so there is no CORS and the session cookie works without extra settings.
- HTTP is redirected to HTTPS. The session and XSRF cookies are `Secure`, and responses carry HSTS, `X-Frame-Options: DENY`, `nosniff` and `no-referrer`.
- Actuator is not reachable from outside: only `/api/*` goes to the backend.
- The backend trusts `X-Forwarded-For` and `-Proto` from Caddy (`FORWARD_HEADERS_STRATEGY=native`; Tomcat only trusts private addresses). The real client address reaches the sign-in limits, the security events and the audit history.
- **One backend instance only.** Sessions and the sign-in limits live in its memory. A second instance would need sticky sessions and a shared session store, which aren't built.

Persistent data lives in four named volumes:
- `postgres_data`: the database;
- `agreement_files`: uploaded agreement and receipt PDFs;
- `caddy_data` and `caddy_config`: certificates.

Never run `docker compose ... down -v`: it deletes them. `postgres_data` and `agreement_files` belong together, because agreement rows point at the files.

## The server

- A Linux server or VM with Docker Engine and the Compose plugin. 2 GB RAM is enough to start with.
- A DNS name (for example `finance.example.lk`) whose A record points at the server.
- Ports 80 and 443 open to the internet. Caddy needs port 80 to prove the domain when it gets a certificate.

## First deployment

1. Put the repository on the server, at the commit you want to run.
2. Create the settings file:
   ```sh
   cp .env.production.example .env.production
   ```
   Fill in:
   - `DOMAIN` and `ACME_EMAIL`;
   - `POSTGRES_PASSWORD` (long and random; for example `openssl rand -base64 24`);
   - the four `BOOTSTRAP_SUPER_ADMIN_*` values for the first Super Admin.

   `.env.production` is git-ignored. Never commit it, and never put secrets in `VITE_*` variables.
3. Build and start:
   ```sh
   docker compose -f compose.prod.yaml --env-file .env.production up -d --build
   docker compose -f compose.prod.yaml --env-file .env.production logs -f backend
   ```
   On the first start Flyway creates the whole schema. The default lists (units, payment methods, expense categories) and settings (company name, 20% commission pools, wages, Saturday payday) come with it, and the bootstrap creates the Super Admin. Wait for `Started SonduruKedellaBackendApplication`.
4. Open `https://DOMAIN` and sign in as the Super Admin.
5. Remove `BOOTSTRAP_SUPER_ADMIN_PASSWORD` from `.env.production` (leave it empty), then recreate the backend:
   ```sh
   docker compose -f compose.prod.yaml --env-file .env.production up -d backend
   ```
   The bootstrap never runs again once a Super Admin exists, but the password shouldn't sit in a file.
6. In the app:
   - check Settings (company details, wages and payday, commission pools, the lists);
   - add the users, each with their role and pages. Each new user sets their own password on their first sign-in.

### Production starts empty

The production database has no sample data. Never run `frontend/scripts/seed-dev-data.ts` against it: it loads made-up business data through the API. Enter the real clients, projects, suppliers, materials and employees in the app. Never copy the development database into production either: it holds sample data and test accounts.

## Updating to a new version

```sh
git pull                      # or check out the release commit
docker compose -f compose.prod.yaml --env-file .env.production up -d --build
```

- The backend applies any new Flyway migrations as it starts. Watch the log for `now at version vNN`.
- Migrations are forward-only. Take a copy of the database before an update that adds one; backups are not set up yet.
- Sessions are in memory, so everyone is signed out when the backend restarts.

## Everyday commands

```sh
docker compose -f compose.prod.yaml --env-file .env.production ps
docker compose -f compose.prod.yaml --env-file .env.production logs --tail=200 backend
docker compose -f compose.prod.yaml --env-file .env.production restart backend
docker compose -f compose.prod.yaml --env-file .env.production stop     # keeps all data
```

## Not set up yet

- **Backups** of `postgres_data` and `agreement_files`. The owner decided on 2026-11-30 to leave this for later. Until then, a failed disk or a mistaken `down -v` loses everything.
- Monitoring and alerts. Logs go to Docker's log (`docker compose logs`).

## Checked

Tried on 2026-12-04 on a development machine, as project `sk-prodtest` with `DOMAIN=localhost`. Caddy then uses its own local certificate.
- HTTP redirects to HTTPS (308), and the app loads over HTTPS.
- `/api/v1` answers through Caddy. The XSRF cookie is `Secure; SameSite=Lax`.
- HSTS and `X-Frame-Options` are sent. `/actuator/*` from outside gets the app page, not actuator.
- On a fresh database the bootstrap Super Admin signed in over HTTPS and had no business data.
- The security event recorded the client address, not Caddy's.

A real domain with a Let's Encrypt certificate has not been tried yet.
