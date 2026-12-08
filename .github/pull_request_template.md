<!-- Kestrel Bank change request (RACM-08 / KB-CM-01). Complete every section; reviewers reject PRs with blank sections. -->

## Change summary
<!-- What changes and why. Link the ticket (e.g. MBA-1234). -->

Ticket:

## Change risk
- [ ] Low — no impact on authentication, authorisation, payments, customer data or configuration
- [ ] Medium — touches business logic, data model or dependencies
- [ ] High — touches security controls, secrets/TLS, customer data handling, or production configuration (needs two independent approvals before merge)

Affected areas / controls:

## Testing
- [ ] CI (`CI / build-and-test`) is green on the final commit
- [ ] New or changed behaviour is covered by automated tests
- [ ] Manual verification performed (describe below, attach evidence)

Evidence:

## Rollback plan
- [ ] Change can be reverted with `git revert` and redeploy, no data migration
- [ ] Requires data/config rollback (describe steps below)

Rollback steps:

## Security & compliance
- [ ] No secrets, keys, passwords or customer personal data in code, tests, fixtures or comments
- [ ] Dependency changes reviewed (licence, known vulnerabilities)
- [ ] Code-owner review requested for security-sensitive paths

## Segregation of duties
- [ ] Author is not the approver; at least one independent approval before merge
