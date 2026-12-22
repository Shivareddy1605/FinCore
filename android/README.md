# FinCore for Android 8 and later

This package uses native Android views and direct HTTPS JSON calls. It requests internet access. A profile picture uses the system picker. No SMS reading, browser, WebView, bank connection or device pairing is involved. Signing out clears the in-memory credential. Closing the process or recreating the activity may require another sign-in.

## Render pilot setup for Android 2.3

Update the existing fincore-api service in Environment. Save all changes together. Preserve the database and signing secrets. No credential goes in Android or Git.

| Setting | Value |
| --- | --- |
| FINCORE_REGISTRATION | open accepts any supported Indian mobile subject to verification and capacity, overriding FINCORE_INVITED. Use invite to enforce the list. Unset preserves the original list behavior. |
| FINCORE_PILOT_LIMIT | 100 |
| TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_VERIFY_SERVICE_SID | Keep existing server credentials. The Verify service needs six digits and India delivery. Trial recipients are still restricted by Twilio. |
| BREVO_API_KEY and FINCORE_FROM | Use one transactional API key and a verified sender email address. For Resend use RESEND_API_KEY instead of BREVO_API_KEY and verify the sending domain. Brevo wins if both keys exist. |
| FINCORE_SMS_DAILY_LIMIT, FINCORE_EMAIL_DAILY_LIMIT | Default 200 and 250 send attempts per UTC day. Set lower caps for testing. Set 0 to stop the channel. Also set provider spending limits. |
| FINCORE_LOCAL_MAILBOX | Leave unset. Render ignores the test mailbox. |

Use at least two database pool connections. Budget reservations use a separate transaction so failed provider calls still count. Keep spare pool capacity and test concurrent provider calls before rollout. The pilot has no automatic fallback or verification bypass. The account limit does not guarantee simultaneous service capacity.

After deployment test with two consenting recipients on mobile data. Verify phone, email and password, then save a fictional profile. Test both login identifiers, recovery and sign-out everywhere. A phone OTP confirms access to the number only. Never use real bank or identity documents. Before a public release add independent security and privacy review, monitored delivery, tested backups and a controlled release key. Real lending requires a regulated partner, identity and bank verification, disclosures and consent, payment integration and reconciliation.

For isolated integration testing only, run pilot-test.mjs against a fresh local API with FINCORE_REGISTRATION=open, FINCORE_PILOT_LIMIT=100, FINCORE_PRIVATE_PROXY=true, a temporary FINCORE_LOCAL_MAILBOX and TEST_EMPTY_DATABASE=yes. Run scripts/VerifyEmailCheck.java and scripts/VerifySmsCheck.java with compiled classes and dependencies for intercepted HTTP checks.

## Separate invitation-only Docker deployment

Version 2.3 uses the compiled HTTPS origin in Main.java. The older 2.0 APK still reads pilot-origin.txt. Keep the old address under your control. Only health checks are retried while the service starts. Back dismisses the current request locally. A submitted action may still complete on the server. Check records before resubmitting.

1. Prepare a dedicated Linux host with Python 3, Git, Docker Engine and Docker Compose v2. Point your DNS name to the host and allow TCP 80 and 443. Keep PostgreSQL and Spring private. Use the included Caddy instance directly at the network edge. Do not put another proxy in front without reviewing client IP handling.
2. Obtain a working Twilio SMS sender and a Resend email sender for your invited testers. Set spending limits. Use only consenting contacts and fictional loan information. Do not post any keys or a list of phone numbers on GitHub.
3. Run on the server

       git clone --single-branch --branch mobile-preview-20261221 https://github.com/Shivareddy1605/FinCore.git
       cd FinCore
       python3 pilot.py setup

   The prompts collect the hostname, sender credentials and invited ten-digit Indian mobile numbers including your own. Secrets remain in .env.pilot on that host. Back up this file securely and back up the database volume. Do not commit either. Startup checks HTTPS health only. Use python3 pilot.py start to restart a configured server.
4. For your own server, set origin in Main.java to its verified HTTPS address without a trailing slash, then rebuild and sign the app.
5. Test the APK with one invited phone on mobile data. Check SMS, email, password recovery and both sign-in methods. Register a dedicated staff account before filling borrower seats. Before creating any customer profile for that account, run python3 pilot.py staff on the host. Sign in again as staff. Keep operator credentials private.
6. Use python3 pilot.py invite to add more consenting numbers. This restarts the API. Use python3 pilot.py status or python3 pilot.py stop to inspect or stop the pilot. The pilot accepts 100 borrower accounts including disabled borrowers. Staff and system accounts are excluded. The limit applies to this dedicated stack only.

Only after device testing, share the APK link with invited users. Each installs it, signs up with a verified phone and email and sets a unique password. They do not configure a server. An internet connection and running API are required. Real contacts and profile photos are personal data. Review consent, retention, deletion, monitoring, backup restoration, security and operational support before accepting any personal data. No real lending, disbursement or payment collection is enabled.

## Build and maintenance

Open android in Android Studio with SDK 35 and Gradle 8.9, or run gradle assembleDebug there with a compatible JDK. Main.java and res are the source. Use your own controlled signing key before distributing a lasting release. The included signed test APK uses a private preview key that is excluded. Changing keys requires uninstalling the previous build. The Android Studio build was not run in the packaging environment. The supplied APK was built with javac, aapt2, D8 and apksig.

For a private fork, change origin in Main.java to an HTTPS API origin under your control before building. Protect the release branch against unauthorized changes.

## Render SMS verification

On the backend only, set TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN and TWILIO_VERIFY_SERVICE_SID (VA prefix, six-digit SMS). Use a dedicated Verify service. With this setting Twilio Verify handles mobile challenges without TWILIO_FROM. Leave FINCORE_LOCAL_MAILBOX unset. For invitation-only deployments set FINCORE_REGISTRATION=invite and FINCORE_INVITED to consenting 10-digit Indian numbers separated by commas. Use a trial-verified recipient for trial accounts. Never put secrets or phone lists in source control. The original custom sender remains available when the Verify service is unset. The email configuration above covers verification, sign-in and recovery.

The installed 2.1 build can use the same API. Version 2.2 requests keyboard focus automatically when a challenge starts. A successful send creates a five-minute FinCore flow and only the matching provider verification ID can approve it. For a standalone no-network contract check after Maven compilation, run scripts/VerifySmsCheck.java with the main classes and runtime dependencies on the classpath.

## Distribution checks for the Android pilot

Run the Android pilot checks for the exact commit you intend to distribute. The workflow checks the preview certificate and ZIP alignment, builds an unsigned Play bundle, and exercises clean install, launch and same-version reinstall of the committed APK on disposable emulators. No user credentials or loan requests are involved. These tests cannot cover OEM security prompts or prove upgrades from earlier versions.

Before sharing, test the actual download through a browser on stock Android and a Realme phone, with security scanning enabled, both fresh and over the previous version. Confirm launch from the home screen on mobile data with no developer tools. Record build, OS, device, source and result. Hold distribution on any hang. Testers should never need a laptop or USB debugging.

For a Play internal test, use an owner-controlled upload keystore outside Git. Supply FINCORE_UPLOAD_STORE (absolute path), FINCORE_UPLOAD_STORE_PASSWORD, FINCORE_UPLOAD_ALIAS and FINCORE_UPLOAD_KEY_PASSWORD privately to Gradle. Run gradle -p android bundleRelease with JDK 17, Gradle 8.9 and SDK 35. Check the signing certificate of android/build/outputs/bundle/release/android-release.aab with jarsigner before uploading. Increment versionCode before each new release. Keep Play signing, upload and preview keys separate. A different app signing certificate cannot update existing preview installs in place. Plan migration before enrollment. Never publish the preview build as a lending service.
