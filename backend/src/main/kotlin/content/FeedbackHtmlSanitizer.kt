package fi.aalto.cs.hanami.content

import org.jsoup.Jsoup
import org.jsoup.safety.Safelist

private val feedbackHtmlSafelist: Safelist =
    Safelist()
        .addTags(
            "div",
            "section",
            "span",
            "p",
            "br",
            "hr",
            "strong",
            "em",
            "b",
            "i",
            "u",
            "s",
            "code",
            "pre",
            "blockquote",
            "ul",
            "ol",
            "li",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "a",
            "del",
            "table",
            "thead",
            "tbody",
            "tr",
            "th",
            "td",
            "input",
            "math",
            "semantics",
            "annotation",
            "mrow",
            "mi",
            "mn",
            "mo",
            "mtext",
            "mspace",
            "ms",
            "msup",
            "msub",
            "msubsup",
            "mfrac",
            "msqrt",
            "mroot",
            "mtable",
            "mtr",
            "mtd",
            "mover",
            "munder",
            "munderover",
            "mstyle",
            "mpadded",
            "mphantom",
            "menclose",
            "svg",
            "path",
            "line",
        ).addAttributes(":all", "style")
        .addAttributes(":all", "class", "role", "aria-label", "aria-hidden")
        .addAttributes(
            ":all",
            "mathvariant",
            "stretchy",
            "fence",
            "separator",
            "accent",
            "accentunder",
            "columnalign",
            "columnspacing",
            "rowalign",
            "rowspacing",
            "scriptlevel",
            "displaystyle",
            "width",
            "height",
            "depth",
            "lspace",
            "voffset",
            "notation",
        ).addAttributes("span", "data-hanami-math", "data-latex")
        .addAttributes("div", "data-hanami-math", "data-latex")
        .addAttributes("math", "xmlns", "display")
        .addAttributes("svg", "xmlns", "width", "height", "viewbox", "preserveaspectratio")
        .addAttributes("path", "d")
        .addAttributes("line", "x1", "y1", "x2", "y2", "stroke-width")
        .addAttributes("annotation", "encoding")
        .addAttributes("a", "href", "title", "target", "rel")
        .addAttributes("input", "type", "checked", "disabled")
        .addProtocols("a", "href", "http", "https", "mailto")

private val upstreamFeedbackHtmlSafelist = Safelist(feedbackHtmlSafelist).removeAttributes(":all", "class")

const val MAX_FEEDBACK_HTML_LENGTH = 1_000_000
private val feedbackStyleProperties =
    setOf(
        "background",
        "background-color",
        "border",
        "border-bottom-width",
        "border-color",
        "border-radius",
        "border-right-style",
        "border-right-width",
        "border-style",
        "border-top-width",
        "border-width",
        "bottom",
        "color",
        "color-scheme",
        "display",
        "font",
        "height",
        "left",
        "list-style",
        "margin",
        "margin-bottom",
        "margin-left",
        "margin-right",
        "margin-top",
        "min-width",
        "overflow-wrap",
        "overflow-x",
        "padding",
        "padding-left",
        "position",
        "text-align",
        "text-shadow",
        "top",
        "vertical-align",
        "white-space",
        "width",
    )
private val feedbackStyleValue = Regex("""^[#(),.%/'"\-\w\s]+$""")
private val feedbackStyleFunction = Regex("""([a-zA-Z-]+)\s*\(""")

private fun safeInlineStyle(style: String): Boolean =
    style
        .split(';')
        .filter(String::isNotBlank)
        .all { declaration ->
            val separator = declaration.indexOf(':')
            if (separator <= 0) return@all false
            val property = declaration.substring(0, separator).trim().lowercase()
            val value = declaration.substring(separator + 1).trim()
            property in feedbackStyleProperties &&
                (property != "position" || value.equals("relative", ignoreCase = true)) &&
                value.isNotEmpty() &&
                '\\' !in value &&
                feedbackStyleValue.matches(value) &&
                feedbackStyleFunction.findAll(value).all { it.groupValues[1].equals("light-dark", ignoreCase = true) }
        }

fun sanitizeFeedbackHtml(html: String): String {
    require(html.length <= MAX_FEEDBACK_HTML_LENGTH) { "feedbackHtml is too long" }
    val document = Jsoup.parseBodyFragment(html)
    require(document.select("[style]").all { safeInlineStyle(it.attr("style")) }) {
        "feedbackHtml contains an unsafe style"
    }
    return Jsoup.clean(html, feedbackHtmlSafelist).takeIf { it.isNotBlank() }
        ?: throw IllegalArgumentException("feedbackHtml must not be blank")
}

fun sanitizeUpstreamFeedbackHtml(html: String): String {
    require(html.length <= MAX_FEEDBACK_HTML_LENGTH) { "feedbackHtml is too long" }
    val document = Jsoup.parseBodyFragment(html)
    document.select("[style]").filterNot { safeInlineStyle(it.attr("style")) }.forEach { it.removeAttr("style") }
    return Jsoup.clean(document.body().html(), upstreamFeedbackHtmlSafelist)
}
