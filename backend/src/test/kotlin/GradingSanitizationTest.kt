package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.content.sanitizeFeedbackHtml
import fi.aalto.cs.hanami.content.sanitizeUpstreamFeedbackHtml
import fi.aalto.cs.hanami.grading.*
import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GradingSanitizationTest : GradingTestSupport() {
    @Test
    fun `upstream feedback drops unsupported styles while preserving safe content`() {
        val sanitized =
            sanitizeUpstreamFeedbackHtml(
                """<div class="fixed inset-0 z-50" style="position:fixed;background:url(https://example.test/x)"><strong>Useful</strong><script>bad()</script></div>""",
            )

        assertTrue("<strong>Useful</strong>" in sanitized)
        assertTrue("class=" !in sanitized)
        assertTrue("style=" !in sanitized)
        assertTrue("script" !in sanitized)
    }

    @Test
    fun `assessment stores bounded plain source excerpts without presentation data`() {
        val assessment =
            Assessment(
                fileAnnotations =
                    mapOf(
                        "18/Hello/functions.py@100:1" to
                            listOf(
                                annotation("a1", categoryId = null),
                            ),
                    ),
                sourceExcerpts =
                    mapOf(
                        "a10000000000" to
                            SourceExcerpt(
                                firstLine = 4,
                                text = "val answer = 42",
                                sourceLanguage = "kotlin",
                            ),
                    ),
            ).validatedForStorage()
        val encoded = Assessment.encode(assessment)
        assertTrue("val answer = 42" in encoded)
        assertTrue("sourceLanguage" in encoded)
        assertTrue("tokens" !in encoded)
        assertTrue("color" !in encoded)
        assertTrue("highlighted" !in encoded)
    }

    @Test
    fun `rubric json parses with tone and grade-scale defaults`() {
        val minimal =
            """
            {"title":"Adventure","type":"points","aggregation":"sum","categories":[
                {"id":"Category0001","title":{"en":"Basic"},"maxPoints":20,
                 "phrases":[{"id":"Phrase000001","points":-2,"text":{"en":"Missing quit"}}]}
            ]}
            """.trimIndent()
        val rubric = Rubric.parse(minimal)
        val phrase = rubric.categories[0].phrases[0]
        assertEquals(-2, phrase.points)
        assertEquals("note", phrase.tone)
        assertEquals(null, phrase.group)
        assertEquals(null, rubric.categories[0].gradeScale)
    }

    @Test
    fun `rubric total follows the rubric type`() {
        val summed =
            Rubric(
                title = "Points",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories =
                    listOf(
                        Rubric.Category("Category0002", mapOf("en" to "Quality"), 200),
                        Rubric.Category("Category0003", mapOf("en" to "Requirements"), 10),
                    ),
            )
        val scaled =
            Rubric(
                title = "Scale",
                type = Rubric.Type.SCALE,
                aggregation = Rubric.Aggregation.AVERAGE,
                outputMaxPoints = 60,
                categories =
                    listOf(
                        Rubric.Category(
                            id = "Category0002",
                            title = mapOf("en" to "Quality"),
                            maxPoints = 0,
                            gradeScale = Rubric.GradeScale(max = 200, step = 10),
                        ),
                    ),
            )

        assertEquals(210, summed.maxTotal)
        assertEquals(60, scaled.maxTotal)
    }

    @Test
    fun `rubric json rejects unknown fields`() {
        val json =
            """
            {"title":"Adventure","type":"points","obsolete":true,"categories":[
                {"id":"Category0001","title":{"en":"Basic"},"maxPoints":20,"phrases":[]}
            ]}
            """.trimIndent()

        assertFailsWith<IllegalArgumentException> { Rubric.parse(json) }
    }

    @Test
    fun `persisted assessment json rejects unknown fields`() {
        assertFailsWith<IllegalArgumentException> {
            Assessment.parse("""{"generalFeedback":"ok","obsolete":true}""")
        }
    }

    @Test
    fun `generated feedback sanitizer preserves presentation and removes active content`() {
        val html =
            sanitizeFeedbackHtml(
                """<section style="color:red"><a href="https://aalto.fi">Guide</a>""" +
                    """<a href="javascript:alert(1)" onclick="alert(1)">Bad</a><script>alert(1)</script></section>""",
            )

        assertTrue("<section style=\"color:red\">" in html)
        assertTrue("href=\"https://aalto.fi\"" in html)
        assertTrue("javascript:" !in html)
        assertTrue("onclick" !in html)
        assertTrue("<script" !in html)
        val markdownHtml =
            sanitizeFeedbackHtml(
                "<del>old</del><table><thead><tr><th>name</th></tr></thead>" +
                    "<tbody><tr><td>value</td></tr></tbody></table>" +
                    "<input type=\"checkbox\" checked disabled>",
            )
        assertTrue("<del>old</del>" in markdownHtml)
        assertTrue("<table>" in markdownHtml)
        assertTrue("type=\"checkbox\"" in markdownHtml)
        assertTrue(
            "light-dark" in
                sanitizeFeedbackHtml(
                    "<div style=\"color:light-dark(#111111,#eeeeee);font:12px/1.6 Arial,sans-serif;" +
                        "margin-bottom:4px\">x</div>",
                ),
        )
        val portableCodeRow =
            sanitizeFeedbackHtml(
                "<span style=\"display:block;margin:0;padding:0;" +
                    "font:12px/1.32143 ui-monospace,monospace;" +
                    "white-space:pre-wrap;overflow-wrap:anywhere\">x</span>",
            )
        assertTrue("display:block" in portableCodeRow)
        assertTrue("padding:0" in portableCodeRow)
        val math =
            sanitizeFeedbackHtml(
                """<span class="hanami-math" data-hanami-math="inline" data-latex="x^2" role="math" aria-label="Math: x^2"><span class="katex"><math xmlns="http://www.w3.org/1998/Math/MathML"><semantics><mrow><msup><mi>x</mi><mn>2</mn></msup></mrow><annotation encoding="application/x-tex">x^2</annotation></semantics></math></span></span>""",
            )
        assertTrue("data-hanami-math=\"inline\"" in math)
        assertTrue("aria-label=\"Math: x^2\"" in math)
        assertTrue("<math" in math)
        assertTrue("<annotation encoding=\"application/x-tex\">x^2</annotation>" in math)
        val complexMath =
            sanitizeFeedbackHtml(
                """<math><mstyle scriptlevel="1"><mover accent="true"><mi mathvariant="bold">x</mi><mo stretchy="true">^</mo></mover><mpadded width="+0.5em"><mphantom><mi>x</mi></mphantom></mpadded><menclose notation="box"><mspace width="1em"></mspace></menclose></mstyle></math>""",
            )
        assertTrue("<mstyle scriptlevel=\"1\">" in complexMath)
        assertTrue("<mover accent=\"true\">" in complexMath)
        assertTrue("<mi mathvariant=\"bold\">" in complexMath)
        assertTrue("<mo stretchy=\"true\">" in complexMath)
        assertTrue("<mpadded width=\"+0.5em\">" in complexMath)
        assertTrue("<mphantom>" in complexMath)
        assertTrue("<menclose notation=\"box\">" in complexMath)
        assertTrue("<mspace width=\"1em\">" in complexMath)
        val styledMath =
            sanitizeFeedbackHtml(
                """<span style="text-shadow:0.02em 0.01em 0.04px;height:1em;vertical-align:-0.2em;min-width:0.853em;padding-left:0.1em;position:relative;top:-0.1em;left:0.1em;border-bottom-width:0.04em;border-right-width:0.04em;border-top-width:0.04em;border-width:0.04em;border-style:solid;border-right-style:dashed;border-color:#111;background-color:#fff">x</span>""",
            )
        assertTrue("text-shadow:0.02em 0.01em 0.04px" in styledMath)
        assertTrue("position:relative" in styledMath)
        val visualMath =
            sanitizeFeedbackHtml(
                """<span aria-hidden="true"><svg xmlns="http://www.w3.org/2000/svg" width="400em" height="1.08em" viewBox="0 0 400000 1080" preserveAspectRatio="xMinYMin slice"><path d="M95,702 H400000v40"/><line x1="0" y1="100%" x2="100%" y2="0" stroke-width="0.046em"/></svg></span>""",
            )
        assertTrue("aria-hidden=\"true\"" in visualMath)
        val visualMathDocument = Jsoup.parseBodyFragment(visualMath)
        val svg = visualMathDocument.selectFirst("svg")!!
        assertEquals("0 0 400000 1080", svg.attr("viewBox"))
        assertEquals("xMinYMin slice", svg.attr("preserveAspectRatio"))
        assertEquals("M95,702 H400000v40", svg.selectFirst("path")!!.attr("d"))
        assertEquals("0.046em", svg.selectFirst("line")!!.attr("stroke-width"))
        assertFailsWith<IllegalArgumentException> { sanitizeFeedbackHtml("<script>x</script>") }
        assertFailsWith<IllegalArgumentException> {
            sanitizeFeedbackHtml("<div style=\"background:url(https://example.com/x)\">x</div>")
        }
        assertFailsWith<IllegalArgumentException> {
            sanitizeFeedbackHtml("""<div style="background:\75rl(https://example.com/x)">x</div>""")
        }
        assertFailsWith<IllegalArgumentException> {
            sanitizeFeedbackHtml("<div style=\"position:fixed\">x</div>")
        }
    }
}
