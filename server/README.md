# The server of Hamrah

Accounts, groups, synchronisation and Rafiq need a [Supabase](https://supabase.com) project of your own. The app works without it.

## 1. Project and database

1. Create a new project. Choose a region near to your people, for example Mumbai for South Asia. Keep the database password to yourself.
2. Open **SQL Editor**, paste the whole of [`schema.sql`](schema.sql) and run it. It creates the tables, the rules, the functions and a
   private place for files. It can be run again after an update.
3. Check under **Database → Tables**, schema `hamrah`, that the tables are there. The schema is closed from outside on purpose: do not
   add it to the exposed schemas of the API.

## 2. Sign-in with Google

1. In the [Google Cloud console](https://console.cloud.google.com) create a project and its consent screen. Only name and mail address are asked for.
2. Create an **OAuth client ID** of the type *Web application*. As redirect address enter the one that Supabase shows under
   **Authentication → Providers → Google**, `https://<project>.supabase.co/auth/v1/callback`.
3. Enter client ID and client secret in Supabase. The secret stays there.
4. Under **Authentication → URL Configuration** add the redirect address `app.hamrah.prayer://signed-in`.

## 3. The app

Copy `hamrah.example.properties` to `hamrah.properties` and fill in the address of the project and its **publishable** key. Never use the
secret or `service_role` key there: everything inside an app can be read by whoever has it.

## 4. Rafiq, optional

Deploy `functions/rafiq` as an Edge Function (`supabase functions deploy rafiq`) and set at least one service under
**Edge Functions → Secrets**. The names are in the head of [`functions/rafiq/index.ts`](functions/rafiq/index.ts). A service is used only
while you confirm that its plan costs nothing. Mind the terms of these services on age and country.

`functions/reminders` is written but not in use, because it needs a mail service.

## 5. Sign-in with a code by mail, optional

The mail service built into Supabase sends only a few messages an hour. Set up your own under **Authentication → SMTP**, put `{{ .Token }}`
into the template, then set `signIn.email=true` in `hamrah.properties`.

## What the server knows

| Knows | Cannot read |
|---|---|
| Account and mail address, chosen name and figure | Prayers, fasts, health, notes: sealed on the phone |
| Groups and who is in them | Which kind of record a row holds: names are disguised |
| Titles and state of a khatm or a common goal | What one person shares with another |
| Times and sizes | Gifts and files |

## Limits

They stand in the table `hamrah.limits` and can be changed with an `update`, for example the number of members in a group.
A free project of Supabase pauses after a week without use and has 500 MB for the database and 1 GB for files.

## Tests

```sh
node --test server/functions/rafiq/index.test.mjs server/functions/reminders/index.test.mjs
```

[`tests/rules.sql`](tests/rules.sql) tries the rules of the database with four invented people: what a stranger, a member, an admin, a child and
somebody without an account may do. Paste it into the SQL editor after `schema.sql` and run it. It ends with an error on purpose, which undoes
everything it did; the message has to read `RULES: 44 passed, failed: none`.
