# FinCore | Mobile preview

Full source export based on Shivareddy1605/FinCore at 7f31cb0. This demo uses fictional records. It cannot move money, verify identity, approve real credit or access a bank. Use unique demo passwords and invented contact details. No original accounts, local .env or database backups are bundled.
## Quick start on your Windows laptop

Extract fully to a new directory. Leave your original repository untouched. Close previous servers on 3000 and 8080. With PostgreSQL 18 running, JDK 21 or 24, Node 24 and internet available, open Start-FinCore.cmd. If Windows blocks it after download, inspect the scripts before unblocking them. Enter the local postgres password when prompted. This creates or reuses **fincore_preview**, separate from fincore and fincore_test. Only use this launcher locally with synthetic records. It starts two terminals. After both are ready, visit http://localhost:3000 and create an account. New sessions are required after a restart. Close both windows to stop.

For borrower verification or Forgot password, open **%LOCALAPPDATA%\FinCorePreview\mail** in Explorer. The newest file for your test email contains the code. Local files persist, so delete them after use. Codes expire in ten minutes. For hosted email, set RESEND_API_KEY and FINCORE_FROM with a verified sender in the server's private .env.fincore and restart Compose. Do not configure FINCORE_LOCAL_MAILBOX on a public host. Staff accounts require administrator support. There is no SMS integration.

Optional local staff creation in another PowerShell window in this folder while both services run

    .\Create-Staff.ps1 OPERATIONS
    .\Create-Staff.ps1 ADMIN

Keep the generated passwords private. Use separate browser profiles for each role. The node staff commands below only apply to Docker.

## Phone access

[Android preview APK](https://github.com/Shivareddy1605/FinCore/raw/refs/heads/mobile-preview-20261221/downloads/FinCore.apk) includes an offline EMI planner. For the lending workspace use your hosted HTTPS URL in the companion or directly in your mobile browser. The source archive and APK do not host a server. On iOS use Add to Home Screen on your hosted site. Do not type credentials on an unfamiliar domain.

Borrowers have separate Home, Profile, Verify email, Apply, Applications, Offers, My loans and Requests pages. The Requests inbox calculates the next unpaid installment monthly from simulated disbursement in Indian time. It advances when staff record a demo installment. It does not send collection messages, initiate debits or move funds. Email verification does not verify a bank account or identity.


## Optional Docker launch
Use a new folder. Start Docker Desktop in Linux container mode and install Node.js 24 if needed. Stop any existing Next.js dev server using port 3000. Open PowerShell next to this file and run

    node launch.mjs

Open http://localhost:3000 after startup. The first run downloads dependencies and builds both apps. PostgreSQL 18 runs in an isolated Docker volume named fincore-demo_data. No local Java, npm install or database login is required. Keep the generated .env.fincore private and backed up with the matching volume. The start command reuses this file. Use a fresh machine or project name if you already have a fincore-demo Compose stack.

## Try the three roles
1. Choose Create account. Register a borrower using an invented example.com address. Sign in, complete the profile with that same address and a synthetic 10-digit number starting with 6–9. Save a draft and submit it.
2. Create staff accounts from this folder. Each command creates a new unique identity and prints the login once. Keep it private.

       node launch.mjs staff OPERATIONS
       node launch.mjs staff ADMIN

3. In a separate browser profile, sign in as operations. Open Submitted, start review, enter a reason, approve and confirm. Create and issue an offer in Offer management. The admin account also has the portfolio overview and dedicated application detail pages.
4. As borrower refresh account data. Choose Loan offers, select the application, view the schedule and accept. As staff refresh the offer, open repayment history, record demo disbursement and record installment one.
5. In the borrower workspace refresh account data, then choose My loans → View repayment history → Download statement (CSV). A retry of the same recorded installment should leave one entry.

## Manage
    node launch.mjs status
    node launch.mjs logs
    node launch.mjs stop

Stop preserves the database. Run node launch.mjs to restart. Do not delete volumes or regenerate secrets for an existing database. Keep logs private. The file smoke.mjs creates test accounts and records only for disposable local demos. 

## HTTPS on a separate server
Use a Linux host with Docker Compose v2 supporting --wait, Node 24, persistent storage and a domain pointing to it. Permit inbound TCP 80 and 443 for Caddy. Keep 3000, 5432 and 8080 private. Upload a fresh extraction without local secrets. On the server, replace the sample hostname with your own and run

    node launch.mjs start https://demo.example.com

If already initialized, first set PUBLIC_ORIGIN in .env.fincore to the exact HTTPS origin without a trailing slash. Re-run the command. Create staff on that host. Use the HTTPS URL on mobile and desktop. On supported mobile browsers choose Add to Home Screen. Internet access is required. The Android companion opens this same site in the browser. The local launcher binds to loopback only.

## Release boundary
This is a demonstration for synthetic data. Review the HTTPS configuration and restrict access to invited reviewers before wider exposure. Registration is open to anyone who can reach the site. Login limits share the API proxy address. Add edge abuse protection, staff recovery and mandatory verification, retention controls, monitoring and tested restores before general access. No live support, KYC service, payment processor, bank settlement or real lending authorization is included.

## Source map
- frontend/src/app contains Next.js routes, same-origin API handlers and the web manifest.
- frontend/src/components contains the server authorization gate, dashboards, My loans and CSV export.
- src/main/java/com/fincore/api contains the Spring Boot controllers, services and data layer.
- src/main/resources/db/migration contains Flyway V1 through V26. The demo ledger is separate from contractual schedules.
- src/test uses a separate fincore_test database. Never point it at the demo database.
- Historical implementation notes describe earlier milestones. Follow this README for startup.
