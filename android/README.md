# FinCore for Android 8 and later

This package uses native Android views and direct HTTPS JSON calls. It requests internet access. A profile picture uses the system picker. No SMS reading, browser, WebView, bank connection or device pairing is involved. Signing out clears the in-memory credential. Closing the process or recreating the activity may require another sign-in.

## Pilot owner

The APK displays the account screens immediately. On the first network action it checks the public pilot-origin.txt file on the mobile-preview-20261221 branch in Shivareddy1605/FinCore. Until that file contains a healthy HTTPS origin, onboarding is unavailable. Protect that branch and your GitHub account. The first connection trusts that repository, then stores the successful origin on the device. Do not publish a temporary or untrusted address. If you change servers later, clear the app's storage before reconnecting. Use a compiled, controlled endpoint for a public release.

1. Prepare a dedicated Linux host with Python 3, Git, Docker Engine and Docker Compose v2. Point your DNS name to the host and allow TCP 80 and 443. Keep PostgreSQL and Spring private. Use the included Caddy instance directly at the network edge. Do not put another proxy in front without reviewing client IP handling.
2. Obtain a working Twilio SMS sender and a Resend email sender for your invited testers. Set spending limits. Use only consenting contacts and fictional loan information. Do not post any keys or a list of phone numbers on GitHub.
3. Run on the server

       git clone --single-branch --branch mobile-preview-20261221 https://github.com/Shivareddy1605/FinCore.git
       cd FinCore
       python3 pilot.py setup

   The prompts collect the hostname, sender credentials and invited ten-digit Indian mobile numbers including your own. Secrets remain in .env.pilot on that host. Back up this file securely and back up the database volume. Do not commit either. Startup checks HTTPS health only. Use python3 pilot.py start to restart a configured server.
4. After the health check passes, replace the word pending in android/pilot-origin.txt on that GitHub branch with the verified HTTPS origin printed by setup. Use one line without a trailing slash. Publish no other settings. Allow for GitHub caching.
5. Test the APK with one invited phone on mobile data. Check SMS, email, password recovery and both sign-in methods. Register a dedicated staff account before filling borrower seats. Before creating any customer profile for that account, run python3 pilot.py staff on the host. Sign in again as staff. Keep operator credentials private.
6. Use python3 pilot.py invite to add more consenting numbers. This restarts the API. Use python3 pilot.py status or python3 pilot.py stop to inspect or stop the pilot. The pilot accepts 100 borrower accounts including disabled borrowers. Staff and system accounts are excluded. The limit applies to this dedicated stack only.

Only after device testing, share the APK link with invited users. Each installs it, signs up with a verified phone and email and sets a unique password. They do not configure a server. An internet connection and running API are required. Real contacts and profile photos are personal data. Review consent, retention, deletion, monitoring, backup restoration, security and operational support before accepting any personal data. No real lending, disbursement or payment collection is enabled.

## Build and maintenance

Open android in Android Studio with SDK 35 and Gradle 8.9, or run gradle assembleDebug there with a compatible JDK. Main.java and res are the source. Use your own controlled signing key before distributing a lasting release. The included signed test APK uses a private preview key that is excluded. Changing keys requires uninstalling the previous build. The Android Studio build was not run in the packaging environment. The supplied APK was built with javac, aapt2, D8 and apksig.

For a private fork, change CONFIG in Main.java to a configuration URL under your control before building. Protect the release branch against unauthorized changes.
