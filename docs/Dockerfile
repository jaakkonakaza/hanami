# syntax=docker/dockerfile:1@sha256:87999aa3d42bdc6bea60565083ee17e86d1f3339802f543c0d03998580f9cb89

FROM oven/bun:1.3.14@sha256:e10577f0db68676a7024391c6e5cb4b879ebd17188ab750cf10024a6d700e5c4 AS dependencies
WORKDIR /app

COPY docs/package.json docs/bun.lock ./
RUN bun install --frozen-lockfile

FROM dependencies AS dev

COPY docs .
COPY backend/openapi/public-v1.json /backend/openapi/public-v1.json

EXPOSE 80
CMD ["bun", "./node_modules/astro/bin/astro.mjs", "dev", "--ignore-lock", "--host", "0.0.0.0", "--port", "80"]

FROM eclipse-temurin:25-jdk@sha256:201fbb8886b2d273218aa3a192f0afbf7b5ff65ee8cc6ef47f5dce2171f013ea AS kotlin-reference
WORKDIR /backend

COPY backend/gradlew ./
COPY backend/gradle ./gradle
COPY backend/settings.gradle.kts backend/build.gradle.kts backend/gradle.properties ./
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    chmod +x gradlew && ./gradlew --no-daemon --version

COPY backend/config ./config
COPY backend/src ./src
COPY docs/src/assets/hanami-header-dark.svg /docs/src/assets/hanami-header-dark.svg
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon dokkaGeneratePublicationHtml generatePublicOpenApi

FROM node:24-bookworm-slim@sha256:6f7b03f7c2c8e2e784dcf9295400527b9b1270fd37b7e9a7285cf83b6951452d AS build
WORKDIR /app

ARG DOCS_URL=http://localhost:3001
ENV DOCS_URL=$DOCS_URL

COPY docs/package.json docs/bun.lock ./
COPY --from=dependencies /app/node_modules ./node_modules

COPY --from=kotlin-reference /backend/openapi/public-v1.json /backend/openapi/public-v1.json
COPY docs .
RUN npm run check
RUN npm run build

FROM nginx:1.29-alpine@sha256:5616878291a2eed594aee8db4dade5878cf7edcb475e59193904b198d9b830de AS runtime

COPY docs/nginx.conf /etc/nginx/conf.d/default.conf
RUN nginx -t
COPY --from=build /app/dist /usr/share/nginx/html
COPY --from=kotlin-reference /backend/build/documentation/kdoc /usr/share/nginx/html/reference/kotlin
COPY --from=kotlin-reference /backend/openapi/public-v1.json /usr/share/nginx/html/reference/openapi/public-v1.json

EXPOSE 80
