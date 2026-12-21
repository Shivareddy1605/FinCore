# Android pilot verification

The native APK compiled and apksig verified its v2 signature. SHA-256

    f023d64540b38c3559d81417bb8379a5e7cd58fb9e019c30e247176d3b1a71ae

An isolated run used PostgreSQL, Spring Boot, the pilot account cap and a local OTP mailbox. The test prepared 101 separate verified phone and email flows and sent all 101 final account creation requests concurrently. 100 returned HTTP 200. One returned 423. The resulting database had 100 borrowers. A further signup was rejected, existing email and mobile logins succeeded and a borrower could not retrieve another borrower's customer record. This measures admission behavior only. See pilot-test.mjs for the isolated test.

A second clean database run rejected an uninvited number. It exercised profile creation and update, draft creation and revision, submission, staff review and approval, offer issuance, schedule retrieval, acceptance, demo disbursement, first installment and the resulting second installment reminder using the API directly.

No Android device or emulator was connected. The deployment stack, public hosting, Gradle build, live SMS and email, sustained simultaneous usage, and real payments were not verified. The full historical Java suite was not rerun. No real banking integration is included.
