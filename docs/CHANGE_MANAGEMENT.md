# Kestrel Bank — Change Management Controls

Repository: online banking application (`bank/`, Spring Boot "Digital Bank").
Owner: Kestrel Platform Engineering, with Kestrel Security Engineering for security-sensitive paths.
Audit reference: Group Internal Audit — Technology, Risk & Control Matrix **RACM-08**
(KB-CM-01 change authorisation & segregation of duties; KB-CM-02 automated build/test gating).

| Framework | Requirement |
|---|---|
| SOX ITGC | Change Management: authorised, tested and approved changes only |
| NIST 800-53 | CM-3 (configuration change control), CM-5 (access restrictions for change), SA-11 (developer testing), SA-15 (development process) |
| PCI DSS v4.0 | 6.2.3 (code review before release), 6.5.1–6.5.6 (change control) |

## 1. Controls implemented in this repository

| Control | Implementation | Evidence |
|---|---|---|
| Automated build/test gate | `.github/workflows/ci.yml` (`CI / build-and-test`): runs on every pull request and push, JDK 11, `mvn package` in `bank/` (compile + unit tests + WAR). No `continue-on-error`; a failing test fails the job. Surefire reports uploaded as the `surefire-reports` artifact. | Actions run + artifact per commit |
| Runnable build | Unresolvable CodeSV dependency (`codesv-dist-jar:2.0.8`, dead Bintray repo) removed from `bank/pom.xml`; the CodeSV-dependent `**/junit/search/**` tests are excluded from compile and Surefire. | `mvn package` succeeds from a clean checkout |
| Baseline test suite | `bank/src/test/java/io/digisic/bank/test/unit/`: application context loads, anonymous → login redirect, seeded login works, bad password rejected, API denies anonymous and invalid tokens, API token flow works. | Surefire report |
| Code ownership | `.github/CODEOWNERS`: `@COG-GTM/kestrel-platform` owns everything by default; `@COG-GTM/kestrel-security` is the **sole** owner of the whole `bank/` module except its prose `*.md` docs (Platform): everything packaged into the deployed WAR (all of `bank/src/main/`: Java code including security config, JWT/authentication, controllers, the `service/`, `repository/` and `model/` layers that decide which customer's accounts, transactions and linked-bank credentials a request reaches, and role constants; `application.properties`, keystore, `server.xml`, every template and all static JS/CSS/HTML served on the bank origin; `webapp/` `META-INF` context, `WEB-INF/web.xml` and any bundled libraries), plus the bank `Dockerfile`, `pom.xml`, Maven wrapper and all of `bank/src/test/` (tests and test resources, so tests cannot be disabled or skipped with Platform approval); it also solely owns the `deploy/` manifests and `broker/` (JMS broker image), the whole Digital Credit service `credit/` (card-data API: authentication, role model, role checks, credentials, TLS, POM and Dockerfile), the root POM and `.mvn/` Maven settings, `.github/workflows/` and `CODEOWNERS` (a Platform approval cannot satisfy code-owner review there) and co-owns `.github/` and this document. | CODEOWNERS review requests on PRs |
| Change record | `.github/pull_request_template.md`: ticket link, change-risk rating, test evidence, rollback plan, security and segregation-of-duties checklist. | PR description |
| Dependency hygiene | `.github/dependabot.yml`: weekly Maven (`/bank`, the module the CI gate builds) and GitHub Actions updates. | Dependabot PRs |

> The `kestrel-platform` and `kestrel-security` teams are placeholders. Repo admins must create
> them (or replace them with the real owning teams) as **visible** (not secret) teams with
> **write** access, or GitHub ignores the CODEOWNERS entries and cannot require their approval.

## 2. Required branch protection (governance action for repo admins)

Branch protection cannot be set from a pull request. A repository admin must configure the
following on `master` (Settings → Branches → Branch protection rule, or an equivalent ruleset)
and record the change in the change log. Until this is done, KB-CM-01 remains **open**.

| Setting | Required value |
|---|---|
| Require a pull request before merging | On |
| Required approving reviews | **2** for every PR (GitHub applies one count to all PRs, so the two-approval rule for High-risk changes is enforced by requiring two everywhere) |
| Dismiss stale approvals when new commits are pushed | On |
| Require review from Code Owners | On |
| Require approval of the most recent reviewable push | On (author cannot self-approve their last push) |
| Require status checks to pass before merging | On — required check: **`build-and-test`** (the `build-and-test` job of the `CI` workflow; GitHub shows it as `CI / build-and-test`) |
| Require branches to be up to date before merging | On |
| Require conversation resolution before merging | On |
| Require signed commits | On (GPG, SSH or S/MIME; verified identity matching a Kestrel account) |
| Require linear history | Off (merge commits are the standard merge method, see section 4) |
| Do not allow bypassing the above settings | On (applies to administrators) |
| Allow force pushes / Allow deletions | Off |

Equivalent CLI (admin token required). The required check is pinned to the GitHub Actions app
(`app_id` 15368), so a commit status named `build-and-test` posted by any other integration or
token does not satisfy it:

```bash
gh api -X PUT repos/<owner>/<repo>/branches/master/protection --input - <<'JSON'
{
  "required_status_checks": { "strict": true, "checks": [{ "context": "build-and-test", "app_id": 15368 }] },
  "enforce_admins": true,
  "required_pull_request_reviews": {
    "required_approving_review_count": 2,
    "require_code_owner_reviews": true,
    "dismiss_stale_reviews": true,
    "require_last_push_approval": true
  },
  "restrictions": null,
  "required_linear_history": false,
  "allow_force_pushes": false,
  "allow_deletions": false,
  "required_conversation_resolution": true
}
JSON
gh api -X POST repos/<owner>/<repo>/branches/master/protection/required_signatures
# Merge commits (GitHub-signed) as the standard method; no rebase merging (see section 4)
gh api -X PATCH repos/<owner>/<repo> -F allow_merge_commit=true -F allow_squash_merge=true -F allow_rebase_merge=false
```

### Protecting the CI gate from pull-request edits

A required status check is matched by job name, and `pull_request` workflows run the PR's own copy
of `.github/workflows/ci.yml`. Two layers stop a PR from weakening the gate it is judged by:

1. **In this repository:** `.github/workflows/` and `.github/CODEOWNERS` are owned by
   `@COG-GTM/kestrel-security` only, so with "Require review from Code Owners" on, any change to
   the gate needs a Security approval.
2. **Admin action:** add an organisation ruleset targeting this repository's `master` with
   "Require workflows to pass before merging", pointing at `.github/workflows/ci.yml` pinned to
   `master` (or a protected ref). GitHub then runs the trusted copy, not the PR's copy. The
   branch-protection call above already pins `build-and-test` to the GitHub Actions app, so no
   other integration can post a passing status for it.

### Rollout order

The commits that introduce these controls predate the signed-commit rule. Enable the settings in
this order so the rollout PR itself can merge:

1. Create the owner teams, then apply the branch protection above **without**
   `required_signatures`. GitHub reads `CODEOWNERS` from `master`, where it does not exist yet (the
   CI workflow does run on the rollout PR, from its merge ref), so a `@COG-GTM/kestrel-security`
   member must explicitly approve the control rollout PR (GitHub cannot request it automatically) before it is merged.
2. Once the rollout PR is on `master`, enable "Require signed commits" (the `required_signatures`
   call). From that point every new PR commit must be signed.
3. Then add the organisation ruleset that requires `.github/workflows/ci.yml` from `master` (see
   "Protecting the CI gate from pull-request edits"); it can only point at the workflow once it is
   on `master`. PRs already open when it is enabled get the trusted run only on their next event:
   push a commit or close and reopen them before merging.

## 3. Commit identity

- Commits must be authored with a named Kestrel identity (no blank authors, no host-based
  identities such as `user@192.168.x.x`), and signed (`git config commit.gpgsign true`).
- Historic unsigned/generic-identity commits on `master` cannot be rewritten without
  destroying audit history; they are accepted as a documented legacy exception, and the
  signed-commit rule applies from the date branch protection is enabled.

## 4. Change workflow

1. Raise a ticket (risk-rated) and branch from `master`.
2. Open a pull request using the template; complete every section.
3. `CI / build-and-test` must pass on the final commit.
4. Two independent reviewers approve (enforced by branch protection); code owners approve owned paths.
5. Merge via the pull request with **Create a merge commit** (no direct pushes to `master`). With "Require signed commits" on, GitHub lets only the PR author use Squash and merge, and Rebase and merge produces unsigned commits. A merge commit is signed by GitHub, and any maintainer with merge rights can create one, so it is the standard method. Disable "Allow rebase merging". Squash stays enabled for authors merging their own approved PRs. Every commit on the PR branch must itself be signed.
6. Rollback through the same PR process: `git revert -m 1 <merge-commit>` (keep the `master` parent) for a merge commit, or `git revert <squash-commit>` for an author's squash merge. Reverting the control rollout itself deletes the workflow and smoke suites the required check depends on, so a repository admin must first remove the `build-and-test` requirement and the trusted-workflow ruleset (recorded on the rollback ticket), then merge the revert through a reviewed PR.
7. Dependabot PRs follow the same rule: Dependabot signs its commits, so a maintainer merges an
   approved, green update with **Create a merge commit**. No bot exception to the signed-commit rule is needed.

## 5. Running the gate locally

```bash
cd bank
# Same checks as CI, chained so a build/test failure stops before "gate OK": the three security
# smoke suite reports must exist (clean removes stale ones) and record at least one test, the
# reports must be readable, and no test may be skipped.
JAVA_HOME=/path/to/jdk-11 mvn -B clean package -DskipUnitTests=false -DskipTests=false -Dmaven.test.skip=false -Dmaven.test.failure.ignore=false \
  && ( for t in ApplicationContext WebSecurity ApiSecurity; do grep -Eq '<testsuite [^>]*tests="[1-9]' "target/surefire-reports/TEST-io.digisic.bank.test.unit.${t}SmokeTest.xml" || exit 1; done ) \
  && { grep -l '<skipped' target/surefire-reports/TEST-*.xml; [ $? -eq 1 ]; } && echo "gate OK"
# reports: bank/target/surefire-reports/
```
