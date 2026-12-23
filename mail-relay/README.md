# JobRadar mail relay

A small service that sends JobRadar's emails through Gmail SMTP. JobRadar calls it over HTTPS, so email works
even where the app's host blocks outgoing SMTP (Railway below the Pro plan does).

## Deploy on Render (free tier is fine)

1. New > Web Service, pick this repository.
2. Root Directory: `mail-relay`. Runtime: Node. Build command: `npm install`. Start command: `npm start`.
3. Environment variables:
   - `GMAIL_USER`: the Gmail address to send from.
   - `GMAIL_APP_PASSWORD`: a Gmail App Password (Google Account > Security > 2-Step Verification > App passwords).
   - `RELAY_SECRET`: a long random string, at least 24 characters. For example, the output of
     `node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"`.
   - `FROM_NAME` (optional): the sender name, default `JobRadar`.
4. Deploy, then open `https://<your-service>.onrender.com/health`. It should show `{"ok":true}`.

## Point JobRadar at it (on Railway)

- `MAIL_RELAY_URL=https://<your-service>.onrender.com`
- `MAIL_RELAY_SECRET=<the same RELAY_SECRET>`

Then use "Send me a test email" in JobRadar's Settings.

## Sleep

Render's free tier puts the service to sleep after about 15 minutes without requests, and waking it takes up to a
minute. JobRadar handles this:

- It pings `/health` when each scan starts, so the relay is awake by the time emails go out.
- It waits up to 90 seconds for a reply and retries once.
- An email that still fails is retried after the next scan.

The test email button can take up to a minute if the relay was asleep.

## Limits

A personal Gmail account sends about 500 emails a day. JobRadar sends at most one email per user per scan.
