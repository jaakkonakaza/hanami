package fi.aalto.cs.hanami.adapter

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import java.time.Clock

/** Long-lived collaborators of the adapter, closed when the application stops. */
class AdapterRuntime(
    val config: AdapterConfig,
    val verifier: AplusJwtVerifier,
    val aplus: AplusSubmissionClient,
    val backend: HanamiBackendClient,
    val clock: Clock = Clock.systemUTC(),
    private val client: AutoCloseable? = null,
) : AutoCloseable {
    /** Modification stamp of the exercise page, which changes only when a new adapter takes over. */
    val startedAtMillis: Long = clock.millis()

    override fun close() {
        client?.close()
    }

    companion object {
        fun create(
            config: AdapterConfig,
            clock: Clock = Clock.systemUTC(),
        ): AdapterRuntime {
            val client = httpClient(config)
            return AdapterRuntime(
                config = config,
                verifier = AplusJwtVerifier(config.aplusPublicKey, config.aplusUid, config.audience, clock),
                aplus = AplusSubmissionClient(client),
                backend = HanamiBackendClient(client, config.backendUrl, config.registrationSecret),
                clock = clock,
                client = client,
            )
        }

        private fun httpClient(config: AdapterConfig): HttpClient =
            HttpClient(CIO) {
                followRedirects = false
                expectSuccess = false
                install(HttpTimeout) {
                    connectTimeoutMillis = config.connectTimeoutMillis
                    requestTimeoutMillis = config.requestTimeoutMillis
                    socketTimeoutMillis = config.socketTimeoutMillis
                }
            }
    }
}
