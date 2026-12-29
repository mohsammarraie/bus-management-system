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
- ADMIN [routes and stops API and Angular screens](routes-and-stops-api.md), with localized labels, ordered route stops, URL filters and version checks.
- ADMIN [scheduling API and Angular screens](scheduling-api.md), with overnight timetables, dated bus bookings and a filterable assignment overview.
- [Trip lifecycle API and Angular screens](scheduling-api.md#driver-assignment-and-trip-lifecycle) with driver assignment and owner-only start, resume, complete and cancel.
- [Live tracking](live-tracking-api.md) with foreground driver sharing and a passenger Leaflet map.
- [Trip reporting](trip-reporting-api.md) with admin-only filters, server pagination, and departure punctuality.

## Next step

The local portfolio review is complete. AWS redeployment and the real-phone HTTPS tracking check are deferred.

[Flutter mobile sign-in, assignments and trip controls](../mobile/README.md) are implemented. Verify the browser callback and trip lifecycle on Android. Add unit and widget coverage with each feature and run it in Mobile CI.

1. Flutter preferences before sign-in. Center the sign-in button, save the English, German or Arabic selection with RTL support, and add saved Light / Dark / System appearance.
2. Flutter foreground location sharing and a passenger browser check. Decide how to handle session expiry during an active trip.
3. Optional Flutter passenger trip list and map, using the same account flow. The passenger feature does not need device location permission.

Restore the ECR repositories before a future AWS publication. Add bounded monitoring and rehearse backup/restore before retaining a public demo. See [capacity and cost assumptions](deployment-learning-plan.md).

### To-do before public deployment: private vulnerability reporting

[SECURITY.md](../SECURITY.md) now covers maintenance scope, a contact-request fallback, required report details and coordinated disclosure with best-effort responses. GitHub private vulnerability reporting was checked on 11 November 2026 and is disabled. Before public deployment, enable it in repository Settings → Advanced Security → Private vulnerability reporting, verify that the report form is available, then replace the fallback in SECURITY.md with the verified private reporting link. Repository settings have not been changed.

Additional bus fields are out of scope for the current project. Keep registration number, passenger capacity and active/inactive status; focus on passenger trips and schedules.

## Feature sequence

1. Trip lifecycle with driver assignment/ownership enforcement.
2. Foreground phone location capture and Leaflet tracking with stale/offline states.
3. Reports and operational views.

Each slice includes backend authorization, relevant tests, en/de/ar, RTL, mobile and accessibility checks. SMTP/email verification remains post-MVP.

## Legacy data migration

The user-supplied reference dump is the primary candidate; retain the repository dump for comparison. Restore in an isolated Oracle environment and verify schema/data before mapping into PostgreSQL. Neither dump has been restored. Keep private data and credentials outside Git; synthetic fixtures support development meanwhile.

## Deployment and monitoring

AWS is the preferred personal demo host if account eligibility and whole-stack costs allow no out-of-pocket spend. The first temporary demo is verified; continue with manual reproduction, bounded logs/metrics and operator-run teardown. Keep an alternative host available. See the [deployment learning plan](deployment-learning-plan.md).
