// JobRadar mail relay: takes an email over HTTPS and sends it through Gmail SMTP.
// For hosts that block outgoing SMTP (like Railway below Pro): the app calls this instead of Gmail.
//
// Environment:
//   GMAIL_USER          the Gmail address to send from, e.g. you@gmail.com
//   GMAIL_APP_PASSWORD  a Gmail App Password (Google Account > Security > App passwords), not your normal password
//   RELAY_SECRET        a long random string; the app sends it as "Authorization: Bearer <secret>"
//   FROM_NAME           optional display name, default "JobRadar"
//   PORT                set by Render
//
// Endpoints:
//   GET  /health  200 when up. The app calls it at the start of each scan to wake the service from sleep.
//   POST /send    {"to", "subject", "text", "html"} -> 200 {"ok": true, "id"} or an error with {"error"}

const http = require('node:http');
const crypto = require('node:crypto');
const nodemailer = require('nodemailer');

const { GMAIL_USER, GMAIL_APP_PASSWORD, RELAY_SECRET } = process.env;
const FROM_NAME = process.env.FROM_NAME || 'JobRadar';
const PORT = Number(process.env.PORT) || 8080;
const MAX_BODY = 1024 * 1024;   // 1 MB is plenty for a digest of 50 jobs

if (!GMAIL_USER || !GMAIL_APP_PASSWORD || !RELAY_SECRET || RELAY_SECRET.length < 24) {
    console.error('Set GMAIL_USER, GMAIL_APP_PASSWORD and RELAY_SECRET (at least 24 characters).');
    process.exit(1);
}

const transporter = nodemailer.createTransport({
    host: 'smtp.gmail.com',
    port: 465,
    secure: true,
    auth: { user: GMAIL_USER, pass: GMAIL_APP_PASSWORD.replace(/\s+/g, '') },   // Google shows it with spaces
    connectionTimeout: 15_000,
    greetingTimeout: 15_000,
    socketTimeout: 30_000,
});

/** Constant-time check of the Authorization header, so the secret can't be guessed byte by byte. */
function authorized(req) {
    const given = Buffer.from(req.headers.authorization || '');
    const expected = Buffer.from('Bearer ' + RELAY_SECRET);
    return given.length === expected.length && crypto.timingSafeEqual(given, expected);
}

function reply(res, status, body) {
    res.writeHead(status, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(body));
}

function readJson(req) {
    return new Promise((resolve, reject) => {
        let size = 0;
        const chunks = [];
        req.on('data', chunk => {
            size += chunk.length;
            if (size > MAX_BODY) {
                reject(Object.assign(new Error('Email too large'), { status: 413 }));
                req.destroy();
                return;
            }
            chunks.push(chunk);
        });
        req.on('end', () => {
            try {
                resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
            } catch {
                reject(Object.assign(new Error('Body is not valid JSON'), { status: 400 }));
            }
        });
        req.on('error', reject);
    });
}

const isText = v => typeof v === 'string' && v.length > 0;
// One plain address only: no lists, no display names, no header tricks.
const isAddress = v => isText(v) && v.length <= 254 && /^[^\s@,;<>"]+@[^\s@,;<>"]+\.[^\s@,;<>"]+$/.test(v);

const server = http.createServer(async (req, res) => {
    const path = new URL(req.url, 'http://relay').pathname;

    if (req.method === 'GET' && (path === '/health' || path === '/')) {
        return reply(res, 200, { ok: true });
    }
    if (req.method !== 'POST' || path !== '/send') {
        return reply(res, 404, { error: 'Not found' });
    }
    if (!authorized(req)) {
        return reply(res, 401, { error: 'Wrong or missing relay secret' });
    }

    let email;
    try {
        email = await readJson(req);
    } catch (e) {
        return reply(res, e.status || 400, { error: e.message });
    }
    if (!isAddress(email.to) || !isText(email.subject) || !(isText(email.text) || isText(email.html))) {
        return reply(res, 400, { error: 'Need "to" (one address), "subject", and "text" or "html"' });
    }

    try {
        const info = await transporter.sendMail({
            from: { name: FROM_NAME, address: GMAIL_USER },
            to: email.to,
            subject: email.subject.slice(0, 300),
            text: email.text || undefined,
            html: email.html || undefined,
        });
        console.log(`Sent "${email.subject}" (${info.messageId})`);
        return reply(res, 200, { ok: true, id: info.messageId });
    } catch (e) {
        // 535 = Gmail rejected the login; anything else is usually temporary.
        const auth = e.responseCode === 535 || e.code === 'EAUTH';
        console.error('Send failed:', e.code || '', e.response || e.message);
        return reply(res, auth ? 500 : 502, {
            error: auth
                ? 'Gmail rejected the login: check GMAIL_USER and GMAIL_APP_PASSWORD on the relay'
                : 'Gmail did not accept the email: ' + (e.response || e.message),
        });
    }
});

server.listen(PORT, () => console.log(`Mail relay listening on ${PORT}, sending as ${GMAIL_USER}`));
