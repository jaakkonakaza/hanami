import org.jetbrains.dokka.gradle.engine.parameters.VisibilityModifier
import java.net.URI

plugins {
    `java-test-fixtures`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlin.plugin.serialization)
    alias(libs.plugins.detekt)
    alias(libs.plugins.dokka)
    alias(libs.plugins.spotless)
    alias(libs.plugins.versions)
}

dokka {
    dokkaPublications.html {
        moduleName.set("Hanami backend")
        moduleVersion.set(provider { project.version.toString() })
        outputDirectory.set(layout.buildDirectory.dir("documentation/kdoc"))
        failOnWarning.set(true)
        suppressObviousFunctions.set(true)
    }
    pluginsConfiguration.html {
        customAssets.from(
            "src/main/dokka/logo-icon.svg",
            "../docs/src/assets/hanami-header-dark.svg",
        )
        customStyleSheets.from("src/main/dokka/dokka.css")
    }
    dokkaSourceSets.main {
        documentedVisibilities.set(setOf(VisibilityModifier.Public))
        reportUndocumented.set(false)
        skipDeprecated.set(true)
        suppressGeneratedFiles.set(true)
        jdkVersion.set(25)
        includes.from("src/main/dokka/Module.md")
        sourceLink {
            localDirectory.set(file("src/main/kotlin"))
            remoteUrl.set(
                URI("https://github.com/jaakkonakaza/hanami/blob/main/backend/src/main/kotlin"),
            )
            remoteLineSuffix.set("#L")
        }
        listOf(
            "fi\\.aalto\\.cs\\.hanami",
            "fi\\.aalto\\.cs\\.hanami\\.app(?:\\..*)?",
            "fi\\.aalto\\.cs\\.hanami\\.aplus\\.internal(?:\\..*)?",
            "fi\\.aalto\\.cs\\.hanami\\.courseconfig(?:\\..*)?",
            "fi\\.aalto\\.cs\\.hanami\\.http(?:\\..*)?",
            "fi\\.aalto\\.cs\\.hanami\\.persistence(?:\\..*)?",
            "fi\\.aalto\\.cs\\.hanami\\..*\\.persistence(?:\\..*)?",
        ).forEach { packagePattern ->
            perPackageOption {
                matchingRegex.set(packagePattern)
                suppress.set(true)
            }
        }
    }
}

spotless {
    kotlin {
        target("src/**/*.kt")
        ktlint("1.8.0")
    }
    kotlinGradle {
        target("*.gradle.kts", "gradle/**/*.gradle.kts")
        ktlint("1.8.0")
    }
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom("config/detekt/detekt.yml")
    parallel = true
}

fun String.isStableRelease(): Boolean =
    uppercase().let { version ->
        listOf("RELEASE", "FINAL", "GA").any(version::contains) ||
            version.matches(Regex("^[0-9,.v-]+(-r)?$"))
    }

tasks.withType<com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask> {
    notCompatibleWithConfigurationCache("The versions plugin does not support Gradle's configuration cache")
    rejectVersionIf {
        currentVersion.isStableRelease() && !candidate.version.isStableRelease()
    }
}

group = "fi.aalto.cs"
version = "2026.7.0"

application {
    mainClass = "io.ktor.server.netty.EngineMain"
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

ktor {
    openApi {
        enabled = true
        codeInferenceEnabled = true
        onlyCommented = false
    }
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        allWarningsAsErrors = true
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

val frontendOpenApiFile = layout.projectDirectory.file("openapi/frontend.json")
val publicOpenApiFile = layout.projectDirectory.file("openapi/public-v1.json")

tasks.register<Test>("generateFrontendOpenApi") {
    group = "build"
    description = "Generates the Ktor contract consumed by the SvelteKit frontend"
    testClassesDirs =
        sourceSets.test
            .get()
            .output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    filter { includeTestsMatching("fi.aalto.cs.hanami.FrontendOpenApiGenerationTest") }
    systemProperty("frontendOpenApiOutput", frontendOpenApiFile.asFile.absolutePath)
    outputs.file(frontendOpenApiFile)
}

tasks.register<Test>("generatePublicOpenApi") {
    group = "build"
    description = "Generates the public Ktor API contract"
    testClassesDirs =
        sourceSets.test
            .get()
            .output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    filter { includeTestsMatching("fi.aalto.cs.hanami.PublicOpenApiGenerationTest") }
    systemProperty("publicOpenApiOutput", publicOpenApiFile.asFile.absolutePath)
    outputs.file(publicOpenApiFile)
}

val benchmark = sourceSets.create("benchmark")
val integrationTest = sourceSets.create("integrationTest")

configurations[benchmark.implementationConfigurationName]
    .extendsFrom(configurations.implementation.get())
configurations[benchmark.runtimeOnlyConfigurationName]
    .extendsFrom(configurations.runtimeOnly.get())
configurations[integrationTest.implementationConfigurationName]
    .extendsFrom(configurations.testImplementation.get())
configurations[integrationTest.runtimeOnlyConfigurationName]
    .extendsFrom(configurations.testRuntimeOnly.get())

val mainCompilation = kotlin.target.compilations["main"]
kotlin.target.compilations[benchmark.name].associateWith(mainCompilation)
kotlin.target.compilations[integrationTest.name].associateWith(mainCompilation)

dependencies {
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.call.id)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.body.limit)
    implementation(libs.ktor.server.routing.openapi)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.config.yaml)
    implementation(libs.ktor.server.metrics.micrometer)
    implementation(libs.micrometer.registry.prometheus)
    implementation(libs.logback.classic)
    implementation(libs.angus.mail)
    implementation(libs.jsoup)
    implementation(libs.caffeine)

    implementation(libs.postgresql)
    implementation(libs.h2)
    implementation(libs.hikari)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.course.config)
    implementation(libs.aplus.client)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.resources)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.encoding)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.swagger.parser)
    testFixturesImplementation(libs.kotlin.test.junit5)

    add(benchmark.implementationConfigurationName, sourceSets.main.get().output)
    add(integrationTest.implementationConfigurationName, sourceSets.main.get().output)
}

tasks.register<JavaExec>("benchmarkPersistence") {
    group = "verification"
    description = "Runs the high-volume PostgreSQL persistence benchmark"
    classpath = benchmark.runtimeClasspath
    mainClass = "fi.aalto.cs.hanami.PersistenceBenchmarkKt"
    dependsOn(benchmark.classesTaskName)
}

tasks.register<Test>("integrationTest") {
    group = "verification"
    description = "Runs persistence integration tests against an external PostgreSQL database"
    testClassesDirs = integrationTest.output.classesDirs
    classpath = integrationTest.runtimeClasspath + sourceSets.main.get().output
    useJUnitPlatform()
    shouldRunAfter(tasks.test)
    outputs.upToDateWhen { false }
}
