# Frontend continuous integration

## Triggers and checks

`.github/workflows/frontend-ci.yml` defines **Frontend CI**. **Frontend checks and build** (`frontend`) runs alongside two **Frontend browser and accessibility tests** (`e2e`) jobs, one for each Playwright project. It runs for PRs targeting main, pushes to main and manual dispatches.

Each job selects Node from frontend/.nvmrc, installs npm 11.19.1, restores the lockfile-keyed npm download cache and runs npm ci. All three can run in parallel, subject to runner availability. The browser jobs use the pinned official Playwright 1.65.0 Noble image. Keep its version aligned with @playwright/test in package.json/package-lock.json.

The checks/build job has a ten-minute timeout and runs:

```bash
npm run format:check
npm run lint
npm run typecheck:e2e
npm run test:ci
npm run build
```

Each browser job has a twenty-minute timeout and runs one project:

```bash
npm run test:e2e -- --project=desktop-chromium
npm run test:e2e -- --project=mobile-chromium
```

Each project starts its own loopback development server, uses two workers and allows one retry in CI. The ten-minute Playwright limit leaves room for retries. Each project runs to completion independently and uploads its own report. Neither requires backend services or repository secrets. Running the local command without a project flag still runs both projects.

Parallel projects reduce elapsed time when both runners start promptly. They repeat checkout and npm setup, which can increase total runner use. If branch protection requires the old browser check name, update it to require both project-specific names.

## Permissions, cache and diagnostics

- Token permissions are contents: read; checkout does not persist credentials. No deployment, image upload, pull_request_target or write access is configured.
- All actions use full release commit SHAs. Verified official releases: checkout v7.0.1 (`3d3c42e5aac5ba805825da76410c181273ba90b1`), setup-node v7.1.0 (`949feb2413d6458794dcd2491c4babbbce0c15c1`), upload-artifact v7.0.2 (`cf430e030ddbb5b0abf93d22962f4752f3646cd9`). Review release and input compatibility when updating pins. Update npm here when packageManager changes.
- setup-node manages the npm download cache keyed by frontend/package-lock.json. It does not cache node_modules, browser binaries or build outputs. PR cache saves use GitHub's PR scope; this differs from the backend's explicitly read-only PR Gradle cache. npm ci always reconstructs dependencies from the lockfile.
- Concurrency cancels superseded runs on the same workflow/ref.
- Each browser job uploads `frontend-browser-reports-<project>` on success or failure unless cancelled. Reports include axe results and retained failure traces and screenshots. GitHub retains them for seven days.
- Production assets are compiled for verification and are not published. Branch protection is unchanged; making this check required is a separate repository setting.

## Verification and publication

The pinned-image job passed a local clean npm ci and all 152 CI-mode browser cases with Node 24.22.2/npm 11.19.1, without retries or skips. All three workflows passed actionlint 1.7.12 with ShellCheck disabled. Local execution does not execute GitHub JavaScript actions or establish hosted networking/performance; the updated job requires a new hosted run after publication.

## Timing comparison

Timing baseline from the [combined PR #9 frontend run](https://github.com/mohsammarraie/bus-management-system/actions/runs/42320952868): whole job 5m20s, production build 3s, Chromium/system-dependency installation 4m12s, browser tests 40s. Compare future runs using total job time, image pull and browser tests; the pinned-image change needs an observed hosted run before claiming a timing improvement.

## References

- [setup-node caching and inputs](https://github.com/actions/setup-node)
- [Playwright CI setup](https://playwright.dev/docs/ci-intro)
- [Playwright Docker image](https://playwright.dev/docs/docker)
- [GitHub cache scope](https://docs.github.com/en/actions/using-workflows/caching-dependencies-to-speed-up-workflows#restrictions-for-accessing-a-cache)
- [Artifact upload](https://github.com/actions/upload-artifact)
