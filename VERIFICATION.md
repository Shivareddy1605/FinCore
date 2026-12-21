# Release checks • 21 December 2026

The Java 21 backend and the Next.js standalone production build ran together against isolated PostgreSQL 18. Flyway applied migrations 1–26 to an empty database. Browser tests used Chromium with synthetic accounts.

- Registered and signed in as borrower, operations and admin. A borrower received 403 on the staff queue. Anonymous admin navigation reached login.
- Created a profile, submitted a ₹20,000 request, reviewed it, issued and accepted a 12-month offer at 10.5% and opened its contractual schedule.
- Recorded a simulated disbursement. Repeated requests for installment 1 left one row. The next request showed installment 2. The inbox cleared after all 12 installments. A borrower CSV downloaded successfully.
- Verified a borrower code via a temporary local mailbox and saved a JPEG avatar. A password reset invalidated the earlier session. Reusing the reset code returned 400. A fresh login with the new password succeeded.
- Screen-width checks covered 360, 390 and 1366 CSS pixels on 12 routes. No horizontal page overflow was detected. The final calendar export, icon and spacing changes followed these checks.
- Android preview package signing verified with apksig. The signing key is excluded.

Unverified here: physical-device behavior, live email delivery, PowerShell launcher, Docker Compose, public DNS/TLS and load capacity. Do not use real financial data. Real credit decisions, identity checks, transfers, bank requests and automatic debits are outside this preview.

The Android package SHA-256 is `e692784b27b043a170c1510524de97138e9f7c4834294417f0233d16e5476768`.
