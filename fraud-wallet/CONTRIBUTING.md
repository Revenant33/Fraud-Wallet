# Working rules

Even solo, work like a team: it is part of what the project demonstrates.

## Branching

- `main` is always deployable. Nobody commits to it directly.
- Work happens on short branches named `type/short-description`:
  `feat/account-crud`, `fix/idempotency-key`, `chore/ci-gitleaks`, `docs/threat-model`.
- Every branch is merged through a **pull request**, even if you review it yourself.
  Write what changed and how you tested it.
- Squash merge, then delete the branch.

## Commit messages (Conventional Commits)

```
feat(account): add account creation endpoint
fix(transaction): reject duplicate idempotency key
test(fraud): cover burst-transfer rule
docs(adr): record the choice of Keycloak
chore(ci): add gitleaks scan
```

Format: `type(scope): imperative summary`. Types: `feat`, `fix`, `test`, `docs`,
`refactor`, `chore`, `ci`.

## Definition of done

A change is done only when:

1. It builds and all tests pass locally and in CI
2. New behaviour has tests (unit, and integration when it touches a database or Kafka)
3. No secret, password or token is in the diff
4. Input is validated and the endpoint checks who is allowed to call it
5. Docs are updated if behaviour or architecture changed (an ADR for any real decision)
6. Bugs fixed are logged in `docs/bug-log.md` (symptom, root cause, fix, test added)

## Secrets

Never commit `.env`, keys or certificates. Use `.env.example` for the list of
variables and `.env` locally. CI scans every push with Gitleaks.
