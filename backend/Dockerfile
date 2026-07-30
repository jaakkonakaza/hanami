# syntax=docker/dockerfile:1@sha256:87999aa3d42bdc6bea60565083ee17e86d1f3339802f543c0d03998580f9cb89

FROM eclipse-temurin:25-jdk@sha256:201fbb8886b2d273218aa3a192f0afbf7b5ff65ee8cc6ef47f5dce2171f013ea AS base
WORKDIR /app

COPY gradlew ./
COPY gradle ./gradle
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    chmod +x gradlew && ./gradlew --no-daemon --version

COPY src ./src

FROM base AS dev

RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon classes \
    && mkdir /opt/gradle-home \
    && cp -a /root/.gradle/. /opt/gradle-home/
RUN cp -a /opt/gradle-home/. /root/.gradle/

EXPOSE 8088
CMD ["./gradlew", "--no-daemon", "run"]

FROM base AS build

RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon buildFatJar

FROM eclipse-temurin:25-jre@sha256:681c543d6f36c50f45e9b5226930a46203dcfa351d3670e9d0bdf0dabae53539 AS runtime
WORKDIR /app

COPY --from=build /app/build/libs/*-all.jar ./app.jar

RUN groupadd --gid 10001 app \
    && useradd --uid 10001 --gid app --no-create-home --home-dir /app --shell /usr/sbin/nologin app \
    && chown -R app:app /app
USER app

EXPOSE 8088
CMD ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "app.jar"]
