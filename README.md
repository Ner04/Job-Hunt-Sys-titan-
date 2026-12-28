# jobHunt by sys titan

Finds jobs on company boards, fills in application forms with you, tracks every application, reads job replies from Gmail and reminds you of deadlines.

## Run it on your Mac

Needs Java 21 and Maven. With SDKMAN: `sdk install java 21-tem` and `sdk install maven`.

    ./run.sh

The first run downloads libraries and builds, then opens the app. On Windows use `run.bat`.

Until email is set up, **the six-digit codes appear in the Terminal window**, not in your inbox.

## Send the codes by email

    cp .env.example .env

Fill in the SMTP lines and run again. For Gmail: `SMTP_HOST=smtp.gmail.com`, `SMTP_PORT=465`, your address as
`SMTP_USER`, `MAIL_FROM` and `SUPPORT_EMAIL`, and an app password (not your normal password) as `SMTP_PASSWORD`.
Before selling, move to an email service with your own domain.

## Continue with Google

1. Open console.cloud.google.com, create a project and fill in the Google Auth Platform pages (app name, your email, External).
2. Under Clients, create a client of type **Desktop app**.
3. Copy its id and secret into `.env` as `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`, then run `./run.sh` again.
4. Under Audience, add your own address as a test user, or publish the app so that anyone can sign in.

Sign-in only asks for name and email. Connecting Gmail is a separate step with its own permission, and that one
needs Google's review before the public can use it (`deploy/README.md`).

## Start Applying

Save the jobs you like, then press **Start Applying**. jobHunt opens each form in a separate Chrome or Edge window with its own
profile, fills in what your profile and saved answers say, and asks you about anything else. **Nothing is sent until you press
Send application** for that one job. Only a "thank you" page from the company counts as sent; anything unclear is shown to you.

- It fills in **Greenhouse** forms. For Lever and Ashby jobs, open the job page, apply there and press *I applied*.
- It never answers a "prove you are human" check. It stops and asks you to do that part in the browser window.
- Salary, personal questions, long answers and questions about one company are asked every time.
- The code: `Applier` runs the queue, `Form` decides the answers and types them in, `Browser` drives the window.

## The parts

| Folder | What it is |
|---|---|
| `server/` | Accounts (sign-up, email codes, login, tokens) and the recruiter contacts. Runs on a small server later; on your Mac for now |
| `desktop/` | The app: job search, tracker, Gmail, reminders, reports. Runs on each person's computer |
| `deploy/` | Files and steps for putting the server online |
| `web/` | The screens, in React and TypeScript. `npm install && npm run build` puts them into `desktop/` |

After changing anything in `web/`, build it and run `./run.sh` again. The built screens are already included,
so you only need Node to change them. For live changes, keep `./run.sh` going and use `npm run dev`.

## How sign-in works

1. Sign-up stores nothing as an account until the emailed code is right. Codes last 10 minutes and allow 5 tries.
2. Passwords are stored as PBKDF2 hashes (600,000 rounds).
3. The server gives the app a 15-minute access token (JWT, ES256) and a 30-day refresh token that works once.
   If an old refresh token is used again, that session ends everywhere.
4. The app keeps the tokens in a private file. The page gets only an HttpOnly cookie.
5. The app checks the token with the server's public key, so it also opens offline for up to 30 days.
6. Resetting the password signs out every device.
7. With Google, the server swaps Google's one-time code itself, so the app cannot claim to be someone else.
   A Gmail or Google Workspace address joins the account that already uses it. Other addresses use a password.

`server-data/signing.key` signs every token. Back it up and never share or commit it.

## Where data lives

| | Mac | Windows |
|---|---|---|
| Tracker and mail findings | `~/Library/Application Support/JobHunt` | `%LOCALAPPDATA%\JobHunt` |
| Gmail app password | Keychain | Encrypted for your Windows user |
| Accounts | `server-data/accounts.db` | same |
| Recruiter contacts and plans | `server-data/recruiters.db` | same |

## First sign-in

1. **About you:** resume (PDF or .docx) and LinkedIn, GitHub and portfolio links.
2. **Is this right?** What the resume said, to check and correct.
3. **Which jobs:** role, years, skills and places, suggested from the resume.

`Resume` reads the file on the person's own computer, with rules and no AI. The links are saved, not opened.
Everything can be changed later under Profile and Settings.

## Tests

`mvn verify` runs them, and `./run.sh` runs them whenever it rebuilds. When an email is read wrongly, add it to
`MailRulesTest` (with names changed) and fix the rule in `MailRules`. For resumes it is `ResumeTest` and `Resume`.

## Going live

`deploy/README.md` covers recruiter contacts, the online server, Google sign-in, signed installers and updates.
