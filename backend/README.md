# Hanami backend

Ktor (Kotlin) service that mediates all A+ access, resolves each user token to
a per-course role, and persists rubrics, assessments, and feedback documents
in Postgres.

```sh
ALLOW_IN_MEMORY_DATABASE=true ./gradlew run # http://localhost:8088, ephemeral H2 (JDK 25)
./gradlew check    # formatting, Detekt, compilation, and tests
./gradlew dokkaGeneratePublicationHtml # Kotlin API reference in build/documentation/kdoc
./gradlew --no-configuration-cache --no-parallel dependencyUpdates
```

Documentation:

- [Architecture](../docs/src/content/docs/development/architecture.md): the
  pieces, the grading data flow, and a source map of this directory
- [Backend API](../docs/src/content/docs/reference/backend-api.md): every
  route with its role floor
- [Security model](../docs/src/content/docs/administration/security-model.md)
- [Environment variables](../docs/src/content/docs/reference/environment-variables.md)
