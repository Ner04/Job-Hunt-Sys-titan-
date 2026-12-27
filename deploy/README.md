# Going live

## 1. Account server

You need a small Linux server with Docker, and a domain name pointing to it.

    cd deploy
    cp server.env.example server.env     # fill it in
    DOMAIN=accounts.example.com docker compose up -d --build
    curl https://accounts.example.com/health

- **Backups:** the server keeps 14 daily copies in its data volume, under `backups/`. Copy them and `signing.key`
  to another place every day; a copy on the same machine does not survive losing that machine.
- **Monitoring:** point any uptime checker at `/health`. It also checks the database.
- **Problem reports** go to `SUPPORT_EMAIL`.

## 2. Google sign-in for Gmail

1. In Google Cloud, create a project, turn on the Gmail API and set up the consent screen.
2. Add the scope `https://mail.google.com/`. Link to `/privacy` and `/terms` on your server.
3. Create an OAuth client of type **Desktop app** and put its id and secret in `server.env`.
4. While the app is in testing, only the test users you list can connect, and Google ends their access after 7 days.
5. Before the public can use it, submit it for Google's review of restricted scopes.

## 3. Installers

Set `JOBHUNT_SERVER` as a GitHub Actions variable, then run the **Installers** workflow.
To sign them, add these secrets. Without them the installers still build, but both systems warn people.

| Secret | What it is |
|---|---|
| `MAC_CERT_P12`, `MAC_CERT_PASSWORD` | Developer ID Application certificate, base64, and its password |
| `MAC_SIGN_IDENTITY` | Name in the certificate, such as `Your Name (TEAMID)` |
| `APPLE_ID`, `APPLE_TEAM_ID`, `APPLE_APP_PASSWORD` | For Apple's notarisation |
| `WIN_CERT_PFX`, `WIN_CERT_PASSWORD` | Code-signing certificate, base64, and its password |

Many Windows certificates now come on a hardware key or cloud service. Those need the seller's own signing step instead.

## 4. Telling people about an update

Raise the version with `APP_VERSION`, build, upload the installers, then put a filled-in copy of `release.example.json`
into the data volume as `release.json`:

    docker compose cp release.json accounts:/data/release.json

The app checks every hour and shows a download link. It does not install by itself.

## 5. Recruiter contacts

They live in their own file, `recruiters.db`, beside `accounts.db`. Start from `recruiters.example.csv`.

    docker compose cp recruiters.csv accounts:/tmp/recruiters.csv
    docker compose exec accounts java -jar /app/jobhunt-server.jar recruiters import /tmp/recruiters.csv
    docker compose exec accounts java -jar /app/jobhunt-server.jar recruiters plan someone@example.com 30
    docker compose exec accounts java -jar /app/jobhunt-server.jar recruiters report

On your own computer, from the project folder, it is `java -jar server/target/app/jobhunt-server.jar recruiters ...`

- Payments are not built. Switch the plan on by hand with `recruiters plan`.
- `source` is required: the public page, or `permission ...`. Personal addresses and LinkedIn pages are refused.
- When a recruiter asks to be left out, run `recruiters remove EMAIL`. A later import cannot bring them back.

## 6. Before the public

- Ask the lawyer about selling access to recruiters' contact details, in India and wherever the recruiters live.

- Have a lawyer check `privacy.html` and `terms.html` in `server/src/main/resources`. They are drafts.
- Check that the name is free to use.
- Install each installer on a clean Mac and a clean Windows computer, and restart to check that reminders come back.
