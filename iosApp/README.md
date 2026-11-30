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

1. **Sign in to Amizone** (Home → "Sign in" / the settings button → Sign in). Type the login and solve the captcha.
   *The big question: does Amizone's captcha work on iPhone, and does it land back in the app signed in?*
2. Home shows today's and tomorrow's classes; Attendance shows your numbers.
3. Pull down on Attendance to refresh; the refresh button on Home syncs again.
4. Make a timer a few minutes ahead: a notification should come (allow notifications when asked).
5. Close the app fully and open it again: everything should still be there.
6. Settings button → Sign out, then sign in again.

Not in this build yet: the LMS tab, auto-login with a saved password, loud alarms (AlarmKit), widgets, iPhone Settings.
