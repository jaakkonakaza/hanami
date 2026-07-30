package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.outbound.OutboundResourceException
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.submissions.SubmissionFileContent
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLConnection
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipInputStream

private const val MAX_DIFF_LINES = 5_000
private const val MAX_DIFF_CELLS = 4_000_000
private val TEMPLATE_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "svg")

internal fun SubmissionFileContent.isImage(): Boolean =
    filename.substringAfterLast('.', "").lowercase() in TEMPLATE_IMAGE_EXTENSIONS ||
        URLConnection.guessContentTypeFromName(filename)?.startsWith("image/", ignoreCase = true) == true

internal val lineBreak = Regex("\\r?\\n")

fun computeUnchangedLines(
    templateCode: String,
    submissionCode: String,
): List<Int> {
    val a = templateCode.split(lineBreak)
    val b = submissionCode.split(lineBreak)
    val n = a.size
    val m = b.size
    if (n > MAX_DIFF_LINES || m > MAX_DIFF_LINES || n.toLong() * m > MAX_DIFF_CELLS) return emptyList()
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
    }
    val unchanged = mutableListOf<Int>()
    var i = 0
    var j = 0
    while (i < n && j < m) {
        if (a[i] == b[j]) {
            unchanged += j
            i++
            j++
        } else if (dp[i + 1][j] >= dp[i][j + 1]) {
            i++
        } else {
            j++
        }
    }
    return unchanged
}

internal fun extractTemplateFiles(
    bytes: ByteArray,
    extensions: Set<String>,
    excludedPathSegments: Set<String>,
    limits: TemplateArchiveLimits = TemplateArchiveLimits(),
): List<StoredTemplateFile> =
    try {
        extractValidatedTemplateFiles(bytes, extensions, excludedPathSegments, limits)
    } catch (error: OutboundResourceException) {
        throw error
    } catch (error: IOException) {
        throw OutboundResourceException("outbound template archive is invalid", error)
    } catch (error: IllegalArgumentException) {
        throw OutboundResourceException("outbound template archive is invalid", error)
    }

private fun extractValidatedTemplateFiles(
    bytes: ByteArray,
    extensions: Set<String>,
    excludedPathSegments: Set<String>,
    limits: TemplateArchiveLimits,
): List<StoredTemplateFile> {
    require(bytes.size <= limits.archiveBytes) { "template archive is too large" }

    class Raw(
        val path: String,
        val bytes: ByteArray,
    )
    val raw = mutableListOf<Raw>()
    var expanded = 0
    var entryCount = 0
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            entryCount++
            require(entryCount <= limits.entries) { "template archive has too many entries" }
            val path = normalizeTemplatePath(entry.name)
            val output = if (entry.isDirectory) null else ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = zip.read(buffer)
                if (count < 0) break
                expanded += count
                require(expanded <= limits.expandedBytes) { "template archive expands too large" }
                if (output != null && output.size() <= limits.retainedFileBytes) output.write(buffer, 0, count)
            }
            if (output != null) raw += Raw(path, output.toByteArray())
        }
    }
    val firstSegments = raw.map { it.path.substringBefore('/') }
    val commonRoot =
        firstSegments.firstOrNull()?.takeIf { root ->
            raw.isNotEmpty() && raw.all { '/' in it.path && it.path.substringBefore('/') == root }
        }
    val excluded = excludedPathSegments.mapTo(mutableSetOf()) { it.lowercase() }
    val allowed = extensions.mapTo(mutableSetOf()) { it.lowercase() }
    val paths = mutableSetOf<String>()
    return raw.mapNotNull { entry ->
        val path = if (commonRoot == null) entry.path else entry.path.substringAfter('/')
        require(paths.add(path)) { "template archive contains duplicate paths" }
        if (path.split('/').any { it.lowercase() in excluded }) return@mapNotNull null
        val extension = path.substringAfterLast('.', "").lowercase()
        val basename = path.substringAfterLast('/')
        if (extension !in allowed || basename.length > 512 ||
            entry.bytes.size > limits.retainedFileBytes || 0.toByte() in entry.bytes
        ) {
            return@mapNotNull null
        }
        val content = runCatching { decodeUtf8(entry.bytes) }.getOrNull() ?: return@mapNotNull null
        StoredTemplateFile(path, basename, content, sha256(content))
    }
}

internal fun normalizeTemplatePath(raw: String): String {
    require('\u0000' !in raw) { "template archive contains an invalid path" }
    val unix = raw.replace('\\', '/')
    require(unix.isNotBlank() && !unix.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(unix)) {
        "template archive contains an invalid path"
    }
    require(unix.split('/').none { it == ".." }) { "template archive contains an invalid path" }
    val normalized =
        try {
            Path
                .of(unix)
                .normalize()
                .toString()
                .replace('\\', '/')
        } catch (_: InvalidPathException) {
            throw IllegalArgumentException("template archive contains an invalid path")
        }
    require(normalized != "." && normalized != ".." && !normalized.startsWith("../")) {
        "template archive contains an invalid path"
    }
    return normalized
}

internal fun decodeUtf8(bytes: ByteArray): String =
    StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()

internal fun isValidAbsoluteTemplateUrl(
    raw: String,
    outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
): Boolean =
    runCatching {
        val uri = URI(raw)
        require(uri.isAbsolute && (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)))
        require(!uri.host.isNullOrBlank())
        outboundPolicy.validateUrl(raw)
    }.isSuccess

internal fun sha256(value: String): String = sha256(value.encodeToByteArray())

internal fun sha256(value: ByteArray): String =
    HexFormat.of().formatHex(
        MessageDigest
            .getInstance("SHA-256")
            .digest(value),
    )

internal val manifestJson = Json { encodeDefaults = true }
