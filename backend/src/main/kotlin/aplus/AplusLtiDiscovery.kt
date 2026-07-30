package fi.aalto.cs.hanami.aplus

import org.jsoup.Jsoup
import java.net.URI

private val LTI_LOGIN_PATH = Regex("/lti-login/[0-9]+/?$")
private const val MAX_COURSE_MENU_HTML_BYTES = 1_048_576

/** A+ exposes course-menu items in rendered navigation, not REST course responses. */
internal suspend fun discoverLtiLoginUrl(
    aplus: AplusClient,
    courseHtmlUrl: String,
    menuLabel: String = "Hanami",
): String? {
    val publicCourseUri = requireHttpUrl(aplus.validateAplusUrl(courseHtmlUrl))
    val fetchUrl = internalAplusUrl(aplus, publicCourseUri)
    val response = aplus.get(fetchUrl)
    val resolvedUrl =
        response.call.request.url
            .toString()
    requireSameOrigin(aplus.base.webUrl, resolvedUrl)
    if (URI(resolvedUrl).path.trimEnd('/') != publicCourseUri.path.trimEnd('/')) {
        throw AplusException("A+ course menu is not publicly readable: $courseHtmlUrl")
    }
    val document = Jsoup.parse(aplus.readBodyAsText(response, MAX_COURSE_MENU_HTML_BYTES), courseHtmlUrl)
    val launchUri =
        document
            .select("a[href]")
            .asSequence()
            .filter { it.text().trim().equals(menuLabel, ignoreCase = true) }
            .map { anchor -> resolveLaunchUri(publicCourseUri, anchor.attr("href")) }
            .firstOrNull { LTI_LOGIN_PATH.containsMatchIn(it.path) }
            ?: return null
    return launchUri.toString().also { requireSameOrigin(courseHtmlUrl, it) }
}

private fun resolveLaunchUri(
    courseUri: URI,
    href: String,
): URI =
    try {
        requireHttpUrl(courseUri.resolve(href).toString())
    } catch (error: AplusException) {
        throw error
    } catch (error: IllegalArgumentException) {
        throw AplusException("A+ returned an invalid LTI login URL", error)
    }

private fun internalAplusUrl(
    aplus: AplusClient,
    publicCourseUri: URI,
): String {
    val base = URI(aplus.base.webUrl)
    return URI(
        base.scheme,
        null,
        base.host,
        base.port,
        publicCourseUri.path,
        publicCourseUri.query,
        null,
    ).toString()
}

private fun requireHttpUrl(url: String): URI =
    try {
        URI(url)
    } catch (error: IllegalArgumentException) {
        throw AplusException("A+ returned an invalid course URL", error)
    }.also { parsed ->
        if (!parsed.scheme.equals("http", true) && !parsed.scheme.equals("https", true)) {
            throw AplusException("A+ course URL must be http(s)")
        }
        if (parsed.host.isNullOrBlank()) throw AplusException("A+ course URL must have a host")
        if (parsed.userInfo != null) throw AplusException("A+ course URL must not contain user info")
        if (parsed.port != -1 && parsed.port !in 1..65_535) {
            throw AplusException("A+ course URL must have a valid port")
        }
    }

private fun requireSameOrigin(
    expectedUrl: String,
    actualUrl: String,
) {
    val parsed = requireHttpUrl(actualUrl)
    val expected = requireHttpUrl(expectedUrl)
    val parsedPort = if (parsed.port >= 0) parsed.port else defaultPort(parsed.scheme)
    val expectedPort = if (expected.port >= 0) expected.port else defaultPort(expected.scheme)
    if (!parsed.scheme.equals(expected.scheme, ignoreCase = true) ||
        !parsed.host.equals(expected.host, ignoreCase = true) ||
        parsedPort != expectedPort
    ) {
        throw AplusException("A+ course URL must use the configured A+ origin")
    }
}

private fun defaultPort(scheme: String?): Int = if (scheme.equals("http", ignoreCase = true)) 80 else 443
