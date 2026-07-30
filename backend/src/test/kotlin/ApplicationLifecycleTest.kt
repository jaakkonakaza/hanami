package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.feedback.Mailer
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApplicationLifecycleTest {
    @Test
    fun `service cleanup is idempotent`() {
        val mailer = CloseCountingMailer()
        val services = testServices(mailer = mailer)

        services.close()
        services.close()

        assertEquals(1, mailer.closeCount)
    }

    @Test
    fun `application stop closes services`() {
        val mailer = CloseCountingMailer()
        val services = testServices(mailer = mailer)

        testApplication {
            application { mainModule(services) }
            startApplication()
        }

        assertEquals(1, mailer.closeCount)
    }

    @Test
    fun `application configuration failure closes constructed services`() {
        val mailer = CloseCountingMailer()
        val services = testServices(mailer = mailer)

        val error =
            assertFailsWith<IllegalStateException> {
                configureApplication(services) { error("configuration failed") }
            }

        assertEquals("configuration failed", error.message)
        assertEquals(1, mailer.closeCount)
    }

    @Test
    fun `application configuration failure retains cleanup failure`() {
        val services = testServices(mailer = FailingMailer())

        val error =
            assertFailsWith<IllegalStateException> {
                configureApplication(services) { error("configuration failed") }
            }

        assertEquals("configuration failed", error.message)
        assertEquals(listOf("mailer close failed"), error.suppressed.map { it.message })
    }

    @Test
    fun `mail resources close before their blocking dispatcher`() {
        val closed = mutableListOf<String>()
        val dispatcher = CloseRecordingDispatcher(closed)
        val services =
            testServices(
                mailer = CloseRecordingMailer(closed),
                options = TestServiceOptions(feedbackMailDispatcher = dispatcher),
            )

        services.close()

        assertEquals(listOf("mailer", "dispatcher"), closed)
    }

    @Test
    fun `resource cleanup continues after a close failure`() {
        val closed = mutableListOf<String>()
        val first = AutoCloseable { closed += "first" }
        val failing =
            AutoCloseable {
                closed += "failing"
                error("close failed")
            }
        val last = AutoCloseable { closed += "last" }

        val error = assertFailsWith<IllegalStateException> { closeAll(listOf(first, failing, last)) }

        assertEquals("close failed", error.message)
        assertEquals(listOf("first", "failing", "last"), closed)
    }

    @Test
    fun `additional close failures are retained as suppressed errors`() {
        val first = AutoCloseable { error("first") }
        val second = AutoCloseable { error("second") }

        val error = assertFailsWith<IllegalStateException> { closeAll(listOf(first, second)) }

        assertEquals("first", error.message)
        assertEquals(listOf("second"), error.suppressed.map { it.message })
    }
}

private class FailingMailer : Mailer {
    override fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String?,
    ) = Unit

    override fun close() = error("mailer close failed")
}

private class CloseCountingMailer : Mailer {
    var closeCount = 0
        private set

    override fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String?,
    ) = Unit

    override fun close() {
        closeCount++
    }
}

private class CloseRecordingMailer(
    private val closed: MutableList<String>,
) : Mailer {
    override fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String?,
    ) = Unit

    override fun close() {
        closed += "mailer"
    }
}

private class CloseRecordingDispatcher(
    private val closed: MutableList<String>,
) : ExecutorCoroutineDispatcher() {
    private val service = Executors.newSingleThreadExecutor()

    override val executor: ExecutorService
        get() = service

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        service.execute(block)
    }

    override fun close() {
        closed += "dispatcher"
        service.shutdown()
    }
}
