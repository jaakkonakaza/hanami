package fi.aalto.cs.hanami.adapter

/**
 * The pages A+ embeds.
 *
 * A+ reads the tags marked `data-aplus` from the head and embeds the `#exercise` element. The grade
 * response carries `status=accepted` with `wait=1` so the submission waits for manual grading; a
 * `points` meta would grade the submission immediately and is never emitted.
 */
object ExercisePages {
    fun form(postUrl: String): String =
        page(
            metas = "",
            body =
                """
                <p class="hanami-intro">
                  Submit your work as a single ZIP archive. Course staff grade it by hand, and the
                  points and feedback appear here once the grading is published.
                </p>
                <form method="post" action="${escape(postUrl)}" enctype="multipart/form-data">
                  <div class="form-group hanami-field">
                    <label class="fw-bold" for="hanami-archive">ZIP archive</label>
                    <input
                      type="file"
                      id="hanami-archive"
                      name="$ARCHIVE_FIELD"
                      class="form-control"
                      accept=".zip,application/zip"
                      required
                    />
                  </div>
                  <input type="submit" value="Submit" class="btn btn-primary aplus-submit" />
                </form>
                """.trimIndent(),
        )

    fun accepted(): String =
        page(
            metas =
                """
                <meta name="status" content="accepted" />
                <meta name="wait" content="1" />
                """.trimIndent(),
            body = """<p>Submission received. It is waiting for manual grading.</p>""",
        )

    fun failed(requestId: String?): String =
        page(
            metas = "",
            body =
                """
                <div class="alert alert-danger" role="alert">
                  <p>The submission could not be accepted for manual grading. Please submit again.</p>
                  <p>If the problem persists, report this reference to course staff: ${escape(requestId ?: "unknown")}</p>
                </div>
                """.trimIndent(),
        )

    private fun page(
        metas: String,
        body: String,
    ): String =
        buildString {
            appendLine("<!DOCTYPE html>")
            appendLine("""<html lang="en">""")
            appendLine("<head data-aplus>")
            appendLine("""<meta charset="utf-8" />""")
            appendLine("<title>Manual grading</title>")
            appendLine("""<meta name="DC.Title" content="Manual grading" />""")
            if (metas.isNotEmpty()) appendLine(metas)
            appendLine("""<style data-aplus>.hanami-field { margin-bottom: 1rem; }</style>""")
            appendLine("</head>")
            appendLine("<body>")
            appendLine("""<div id="exercise">""")
            appendLine(body)
            appendLine("</div>")
            appendLine("</body>")
            appendLine("</html>")
        }

    private fun escape(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    const val ARCHIVE_FIELD = "archive"
}
