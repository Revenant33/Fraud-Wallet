# syntax=docker/dockerfile:1

# ---- Stage 1: build the jar ---------------------------------------------------
FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
# The cache mount keeps downloaded dependencies between builds, so rebuilds are fast.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

# ---- Stage 2: runtime image (JRE only, no build tools, non-root) --------------
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /workspace/target/account-service.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
