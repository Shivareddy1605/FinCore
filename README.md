# FinCore | Mobile preview

Full source export based on Shivareddy1605/FinCore at 7f31cb0. This demo uses fictional records. It cannot move money, verify identity, approve real credit or access a bank. Use unique demo passwords and invented contact details. No original accounts, local .env or database backups are bundled.
## Quick start on your Windows laptop

Extract fully to a new directory. Leave your original repository untouched. Close previous servers on 3000 and 8080. With PostgreSQL 18 running, JDK 21 or 24, Node 24 and internet available, open Start-FinCore.cmd. If Windows blocks it after download, inspect the scripts before unblocking them. Enter the local postgres password when prompted. This creates or reuses **fincore_preview**, separate from fincore and fincore_test. Only use this launcher locally with synthetic records. It starts two terminals. After both are ready, visit http://localhost:3000 and create an account. New sessions are required after a restart. Close both windows to stop.

## Sign up and sign in

Create account starts with the 10 digits of an Indian mobile number. Verify the SMS code, enter email, verify the email code and then choose a password. No borrower is created until the final step. This verifies access to both contacts. It cannot establish a banking relationship. Do not submit banking credentials or bank-issued codes.

Sign in with email or verified mobile and password, then enter the code sent to that same channel. Users created before migration V27 should sign in by email first. Borrowers can choose Profile → Add mobile sign-in. A borrower profile's ordinary contact number does not grant access. V27 ends existing sessions. Use a unique test password. Password recovery remains email-only for borrowers.

Windows preview writes synthetic codes under **%LOCALAPPDATA%\FinCorePreview\mail** on the PC. Sort by newest and match the contact. Delete these files after use. Do not share them or use this mode for live accounts. Signup and login codes expire after five minutes and five incorrect attempts. A resend replaces that challenge after a one-minute wait. Resend uses the same channel. Recovery codes are separate.

For hosted delivery on Compose, set TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN and TWILIO_FROM (authorized SMS sender), RESEND_API_KEY and FINCORE_FROM (verified email sender) in your private .env.fincore. Confirm SMS templates and sender permissions with your provider. Never push credentials. Restart Compose and test with authorized contacts. If a provider is missing, that channel cannot complete verification. Configure edge rate limits before allowing external use. The backend currently sees a shared proxy address and limits total flow sends through it to 120 per hour.

Optional local staff creation in another PowerShell window in this folder while both services run

    .\Create-Staff.ps1 OPERATIONS
    .\Create-Staff.ps1 ADMIN

Register each staff member through both verification steps in a separate account first. Do not create a borrower profile for staff. The script asks for the verified email and a database administrator password. Use separate browser profiles for each role. The node staff commands below only apply to Docker.

## Phone access

[Android preview APK](https://github.com/Shivareddy1605/FinCore/raw/refs/heads/mobile-preview-20261221/downloads/FinCore.apk) opens sign-in and registration in the system browser. Under Server settings, enter your trusted HTTPS origin. This branch does not host a live service. To test on your own Android device with the Windows launcher, connect over USB with Android debugging authorized on your trusted laptop, install Android platform tools, run `adb reverse tcp:3000 tcp:3000`, then select Use USB preview. Stop forwarding with `adb reverse --remove tcp:3000` and turn off USB debugging when finished. Use only synthetic data. For iOS use the hosted site in Safari.

Borrowers have separate Home, Profile, Verify email, Apply, Applications, Offers, My loans and Requests pages. The Requests inbox calculates the next unpaid installment monthly from simulated disbursement in Indian time. It advances when staff record a demo installment. It does not send collection messages, initiate debits or move funds. Email verification does not verify a bank account or identity.


## Optional Docker launch
Use a new folder. Start Docker Desktop in Linux container mode and install Node.js 24 if needed. Stop any existing Next.js dev server using port 3000. Open PowerShell next to this file and run

    node launch.mjs

Open http://localhost:3000 after startup. The first run downloads dependencies and builds both apps. PostgreSQL 18 runs in an isolated Docker volume named fincore-demo_data. No local Java, npm install or database login is required. Keep the generated .env.fincore private and backed up with the matching volume. The start command reuses this file. Use a fresh machine or project name if you already have a fincore-demo Compose stack.

## Try the three roles
1. Choose Create account. Register a borrower using an invented example.com address. Sign in, complete the profile with that same address and a synthetic 10-digit number starting with 6–9. Save a draft and submit it.
2. For Docker, register dedicated accounts first, then promote them before creating any customer profiles. Substitute each verified address below.

       node launch.mjs staff OPERATIONS verified-ops@example.com
       node launch.mjs staff ADMIN verified-admin@example.com

3. In a separate browser profile, sign in as operations. Open Submitted, start review, enter a reason, approve and confirm. Create and issue an offer in Offer management. The admin account also has the portfolio overview and dedicated application detail pages.
4. As borrower refresh account data. Choose Loan offers, select the application, view the schedule and accept. As staff refresh the offer, open repayment history, record demo disbursement and record installment one.
5. In the borrower workspace refresh account data, then choose My loans → View repayment history → Download statement (CSV). A retry of the same recorded installment should leave one entry.

## Manage
    node launch.mjs status
    node launch.mjs logs
    node launch.mjs stop

Stop preserves the database. Run node launch.mjs to restart. Do not delete volumes or regenerate secrets for an existing database. Keep logs private. The file smoke.mjs uses a local developer mailbox. Run only against an isolated local preview. 

## HTTPS on a separate server
Use a Linux host with Docker Compose v2 supporting --wait, Node 24, persistent storage and a domain pointing to it. Permit inbound TCP 80 and 443 for Caddy. Keep 3000, 5432 and 8080 private. Upload a fresh extraction without local secrets. On the server, replace the sample hostname with your own and run

    node launch.mjs start https://demo.example.com

If already initialized, first set PUBLIC_ORIGIN in .env.fincore to the exact HTTPS origin without a trailing slash. Re-run the command. Create staff on that host. Use the HTTPS URL on mobile and desktop. On supported mobile browsers choose Add to Home Screen. Internet access is required. The Android companion opens this same site in the browser. The local launcher binds to loopback only.

## Release boundary
This is a demonstration for synthetic data. Review the HTTPS configuration and restrict access to invited reviewers before wider exposure. Registration is open to anyone who can reach the site. Login limits share the API proxy address. Add edge abuse protection, staff recovery and stronger staff authentication, retention controls, monitoring and tested restores before general access. No live support, KYC service, payment processor, bank settlement or real lending authorization is included.

## Source map
- frontend/src/app contains Next.js routes, same-origin API handlers and the web manifest.
- frontend/src/components contains the server authorization gate, dashboards, My loans and CSV export.
- src/main/java/com/fincore/api contains the Spring Boot controllers, services and data layer.
- src/main/resources/db/migration contains Flyway V1 through V27. The demo ledger is separate from contractual schedules.
- src/test uses a separate fincore_test database. Never point it at the demo database.
- Historical implementation notes describe earlier milestones. Follow this README for startup.
