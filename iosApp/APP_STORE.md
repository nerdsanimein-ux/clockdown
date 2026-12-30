# Clockdown on the App Store: listing text

Paste these into App Store Connect (App Information, and the version page). Apple's limits are in brackets.

## App Information

- **Name** (30): Clockdown: Amizone Companion (the home-screen name stays "Clockdown"; the user has Amity's permission to use "Amizone")
- **Subtitle** (30): Classes, attendance & timers
- **Bundle ID:** com.rishabh.clockdown (if Apple says it's taken: com.elocent.clockdown)
- **Primary category:** Education · **Secondary:** Productivity
- **Age rating:** 4+ (answer "None" to every question; Moodle pages stay on amizone.net, other websites open in Safari,
  so there is no unrestricted web access)
- **Copyright:** © 2026 ELOCENT
- **Support URL:** https://nerdsanimein-ux.github.io/clockdown/
- **Privacy Policy URL:** https://nerdsanimein-ux.github.io/clockdown/privacy.html (add the iPhone section below first)
- **Price:** Free · **Availability:** India (add more countries later if wanted)

## Version 2.2.3

**Promotional text** (170):

> Your Amizone timetable, attendance and LMS deadlines in one place, with countdowns and alarms that ring before every class. No ads, no tracking.

**Keywords** (100, commas, no spaces):

> timetable,attendance,class,timer,countdown,lms,moodle,alarm,student,college,reminder,deadline

Leaving out "Amity" and "Amizone" on purpose: Apple's guideline 2.3.7 doesn't allow other companies' trademarks in
keywords. The description mentions Amizone, which is allowed because it says what the app works with.

**Description** (4000):

> Clockdown counts down to the things you don't want to miss, so you can stop checking the clock.
>
> YOUR CLASSES, AUTOMATICALLY
> Sign in to Amizone once, on Amizone's own page, and your timetable shows up with live countdowns: today, tomorrow and the week ahead, with rooms and teachers. Holidays from Amizone's calendar are there too.
>
> ATTENDANCE
> Every subject's percentage in Amizone's own green, yellow and red. See how many classes you need to get back above your target, or how many you can miss, which of today's classes are marked, and a recovery plan built from your real timetable. Get told when attendance is marked or a subject drops to yellow or red, and get a "Don't skip" reminder before a class you can't afford to miss.
>
> LMS
> Your courses, assignments and deadlines from the LMS. Reminders 24 hours and 3 hours before anything that isn't submitted yet. Open course files right in the app, or share them.
>
> ALARMS THAT ACTUALLY RING
> Reminders before every class and timer. On iOS 26 and later, Clockdown can ring like the Clock app, even on silent, until you stop it. Pick from five alert sounds.
>
> COUNTDOWNS FOR ANYTHING
> Make your own timers with a name, date, time, emoji and colour: exams, trips, deadlines, birthdays.
>
> PRIVATE BY DESIGN
> No ads, no tracking, no account of its own. Your Amizone login is kept in the iPhone's Keychain, and your timetable, attendance and LMS data stay on your iPhone. The app only talks to Amizone and its LMS.
>
> Clockdown is made by ELOCENT for Amity students. It is not an official app of Amity University, Amizone or Amity's LMS: it signs in with your own login, only to show you your own data.

**What's New** (first release): leave empty (Apple doesn't ask for it on a first version).

## App Review Information

- **Sign-in required:** Yes. Tick "Sign-in required" and enter your own Amizone ID and a **temporary** password in
  Apple's User name / Password boxes (never in this file or the notes). Before submitting, change your Amizone password
  to that temporary one; change it back once the app is approved. The demo below is the reviewer's way in if Amizone
  won't let them sign in from abroad.
- **Contact:** your name, phone and email.
- **Notes:**

> Clockdown is for students of Amity University. It signs in to Amizone, the university's student portal, on Amizone's own page (shown in a web view), with the student's own login, and reads only that student's timetable, attendance and LMS data.
>
> Two ways to review it:
> 1. Real account: the sign-in details above are a real student account. Tap "Sign in to Amizone" on Home and use them on Amizone's page. Amizone may show a captcha, and it may refuse sign-ins from outside India; if so, please use the demo.
> 2. Demo with made-up data: tap "Sign in to Amizone" on Home, then "See a demo" at the top right (it's also under Settings > Amizone). The demo shows the Home, Attendance and LMS tabs and lets you add timers. "Exit demo" returns to the app.
>
> Alarms: with "Ring like an alarm" on (Settings > Class alarms), reminders use AlarmKit so they ring like the Clock app. "Test: ring in 1 minute" in the same section shows it working.
>
> Background refresh: used now and then to read attendance from Amizone, so the "attendance marked" and "dropped to yellow" notifications can arrive without opening the app.
>
> Clockdown is made by ELOCENT, incubated at Amity Innovation Incubator. It is not an official Amity app.

## App Privacy (the questionnaire)

Which answer depends on whether the build has Community on (`Community.LIVE`). The plan is to launch with it on.

**With Community on (event rooms):**

- **Do you or your third-party partners collect data from this app?** Yes.
- **Identifiers → User ID** (the enrolment number, kept on the chat server for moderation)
  - Use: **App Functionality** (keeping rooms safe: acting on reports, pausing access)
  - **Linked to the user:** Yes · **Used for tracking:** No
- **User Content → Other User Content** (room messages; deleted a day after the event, reported ones after 30 days)
  - Use: **App Functionality**
  - **Linked to the user:** Yes · **Used for tracking:** No
- Nothing else. The Amizone login, timetable, attendance, LMS data and profile stay on the phone. The Community feed is
  only read. Campus and date of birth are checked but not stored. Optional collection still has to be declared, so both
  rows apply even though rooms are opt-in.
- **Tracking:** No.

**With Community off:** "Data Not Collected". Nothing goes to the developer: the iPhone app has no crash reports and no
version count (those are Android-only).

**Play Console data safety (Android), with Community on:**

- **Collected, not shared:**
  - **Personal info → User IDs**, for **App functionality** and **Fraud prevention, security, and compliance**
  - **Messages → Other in-app messages**, for **App functionality**
- **Both rows:**
  - Optional: **users can choose** ("Join rooms")
  - Processed ephemerally: **No**
- **Already declared before:** **App info and performance → Crash logs and Diagnostics** (Sentry, optional) and the
  anonymous version count, if they're on the form.
- **Security practices:**
  - Encrypted in transit: **Yes**
  - Users can request deletion: **Yes** (support@elocent.com, and "Forget a student" on the admin page)

## Privacy policy: the iPhone section to add

Add to privacy.html (gh-pages branch), after "Your Amizone ID and password":

> **On iPhone**
> The iPhone app works the same way, with these differences: your Amizone ID, password and sessions are kept in the iPhone's Keychain, and other data in the app's own storage on your iPhone. The iPhone app sends no crash reports and no version count. Reminders and alarms are set on your iPhone with Apple's notifications and alarms, and background refresh (when iOS allows it) reads your attendance from Amizone. Course files you open are kept in the app's own storage until you sign out.

Also change "Developer: ELOCENT" line's app list to mention both: "App: Clockdown (Android com.rishabh.clockdown, iPhone)".

## Screenshots

6.9" iPhone (1320 × 2868), 3 to 10 of them, from the cloud build's "iphone-screenshots" artifact (demo data only).
Order: Home, Attendance, LMS, Settings.
