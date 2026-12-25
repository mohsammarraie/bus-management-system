# Roadmap

## Implemented

- Independent successor repository, original-project credits, architecture decisions and feature workflow.
- Java 25 / Spring Boot / Gradle backend; PostgreSQL and Flyway with real database integration tests.
- Angular/Material shell, en/de/ar and RTL, saved Light/Dark/System appearance shared with Keycloak.
- Backend-managed Keycloak OIDC/session/CSRF, passenger signup, role guards and controlled ADMIN/DRIVER assignments.
- ADMIN [buses API and Angular screen](buses-api.md), NgRx server-page state, validation, optimistic locking and secured Swagger.
- URL-persisted bus queries and selected editor, including reloads, copied links and Back/Forward; editors restore saved values only.
- Shared SCSS breakpoints aligned with Angular layout queries and a rem-based typography scale.
- Opt-in synthetic buses; Docker images/Compose; independent backend, frontend and container CI.
- Temporary AWS demo verified and cleaned up; reusable configuration and an [operator-run deployment guide](aws-deployment.md).

## Current branch

`feat/routes-stops-backend` adds [ADMIN route/stop APIs](routes-and-stops-api.md), localized names, atomic ordered stop references, Flyway V2 and PostgreSQL integration tests. Backend only; Angular management follows separately. Changes remain subject to developer review and hosted checks after publication.

## Next: Angular routes and stops

After reviewing and merging the backend, add ADMIN stop/route screens and an ordered-stop editor. Reuse bus screen patterns: URL-persisted queries, explicit search, version conflicts, localized notifications, mobile Material tables and accessibility checks. Support en/de/ar, RTL and English fallback for untranslated domain names. Keep this as a separate feature branch.

Defer another deployment until the MVP is ready. Restore the deleted ECR repositories before publication, then follow the AWS guide one stage at a time with the developer running commands. Add bounded monitoring and rehearse backup/restore before retaining the MVP online. Automated EC2 CD remains later work. See [capacity and cost assumptions](deployment-learning-plan.md).

### To-do before public deployment: private vulnerability reporting

[SECURITY.md](../SECURITY.md) now covers maintenance scope, a contact-request fallback, required report details and coordinated disclosure with best-effort responses. GitHub private vulnerability reporting was checked on 11 November 2026 and is disabled. Before public deployment, enable it in repository Settings → Advanced Security → Private vulnerability reporting, verify that the report form is available, then replace the fallback in SECURITY.md with the verified private reporting link. Repository settings have not been changed.

Additional bus fields are out of scope for the current project. Keep registration number, passenger capacity and active/inactive status; focus on passenger trips and schedules.

## Following features

1. Schedules, assignments and schedule overview, including database integrity and concurrent assignment checks.
2. Trip lifecycle with driver assignment/ownership enforcement.
3. Foreground phone location capture and Leaflet tracking with stale/offline states.
4. Reports and operational views.

Each slice includes backend authorization, relevant tests, en/de/ar, RTL, mobile and accessibility checks. SMTP/email verification remains post-MVP.

## Legacy data migration

The user-supplied reference dump is the primary candidate; retain the repository dump for comparison. Restore in an isolated Oracle environment and verify schema/data before mapping into PostgreSQL. Neither dump has been restored. Keep private data and credentials outside Git; synthetic fixtures support development meanwhile.

## Deployment and monitoring

AWS is the preferred personal demo host if account eligibility and whole-stack costs allow no out-of-pocket spend. The first temporary demo is verified; continue with manual reproduction, bounded logs/metrics and operator-run teardown. Keep an alternative host available. See the [deployment learning plan](deployment-learning-plan.md).
