
# FinCore

FinCore is an India-focused lending platform designed around transparent loan terms, traceable operations, and clear customer disclosures.

## Project Goals

- Provide a customer portal for loan applications and application status.
- Provide a finance operations dashboard for reviewing applications and managing loan workflows.
- Provide an audit console for inspecting offer versions, consent records, calculations, and operational events.
- Calculate loan amounts and repayment schedules using Java BigDecimal and explicit rounding rules.
- Keep accepted loan terms immutable and record subsequent changes as auditable events.
- Track repayment records, payment reconciliation, cancellations, and refunds.

## Initial Prototype

The initial version uses fictional data and simulated transactions.

It does not perform real KYC checks, credit bureau enquiries, loan disbursements, or payment processing.

## Planned Technology Stack

- Frontend: React and Vite
- Backend: Java and Spring Boot
- Database: PostgreSQL
- Version control: Git

## Development Principles

- Transparent calculations and disclosures
- Secure handling of sensitive data
- Role-based access control
- Auditable business events
- Automated testing and independent calculation checks
- Responsive and accessible user interfaces

## Important Note

This project is a software development prototype, not a live lending service or a determination of regulatory compliance. Legal and compliance requirements must be reviewed by qualified professionals before any real-world lending activity.


## Authentication Rate Limiting

FinCore currently implements two in-memory authentication
rate-limiting controls:

- Account-level: 5 failed login attempts per 15 minutes.
- Client-origin: 30 failed login attempts per 15 minutes.

Both controls use fixed time windows.

### Security and Deployment Limitations

1. Rate-limit state is stored in application memory and is
   not shared across multiple application instances.

2. Client addresses are currently resolved using
   HttpServletRequest.getRemoteAddr().

3. Forwarded headers are not trusted by the application's
   custom client-address resolver.

4. Reverse-proxy deployments require a separately reviewed
   trusted-proxy configuration before client-origin
   identification can be considered reliable.

5. Client-origin blocking may affect legitimate borrowers
   sharing a public IP address.

6. Account-level blocking can be abused to temporarily
   prevent a legitimate borrower from logging in.

7. These controls are suitable for the current prototype
   but require further security review before production.

### Future Improvements

- Shared rate-limit storage for multi-instance deployments.
- Trusted reverse-proxy configuration.
- Safer handling of shared public IP addresses.
- Additional anti-abuse controls and account recovery.
- Authentication security monitoring.
- Load and concurrency testing.