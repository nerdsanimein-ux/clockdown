# Community (version 1): campus events feed

A read-only feed of campus events, posted by a moderator. Students never sign in and the app sends nothing about them:
it only reads. That keeps DPDP and the store privacy labels simple ("Data Not Collected").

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
- Update the privacy policy: the app now reads the Community feed from Google Firebase (Google sees the phone's IP
  address, as with any website); still nothing about students is collected. Play's data safety form stays "no data collected".

## Look

Always dark with an amber accent, posters first (clubs send 4:5 Instagram posters full of text). Events | Rooms switch at
the top. Events: "Live now" strip, the featured poster with Register, category chips, "This week" poster row, "All
upcoming" list. Tapping an event opens its page: the whole poster uncropped, details, and a bar fixed at the bottom
with price, countdown bell and Register. Rooms: live rooms and ones opening soon; a room is an anonymous chat
("Calm Otter"). Rooms have no server yet: messages stay on the phone. Debug builds without a Firebase project show
the demo events (real free-licensed posters from Wikimedia Commons, loaded over the network).

## Later (version 2, not built)

Amizone-verified identity (a server checks the session and gives a Firebase login), event chat on the campus Wi-Fi,
"Interested" counts, instant push for paid "urgent" pins. That is where DPDP's real work starts: consent notice,
grievance contact, under-18 rules, a DPA with Google.
