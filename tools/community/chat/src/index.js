// Clockdown Community chat: a Cloudflare Worker (free plan) with one Durable Object per event room and one directory.
//
//  POST /auth          {cookie, ua}  -> checks the Amizone session ONCE (never stored), returns a chat token.
//  GET  /room/<event>  (WebSocket, ?token=)  -> the event's room: anonymous names, filters, reports.
//  /mod/...            (Authorization: Bearer <Firebase ID token of a moderator>) -> reports, bans, hiding a message.
//
// Secret (wrangler secret put): TOKEN_SECRET (signs tokens and names). Var MOD_UIDS: moderators' Firebase uids.

const PROJECT = "clockdown-44250";
const AMIZONE = "https://s.amizone.net";
const HOUR = 3_600_000;
const OPEN_EARLY = 30 * 60_000;      // rooms open 30 minutes before the event
const KEEP_AFTER = 24 * HOUR;        // and are deleted a day after it ends
const REPORT_KEEP = 30 * 24 * HOUR;  // reported messages are kept 30 days (police requests)
const HIDE_AFTER = 3;                // reports from 3 different people hide a message
const MAX_LEN = 300;
const HISTORY = 150;

const json = (body, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "access-control-allow-origin": "*" } });
const enc = new TextEncoder();
const b64url = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const unb64url = (s) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));

async function hmac(secret, text) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(text)));
}
const hex = (bytes) => [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");

async function makeToken(env, payload) {
  const body = b64url(enc.encode(JSON.stringify(payload)));
  return body + "." + b64url(await hmac(env.TOKEN_SECRET, body));
}
async function readToken(env, token) {
  const [body, sig] = String(token || "").split(".");
  if (!body || !sig || b64url(await hmac(env.TOKEN_SECRET, body)) !== sig) return null;
  const p = JSON.parse(new TextDecoder().decode(unb64url(body)));
  return p.e > Date.now() ? p : null;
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
  const { cookie, ua } = await req.json().catch(() => ({}));
  if (!cookie) return json({ ok: false, error: "signin" });
  const home = await amizone("/Home", cookie, ua, false);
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
  const uid = hex(await hmac(env.TOKEN_SECRET, "uid:" + enrolment)).slice(0, 24);
  await dir(env).fetch("https://dir/user", { method: "POST", body: JSON.stringify({ uid, enrolment, campus }) });
  const ban = await (await dir(env).fetch("https://dir/ban?uid=" + uid)).json();
  if (ban.until > Date.now()) return json({ ok: false, error: "banned", until: ban.until });
  return json({ ok: true, token: await makeToken(env, { u: uid, c: campus, e: Date.now() + 30 * 24 * HOUR }) });
}

// A moderator: the admin page's Google sign-in (a Firebase ID token, checked against Google's keys) whose uid is in MOD_UIDS.
let jwks = null;
async function moderator(req, env) {
  const tok = (req.headers.get("authorization") || "").replace(/^Bearer /, "");
  const [h, p, sig] = tok.split(".");
  if (!sig) return false;
  const head = JSON.parse(new TextDecoder().decode(unb64url(h)));
  const body = JSON.parse(new TextDecoder().decode(unb64url(p)));
  const now = Date.now() / 1000;
  if (body.aud !== PROJECT || body.iss !== "https://securetoken.google.com/" + PROJECT || body.exp < now || body.iat > now + 60) return false;
  if (!(env.MOD_UIDS || "").split(",").includes(body.sub)) return false;
  if (!jwks || jwks.at < Date.now() - HOUR) jwks = { at: Date.now(), keys: (await (await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com")).json()).keys };
  const jwk = jwks.keys.find((k) => k.kid === head.kid);
  if (!jwk) return false;
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  return crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, unb64url(sig), enc.encode(h + "." + p));
}

const dir = (env) => env.DIRECTORY.get(env.DIRECTORY.idFromName("directory"));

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
      const fwd = new URL(req.url); fwd.searchParams.set("uid", who.u); fwd.searchParams.set("room", room[1]);
      return stub.fetch(new Request(fwd, req));
    }
    if (url.pathname.startsWith("/mod/")) {
      if (!(await moderator(req, env))) return json({ error: "not a moderator" }, 403);
      const hide = url.pathname === "/mod/hide";
      if (hide) { const b = await req.json(); return env.ROOMS.get(env.ROOMS.idFromName(b.room)).fetch("https://room/hide", { method: "POST", body: JSON.stringify(b) }); }
      return dir(env).fetch(new Request("https://dir" + url.pathname + url.search, req));
    }
    if (url.pathname === "/") return new Response("Clockdown chat");
    return json({ error: "not found" }, 404);
  },
};

// ---------- Filters ----------

// Blocked before a message is posted: contact details, links, @handles, and slurs/abuse (English and Hinglish).
// Ordinary swearing is left to reports. Add words here; they are matched as whole words, case-insensitive.
const ABUSE = ["chutiya", "chutiye", "madarchod", "maderchod", "behenchod", "bhenchod", "bhosdike", "bhosdi", "bsdk", "gandu", "randi", "harami", "kamina", "kutti", "mc", "bc", "lodu", "lawde", "lavde", "chakka", "hijra", "nigger", "nigga", "faggot", "retard", "slut", "whore", "rapist", "kill yourself", "kys"];
const abuseRx = new RegExp("\\b(" + ABUSE.map((w) => w.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("|") + ")\\b", "i");

function filter(t) {
  if (!t) return "Type a message first.";
  if (t.length > MAX_LEN) return `Keep it under ${MAX_LEN} characters.`;
  if (/(\+?\d[\d\s().-]{8,}\d)/.test(t)) return "No phone numbers here.";
  if (/[\w.%+-]+@[\w-]+\.[\w.]{2,}/.test(t)) return "No email addresses here.";
  if (/(https?:\/\/|www\.|\b[\w-]+\.(com|in|net|org|io|me|co|xyz|app|link|ly|gg|tv)\b)/i.test(t)) return "No links here.";
  if (/(^|\s)@[A-Za-z0-9_.]{3,}/.test(t)) return "No @handles here.";
  if (abuseRx.test(t)) return "That message breaks the room rules.";
  return null;
}

const MOODS = ["Calm", "Quiet", "Swift", "Brave", "Sunny", "Wise", "Kind", "Bold", "Lucky", "Merry", "Gentle", "Clever"];
const ANIMALS = ["Fox", "Otter", "Owl", "Panda", "Tiger", "Penguin", "Koala", "Lion", "Dolphin", "Falcon", "Rabbit", "Deer"];

// ---------- A room (one per event) ----------

export class Room {
  constructor(ctx, env) { this.ctx = ctx; this.env = env; }

  async event(id) {
    let ev = await this.ctx.storage.get("event");
    if (ev && ev.at > Date.now() - 10 * 60_000) return ev;
    const r = await fetch(`https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents/events/${id}`);
    if (r.status !== 200) return null;
    const f = (await r.json()).fields || {};
    const t = (k) => f[k]?.timestampValue ? Date.parse(f[k].timestampValue) : null;
    const start = t("startsAt");
    if (!start) return null;
    ev = { id, title: f.title?.stringValue || "", campus: f.campus?.stringValue || "", start, end: t("endsAt") || start + 3 * HOUR, at: Date.now() };
    await this.ctx.storage.put("event", ev);
    await this.ctx.storage.setAlarm(ev.end + KEEP_AFTER); // the room deletes itself
    return ev;
  }

  async fetch(req) {
    const url = new URL(req.url);
    if (url.pathname === "/hide") { const { id } = await req.json(); await this.hide(id); return json({ ok: true }); }
    const uid = url.searchParams.get("uid"), roomId = url.searchParams.get("room");
    const ev = await this.event(roomId);
    if (!ev) return json({ error: "no such event" }, 404);
    if (Date.now() < ev.start - OPEN_EARLY) return json({ error: "not open yet", opensAt: ev.start - OPEN_EARLY }, 403);
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    const h = await hmac(this.env.TOKEN_SECRET, "name:" + roomId + ":" + uid);
    const name = MOODS[h[0] % MOODS.length] + " " + ANIMALS[h[1] % ANIMALS.length];
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ uid, name, last: 0, burst: [] });
    const msgs = (await this.ctx.storage.get("msgs")) || [];
    server.send(JSON.stringify({ t: "hello", me: name, open: Date.now() < ev.end, closesAt: ev.end, history: msgs.filter((m) => !m.hidden).map(pub) }));
    this.broadcastHere();
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws, raw) {
    const me = ws.deserializeAttachment();
    let m; try { m = JSON.parse(raw); } catch { return; }
    const ev = await this.ctx.storage.get("event");
    if (m.t === "send") {
      const err = (s) => ws.send(JSON.stringify({ t: "err", text: s }));
      if (!ev || Date.now() > ev.end) return err("This room is closed.");
      const ban = await (await dir(this.env).fetch("https://dir/ban?uid=" + me.uid)).json();
      if (ban.until > Date.now()) return err("You can't post right now.");
      const now = Date.now();
      me.burst = (me.burst || []).filter((t) => now - t < 60_000);
      if (now - me.last < 3000 || me.burst.length >= 20) return err("Slow down a little.");
      const t = String(m.text || "").trim();
      const why = filter(t);
      if (why) return err(why);
      me.last = now; me.burst.push(now); ws.serializeAttachment(me);
      const msg = { id: crypto.randomUUID().slice(0, 12), uid: me.uid, name: me.name, text: t, ts: now, reports: [] };
      const msgs = ((await this.ctx.storage.get("msgs")) || []).concat(msg).slice(-HISTORY);
      await this.ctx.storage.put("msgs", msgs);
      this.broadcast({ t: "msg", ...pub(msg) });
    } else if (m.t === "report") {
      const msgs = (await this.ctx.storage.get("msgs")) || [];
      const msg = msgs.find((x) => x.id === m.id);
      if (!msg || msg.uid === me.uid || msg.reports.includes(me.uid)) return;
      msg.reports.push(me.uid);
      await this.ctx.storage.put("msgs", msgs);
      if (msg.reports.length === HIDE_AFTER) {
        await dir(this.env).fetch("https://dir/report", { method: "POST", body: JSON.stringify({ room: ev?.id, title: ev?.title, msg }) });
        await this.hide(msg.id);
      }
      ws.send(JSON.stringify({ t: "err", text: "Reported. Thanks." }));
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
  broadcastHere() { this.broadcast({ t: "here", n: this.ctx.getWebSockets().length }); }
  broadcast(o) { const s = JSON.stringify(o); for (const ws of this.ctx.getWebSockets()) { try { ws.send(s); } catch {} } }
  async alarm() { await this.ctx.storage.deleteAll(); } // a day after the event: everything goes
}

/** What other students get of a message: never the sender's uid. */
const pub = (m) => ({ id: m.id, name: m.name, text: m.text, ts: m.ts });

// ---------- The directory (one): who is who, bans, reports ----------

export class Directory {
  constructor(ctx, env) { this.ctx = ctx; this.env = env; }

  async fetch(req) {
    const url = new URL(req.url);
    const s = this.ctx.storage;
    switch (url.pathname) {
      case "/user": { const u = await req.json(); await s.put("user:" + u.uid, { enrolment: u.enrolment, campus: u.campus, seen: Date.now() }); return json({ ok: true }); }
      case "/ban": return json({ until: (await s.get("ban:" + url.searchParams.get("uid"))) || 0 });
      case "/report": {
        const { room, title, msg } = await req.json();
        await s.put("report:" + msg.ts + ":" + msg.id, { room, title, id: msg.id, uid: msg.uid, name: msg.name, text: msg.text, ts: msg.ts, reports: msg.reports.length, at: Date.now() });
        if (!(await s.getAlarm())) await s.setAlarm(Date.now() + 24 * HOUR);
        return json({ ok: true });
      }
      case "/mod/reports": {
        const out = [];
        for (const [k, r] of await s.list({ prefix: "report:" })) {
          const u = await s.get("user:" + r.uid);
          out.push({ key: k, ...r, enrolment: u?.enrolment, campus: u?.campus, bannedUntil: (await s.get("ban:" + r.uid)) || 0 });
        }
        return json(out.reverse());
      }
      case "/mod/ban": { const { uid, days } = await req.json(); await s.put("ban:" + uid, Date.now() + Math.max(1, +days || 1) * 24 * HOUR); return json({ ok: true }); }
      case "/mod/unban": { const { uid } = await req.json(); await s.delete("ban:" + uid); return json({ ok: true }); }
      case "/mod/dismiss": { const { key } = await req.json(); await s.delete(key); return json({ ok: true }); }
    }
    return json({ error: "not found" }, 404);
  }

  // Daily: reports older than 30 days go.
  async alarm() {
    const old = Date.now() - REPORT_KEEP;
    for (const [k, r] of await this.ctx.storage.list({ prefix: "report:" })) if (r.at < old) await this.ctx.storage.delete(k);
    await this.ctx.storage.setAlarm(Date.now() + 24 * HOUR);
  }
}
