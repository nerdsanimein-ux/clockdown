// Clockdown Community chat: a Cloudflare Worker (free plan) with one Durable Object per event room and one directory.
//
//  POST /auth          {cookie, ua}  -> checks the Amizone session ONCE (never stored), returns a chat token.
//  GET  /room/<event>  (WebSocket, ?token=)  -> the event's room: anonymous names, filters, reports.
//  /mod/...            (Authorization: Bearer <Firebase ID token of a moderator>) -> reports, bans, rooms.
//
// Secrets (wrangler secret put): TOKEN_SECRET (signs tokens and names), UID_SECRET (turns an enrolment number into the
// chat identity; never change it, or bans and reports lose their owners). Var MOD_UIDS: moderators' Firebase uids.

const PROJECT = "clockdown-44250";
const AMIZONE = "https://s.amizone.net";
const MIN = 60_000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;
const OPEN_EARLY = 30 * MIN;         // rooms open 30 minutes before the event
const KEEP_AFTER = DAY;              // and are deleted a day after it ends
const REPORT_KEEP = 30 * DAY;        // reported messages are kept 30 days (police requests)
const USER_KEEP = 90 * DAY;          // a student's enrolment record goes 90 days after their last sign-in (unless banned)
const TOKEN_LIFE = 7 * DAY;
const HIDE_AFTER = 3;                // reports from 3 different people hide a message
const MAX_LEN = 300;
const HISTORY = 150;
const SOCKETS_PER_PERSON = 2;        // phone + one more; older connections are closed
const REPORTS_PER_HOUR = 5;
const AUTH_PER_10MIN = 6;            // per IP address: /auth makes us call Amizone

const json = (body, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "access-control-allow-origin": "*" } });
const enc = new TextEncoder();
const b64url = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const unb64url = (s) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));

async function hmac(secret, text) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(text)));
}
const hex = (bytes) => [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
/** Constant-time string compare. */
const same = (a, b) => { if (a.length !== b.length) return false; let d = 0; for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i); return d === 0; };

async function makeToken(env, payload) {
  const body = b64url(enc.encode(JSON.stringify(payload)));
  return body + "." + b64url(await hmac(env.TOKEN_SECRET, body));
}
async function readToken(env, token) {
  try {
    const [body, sig] = String(token || "").split(".");
    if (!body || !sig || !same(b64url(await hmac(env.TOKEN_SECRET, body)), sig)) return null;
    const p = JSON.parse(new TextDecoder().decode(unb64url(body)));
    return p.e > Date.now() ? p : null;
  } catch { return null; }
}

// ---------- Amizone check ----------

const text = (html) => html.replace(/<[^>]*>/g, " ").replace(/&nbsp;/g, " ").replace(/&amp;/g, "&").replace(/\s+/g, " ").trim();

async function amizone(path, cookie, ua, xhr) {
  const r = await fetch(AMIZONE + path, {
    redirect: "manual",
    headers: { cookie, "user-agent": ua || "Mozilla/5.0", accept: "text/html,*/*;q=0.8", referer: AMIZONE + "/Home", ...(xhr ? { "x-requested-with": "XMLHttpRequest" } : {}) },
  });
  return { code: r.status, body: r.status === 200 ? await r.text() : "" };
}

async function auth(req, env) {
  const ip = req.headers.get("cf-connecting-ip") || "?";
  const rate = await (await dir(env).fetch("https://dir/rate?k=" + encodeURIComponent("auth:" + ip) + "&n=" + AUTH_PER_10MIN + "&w=" + 10 * MIN)).json();
  if (!rate.ok) return json({ ok: false, error: "slow" });
  const { cookie, ua } = await req.json().catch(() => ({}));
  if (!cookie || typeof cookie !== "string" || cookie.length > 8000) return json({ ok: false, error: "signin" });
  const home = await amizone("/Home", cookie, String(ua || "").slice(0, 300), false);
  if (home.code === 403 || home.code === 503 || /cf-chl|Just a moment/i.test(home.body)) return json({ ok: false, error: "blocked" });
  if (home.code !== 200) return json({ ok: false, error: "signin" });
  const info = text((home.body.match(/<span[^>]*class="[^"]*user-info[^"]*"[^>]*>([\s\S]*?)<\/span>/) || [])[1] || "");
  const enrolment = (info.match(/\b[A-Z]\d{9,14}\b/) || [])[0];
  if (!enrolment) return json({ ok: false, error: "signin" });
  const campusText = text((home.body.match(/<h4[^>]*class="[^"]*align-middle[^"]*"[^>]*>([\s\S]*?)<\/h4>/) || [])[1] || "");
  const campus = /gurugram|gurgaon/i.test(campusText) ? "gurugram" : "other";
  const prof = await amizone("/MyProfile/Home", cookie, ua, true);
  const dob = (((prof.body.match(/Date\s*Of\s*Birth([\s\S]{0,400})/i) || [])[1] || "").match(/(\d{1,2})\/(\d{1,2})\/(\d{4})/));
  if (!dob) return json({ ok: false, error: "age" });
  const born = new Date(Date.UTC(+dob[3], +dob[2] - 1, +dob[1]));
  const now = new Date();
  let age = now.getUTCFullYear() - born.getUTCFullYear();
  if (now.getUTCMonth() < born.getUTCMonth() || (now.getUTCMonth() === born.getUTCMonth() && now.getUTCDate() < born.getUTCDate())) age--;
  if (age < 18) return json({ ok: false, error: "under18" });
  // The chat identity: a keyed hash of the enrolment number. The number itself is kept only in the directory, so a
  // moderator can act on reports; other students only ever see an animal name.
  const uid = hex(await hmac(env.UID_SECRET, "uid:" + enrolment)).slice(0, 24);
  await dir(env).fetch("https://dir/user", { method: "POST", body: JSON.stringify({ uid, enrolment, campus }) });
  const ban = await (await dir(env).fetch("https://dir/ban?uid=" + uid)).json();
  if (ban.until > Date.now()) return json({ ok: false, error: "banned", until: ban.until });
  return json({ ok: true, token: await makeToken(env, { u: uid, c: campus, e: Date.now() + TOKEN_LIFE }) });
}

const dir = (env) => env.DIRECTORY.get(env.DIRECTORY.idFromName("directory"));

// A moderator: the admin page's Google sign-in (a Firebase ID token, checked against Google's keys) whose uid is in MOD_UIDS.
let jwks = null;
async function googleKey(kid) {
  for (let fresh = 0; fresh < 2; fresh++) {
    if (!jwks || jwks.at < Date.now() - HOUR || fresh) jwks = { at: Date.now(), keys: (await (await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com")).json()).keys };
    const k = jwks.keys.find((x) => x.kid === kid);
    if (k) return k;
  }
  return null;
}
async function moderator(req, env) {
  try {
    const tok = (req.headers.get("authorization") || "").replace(/^Bearer /, "");
    const [h, p, sig] = tok.split(".");
    if (!h || !p || !sig) return false;
    const head = JSON.parse(new TextDecoder().decode(unb64url(h)));
    const body = JSON.parse(new TextDecoder().decode(unb64url(p)));
    const now = Date.now() / 1000;
    if (head.alg !== "RS256" || body.aud !== PROJECT || body.iss !== "https://securetoken.google.com/" + PROJECT || body.exp < now || body.iat > now + 60) return false;
    if (!(env.MOD_UIDS || "").split(",").includes(body.sub)) return false;
    const jwk = await googleKey(head.kid);
    if (!jwk) return false;
    const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
    return await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, unb64url(sig), enc.encode(h + "." + p));
  } catch { return false; }
}

// ---------- Worker ----------

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (req.method === "OPTIONS") return new Response(null, { headers: { "access-control-allow-origin": "*", "access-control-allow-headers": "authorization,content-type", "access-control-allow-methods": "GET,POST" } });
    if (url.pathname === "/auth" && req.method === "POST") return auth(req, env);
    const room = url.pathname.match(/^\/room\/([A-Za-z0-9_-]{1,64})$/);
    if (room) {
      if (req.headers.get("upgrade") !== "websocket") return json({ error: "websocket only" }, 426);
      const who = await readToken(env, url.searchParams.get("token"));
      if (!who) return json({ error: "token" }, 401);
      const stub = env.ROOMS.get(env.ROOMS.idFromName(room[1]));
      const fwd = new URL(req.url); fwd.search = "";
      fwd.searchParams.set("uid", who.u); fwd.searchParams.set("campus", who.c); fwd.searchParams.set("room", room[1]);
      return stub.fetch(new Request(fwd, req));
    }
    if (url.pathname.startsWith("/mod/")) {
      if (!(await moderator(req, env))) return json({ error: "not a moderator" }, 403);
      const b = req.method === "POST" ? await req.json().catch(() => ({})) : {};
      // Room actions go to that room; everything else to the directory.
      if (["/mod/close", "/mod/hide", "/mod/unhide"].includes(url.pathname)) {
        if (!/^[A-Za-z0-9_-]{1,64}$/.test(b.room || "")) return json({ error: "room" }, 400);
        return env.ROOMS.get(env.ROOMS.idFromName(b.room)).fetch("https://room" + url.pathname.slice(4), { method: "POST", body: JSON.stringify(b) });
      }
      return dir(env).fetch("https://dir" + url.pathname + url.search, { method: req.method, body: req.method === "POST" ? JSON.stringify(b) : undefined });
    }
    if (url.pathname === "/") return new Response("Clockdown chat");
    return json({ error: "not found" }, 404);
  },
};

// ---------- Filters ----------

// Look-alike letters (Cyrillic, Greek) and leet-speak mapped to plain Latin, so "gаndu" or "chut1ya" is caught.
const LOOKALIKE = { "а": "a", "е": "e", "о": "o", "р": "p", "с": "c", "у": "y", "х": "x", "і": "i", "к": "k", "м": "m", "т": "t", "н": "h", "в": "b", "ο": "o", "α": "a", "ι": "i", "ν": "v", "ρ": "p" };
const LEET = { "0": "o", "1": "i", "3": "e", "4": "a", "5": "s", "7": "t", "8": "b", "@": "a", "$": "s", "!": "i" };
/** Lowercase letters only, look-alikes and leet mapped, repeated letters collapsed: "C.h.u.t.1.y.a.a" -> "chutiya". */
function squash(t) {
  let s = "";
  for (const ch of t.toLowerCase()) s += LOOKALIKE[ch] || LEET[ch] || ch;
  return s.replace(/[^a-zऀ-ॿ]/g, "").replace(/(.)\1+/g, "$1");
}
// Slurs and targeted abuse (English, Hinglish, Hindi), matched per word: a word (squashed, so "c.h.u.t.1.y.a" counts)
// that starts with one of these. Words, not raw substrings, so "grand idea", "skyscraper" or the name "Nigam" pass.
// Ordinary swearing is left to reports.
const ABUSE = ["chutiya", "chutiye", "madarchod", "maderchod", "behenchod", "bhenchod", "benchod", "bhosdike", "bhosdi", "bsdk", "gandu", "randi", "lodu", "lawde", "lavde", "hijra", "nigger", "faggot", "retard", "slut", "whore", "rapist", "चूतिया", "चुतिया", "मादरचोद", "भेनचोद", "बहनचोद", "भोसडी", "गांडू", "रंडी"]
  .map(squash);
const PHRASES = ["killyourself", "kys", "goandie"].map(squash); // whole-message phrases (squashed with spaces removed)
const TLD = "com|in|net|org|io|me|co|xyz|app|link|ly|gg|tv|site|dev|to|info|live|online|store|tech|club|page|ai|us|uk";

function filter(raw) {
  // Unicode tidy-up: full-width and styled characters become plain (NFKC), invisible characters go, Devanagari digits become 0-9.
  const t = raw.normalize("NFKC").replace(/\p{Cf}/gu, "").replace(/[०-९]/g, (d) => String(d.charCodeAt(0) - 0x966)).trim();
  if (!/[\p{L}\p{N}\p{So}]/u.test(t)) return "Type a message first.";
  if (t.length > MAX_LEN) return `Keep it under ${MAX_LEN} characters.`;
  if (t.split("\n").length > 6) return "That's a lot of lines. Keep it short.";
  if (t.replace(/\D/g, "").length >= 10) return "No phone numbers here.";
  if (/[\w.%+-]+\s*(@|\(at\)|\[at\]|\bat\b)\s*[\w-]+\s*(\.|\(dot\)|\[dot\]|\bdot\b)\s*[a-z]{2,}/i.test(t)) return "No email addresses here.";
  if (new RegExp(`(https?:|www\\.|\\b[\\w-]+\\s*(\\.|\\(dot\\)|\\bdot\\b)\\s*(${TLD})\\b)`, "i").test(t)) return "No links here.";
  if (/(^|[\s(])@\s*[a-z0-9_.]{3,}/i.test(t)
    || /\b(insta(gram)?|ig|snap(chat)?|telegram|tg|whats\s*app)\b\s*(id|handle|:|-|@)\s*@?[a-z0-9_.]{3,}/i.test(t)
    || /\b(insta(gram)?|snap(chat)?|telegram)\b\s+@?[a-z0-9]*[_.\d][a-z0-9_.]*/i.test(t)) return "No handles or contact details here.";
  const words = t.split(/\s+/).map(squash).filter(Boolean);
  if (words.some((w) => ABUSE.some((a) => w.startsWith(a)))) return "That message breaks the room rules.";
  const whole = squash(t);
  if (PHRASES.some((p) => whole === p || whole.startsWith(p) || whole.endsWith(p))) return "That message breaks the room rules.";
  return null;
}

const MOODS = ["Calm", "Quiet", "Swift", "Brave", "Sunny", "Wise", "Kind", "Bold", "Lucky", "Merry", "Gentle", "Clever", "Happy", "Bright", "Cosy", "Witty"];
const ANIMALS = ["Fox", "Otter", "Owl", "Panda", "Tiger", "Penguin", "Koala", "Lion", "Dolphin", "Falcon", "Rabbit", "Deer", "Bear", "Hawk", "Seal", "Lynx"];

// ---------- A room (one per event) ----------

export class Room {
  constructor(ctx, env) { this.ctx = ctx; this.env = env; this.rate = new Map(); this.bans = new Map(); }

  /** The event, re-read from Firestore at most every 5 minutes. Null = gone or hidden: the room shuts. */
  async event(id) {
    let ev = await this.ctx.storage.get("event");
    if (ev && ev.at > Date.now() - 5 * MIN) return ev;
    const r = await fetch(`https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents/events/${id}`);
    if (r.status === 404 || r.status === 403) return null;          // deleted or hidden
    if (r.status !== 200) return ev || null;                          // Firestore trouble: keep what we had
    const f = (await r.json()).fields || {};
    const t = (k) => f[k]?.timestampValue ? Date.parse(f[k].timestampValue) : null;
    const start = t("startsAt");
    if (!start) return null;
    ev = { id, title: f.title?.stringValue || "", campus: f.campus?.stringValue || "", start, end: t("endsAt") || start + 3 * HOUR, at: Date.now() };
    await this.ctx.storage.put("event", ev);
    await this.ctx.storage.setAlarm(ev.end + KEEP_AFTER); // the room deletes itself
    return ev;
  }

  /** Is this person banned? Cached for a minute. */
  async banned(uid) {
    const c = this.bans.get(uid);
    if (c && c.at > Date.now() - MIN) return c.until > Date.now();
    const { until } = await (await dir(this.env).fetch("https://dir/ban?uid=" + uid)).json();
    this.bans.set(uid, { until, at: Date.now() });
    return until > Date.now();
  }

  /** A stable, unused name in this room for this person. */
  async nameFor(roomId, uid) {
    const names = (await this.ctx.storage.get("names")) || {};
    if (names[uid]) return names[uid];
    const taken = new Set(Object.values(names));
    const h = await hmac(this.env.TOKEN_SECRET, "name:" + roomId + ":" + uid);
    let name = null;
    for (let i = 0; i < MOODS.length * ANIMALS.length && !name; i++) {
      const n = MOODS[(h[0] + i) % MOODS.length] + " " + ANIMALS[(h[1] + Math.floor(i / MOODS.length)) % ANIMALS.length];
      if (!taken.has(n)) name = n;
    }
    names[uid] = name || "Guest " + (Object.keys(names).length + 1);
    await this.ctx.storage.put("names", names);
    return names[uid];
  }

  async fetch(req) {
    const url = new URL(req.url);
    if (req.method === "POST") return this.mod(url.pathname, await req.json());
    const uid = url.searchParams.get("uid"), roomId = url.searchParams.get("room"), campus = url.searchParams.get("campus");
    const ev = await this.event(roomId);
    if (!ev || (await this.ctx.storage.get("closed"))) return json({ error: "no such room" }, 404);
    if (ev.campus !== "all" && ev.campus !== "test" && ev.campus !== campus) return json({ error: "another campus" }, 403);
    if (Date.now() < ev.start - OPEN_EARLY) return json({ error: "not open yet", opensAt: ev.start - OPEN_EARLY }, 403);
    if (await this.banned(uid)) return json({ error: "banned" }, 403);
    // One person, at most two connections: the oldest extra ones are closed.
    const mine = this.ctx.getWebSockets().filter((w) => w.deserializeAttachment()?.uid === uid);
    mine.slice(0, Math.max(0, mine.length - SOCKETS_PER_PERSON + 1)).forEach((w) => { try { w.close(4000, "opened elsewhere"); } catch {} });
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    const name = await this.nameFor(roomId, uid);
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ uid, name });
    const msgs = (await this.ctx.storage.get("msgs")) || [];
    server.send(JSON.stringify({ t: "hello", me: name, open: Date.now() < ev.end, closesAt: ev.end, history: msgs.filter((m) => !m.hidden).map(pub) }));
    this.broadcastHere();
    return new Response(null, { status: 101, webSocket: client });
  }

  /** Moderator actions: close the room, hide or unhide one message. */
  async mod(path, b) {
    if (path === "/close") {
      await this.ctx.storage.put("closed", true);
      this.broadcast({ t: "err", text: "A moderator closed this room." });
      for (const w of this.ctx.getWebSockets()) { try { w.close(4001, "closed"); } catch {} }
    } else if (path === "/hide") await this.hide(b.id);
    else if (path === "/unhide") {
      const msgs = (await this.ctx.storage.get("msgs")) || [];
      const m = msgs.find((x) => x.id === b.id);
      if (m) { m.hidden = false; m.reports = []; await this.ctx.storage.put("msgs", msgs); }
    }
    return json({ ok: true });
  }

  async webSocketMessage(ws, raw) {
    const me = ws.deserializeAttachment();
    if (!me || typeof raw !== "string" || raw.length > 4000) return;
    let m; try { m = JSON.parse(raw); } catch { return; }
    const err = (s) => ws.send(JSON.stringify({ t: "err", text: s }));
    if (m.t === "send") {
      // The rate check comes first, before anything that waits, so messages sent at once can't all slip through.
      const now = Date.now();
      const r = this.rate.get(me.uid) || { last: 0, burst: [] };
      r.burst = r.burst.filter((t) => now - t < MIN);
      if (now - r.last < 3000 || r.burst.length >= 20) return err("Slow down a little.");
      const t = String(m.text || "");
      const why = filter(t);
      if (why) return err(why);
      r.last = now; r.burst.push(now); this.rate.set(me.uid, r);
      const ev = await this.event((await this.ctx.storage.get("event"))?.id);
      if (!ev || (await this.ctx.storage.get("closed"))) { err("This room is closed."); return ws.close(4001, "closed"); }
      if (now > ev.end) return err("This room is closed.");
      if (await this.banned(me.uid)) return err("You can't post right now.");
      const msg = { id: crypto.randomUUID().slice(0, 12), uid: me.uid, name: me.name, text: t.normalize("NFKC").replace(/\p{Cf}/gu, "").trim(), ts: now, reports: [] };
      const msgs = ((await this.ctx.storage.get("msgs")) || []).concat(msg).slice(-HISTORY);
      await this.ctx.storage.put("msgs", msgs);
      this.broadcast({ t: "msg", ...pub(msg) });
    } else if (m.t === "report" && typeof m.id === "string") {
      const now = Date.now();
      const r = this.rate.get("report:" + me.uid) || { burst: [] };
      r.burst = r.burst.filter((t) => now - t < HOUR);
      if (r.burst.length >= REPORTS_PER_HOUR) return err("You've reported a lot. A moderator will look at them.");
      if (await this.banned(me.uid)) return;
      const msgs = (await this.ctx.storage.get("msgs")) || [];
      const msg = msgs.find((x) => x.id === m.id);
      if (!msg || msg.uid === me.uid || msg.reports.includes(me.uid)) return;
      r.burst.push(now); this.rate.set("report:" + me.uid, r);
      msg.reports.push(me.uid);
      await this.ctx.storage.put("msgs", msgs);
      const ev = await this.ctx.storage.get("event");
      // Every report reaches the moderator (small rooms never get to 3); 3 different people hide it meanwhile.
      await dir(this.env).fetch("https://dir/report", { method: "POST", body: JSON.stringify({ room: ev?.id, title: ev?.title, msg }) });
      if (msg.reports.length === HIDE_AFTER) await this.hide(msg.id);
      err("Reported. Thanks.");
    }
  }

  async hide(id) {
    const msgs = (await this.ctx.storage.get("msgs")) || [];
    const msg = msgs.find((x) => x.id === id);
    if (msg) { msg.hidden = true; await this.ctx.storage.put("msgs", msgs); }
    this.broadcast({ t: "hide", id });
  }

  webSocketClose() { this.broadcastHere(); }
  webSocketError() { this.broadcastHere(); }
  /** People here, not connections. */
  broadcastHere() { this.broadcast({ t: "here", n: new Set(this.ctx.getWebSockets().map((w) => w.deserializeAttachment()?.uid)).size }); }
  broadcast(o) { const s = JSON.stringify(o); for (const ws of this.ctx.getWebSockets()) { try { ws.send(s); } catch {} } }
  async alarm() { for (const w of this.ctx.getWebSockets()) { try { w.close(4001, "deleted"); } catch {} } await this.ctx.storage.deleteAll(); } // a day after the event: everything goes
}

/** What other students get of a message: never the sender's uid. */
const pub = (m) => ({ id: m.id, name: m.name, text: m.text, ts: m.ts });

// ---------- The directory (one): who is who, bans, reports, rate counters ----------

export class Directory {
  constructor(ctx, env) { this.ctx = ctx; this.env = env; this.counters = new Map(); }

  async fetch(req) {
    const url = new URL(req.url);
    const s = this.ctx.storage;
    const body = () => req.json().catch(() => ({}));
    if (!(await s.getAlarm())) await s.setAlarm(Date.now() + DAY); // the daily clean-up
    switch (url.pathname) {
      case "/rate": { // a sliding-window counter (memory is enough: one directory object)
        const k = url.searchParams.get("k"), n = +url.searchParams.get("n"), w = +url.searchParams.get("w"), now = Date.now();
        const hits = (this.counters.get(k) || []).filter((t) => now - t < w);
        const ok = hits.length < n; if (ok) hits.push(now);
        this.counters.set(k, hits);
        return json({ ok });
      }
      case "/user": { const u = await body(); await s.put("user:" + u.uid, { enrolment: u.enrolment, campus: u.campus, seen: Date.now() }); return json({ ok: true }); }
      case "/ban": return json({ until: (await s.get("ban:" + url.searchParams.get("uid"))) || 0 });
      case "/report": {
        const { room, title, msg } = await body();
        const key = "report:" + room + ":" + msg.id;
        await s.put(key, { room, title, id: msg.id, uid: msg.uid, name: msg.name, text: msg.text, ts: msg.ts, reports: msg.reports.length, reporters: msg.reports, hidden: msg.reports.length >= HIDE_AFTER, at: Date.now() });
        return json({ ok: true });
      }
      case "/mod/reports": {
        const out = [];
        for (const [k, r] of await s.list({ prefix: "report:" })) {
          const u = await s.get("user:" + r.uid);
          out.push({ key: k, ...r, reporters: undefined, enrolment: u?.enrolment, campus: u?.campus, bannedUntil: (await s.get("ban:" + r.uid)) || 0 });
        }
        return json(out.sort((a, b) => b.at - a.at));
      }
      case "/mod/ban": { const { uid, days } = await body(); if (!/^[0-9a-f]{24}$/.test(uid || "")) return json({ error: "uid" }, 400); await s.put("ban:" + uid, Date.now() + Math.min(365, Math.max(1, +days || 1)) * DAY); return json({ ok: true }); }
      case "/mod/unban": { const { uid } = await body(); await s.delete("ban:" + uid); return json({ ok: true }); }
      case "/mod/dismiss": { // only report entries; the message is shown again in its room
        const { key } = await body();
        if (!String(key || "").startsWith("report:")) return json({ error: "key" }, 400);
        const r = await s.get(key);
        await s.delete(key);
        if (r?.hidden) await this.env.ROOMS.get(this.env.ROOMS.idFromName(r.room)).fetch("https://room/unhide", { method: "POST", body: JSON.stringify({ id: r.id }) });
        return json({ ok: true });
      }
      case "/mod/forget": { // a student asked to be removed: their record, bans stay (keyed by the hash only)
        const { enrolment } = await body();
        if (!enrolment) return json({ error: "enrolment" }, 400);
        const uid = hex(await hmac(this.env.UID_SECRET, "uid:" + String(enrolment).toUpperCase().trim())).slice(0, 24);
        await s.delete("user:" + uid);
        for (const [k, r] of await s.list({ prefix: "report:" })) if (r.uid === uid) await s.delete(k);
        return json({ ok: true });
      }
    }
    return json({ error: "not found" }, 404);
  }

  // Daily: reports older than 30 days, expired bans, and enrolment records unused for 90 days (unless banned) go.
  async alarm() {
    const now = Date.now(), s = this.ctx.storage;
    for (const [k, r] of await s.list({ prefix: "report:" })) if (r.at < now - REPORT_KEEP) await s.delete(k);
    for (const [k, until] of await s.list({ prefix: "ban:" })) if (until < now) await s.delete(k);
    for (const [k, u] of await s.list({ prefix: "user:" })) if (u.seen < now - USER_KEEP && !(await s.get("ban:" + k.slice(5)))) await s.delete(k);
    await s.setAlarm(now + DAY);
  }
}
