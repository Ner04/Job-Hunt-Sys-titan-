# Where things live

There are two programs and one set of screens. A feature has the same name in all of them.

    server/   app/jobhunt/server/    runs online, shared by everyone
      account/        sign up, login, email codes, Google, tokens
      recruiters/     recruiter contacts and monthly limits
      ai/             drafts from Claude (Claude), tokens, costs and limits (Ai)
      notification/   emails we send
      database/       the connection and backups
      common/         settings from .env, errors, rate limits
      Main            start-up and the list of web addresses

    desktop/  app/jobhunt/           runs on each person's computer
      applying/       the run (Applier) and the browser window (Browser)
        forms/        questions and answers (Question), Greenhouse (GreenhouseForm), Lever and Ashby (PageForm, resources/forms)
      jobs/           job boards, search, matching, companies
      tracker/        applications, history, CSV, what works
      ai/             asks the server for drafts, on or off
      outreach/       emails to recruiters, referral messages
      profile/        resume reading, several resumes, details, saved answers
      mail/           Gmail, email rules, the inbox
      notification/   alerts, reminders, daily report
      account/        sign-in on this computer, Google, stored keys
      database/       the connection, every table (Schema), backups
      common/         the person's settings
      app/            start-up, the local web API, one person's workspace

    web/src/                         the screens
      features/       ai, applying, jobs, outreach, tracker, profile, mail, notification, account, recruiters, today, settings
      shared/         API calls, types, dates and words, buttons and cards
      styles/         colours (theme), then everything else

## Rules

1. A feature owns its data. Queries sit in that feature (`JobStore`, `Applications`, `MailStore`, `Answers`, `Reminders`). `database/` only holds the connection and the tables.
2. New tables and columns go into `Schema`, in a way that also works on a file made by an older version.
3. Features never import from `app/`. `app/Stores` puts the parts together and hands each feature only what it needs.
4. Something stays private to its folder until another folder needs it.
5. Tests sit in the same folder as the code they test.
6. No empty folders. Make one when its first file exists.

## Where new things go

| New thing | Place |
|---|---|
| Payment: plans, checkout, invoices | `server/.../payment/` and `web/src/features/payment/`. The desktop app only asks the server whether a plan is active |
| Forms of another job board | `desktop/.../applying/forms/`: a class that is a `Form`, and its name in `Boards.CAN_FILL` |
| Another job board | `desktop/.../jobs/Boards` |
| Receipts and other emails | `server/.../notification/` |
| Phone or desktop alerts | `desktop/.../notification/` |
