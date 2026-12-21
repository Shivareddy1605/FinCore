# FinCore mobile authentication preview

The frontend production build, ESLint and Maven package with test compilation passed. The full historical Java suite was not rerun. LegacyPasswordFixture supplies old endpoints to historical tests only. The running application rejects the previous password-only endpoints.

The API smoke test ran through Next.js and Spring Boot against an isolated PostgreSQL database with all 27 migrations. It checked phone before email, both codes before account creation, invalid input, wrong codes, cooldown, attempt limits, replay and both sign-in channels. A session cookie was issued only after successful login verification. The smoke test reads a private test mailbox and creates test users. Never run it against live accounts.

The Android companion signature was verified. SHA-256 for downloads/FinCore.apk

    511da951827ac4c6f4815150d55a693e56ab6bbdd817e6287c06f6f429c302ee

The companion opens the browser and requires a server. Physical Android hardware, USB forwarding, Windows scripts, Docker deployment, live SMS and email delivery and public TLS were not tested here. No bank linkage, KYC, live transfers or real loan processing is provided. Use synthetic data.
