# Community (version 1): campus events feed

A feed of campus events posted by a moderator, plus live event rooms. Reading the feed needs no sign-in and sends
nothing about the student. Joining rooms is opt-in and does collect data (enrolment number, messages): see "Chat rooms".

## How it fits together

```
Moderator ── admin page (Google sign-in) ──writes──► Firestore "events" + Storage "posters/"
                                                          │ (public read of live events)
Clockdown app (Android + iPhone, shared screen) ◄──reads──┘
   └─ background check (Android keep-alive job ~2 h, daytime; iPhone background refresh) → "new event" notification
```

- **Backend:** `tools/community/` holds `firestore.rules`, `storage.rules`, `firebase.json` and the admin page
  (`admin/index.html`, served by Firebase Hosting).
- **App:** `shared/.../CommunityCore.kt` (reading Firestore's web API, filtering, what to announce),
  `Community.kt` (the screen), `Http.android.kt` / `Http.ios.kt` (one HTTPS request each).
  Android: `CommunityAndroid.kt`; iPhone: `IosCommunity.kt`. No Firebase SDK in the apps.
- **Who sees what:** the student picks a campus once (stays on the phone). They see their campus's posts and "All Amity"
  posts. "Another Amity campus" sees only All Amity. `test` posts show only in debug builds.
- **Order:** pinned (paid) first, then soonest. Past events drop off (no end time = counted as 3 hours long).
- **Notifications:** only for posts with "Notify" ticked, at most 3 per check. The first check on a phone stays quiet.
- **Each event:** "Add to Clockdown" opens the timer editor filled in; "Register" opens the link.

## Data: `events/{id}`

| field | type | notes |
|---|---|---|
| campus | string | `gurugram`, `all` or `test` (the rules allow only these) |
| title | string | 1–120 characters |
| organiser, venue, description | string | |
| startsAt | timestamp | required |
| endsAt | timestamp / null | |
| posterUrl, posterPath | string | poster in Storage, shrunk to ≤1080 px JPEG |
| registerUrl | string | |
| category | string | Fests, Music, Tech, Sports, Arts, Workshops, or blank |
| price | string | as written ("₹199"); blank shows "Free" |
| pinnedUntil | timestamp / null | paid "Featured": the big poster at the top |
| notify | bool | announce it in the background check |
| status | string | `live` or `hidden`; only `live` is public |
| deleteAt | timestamp | event end + 30 days (TTL policy deletes it) |
| createdAt | timestamp | |

`moderators/{uid}`: an empty document per moderator, added by hand. Nobody can read or write this collection from outside.

## Turning it on (one-time setup)

1. Firebase console → new project. Upgrade to the pay-as-you-go plan (Storage needs it) and set a **budget alert of ₹100**.
2. Firestore: create the database (region `asia-south1`, Mumbai). Add a **TTL policy** on collection `events`, field `deleteAt`.
3. Storage: create the default bucket (same region).
4. Authentication: enable the **Google** provider.
5. Project settings → add a **Web app**; paste its config into `tools/community/admin/index.html`.
6. Put the project ID in `Community.PROJECT` (`CommunityCore.kt`).
7. Deploy from `tools/community`: `firebase deploy` (rules + admin page at `https://<project>.web.app`).
8. Open the admin page and sign in: it shows your ID. In Firestore add `moderators/<that ID>` (no fields needed).
9. Post a `test` event and check it in a debug build on both phones.

## Launch day

- Set `Community.LIVE = true`. Until then release builds keep the "Coming soon" tab on Android and no tab on iPhone.
- Publish the privacy policy section below (both copies).
- **Play data safety form and App Store privacy labels must change:** rooms collect an identifier (enrolment number,
  linked to the student) and user content (messages), for app functionality and safety, not shared, deletable on
  request. "No data collected" is no longer true once rooms ship.

## Look

Always dark with an amber accent, posters first (clubs send 4:5 Instagram posters full of text). Events | Rooms switch at
the top. Events: "Live now" strip, the featured poster with Register, category chips, "This week" poster row, "All
upcoming" list. Tapping an event opens its page: the whole poster uncropped, details, and a bar fixed at the bottom
with price, countdown bell and Register. Rooms: live rooms and ones opening soon; a room is an anonymous chat
("Calm Otter"). The demo (App Store review, "See a demo") shows made-up events with real free-licensed Wikimedia
Commons posters and a made-up chat that never leaves the phone.

## Chat rooms (built, free)

A Cloudflare Worker, `tools/community/chat` (deploy: `wrangler deploy` there), at
`https://clockdown-chat.elocent-mail-inbound.workers.dev`, on the free plan with SQLite Durable Objects.

- **Join:** the first time, the app shows the rooms notice (consent). Then it sends its Amizone session ONCE to
  `/auth`; the Worker reads Amizone's Home header (enrolment number, campus) and My Profile (date of birth), keeps
  none of the session, refuses under-18s and banned students, and returns a 30-day chat token. Chat identity = keyed
  hash of the enrolment number; the number itself sits only in the Directory object, for moderators.
- **Rooms:** one Durable Object per event, `wss://…/room/<eventId>?token=`. Opens 30 min before the start, read-only
  after the end, deleted 24 h after the end. Anonymous name per room ("Bold Falcon"), live headcount.
- **Filters:** phone numbers, emails, links, @handles, slurs/abuse (English and Hinglish, list in `src/index.js`),
  300 characters, 1 message per 3 s and 20 a minute.
- **Reports:** long-press a message. 3 different reporters hide it for everyone and send it to the admin page's
  "Reported messages" (kept 30 days) with the enrolment number. Moderator: Ban 1/7/30 days, Unban, Dismiss.
- **Moderators:** the admin page sends its Google sign-in (Firebase ID token); the Worker checks it against Google's
  keys and `MOD_UIDS` in `wrangler.toml`.
- **Secrets:** `TOKEN_SECRET` (signs chat passes and names; changing it signs everyone out of rooms) and `UID_SECRET`
  (turns enrolment numbers into chat identities; never change it, or bans and reports lose their owners). Both random,
  set with `wrangler secret put`, never written down.
- **Hardening (red-team, 15 Dec 2026):** rate limit per person across connections, at most 2 connections per person,
  headcount of people, unique names per room, campus enforced, every report reaches the moderator (3 hide it), report
  limit 5/hour, bans checked on join/post/report, /auth limited to 6 tries per 10 minutes per address, moderator can
  close a room, Dismiss shows a hidden message again, "Forget a student", enrolment records deleted 90 days after last
  use, chat pass lasts 7 days. Checks: `node filter-test.mjs src/index.js` and `node redteam.mjs <tokenFile> <eventId>`.
- **Known limits (accepted):** the free quotas (Firestore 50k reads/day, Workers 100k requests/day) can be exhausted
  by someone hammering them; the Spark plan never bills, it just stops until the daily reset. The chat pass travels in
  the WebSocket URL over TLS (not logged by us).

### Privacy policy, to publish with the launch

Add to the policy (both copies), and change "Everything Clockdown stores is on your phone":

> **Community and event rooms.** The Community feed is read from Google Firebase; nothing about you is sent to read it.
> If you choose to join event rooms, Clockdown checks once with Amizone that you are an Amity student aged 18 or over,
> using your Amizone session for that single check (it is not kept). Your enrolment number and campus are then stored
> on Clockdown's chat server (Cloudflare) so a moderator can act on reports. Other students only see a random name.
> Messages are deleted 24 hours after the event; messages reported by other students are kept for 30 days and then
> deleted. To have your rooms data removed, email support@elocent.com.

## Later (version 2, not built)

Amizone-verified identity (a server checks the session and gives a Firebase login), event chat on the campus Wi-Fi,
"Interested" counts, instant push for paid "urgent" pins. That is where DPDP's real work starts: consent notice,
grievance contact, under-18 rules, a DPA with Google.
