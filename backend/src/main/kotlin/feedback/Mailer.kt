package fi.aalto.cs.hanami.feedback

import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import java.util.Properties

class MailUnavailableException : RuntimeException("SMTP_HOST is not configured")

class MailSendException(
    cause: Throwable,
) : RuntimeException("Sending mail failed", cause)

private const val SMTP_CONNECT_TIMEOUT_MILLIS = 10_000
private const val SMTP_READ_TIMEOUT_MILLIS = 30_000
private const val SMTP_WRITE_TIMEOUT_MILLIS = 30_000

data class SmtpSettings(
    val host: String,
    val port: Int,
    val from: String,
    val user: String?,
    val password: String?,
    val startTls: Boolean,
) {
    override fun toString(): String = "SmtpSettings(host=$host, port=$port, from=$from, user=[redacted], password=[redacted], startTls=$startTls)"
}

interface Mailer : AutoCloseable {
    fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String? = null,
    )

    override fun close() {}
}

object DisabledMailer : Mailer {
    override fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String?,
    ): Unit = throw MailUnavailableException()
}

class SmtpMailer(
    host: String,
    port: Int,
    private val from: String,
    user: String? = null,
    password: String? = null,
    startTls: Boolean = false,
) : Mailer {
    private val auth = user != null && password != null
    private val session: Session =
        Session.getInstance(
            Properties().apply {
                put("mail.smtp.host", host)
                put("mail.smtp.port", port.toString())
                put("mail.smtp.auth", auth.toString())
                put("mail.smtp.starttls.enable", startTls.toString())
                put("mail.smtp.starttls.required", startTls.toString())
                put("mail.smtp.ssl.checkserveridentity", startTls.toString())
                put("mail.smtp.connectiontimeout", SMTP_CONNECT_TIMEOUT_MILLIS.toString())
                put("mail.smtp.timeout", SMTP_READ_TIMEOUT_MILLIS.toString())
                put("mail.smtp.writetimeout", SMTP_WRITE_TIMEOUT_MILLIS.toString())
            },
            if (auth) {
                object : jakarta.mail.Authenticator() {
                    override fun getPasswordAuthentication() = jakarta.mail.PasswordAuthentication(user, password)
                }
            } else {
                null
            },
        )

    override fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String?,
    ) {
        try {
            val message =
                MimeMessage(session).apply {
                    setFrom(InternetAddress(this@SmtpMailer.from, true))
                    to.forEach { addRecipient(Message.RecipientType.TO, InternetAddress(it, true)) }
                    if (!replyTo.isNullOrBlank()) {
                        setReplyTo(arrayOf(InternetAddress(replyTo, true)))
                    }
                    setSubject(subject, "UTF-8")
                    setContent(html, "text/html; charset=UTF-8")
                }
            Transport.send(message)
        } catch (e: MessagingException) {
            throw MailSendException(e)
        }
    }

    companion object {
        fun fromSettings(settings: SmtpSettings?): Mailer =
            settings?.let {
                SmtpMailer(it.host, it.port, it.from, it.user, it.password, it.startTls)
            } ?: DisabledMailer
    }
}
