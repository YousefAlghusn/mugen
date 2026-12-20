---
paths:
  - "compose.yml"
  - ".env.example"
  - "**/Dockerfile"
  - "**/*.dockerignore"
  - "**/application*.yml"
  - "config-repo/**"
  - "config/**"
---

# Dev vs deploy — two containerisation stories

- **Root `compose.yml` is infrastructure ONLY**: databases, Kafka, Redis, MinIO,
  Elasticsearch, Eureka, observability. Never an application service.
- **In development the services run on the host** (IntelliJ or `./mvnw spring-boot:run`)
  for debugging and hot reload, and reach infra at **localhost:<published port>** —
  `kafka:29092` is container-only, `localhost:9092` host-only (header of `.env.example`).
- **Each service owns a `Dockerfile`** in its module, for deployment only. Template:
  `eureka-server/Dockerfile` — layered-jar extraction, non-root user,
  `-XX:MaxRAMPercentage`, plus a `.dockerignore`.
- **In a `.dockerignore` the last match wins and a bare name matches the root only.**
  Re-include first (`!services/<name>/`), exclude secrets after it, and write them `**/`;
  the other order shipped `private.pem` and `.env` to the build.
- The `docker` profile (`application-docker.yml`) swaps localhost for network hostnames.
- `.env` is read by Docker Compose, NOT by Spring. Section A is compose-side; Section B
  is for host-run services and must be exported into the run configuration.
- Every value in `application.yml` falls back to a working localhost default:
  `${MUGEN_X:default}`. `config-repo/` keeps the same placeholders so env overrides
  survive (see the header of `config-repo/application.yml`).
- Every service imports config with `optional:configserver:` so it starts when
  config-server is down.
