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

The production database has no sample data. Never run `frontend/scripts/seed-dev-data.ts` against it: it loads made-up business data through the API.

**Exception, 2026-12-05 (owner decision):** the live AWS server is used as a demo for now. The owner had the sample dataset (1 Dec 2025 to 5 Dec 2026) loaded into it through the API, and the seven completed projects' `actual_completion` set with SQL afterwards. Before the business starts using it for real, the database must be emptied (all business tables, or a fresh `postgres_data` volume). That deletes data, so ask the owner first. Sample data and real data must never be mixed. Enter the real clients, projects, suppliers, materials and employees in the app. Never copy the development database into production either: it holds sample data and test accounts.

## Updating to a new version

```sh
git pull                      # or check out the release commit
docker compose -f compose.prod.yaml --env-file .env.production up -d --build
```

- The backend applies any new Flyway migrations as it starts. Watch the log for `now at version vNN`.
- Migrations are forward-only. Take a copy of the database before an update that adds one; backups are not set up yet.
- Sessions are in memory, so everyone is signed out when the backend restarts.

## AWS EC2 with automatic deploys from GitHub

Every push to `main` runs `.github/workflows/deploy.yml`:
1. **Tests.** The backend suite runs against a throwaway PostgreSQL. The frontend runs Vitest and the production build. If anything fails, nothing is deployed.
2. **Images.** The backend and web images are built and pushed to GitHub Container Registry as `ghcr.io/<owner>/sonduru-kedella-backend` and `-web`, tagged with the commit and `latest`.
3. **Deploy.** Over SSH the workflow:
   - copies `compose.prod.yaml` to `~/sonduru-kedella` on the server;
   - logs the server in to GHCR with the job's short-lived token;
   - pulls that commit's images and runs `up -d --no-build`;
   - logs out again.

   The backend applies any new migrations as it starts. The server never builds anything: a 1 GB instance is too small for the Maven and Vite builds.

Only one deploy runs at a time. It can also be started by hand from the Actions tab ("Run workflow").

### One-time setup

1. **EC2 instance.**
   - Ubuntu Server 24.04 LTS, a free-tier-eligible type (t2.micro or t3.micro, 1 GB RAM), 20–30 GB gp3 disk.
   - Check the current free-tier terms in the AWS console. They changed in 2025, and public IPv4 addresses are charged.
2. **Security group.** Allow inbound:
   - 22 from anywhere. GitHub's runners connect from addresses that change on every run, so "My IP" times out the deploy. The Ubuntu image only accepts keys (`PasswordAuthentication no`), so an open port 22 can't be guessed into;
   - 80 and 443 from anywhere.
3. **Elastic IP.** Attach one, so the address survives restarts.
4. **DNS name.**
   - Your domain: point its A record at the Elastic IP and use it as `DOMAIN`.
   - No domain: use `<ip-with-dashes>.sslip.io` (for example `13-250-1-2.sslip.io`). It resolves to that IP, and Caddy gets a real certificate for it.
5. **On the server**, as the default `ubuntu` user. First, swap, since 1 GB isn't enough on its own:
   ```sh
   sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
   echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
   ```
   Then Docker Engine and the Compose plugin:
   ```sh
   curl -fsSL https://get.docker.com | sudo sh
   sudo usermod -aG docker ubuntu        # sign out and back in afterwards
   ```
   Then the production settings. Fill them in as under "First deployment", step 2:
   ```sh
   mkdir -p ~/sonduru-kedella && cd ~/sonduru-kedella
   nano .env.production
   chmod 600 .env.production
   ```
6. **A key just for GitHub Actions.** On your own computer:
   ```sh
   ssh-keygen -t ed25519 -f sonduru-deploy -C github-actions -N ""
   ```
   Append `sonduru-deploy.pub` to `~/.ssh/authorized_keys` on the server. Then get the server's host key:
   ```sh
   ssh-keyscan -t ed25519 <server address>
   ```
7. **GitHub secrets.** Under Settings → Secrets and variables → Actions, as repository secrets or secrets of the `production` environment:
   - `EC2_HOST`: the Elastic IP or DNS name;
   - `EC2_USER`: `ubuntu`;
   - `EC2_SSH_KEY`: the whole private key file `sonduru-deploy`;
   - `EC2_KNOWN_HOSTS`: the line `ssh-keyscan` printed.

   Then delete the private key from your computer, or keep it somewhere safe.
8. **First deploy.** Push to `main`, or run the workflow by hand. When it is green:
   - open `https://DOMAIN` and sign in as the bootstrap Super Admin;
   - then remove the bootstrap password from `.env.production` ("First deployment", step 5).
9. **Image visibility.** In GitHub, under your profile → Packages, check that both images are **Private**. The server logs in to pull them.

### Memory on a 1 GB server

`compose.prod.yaml` gives each container a limit, and the backend runs with the serial garbage collector and a heap of 70% of its limit:

| Container | Limit | Seen on 2026-12-04 after start-up |
| --- | --- | --- |
| backend | 640 MB | about 340 MB |
| postgres | 256 MB | about 42 MB |
| web | 96 MB | about 24 MB |

With the 2 GB swap that fits a 1 GB instance. If the backend restarts with out-of-memory errors under real use, move to a 2 GB instance (t3.small, not free).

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

First real deploy on 2026-12-04: a t3.micro in ap-southeast-2 with an Elastic IP and `DOMAIN=<ip>.sslip.io`, deployed by the workflow.
- Caddy got a Let's Encrypt certificate. HTTP redirects to HTTPS, and the certificate verifies.
- Flyway applied all 16 migrations, and the bootstrap Super Admin was created.
- Memory after start-up: backend about 294 MB, postgres about 59 MB, web about 24 MB; about 190 MB of swap in use.
- The same day `DOMAIN` moved to a free DuckDNS name (`<name>.duckdns.org`, pointed at the Elastic IP). Only `DOMAIN` in `.env.production` changed, then `up -d web`, and Caddy got the new certificate on its own. The Elastic IP never changes, so no DuckDNS update script is needed.
