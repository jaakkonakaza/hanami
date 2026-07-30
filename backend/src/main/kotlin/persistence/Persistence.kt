package fi.aalto.cs.hanami.persistence

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import com.zaxxer.hikari.metrics.micrometer.MicrometerMetricsTrackerFactory
import fi.aalto.cs.hanami.concurrency.ownedFixedCoroutineDispatcher
import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

data class DatabaseSettings(
    val jdbcUrl: String?,
    val user: String,
    val password: String,
    val poolSize: Int,
    val allowInMemory: Boolean,
)

object Persistence {
    class Handle(
        val database: Database,
        val dispatcher: ExecutorCoroutineDispatcher,
        private val closeResource: () -> Unit,
    ) : AutoCloseable {
        @Suppress("TooGenericExceptionCaught")
        override fun close() {
            var failure: Exception? = null
            try {
                dispatcher.close()
            } catch (error: Exception) {
                failure = error
            }
            try {
                closeResource()
            } catch (error: Exception) {
                failure?.addSuppressed(error) ?: run { failure = error }
            }
            failure?.let { throw it }
        }
    }

    fun connect(
        settings: DatabaseSettings,
        meterRegistry: MeterRegistry? = null,
    ): Handle {
        val url = settings.jdbcUrl
        if (url == null) {
            require(settings.allowInMemory) {
                "POSTGRES_URL is required unless ALLOW_IN_MEMORY_DATABASE=true"
            }
            return inMemoryHandle(meterRegistry = meterRegistry)
        }
        require(!settings.allowInMemory) {
            "ALLOW_IN_MEMORY_DATABASE must be unset when POSTGRES_URL is configured"
        }
        val dataSource =
            HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = url
                    username = settings.user
                    password = settings.password
                    driverClassName = "org.postgresql.Driver"
                    maximumPoolSize = settings.poolSize
                    poolName = "hanami-postgres"
                    connectionTimeout = 5_000
                    validationTimeout = 3_000
                    addDataSourceProperty("tcpKeepAlive", "true")
                    if (meterRegistry != null) {
                        metricsTrackerFactory = MicrometerMetricsTrackerFactory(meterRegistry)
                    }
                },
            )
        val handle =
            runCatching {
                Handle(
                    database = Database.connect(dataSource),
                    dispatcher = ownedFixedCoroutineDispatcher(settings.poolSize, "hanami-postgres-db"),
                    closeResource = dataSource::close,
                )
            }.getOrElse { error ->
                runCatching(dataSource::close).exceptionOrNull()?.let(error::addSuppressed)
                throw error
            }
        return runCatching {
            handle.also { DatabaseSchema.initializePostgres(it.database) }
        }.getOrElse { error ->
            runCatching(handle::close).exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    fun connectInMemoryHandle(
        name: String = "hanami",
        meterRegistry: MeterRegistry? = null,
    ): Handle = inMemoryHandle(name, meterRegistry)

    fun isReady(database: Database): Boolean =
        runCatching {
            transaction(database) {
                exec("SELECT 1") { rows -> rows.next() && rows.getInt(1) == 1 } ?: false
            }
        }.getOrDefault(false)

    private fun inMemoryHandle(
        name: String = "hanami",
        meterRegistry: MeterRegistry? = null,
    ): Handle {
        val dataSource =
            HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = "jdbc:h2:mem:$name"
                    username = "sa"
                    password = ""
                    driverClassName = "org.h2.Driver"
                    maximumPoolSize = 4
                    minimumIdle = 1
                    poolName = "hanami-h2-$name"
                    if (meterRegistry != null) {
                        metricsTrackerFactory = MicrometerMetricsTrackerFactory(meterRegistry)
                    }
                },
            )
        val handle =
            runCatching {
                Handle(
                    database = Database.connect(dataSource),
                    dispatcher = ownedFixedCoroutineDispatcher(4, "hanami-h2-$name-db"),
                    closeResource = dataSource::close,
                )
            }.getOrElse { error ->
                runCatching(dataSource::close).exceptionOrNull()?.let(error::addSuppressed)
                throw error
            }
        return runCatching {
            handle.also { DatabaseSchema.initializeH2(it.database) }
        }.getOrElse { error ->
            runCatching(handle::close).exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }
}
