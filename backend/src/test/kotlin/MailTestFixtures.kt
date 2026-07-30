package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.feedback.Mailer

class RecordingMailer : Mailer {
    data class Sent(
        val to: List<String>,
        val subject: String,
        val html: String,
        val replyTo: String?,
    )

    val sent = mutableListOf<Sent>()

    override fun send(
        to: List<String>,
        subject: String,
        html: String,
        replyTo: String?,
    ) {
        sent.add(Sent(to, subject, html, replyTo))
    }
}
