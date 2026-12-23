// JobRadar mail relay: takes an email over HTTPS and sends it through Gmail SMTP.
// For hosts that block outgoing SMTP (like Railway below Pro): the app calls this instead of Gmail.
//
// Environment:
//   GMAIL_USER          the Gmail address to send from, e.g. you@gmail.com
//   GMAIL_APP_PASSWORD  a Gmail App Password (Google Account > Security > App passwords), not your normal password
//   RELAY_SECRET        a long random string; the app sends it as "Authorization: Bearer <secret>"
//   FROM_NAME           optional display name, default "JobRadar"
//   SMTP_PORT           optional: 465 (default, implicit TLS) or 587 (STARTTLS)
//   PORT                set by Render
//
// Endpoints:
//   GET  /health    200 when up. The app calls it at the start of each scan to wake the service from sleep.
//   POST /send      {"to", "subject", "text", "html"} -> 200 {"ok": true, "id"} or an error with {"error"}
//   GET  /diagnose  (needs the secret) tries to reach Gmail on each port over IPv4 and IPv6, to see what the host allows

const http = require('node:http');
const net = require('node:net');
const dns = require('node:dns').promises;
const crypto = require('node:crypto');
const nodemailer = require('nodemailer');

const { GMAIL_USER, GMAIL_APP_PASSWORD, RELAY_SECRET } = process.env;
const FROM_NAME = process.env.FROM_NAME || 'JobRadar';
const PORT = Number(process.env.PORT) || 8080;
const SMTP_HOST = 'smtp.gmail.com';
const SMTP_PORT = Number(process.env.SMTP_PORT) || 465;
const MAX_BODY = 1024 * 1024;   // 1 MB is plenty for a digest of 50 jobs

if (!GMAIL_USER || !GMAIL_APP_PASSWORD || !RELAY_SECRET || RELAY_SECRET.length < 24) {
    console.error('Set GMAIL_USER, GMAIL_APP_PASSWORD and RELAY_SECRET (at least 24 characters).');
    process.exit(1);
}
if (SMTP_PORT !== 465 && SMTP_PORT !== 587) {
    console.error('SMTP_PORT must be 465 or 587.');
    process.exit(1);
}

/**
 * A transport that connects to Gmail's IPv4 address. Many hosts have no outgoing IPv6, and a connection attempt to
 * Gmail's IPv6 address there just hangs until it times out. The TLS certificate is still checked against
 * smtp.gmail.com.
 */
async function transport() {
    const { address } = await dns.lookup(SMTP_HOST, { family: 4 });
    return nodemailer.createTransport({
        host: address,
        port: SMTP_PORT,
        secure: SMTP_PORT === 465,
        requireTLS: SMTP_PORT === 587,
        tls: { servername: SMTP_HOST },
        auth: { user: GMAIL_USER, pass: GMAIL_APP_PASSWORD.replace(/\s+/g, '') },   // Google shows it with spaces
        connectionTimeout: 15_000,
        greetingTimeout: 15_000,
        socketTimeout: 30_000,
    });
}

/** Opens (and closes) a plain TCP connection, to tell "port blocked" apart from "login refused". */
function canConnect(host, port, family) {
    return new Promise(resolve => {
        const started = Date.now();
        const socket = net.connect({ host, port, family, timeout: 8000 });
        const done = result => { socket.destroy(); resolve({ ...result, ms: Date.now() - started }); };
        socket.once('connect', () => done({ ok: true }));
        socket.once('timeout', () => done({ ok: false, error: 'timed out (blocked?)' }));
        socket.once('error', e => done({ ok: false, error: e.code || e.message }));
    });
}

async function diagnose() {
    const result = { smtpPort: SMTP_PORT, checks: [] };
    for (const family of [4, 6]) {
        let address;
        try {
            ({ address } = await dns.lookup(SMTP_HOST, { family }));
        } catch (e) {
            result.checks.push({ family: 'IPv' + family, error: 'no address: ' + (e.code || e.message) });
            continue;
        }
        for (const port of [465, 587]) {
            result.checks.push({ family: 'IPv' + family, address, port, ...(await canConnect(address, port, family)) });
        }
    }
    try {
        await (await transport()).verify();
        result.login = 'ok';
    } catch (e) {
        result.login = 'failed: ' + (e.code || '') + ' ' + (e.response || e.message);
    }
    return result;
}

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
    const isDiagnose = req.method === 'GET' && path === '/diagnose';
    if (!isDiagnose && (req.method !== 'POST' || path !== '/send')) {
        return reply(res, 404, { error: 'Not found' });
    }
    if (!authorized(req)) {
        return reply(res, 401, { error: 'Wrong or missing relay secret' });
    }
    if (isDiagnose) {
        return reply(res, 200, await diagnose());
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
        const info = await (await transport()).sendMail({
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

server.listen(PORT, () => console.log(`Mail relay listening on ${PORT}, sending as ${GMAIL_USER} via port ${SMTP_PORT}`));
