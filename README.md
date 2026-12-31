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
   While the app is in "Testing", Google ends the Gmail connection after seven days, so you connect it again each week until the app is published.

The code is in `account/`: `Google` in the app opens Google in your browser, `GoogleSignIn` on the server checks who signed in.
Disconnecting Gmail, or deleting the account, also cancels the permission at Google.

Sign-in only asks for name and email. Connecting Gmail is a separate step with its own permission, and that one
needs Google's review before the public can use it (`deploy/README.md`).

## Start Applying

Save the jobs you like, then press **Start Applying**. jobHunt opens each form in a separate Chrome or Edge window with its own
profile, fills in what your profile and saved answers say, and asks you about anything else. **Nothing is sent until you press
Send application** for that one job. Only a "thank you" page from the company counts as sent; anything unclear is shown to you.

- It fills in **Greenhouse, Lever and Ashby** forms. For SmartRecruiters and Workday jobs, open the job page, apply there and press *I applied*.
- It attaches the resume that fits the job. Add others under Profile, with the words that say what each one is for, such as "payments, fintech".
- It stops at the limit you set for one company under Settings, such as Amazon: 10.
- Privacy notices and other terms are asked every time and never remembered.
- It never answers a "prove you are human" check. It stops and asks you to do that part in the browser window.
- Salary, personal questions, long answers and questions about one company are asked every time.
- The code is in `desktop/.../applying/`: `Applier` runs the queue, `Question` decides the answers, a `Form` types them in
  (`GreenhouseForm`, or `PageForm` for Lever and Ashby) and `Browser` drives the window.

Companies on Workday are added with the link to their careers page. Workday has no public documentation for its job list, so that part can
stop working if Workday changes its site. The app reads it once a day, slowly, and opens at most 60 jobs for a company.

## Codes by email

Signing up and "Forgot password" send a six-digit code. Until email is set up, the code is printed in the Terminal window instead.
To send real emails, fill these in `.env` and start again. For Gmail, make an app password at myaccount.google.com/apppasswords
(it needs 2-Step Verification) and write it without spaces:

```
SMTP_HOST=smtp.gmail.com
SMTP_PORT=465
SMTP_USER=you@gmail.com
SMTP_PASSWORD=sixteenletters
MAIL_FROM=you@gmail.com
SUPPORT_EMAIL=you@gmail.com
```

The server says in its window whether email works. Gmail is fine for testing; use a proper email service before real users arrive.

## Emails

- **From a post:** paste a hiring post. jobHunt finds the address, role, years and warning signs, and drafts the email.
- **Ask for a referral:** an email, or a message or 300-letter note to copy into LinkedIn. jobHunt never opens LinkedIn itself.

You press Send on every email. It goes out from your own Gmail with the resume attached, lands in your tracker, and sets a reminder to
follow up. At most 25 go out in a day. Without AI the drafts come from a plain template. The code is in `desktop/.../outreach/`.

## AI drafts and the token counter

When a form asks an open question, such as "Why do you want to join us?", Claude can write a first draft from your resume.
You check and change it before it goes on the form.

1. Make an API key at platform.claude.com. It needs API credit, which is separate from a Claude Pro plan. Max and Team plans include some each month.
2. Put it in `.env` as `CLAUDE_API_KEY` and run `./run.sh` again. Never share or commit it.
3. Open **AI usage** in the app and turn drafts on.

**AI usage** shows the tokens sent and written, and the cost, for today, this month, all time and every single use.
`AI_USES_PER_MONTH` limits each person and `AI_BUDGET_USD` limits everyone together. For the total over all accounts:
`java -jar server/target/app/jobhunt-server.jar ai report`

The key stays on the server. Name, email, phone and links are not sent. Prices are written in `server/.../ai/Claude.java`.

## Folder structure

There are two programs and one set of screens. Each feature has its own folder, with the same name in every part.

```
jobhunt/
├── server/                  runs online, shared by everyone (on your Mac for now)
│   └── app/jobhunt/server/
│       ├── account/         sign up, login, email codes, Google, tokens
│       ├── recruiters/      recruiter contacts and monthly limits
│       ├── ai/              drafts from Claude, tokens, costs and limits
│       ├── notification/    emails we send
│       ├── database/        the connection and backups
│       ├── common/          settings from .env, errors, rate limits
│       └── Main.java        start-up and the list of web addresses
│
├── desktop/                 runs on each person's computer
│   └── app/jobhunt/
│       ├── applying/        the run and the browser window
│       │   └── forms/       questions, answers, Greenhouse, Lever and Ashby forms
│       ├── jobs/            job boards, search, matching, companies
│       ├── tracker/         applications, history, CSV, what works
│       ├── ai/              asks the server for drafts, on or off
│       ├── outreach/        emails to recruiters, referral messages
│       ├── profile/         resumes, details, saved answers
│       ├── mail/            Gmail, email rules, the inbox
│       ├── notification/    alerts, reminders, daily report
│       ├── account/         sign-in on this computer, stored keys
│       ├── database/        the connection, every table, backups
│       ├── common/          the person's settings
│       └── app/             start-up, the local web API
│
├── web/src/                 the screens, in React and TypeScript
│   ├── features/            ai, applying, jobs, tracker, profile, mail, outreach, notification,
│   │                        account, recruiters, today, settings
│   ├── shared/              API calls, types, buttons and cards
│   └── styles/              colours and layout
│
├── deploy/                  files and steps for putting the server online
└── docs/                    architecture drawing, folder rules
```

The Java code sits under `src/main/java` in `server/` and `desktop/`, and its tests are in the same folders under `src/test/java`.
`docs/folders.md` has the rules, and says where new things such as payment go.

## Changing the screens

After changing anything in `web/`, run `npm install && npm run build` there and run `./run.sh` again. The built screens are already included,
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
| AI use: tokens and costs | `server-data/ai.db` | same |
| Recruiter contacts and plans | `server-data/recruiters.db` | same |

## First sign-in

1. **Your resume:** a PDF or .docx file, or fill in the details by hand.
2. **Your details:** what the resume said, to check and correct: contact, links, work, education and skills.
3. **Jobs to find:** kind of work, years, salary, type of company, industry and places.

`Resume` reads the file on the person's own computer, with rules and no AI. The links are saved, not opened.
Everything can be changed later under Profile and Settings.

## Tests

`mvn verify` runs them, and `./run.sh` runs them whenever it rebuilds. When an email is read wrongly, add it to
`MailRulesTest` (with names changed) and fix the rule in `MailRules`. For resumes it is `ResumeTest` and `Resume`.

## Going live

`deploy/README.md` covers recruiter contacts, the online server, Google sign-in, signed installers and updates.
