# syntax=docker/dockerfile:1.7

# For deployment only; in development the service runs on the host. Build from the
# repository root, because the reactor's parent pom and shared/ must be in the context:
#     docker build -f services/mugen-payment/Dockerfile -t mugen-payment .
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY shared shared
# Maven refuses a reactor with a module missing, so the siblings come too: their poms
# only, as Dockerfile.dockerignore keeps out the rest.
COPY services services

# No tests here: the integration tier needs a Docker daemon, and `./mvnw verify` has
# already passed on the commit being released.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl services/mugen-payment -am package -DskipTests \
    && cp services/mugen-payment/target/*.jar application.jar \
    && java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S spring && adduser -S spring -G spring

# Least to most often changed, so a code change replaces only the small last layer.
COPY --from=build --chown=spring:spring /workspace/extracted/dependencies/ ./
COPY --from=build --chown=spring:spring /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=spring:spring /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=spring:spring /workspace/extracted/application/ ./

USER spring:spring
EXPOSE 8086
# The actuator: for the orchestrator's probes and scrape, never published.
EXPOSE 9086

ENV SPRING_PROFILES_ACTIVE=docker

# Sizes the heap from the container's memory limit, not the host's RAM.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "application.jar"]
