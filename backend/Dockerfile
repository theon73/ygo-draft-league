# The backend as one container (YGO-87). Build from backend/:  docker build -t ygo-draft-duel .
# Runs with the prod profile; application-prod.yml lists the environment variables it needs.

# --- Build: compile the Spring Boot jar with the Gradle wrapper. ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
# The wrapper and build scripts first, so the downloaded dependencies stay cached until build.gradle changes.
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# The other projects' build scripts too (YGO-106): settings.gradle includes them. The league app uses duel-api's
# types (YGO-111); the duel service has its own image (duel-service/Dockerfile).
COPY duel-api/build.gradle duel-api/
COPY duel-service/build.gradle duel-service/
RUN ./gradlew --no-daemon --quiet :dependencies > /dev/null
COPY duel-api/src duel-api/src
COPY src src
# Tests run in CI, not here (they need Docker for Testcontainers).
RUN ./gradlew --no-daemon :bootJar -x test
# Split the jar into the libraries (change rarely) and the app itself (changes every deploy), so a deploy
# usually ships only a small layer.
RUN java -Djarmode=tools -jar build/libs/app.jar extract --destination /out

# --- Run: a JRE only, no compiler or build tools. ---
FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=build /out/lib lib
COPY --from=build /out/app.jar app.jar
USER app
ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
# Extra arguments pass through, e.g. a one-shot catalog sync:
#   docker run ... ygo-draft-duel --app.catalog.sync-and-exit=true --spring.main.web-application-type=none
ENTRYPOINT ["java", "-jar", "app.jar"]
