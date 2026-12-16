# JobRadar

JobRadar watches job boards for you. Tell it what kind of job you want, and it checks for new postings every 30 minutes, shows the ones that match, and emails you when new matches turn up. If you upload your resume (PDF or Word), an AI model (gpt-oss-120b, run on Groq) gives every match a 0–100 fit score with a one-line reason.

## What it does

- **Sign in with Google.** No new password to remember.
- **Saved searches.** Each search has:
  - **Keywords**, e.g. `backend`, `python`, `django`. A keyword in the job title counts for more than one in the description.
  - **Match mode.** *Any keyword* matches jobs that mention at least one keyword (more results). *All keywords* matches only jobs that mention every keyword (fewer, closer results).
  - **Location**, e.g. `Lagos`, `Nigeria`, `EMEA`, plus an option to include remote jobs open to anyone.
  - **Words to exclude**, e.g. `senior`, `php`.
  - **Company job sites** (optional, up to 5). Paste a company's careers page or its Greenhouse, Lever or Ashby job board link. JobRadar checks each link before saving the search. The page suggests open job boards and the boards you used most recently, so you can add them in one tap.
- **Dashboard.** Your newest and best matches, search and match counts, and setup steps for new users. On phones, a floating **Create search** button takes you straight to a new search.
- **Email alerts.** New matches are emailed to your Google address. You can turn them off in Settings.
- **AI fit scores.** Upload your resume (PDF, .docx or .doc, up to 5 MB) in Settings, and the AI scores each match against it.
- **LinkedIn shortcut.** LinkedIn can't be searched automatically, so each saved search gets a ready-made LinkedIn search link instead.

## Where the jobs come from

| Source | Notes |
|---|---|
| Remotive, Arbeitnow, Remote OK | Free public job feeds, always on. |
| Adzuna | Many countries. Optional, needs a free API key. |
| Company boards on Greenhouse, Lever and Ashby | Only for searches that list company job sites. |

LinkedIn, Indeed, Glassdoor, Google Careers, ZipRecruiter and Monster are not supported. They have no public jobs API and don't allow automated searching.

## Running it yourself

### What you need

- **Java 21**. Maven isn't needed: the project includes the Maven wrapper (`mvnw`).
- **PostgreSQL**. The easiest way is Docker: `app/compose.yaml` starts a ready-made database.
- **A Google OAuth client** for sign-in (free, set up below).
- Optional: a **Groq API key** (free at console.groq.com) for AI scores, a **Gmail account with an App Password** for email alerts, and an **Adzuna key**.

### 1. Start the database

```sh
cd app
docker compose up -d
```

This starts Postgres with database `jobradar`, user `jobradar` and password `jobradar`.

### 2. Create the Google sign-in client

1. Open [Google Cloud Console → Credentials](https://console.cloud.google.com/apis/credentials).
2. Choose **Create credentials → OAuth client ID → Web application**.
3. Under **Authorized redirect URIs**, add `http://localhost:8080/login/oauth2/code/google`.
4. Copy the **Client ID** and **Client secret**.

### 3. Set the environment variables

| Variable | Required | What it is |
|---|---|---|
| `GOOGLE_CLIENT_ID` | Yes | From step 2 |
| `GOOGLE_CLIENT_SECRET` | Yes | From step 2 |
| `DB_URL` | Yes, with Docker | `jdbc:postgresql://localhost:5432/jobradar` |
| `DB_USERNAME` | Yes | `jobradar` with Docker |
| `DB_PASSWORD` | Yes | `jobradar` with Docker |
| `GROQ_API_KEY` | No | Turns on AI fit scores |
| `MAIL_USERNAME` | No | Gmail address that sends the alerts |
| `MAIL_PASSWORD` | No | A Gmail [App Password](https://myaccount.google.com/apppasswords), not your normal password |
| `ADZUNA_APP_ID`, `ADZUNA_APP_KEY` | No | Free key from [developer.adzuna.com](https://developer.adzuna.com/) |
| `ADZUNA_COUNTRY` | No | Two-letter country code for Adzuna, default `gb` |

For example, in PowerShell (these last only for that terminal window):

```powershell
$env:GOOGLE_CLIENT_ID = "....apps.googleusercontent.com"
$env:GOOGLE_CLIENT_SECRET = "..."
$env:DB_URL = "jdbc:postgresql://localhost:5432/jobradar"
$env:DB_USERNAME = "jobradar"
$env:DB_PASSWORD = "jobradar"
```

On macOS or Linux, use `export NAME=value` instead.

### 4. Run the app

```sh
cd app
./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run
```

Then open <http://localhost:8080> and sign in with Google.

Other settings, such as how often to scan and the AI model, are in `app/src/main/resources/application.yaml`.

## Troubleshooting

- **Google shows "Error 401: invalid_client".** Google doesn't recognise the client ID the app sent. Check that `GOOGLE_CLIENT_ID` matches the Client ID in Google Cloud Console exactly. If you set it as a system variable, restart your terminal or editor so it picks up the new value.
- **Google shows "redirect_uri_mismatch".** Add `http://localhost:8080/login/oauth2/code/google` to the OAuth client's authorized redirect URIs.
- **No emails arrive.** Use **Send test email** in Settings. For Gmail, `MAIL_PASSWORD` must be an App Password, and the alerts may land in spam at first.
- **A job site link is rejected.** JobRadar only reads public Greenhouse, Lever and Ashby boards, or careers pages that link to one. Try the company's board link directly, e.g. `jobs.lever.co/palantir`.

## Built with

Java 21, Spring Boot 4 (web, security with Google OAuth2, JPA), PostgreSQL, Thymeleaf, and Groq's OpenAI-compatible API for AI scoring (gpt-oss-120b).
