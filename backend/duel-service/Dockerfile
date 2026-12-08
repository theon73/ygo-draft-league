# The duel service as one container (YGO-111). Build from backend/ (it needs the shared Gradle build):
#   docker build -f duel-service/Dockerfile -t ygo-duel-service .
# Runs with the prod profile; src/main/resources/application-prod.yml lists the environment variables it needs.

# --- Engine: fetch the pinned core, card scripts and card databases, and build the core for this platform. ---
# Its own stage, before any Java source, so a deploy that only changes code reuses it from the build cache.
FROM eclipse-temurin:25-jdk AS engine
RUN apt-get update -qq && apt-get install -y -qq --no-install-recommends git g++ > /dev/null && rm -rf /var/lib/apt/lists/*
WORKDIR /src/duel-service
COPY duel-service/fetch-vendor.sh duel-service/build-core.sh ./
RUN ./fetch-vendor.sh && ./build-core.sh
# Only what duels read: the two card databases they load, and the scripts without git history or Rush Duel cards.
RUN mkdir -p /engine/vendor/BabelCDB /engine/native \
 && cp build/native/libocgcore.so /engine/native/ \
 && cp vendor/BabelCDB/cards.cdb vendor/BabelCDB/cards-unofficial.cdb /engine/vendor/BabelCDB/ \
 && cp -r vendor/CardScripts /engine/vendor/CardScripts \
 && rm -rf /engine/vendor/CardScripts/.git /engine/vendor/CardScripts/rush

# --- Build: the Spring Boot jar, with the Gradle wrapper. ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY duel-api/build.gradle duel-api/
COPY duel-service/build.gradle duel-service/
RUN ./gradlew --no-daemon --quiet :duel-service:dependencies > /dev/null
COPY duel-api/src duel-api/src
COPY duel-service/src duel-service/src
# The tested duel pools, packed into the jar for the lobby's card check (YGO-132).
COPY duel-service/pools duel-service/pools
# Tests run in CI, not here (they need the engine and Docker).
RUN ./gradlew --no-daemon :duel-service:bootJar -x test
RUN java -Djarmode=tools -jar duel-service/build/libs/duel-service.jar extract --destination /out

# --- Run: a JRE, the jar, the core and its data. ---
FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=engine /engine/native native
COPY --from=engine /engine/vendor vendor
COPY --from=build /out/lib lib
COPY --from=build /out/duel-service.jar duel-service.jar
USER app
# The heap gets half the memory: every open duel also holds about 2 MB of native memory (the core's Lua state),
# outside the heap (docs/duel-sim-plan.md, "Duel host results").
ENV SPRING_PROFILES_ACTIVE=prod \
    DUEL_ENGINE_LIBRARY=/app/native/libocgcore.so \
    DUEL_ENGINE_VENDOR=/app/vendor \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8090
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "duel-service.jar"]
