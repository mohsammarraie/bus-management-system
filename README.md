# Bus Management System

A bus management system with an Angular web app, a Spring Boot API and an optional [Flutter driver app for Android](mobile/README.md).

Admins manage buses, routes, stops, schedules and assignments. Drivers can run assigned trips and share their location. Passengers can sign up, see active trips on web or mobile, and follow the bus on the web map. The web and Android apps support English, German and Arabic with RTL, plus Light, Dark and System appearance.

## Stack

| Area | Technology |
|---|---|
| Backend | Java 25, Spring Boot 4.1.2, Gradle 9.8.2, Spring Data JPA/Hibernate |
| Web frontend | Angular 22, Material, NgRx Store/Effects/Entity 22.0.1, RxJS, Transloco, Leaflet |
| Database | PostgreSQL 18.6, Flyway |
| [Mobile](mobile/README.md) | Flutter 3.50.4, Dart, Android, AppAuth, Geolocator |
| Authentication | Keycloak, Spring Security, web OIDC sessions with CSRF, mobile OIDC with PKCE and bearer tokens |
| API documentation | Swagger UI / OpenAPI, generated with springdoc |
| Delivery | Docker Compose; separate backend, web, mobile and container GitHub Actions checks |

## Run locally

Prerequisites: Docker Engine and Compose. From the repository root, create `.env` if absent:

```bash
cp -n .env.example .env
```

Keep existing credentials. Both modes share the development volume; DBeaver connects to `localhost:5432` using `POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD` from `.env`.

| Mode | Docker services | Host applications | App URL |
|---|---|---|---|
| Full stack | Frontend, backend, Keycloak, PostgreSQL | None | http://localhost:8082 |
| Host development | Keycloak, PostgreSQL | Angular, Spring Boot | http://localhost:4200 |

### Full stack in Docker

```bash
docker compose up --build -d --wait --wait-timeout 240
```

Log in as `demo-admin` with `DEMO_USER_PASSWORD` from `.env`, then open **Buses**.

### Angular and Spring Boot on the host

Requires JDK 25, Node 24 and npm 11. The Gradle wrapper can provision JDK 25 if missing.

Start infrastructure from the root:

```bash
docker compose -f compose.yaml -f compose.host.yaml up --build -d --wait --wait-timeout 240 keycloak
```

Start the applications in separate terminals, each initially at the repository root:

```bash
cd backend
./gradlew bootRun --args='--spring.profiles.active=local'
```

```bash
cd frontend
npm ci
npm start
```

The local Spring profile reads the root `.env`; process environment variables override it. Angular proxies `/api/**` to `localhost:8080`. Keycloak stays at `localhost:8082/identity`. Existing realms require the [host callback/logout configuration](docs/authentication-setup.md#angular-and-spring-boot-on-the-host).

### Optional Flutter driver app

Start the [full Docker stack](#full-stack-in-docker). Flutter runs separately on an Android emulator or a USB-connected phone with debugging enabled. Check the [Android prerequisites](mobile/README.md#local-android-demo), then run these commands from the repository root:

```bash
adb devices
adb reverse tcp:8082 tcp:8082
cd mobile
flutter pub get --enforce-lockfile
flutter run
```

Sign in as `demo-driver` for assigned trips or `demo-passenger` for active trips. The [Android app guide](mobile/README.md) covers SDK requirements, existing Keycloak realms, and seeding and tracking a demo trip. Passengers follow the bus in the Angular web app.

### Switching modes and database-only work

Stop host applications and run `docker compose down` before switching modes: the full-stack gateway and host-mode Keycloak both use port 8082. Normal `down` retains data; `down --volumes` deletes it.

For database-only work:

```bash
docker compose up -d --wait db
```

### Optional demo buses

After PostgreSQL is running and Spring Boot has applied Flyway:

```bash
sh scripts/seed-demo-data.sh
```

An empty table receives 30 synthetic buses: 24 active, 6 inactive, with capacities of 20/30/40/50. Reruns preserve existing registrations, edits and versions, restoring missing demo registrations. Loading is explicit and separate from startup/migrations; existing volumes work without a reset. IDs are generated and may have gaps.

To register `demo-driver` and prepare a booking you can start immediately, follow [Start a demo trip](docs/scheduling-api.md#start-a-demo-trip).

## API documentation — Swagger / OpenAPI

Explore and test the backend endpoints in **Swagger UI**:

| Mode | Swagger UI |
|---|---|
| Docker stack | [localhost:8082/api/docs](http://localhost:8082/api/docs) |
| Host development | [localhost:4200/api/docs](http://localhost:4200/api/docs) |

Sign in to the application as an **ADMIN** in the same browser first. Swagger uses that session and handles CSRF automatically. OpenAPI is available at `/api/openapi` (JSON) and `/api/openapi.yaml` (YAML). See the [API contract](docs/buses-api.md).

## Checks

Backend, from `backend/`:

```bash
./gradlew clean test bootJar
```

Frontend, from `frontend/`:

```bash
npm run format:check
npm run lint
npm run typecheck:e2e
npm run test:ci
npm run build
npx playwright install chromium
npm run test:e2e
```

Backend tests require Docker and use temporary PostgreSQL containers. Frontend tests use isolated API fixtures. After building stack images, run `python3 scripts/smoke-compose.py --browser-tests` from the root for real-session stack verification. See the [Flutter check commands](mobile/README.md#checks) for mobile development.

## Documentation

- [Architecture](docs/architecture-and-roadmap.md), [roadmap](docs/next-steps.md) and [decisions](docs/decisions/0003-backend-managed-keycloak-login.md).
- [Buses API and Angular screen](docs/buses-api.md).
- [Routes and stops API](docs/routes-and-stops-api.md).
- [Schedules and assignments API](docs/scheduling-api.md).
- [Flutter Android app](mobile/README.md) and [live tracking API](docs/live-tracking-api.md).
- [Trip reporting API](docs/trip-reporting-api.md).
- [Backend setup](docs/backend-starter.md), [frontend setup](docs/frontend-starter.md), [database setup and recovery](docs/database-setup.md).
- [Authentication](docs/authentication-setup.md), [Keycloak theme](docs/keycloak-theme.md), [container stack](docs/container-stack.md).
- CI: [backend](docs/backend-ci.md), [web](docs/frontend-ci.md), [Android and Flutter checks](.github/workflows/mobile-ci.yml), [iOS simulator](.github/workflows/mobile-ios-ci.yml), [containers](docs/container-ci.md).
- [Migration plan](docs/database-migration-plan.md) and [development workflow](docs/development-workflow-templates.md).
- [Security policy and vulnerability reporting](SECURITY.md).
- [AWS deployment guide](docs/aws-deployment.md) (manual EC2 launch, ARM64 Compose, HTTPS, monitoring and cleanup; first cloud demo verified).
- [ARM64 image publication](docs/ecr-publication.md) (manual GitHub workflow, ECR and OIDC/IAM setup).

## Project history and credits

Bus Management System is an independent modernization of a graduation project developed by Mohammed Al-Sammarraie and Taha Al-Khaffaf. It is a learning and portfolio project for Angular, Spring Boot and agent-assisted engineering. The [original repository](https://github.com/mohsammarraie/gradproj), reference commit `b1415fdf16a7bff57025a1a9d756952dc2a21829`, remains the legacy baseline.

Raw dumps, inherited credentials and legacy binaries are excluded. License selection for new or reused code remains unresolved; this project does not assign a new license to the original implementation.
