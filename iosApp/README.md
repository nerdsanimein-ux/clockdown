# Clockdown for iPhone: running it on a Mac

The iPhone app is a thin Swift shell (`iosApp/`) around the shared Kotlin code (`shared/`). Every screen is shared with
Android; the iPhone's own parts are in `shared/src/iosMain` (sign-in, storage, sync, reminders).

## One-time setup (about 15 minutes)

You need Xcode (already installed) and these, in Terminal:

```sh
# Homebrew, if the Mac doesn't have it yet (check with: brew -v)
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"

brew install xcodegen          # makes the Xcode project from iosApp/project.yml
brew install --cask temurin@17 # Java 17, for building the shared Kotlin code
```

Then get the code (the `ios` branch) and make the Xcode project:

```sh
git clone -b ios https://github.com/nerdsanimein-ux/clockdown.git
cd clockdown/iosApp
xcodegen generate
open iosApp.xcodeproj
```

The first build takes 5–10 minutes (it builds the shared Kotlin code); after that it's quick.

## Run in the iPhone simulator

In Xcode, pick an iPhone simulator at the top (e.g. "iPhone 16"), then press ▶ Run.

## Run on a real iPhone (free Apple ID, no $99)

1. Xcode → Settings → Accounts → **+** → sign in with your Apple ID. It becomes a "Personal Team".
2. Click the **iosApp** project → target **iosApp** → **Signing & Capabilities** → Team: your Personal Team.
   If it says the bundle identifier is taken, change `com.rishabh.clockdown` to something unique, like `com.rishabh.clockdown.test`.
3. Plug the iPhone in with a cable, tap **Trust** on the iPhone.
4. On the iPhone: Settings → Privacy & Security → **Developer Mode** → on (it restarts).
5. Pick the iPhone at the top of Xcode and press ▶ Run.
6. The first time, the iPhone says the developer isn't trusted: Settings → General → **VPN & Device Management** → your
   Apple ID → **Trust**. Then open Clockdown.

A free Apple ID's app works for 7 days; run it from Xcode again to renew. The $99 account is only for TestFlight and the App Store.

## What to test

Use an iPhone on **iOS 26** for the alarm test if you have one (Settings → General → About → iOS Version).

1. **Sign in to Amizone** (Home → Sign in, or Settings → Sign in). Type the login and solve the captcha.
   *The big question: does Amizone's captcha work on iPhone, and does it land back in the app signed in?*
2. Home shows today's and tomorrow's classes; **Attendance** shows your numbers (pull down to refresh).
3. **LMS** tab: courses, Due soon, Updates. Open a course, then a file or link: it should open signed in inside the app.
   Open an assignment: "Check Moodle again" should work.
4. **Settings** (gear on Home): change class reminders, attendance target, theme. All should stick after closing the app.
5. **Reminders**: allow notifications, make a timer 3–4 minutes ahead with a 1–2 minute alarm. On iOS 26 with
   "Ring like an alarm" on, it should ring like the Clock app (allow alarms when asked); otherwise a notification.
6. **Auto-login**: Settings → Sign out, then Sign in again. Your login should be filled in; touch the page once the
   captcha is done and it should press Login by itself. ("Forget saved login" in Settings removes it.)
7. Close the app fully and open it again: everything should still be there.

If something fails, a screenshot (or Xcode's red error text) is all that's needed to fix it.

Not in this build: widgets (they need the $99 Apple account for App Groups), sharing a downloaded file.
