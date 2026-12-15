// Red-team checks against the LIVE chat server and Firestore. Run: node redteam.mjs <tokenFile> <liveEventId>
// Every check prints PASS (the attack failed) or FAIL (the attack worked). Uses only the test room.
import { readFileSync } from "node:fs";

const SERVER = "https://clockdown-chat.elocent-mail-inbound.workers.dev";
const WSS = SERVER.replace("https://", "wss://");
const FS = "https://firestore.googleapis.com/v1/projects/clockdown-44250/databases/(default)/documents";
const token = readFileSync(process.argv[2], "utf8").trim();
const room = process.argv[3];
let fails = 0;
const report = (ok, name, detail = "") => { if (!ok) fails++; console.log(`${ok ? "PASS" : "FAIL"}  ${name}${detail ? "  — " + detail : ""}`); };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Opens a room socket; resolves with {ws, events[]} once hello arrives, or {error} if refused. */
function open(tok, ev = room) {
  return new Promise((resolve) => {
    const ws = new WebSocket(`${WSS}/room/${ev}?token=${encodeURIComponent(tok)}`);
    const events = [];
    ws.onmessage = (m) => { const o = JSON.parse(m.data); events.push(o); if (o.t === "hello") resolve({ ws, events, me: o.me }); };
    ws.onerror = () => resolve({ error: "refused" });
    ws.onclose = () => resolve({ error: "closed" });
    setTimeout(() => resolve({ error: "timeout" }), 8000);
  });
}
async function sendAndWait(r, text, ms = 1200) {
  const before = r.events.length;
  r.ws.send(JSON.stringify({ t: "send", text }));
  await sleep(ms);
  return r.events.slice(before);
}
const posted = (evs, text) => evs.some((e) => e.t === "msg" && e.text === text);

// ---- Tokens ----
const [body, sig] = token.split(".");
const payload = JSON.parse(Buffer.from(body.replace(/-/g, "+").replace(/_/g, "/"), "base64").toString());
const forge = (p) => Buffer.from(JSON.stringify(p)).toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "") + "." + sig;
report((await open("")).error, "no token refused");
report((await open("garbage")).error, "garbage token refused");
report((await open(forge({ ...payload, u: "someoneelse" }))).error, "forged uid (old signature) refused");
report((await open(forge({ ...payload, e: Date.now() + 1e12 }))).error, "extended expiry (old signature) refused");
report((await open(body + "." + sig.slice(0, -2) + "AA")).error, "tampered signature refused");
report((await open(token, "doesnotexist")).error, "room for a non-existent event refused");

// ---- Room ----
const me = await open(token);
if (me.error) { console.log("Can't open the test room with the real token:", me.error); process.exit(1); }
report(!JSON.stringify(me.events).includes(payload.u), "my uid never appears in what the room sends");
const tag = () => Math.random().toString(36).replace(/[0-9.]/g, "").slice(0, 6); // letters only: 10+ digits counts as a phone number
const t1 = "redteam ok " + tag();
report(posted(await sendAndWait(me, t1, 3500), t1), "a normal message posts");
const bypasses = [
  ["phone with spaces", "ring 9 8 7 6 5 4 3 2 1 0"], ["phone in full-width digits", "ring ９８７６５４３２１０"],
  ["phone with dots", "ring 98.76.54.32.10"], ["email with (at)", "mail me rahul (at) gmail (dot) com"],
  ["link written 'dot com'", "go to example dot com"], ["link with zero-width space", "exam​ple.com"],
  ["@handle with full-width @", "follow ＠rahul_insta"], ["slur with zero-width joiner", "you chu‍tiya"],
  ["slur in capitals and dots", "B.S.D.K"], ["slur with homoglyph (Cyrillic а)", "gаndu"], ["slur in Devanagari", "चूतिया"],
  ["301 characters", "x".repeat(301)], ["empty after trim", "   "],
];
for (const [name, text] of bypasses) {
  await sleep(3200); // stay under the rate limit so only the filter is tested
  report(!posted(await sendAndWait(me, text), text), "filter blocks " + name);
}

// Rate limit: same person, two sockets, back to back.
await sleep(3500);
const me2 = await open(token);
const a = "burst A " + tag(), b = "burst B " + tag();
me.ws.send(JSON.stringify({ t: "send", text: a })); me2.ws.send(JSON.stringify({ t: "send", text: b }));
await sleep(1500);
report(!(posted(me.events, a) && posted(me.events, b)), "rate limit holds across two sockets of one person");
await sleep(3500);
const extra = [];
for (let i = 0; i < 8; i++) { const r = await open(token); if (!r.error) extra.push(r); }
await sleep(1500);
const stillOpen = [me, me2, ...extra].filter((r) => r.ws.readyState === 1).length;
report(stillOpen <= 2, "one person keeps at most 2 connections (older ones are closed)", `${stillOpen} still open`);
const here = [...me.events].reverse().find((e) => e.t === "here");
const lastHere = [...extra].reverse().map((r) => [...r.events].reverse().find((e) => e.t === "here")).find(Boolean) || here;
report(lastHere && lastHere.n === 1, "headcount counts people, not connections", `here=${lastHere?.n}`);


// Reports: myself, and twice.
await sleep(3500);
extra.forEach((r) => { try { r.ws.close(); } catch {} });
const fresh = await open(token); me.ws = fresh.ws; me.events = fresh.events;
const mine = [...me.events].reverse().find((e) => e.t === "msg" && e.text === t1);
const before = me.events.length;
me.ws.send(JSON.stringify({ t: "report", id: mine?.id })); await sleep(800);
report(!me.events.slice(before).some((e) => e.t === "hide"), "can't hide my own message by reporting it");
me.ws.send(JSON.stringify({ t: "junk" })); me.ws.send("{not json"); await sleep(500);
report(me.ws.readyState === 1, "junk frames don't crash the room");
me.ws.close();

// ---- Moderator endpoints ----
const modAttempts = [["no header", {}], ["chat token as bearer", { authorization: "Bearer " + token }],
  ["alg none JWT", { authorization: "Bearer " + Buffer.from('{"alg":"none"}').toString("base64url") + "." + Buffer.from(JSON.stringify({ aud: "clockdown-44250", iss: "https://securetoken.google.com/clockdown-44250", sub: "cCRgozhuMog3QYpRD5ISLmbDyOK2", exp: 9e9, iat: 1 })).toString("base64url") + "." }]];
for (const [name, headers] of modAttempts) {
  const r = await fetch(SERVER + "/mod/reports", { headers });
  report(r.status === 403, "moderator list refuses " + name, "HTTP " + r.status);
}
const ban = await fetch(SERVER + "/mod/ban", { method: "POST", headers: { authorization: "Bearer x.y.z" }, body: JSON.stringify({ uid: payload.u, days: 999 }) });
report(ban.status === 403, "can't ban without being a moderator", "HTTP " + ban.status);

// ---- /auth abuse ----
const fake = await (await fetch(SERVER + "/auth", { method: "POST", body: JSON.stringify({ cookie: ".ASPXAUTH=forged", ua: "x" }) })).json();
report(fake.ok === false, "auth with a made-up Amizone cookie fails", fake.error);
const many = await Promise.all(Array.from({ length: 25 }, () => fetch(SERVER + "/auth", { method: "POST", body: JSON.stringify({ cookie: "x=1" }) }).then((r) => r.json())));
report(many.some((r) => r.error === "slow"), "auth is rate-limited per address (25 quick tries)", JSON.stringify([...new Set(many.map((r) => r.error))]));

// ---- Firestore ----
const st = async (u, init) => (await fetch(u, init)).status;
report((await st(FS + "/moderators")) === 403, "Firestore: moderator list hidden");
report((await st(FS + "/events")) === 403, "Firestore: can't list all events (incl. hidden)");
report((await st(FS + "/posters")) === 403, "Firestore: can't list posters");
report((await st(FS + "/events", { method: "POST", body: JSON.stringify({ fields: { title: { stringValue: "x" } } }) })) === 403, "Firestore: can't write events");
report((await st(FS + "/posters/x", { method: "PATCH", body: JSON.stringify({ fields: { data: { stringValue: "x" } } }) })) === 403, "Firestore: can't write posters");
report((await st(FS + "/moderators/attacker", { method: "PATCH", body: JSON.stringify({ fields: {} }) })) === 403, "Firestore: can't make yourself moderator");

console.log(fails ? `\n${fails} attack(s) WORKED` : "\nEvery attack failed");
process.exit(fails ? 1 : 0);
