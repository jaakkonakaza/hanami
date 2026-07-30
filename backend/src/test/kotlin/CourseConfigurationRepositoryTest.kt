package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.courses.UnknownCourseException
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CourseConfigurationRepositoryTest : DatabaseTestSupport() {
    @Test
    fun `stores and loads course configurations`() {
        val db = testDatabase("reload-${java.util.UUID.randomUUID()}")
        val repository = CourseConfigurationRepository(db)
        repository.create(testCourseConfiguration().copy(languages = listOf("en")))
        repository.create(
            testCourseConfiguration().copy(
                id = 439,
                slug = "o1",
                name = "O1",
                languages = listOf("fi", "en"),
                templates =
                    CourseTemplateSettings.automatic().copy(
                        automaticExtensions = false,
                        extensions = listOf("scala"),
                    ),
                tags = emptyList(),
                visibleTagSlugs = emptyList(),
            ),
        )
        val reloaded = CourseConfigurationRepository(db)
        assertEquals(setOf(1L, 439L), reloaded.existingIds(listOf(1, 439)))
        assertEquals("Test Course", reloaded.get(1).name)
        assertEquals("o1", reloaded.get(439).slug)
        assertEquals(listOf("python"), reloaded.get(1).highlightLanguages)
    }

    @Test
    fun `repository instances observe each others writes and derive updates from database state`() {
        val db = testDatabase("multi-instance-${java.util.UUID.randomUUID()}")
        val first = CourseConfigurationRepository(db)
        val second = CourseConfigurationRepository(db)
        val grader1 = CourseGrader(101, listOf("en"))
        val grader2 = CourseGrader(102, listOf("en"))
        val grader3 = CourseGrader(103, listOf("en"))

        val created = first.create(testCourseConfiguration().copy(graders = listOf(grader1)))
        assertEquals(created, second.get(created.id))

        val firstUpdate =
            first.replace(
                created.id,
                created.revision,
                created.configuration.copy(name = "First update", graders = listOf(grader1, grader2)),
            )
        assertEquals(firstUpdate, second.get(created.id))

        val secondUpdate =
            second.replace(
                created.id,
                firstUpdate.revision,
                firstUpdate.configuration.copy(name = "Second update", graders = listOf(grader2, grader3)),
            )
        assertEquals(listOf(102L, 103L), first.get(created.id).graders.map { it.userId })
        assertEquals("Second update", first.get(created.id).name)

        assertEquals(true, first.delete(created.id, secondUpdate.revision))
        assertEquals(emptySet(), second.existingIds(listOf(created.id)))
        assertFailsWith<UnknownCourseException> { second.get(created.id) }
    }

    @Test
    fun `deleted and recreated course cannot reuse a stale revision`() {
        val db = testDatabase("course-recreate-aba-${java.util.UUID.randomUUID()}")
        val repository = CourseConfigurationRepository(db)
        val configuration = testCourseConfiguration()
        val original = repository.create(configuration)

        assertEquals(true, repository.delete(original.id, original.revision))
        val recreated = repository.create(configuration)

        assertEquals(original.revision + 1, recreated.revision)
        assertFailsWith<RevisionConflictException> {
            repository.replace(
                recreated.id,
                original.revision,
                recreated.configuration.copy(name = "stale overwrite"),
            )
        }
        assertEquals(configuration.name, repository.get(recreated.id).name)
    }

    @Test
    fun `manual grading exercise ownership is shared across repository instances`() {
        val db = testDatabase("multi-instance-manual-${java.util.UUID.randomUUID()}")
        val first = CourseConfigurationRepository(db)
        val second = CourseConfigurationRepository(db)
        first.create(testCourseConfiguration().copy(manualGradingExercises = listOf(100)))

        assertFailsWith<ManualGradingExerciseConflictException> {
            second.create(
                testCourseConfiguration().copy(
                    id = 2,
                    slug = "second",
                    tags = emptyList(),
                    visibleTagSlugs = emptyList(),
                    manualGradingExercises = listOf(100),
                ),
            )
        }
    }

    @Test
    fun `rejects a course without languages`() {
        assertFailsWith<IllegalArgumentException> {
            repositoryWith(testCourseConfiguration().copy(name = "No langs", languages = emptyList()))
        }
    }

    @Test
    fun `bounds course configuration collections and stored strings`() {
        val base = testCourseConfiguration()
        val tag = base.tags.first()
        val grader = CourseGrader(101, listOf("en"))
        val cases =
            listOf(
                "$.name" to base.copy(name = "x".repeat(CourseConfigurationValidator.MAX_NAME_CHARS + 1)),
                "$.languages" to
                    base.copy(languages = List(CourseConfigurationValidator.MAX_LANGUAGES + 1) { "en" }),
                "$.courseConfigUrl" to
                    base.copy(courseConfigUrl = "https://example.test/" + "x".repeat(CourseConfigurationValidator.MAX_URL_CHARS)),
                "$.ltiLoginUrl" to
                    base.copy(ltiLoginUrl = "https://example.test/" + "x".repeat(CourseConfigurationValidator.MAX_URL_CHARS)),
                "$.tags" to
                    base.copy(tags = List(CourseConfigurationValidator.MAX_TAGS + 1) { tag }),
                "$.visibleTagSlugs" to
                    base.copy(visibleTagSlugs = List(CourseConfigurationValidator.MAX_TAGS + 1) { tag.slug }),
                "$.graders" to
                    base.copy(graders = List(CourseConfigurationValidator.MAX_GRADERS + 1) { grader }),
                "$.graders[0].userId" to
                    base.copy(graders = listOf(grader.copy(userId = 0))),
                "$.graders[0].role" to
                    base.copy(graders = listOf(grader.copy(role = Role.STUDENT))),
                "$.manualGradingExercises" to
                    base.copy(
                        manualGradingExercises =
                            List(CourseConfigurationValidator.MAX_MANUAL_GRADING_EXERCISES + 1) {
                                it.toLong() + 1
                            },
                    ),
                "$.tags[0].name" to
                    base.copy(
                        tags = listOf(tag.copy(name = "x".repeat(CourseConfigurationValidator.MAX_TAG_NAME_CHARS + 1))),
                        visibleTagSlugs = listOf(tag.slug),
                    ),
                "$.tags[0].description" to
                    base.copy(
                        tags =
                            listOf(
                                tag.copy(
                                    description = "x".repeat(CourseConfigurationValidator.MAX_TAG_DESCRIPTION_CHARS + 1),
                                ),
                            ),
                        visibleTagSlugs = listOf(tag.slug),
                    ),
                "$.tags[0].color" to
                    base.copy(
                        tags = listOf(tag.copy(color = "x".repeat(CourseConfigurationValidator.MAX_TAG_COLOR_CHARS + 1))),
                        visibleTagSlugs = listOf(tag.slug),
                    ),
                "$.graders[0].username" to
                    base.copy(
                        graders =
                            listOf(
                                grader.copy(
                                    username = "x".repeat(CourseConfigurationValidator.MAX_GRADER_USERNAME_CHARS + 1),
                                ),
                            ),
                    ),
                "$.graders[0].fullName" to
                    base.copy(
                        graders =
                            listOf(
                                grader.copy(
                                    fullName = "x".repeat(CourseConfigurationValidator.MAX_GRADER_FULL_NAME_CHARS + 1),
                                ),
                            ),
                    ),
                "$.graders[0].email" to
                    base.copy(
                        graders =
                            listOf(
                                grader.copy(
                                    email = "x".repeat(CourseConfigurationValidator.MAX_GRADER_EMAIL_CHARS + 1),
                                ),
                            ),
                    ),
            )

        for ((path, configuration) in cases) {
            val error =
                assertFailsWith<CourseConfigurationValidationException>(path) {
                    CourseConfigurationValidator.validate(configuration)
                }
            assertEquals(path, error.path)
        }
    }

    @Test
    fun `bounds the aggregate encoded course configuration`() {
        val base = testCourseConfiguration()
        val tagSlugs =
            List(CourseConfigurationValidator.MAX_TAGS) { index ->
                "t${index.toString().padStart(3, '0')}${"x".repeat(46)}"
            }
        val tags = tagSlugs.map { slug -> base.tags.first().copy(slug = slug) }
        val graders =
            List(CourseConfigurationValidator.MAX_GRADERS) { index ->
                CourseGrader(
                    userId = index.toLong() + 1,
                    languages = listOf("en"),
                    feedbackTags = tagSlugs,
                    gradingTags = tagSlugs,
                )
            }

        val error =
            assertFailsWith<CourseConfigurationValidationException> {
                CourseConfigurationValidator.validate(
                    base.copy(
                        tags = tags,
                        visibleTagSlugs = tagSlugs,
                        graders = graders,
                    ),
                )
            }
        assertEquals("$", error.path)
    }

    @Test
    fun `validates course highlight languages`() {
        val configured =
            repositoryWith(
                testCourseConfiguration().copy(highlightLanguages = listOf("python", "kotlin")),
            )
        assertEquals(listOf("python", "kotlin"), configured.get(1).highlightLanguages)
        assertFailsWith<IllegalArgumentException> {
            repositoryWith(testCourseConfiguration().copy(highlightLanguages = listOf("python", "python")))
        }
        assertFailsWith<IllegalArgumentException> {
            repositoryWith(testCourseConfiguration().copy(highlightLanguages = listOf("C++")))
        }
        assertFailsWith<IllegalArgumentException> {
            repositoryWith(testCourseConfiguration().copy(highlightLanguages = listOf("not-a-language")))
        }
    }

    @Test
    fun `rejects reserved and malformed slugs`() {
        for (slug in listOf("settings", "O1", "1abc")) {
            assertFailsWith<IllegalArgumentException> {
                repositoryWith(testCourseConfiguration().copy(slug = slug))
            }
        }
        repositoryWith(
            testCourseConfiguration().copy(id = 4, slug = "ok-4", tags = emptyList(), visibleTagSlugs = emptyList()),
        )
    }

    @Test
    fun `normalizes template settings and rejects unsafe values`() {
        val normalized =
            CourseConfigurationValidator.validate(
                CourseConfiguration(
                    id = 1,
                    slug = "x",
                    name = "X",
                    languages = listOf("en"),
                    highlightLanguages = listOf("python"),
                    templates =
                        CourseTemplateSettings(
                            automaticExtensions = false,
                            extensions = listOf(".PY", "py", "scala"),
                            excludedPathSegments = listOf("LIB", "lib", "docs"),
                        ),
                ),
            )
        assertEquals(listOf("py", "scala"), normalized.templates.extensions)
        assertEquals(listOf("lib", "docs"), normalized.templates.excludedPathSegments)
        assertEquals(
            listOf("py"),
            CourseConfigurationValidator
                .validate(
                    normalized.copy(
                        templates =
                            CourseTemplateSettings.automatic().copy(
                                automaticExtensions = false,
                                extensions = List(65) { "py" },
                            ),
                    ),
                ).templates.extensions,
        )

        assertFailsWith<IllegalArgumentException> {
            CourseConfigurationValidator.validate(
                CourseConfiguration(
                    id = 1,
                    slug = "x",
                    name = "X",
                    languages = listOf("en"),
                    highlightLanguages = listOf("python"),
                    templates =
                        CourseTemplateSettings.automatic().copy(
                            automaticExtensions = false,
                            extensions = listOf("py.ts"),
                        ),
                ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            CourseConfigurationValidator.validate(
                normalized.copy(
                    templates = CourseTemplateSettings.automatic().copy(extensions = listOf("py")),
                ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            CourseConfigurationValidator.validate(
                CourseConfiguration(
                    id = 1,
                    slug = "x",
                    name = "X",
                    languages = listOf("en"),
                    highlightLanguages = listOf("python"),
                    templates =
                        CourseTemplateSettings(
                            automaticExtensions = true,
                            extensions = emptyList(),
                            excludedPathSegments = listOf("../etc"),
                        ),
                ),
            )
        }
    }

    @Test
    fun `resolves automatic template extensions from highlight languages`() {
        val automatic =
            testCourseConfiguration().copy(
                highlightLanguages = listOf("python", "typescript", "cpp"),
            )
        assertEquals(
            listOf(
                "python",
                "py",
                "typescript",
                "ts",
                "cts",
                "mts",
                "cpp",
                "c++",
                "cc",
                "cp",
                "cxx",
                "hh",
                "hpp",
                "hxx",
                "h++",
                "ipp",
                "inl",
                "tcc",
            ),
            CourseConfigurationValidator.effectiveTemplateExtensions(automatic),
        )
        assertEquals(
            emptyList(),
            CourseConfigurationValidator.effectiveTemplateExtensions(automatic.copy(highlightLanguages = emptyList())),
        )
        assertEquals(
            listOf("scala"),
            CourseConfigurationValidator.effectiveTemplateExtensions(
                automatic.copy(
                    templates =
                        CourseTemplateSettings.automatic().copy(
                            automaticExtensions = false,
                            extensions = listOf("scala"),
                        ),
                ),
            ),
        )
    }

    @Test
    fun `rejects private courseConfigUrl`() {
        assertFailsWith<IllegalArgumentException> {
            CourseConfigurationValidator.validate(
                CourseConfiguration(
                    id = 1,
                    slug = "x",
                    name = "X",
                    languages = listOf("en"),
                    highlightLanguages = listOf("python"),
                    courseConfigUrl = "http://127.0.0.1/secret",
                    templates = CourseTemplateSettings.automatic(),
                ),
            )
        }
    }

    @Test
    fun `repository accepts private courseConfigUrl only with an explicit policy`() {
        val db = testDatabase("private-config-${java.util.UUID.randomUUID()}")
        val repository = CourseConfigurationRepository(db, OutboundResourcePolicy(allowPrivateUrls = true))

        val created =
            repository.create(
                testCourseConfiguration().copy(courseConfigUrl = "http://127.0.0.1/course.json"),
            )

        assertEquals("http://127.0.0.1/course.json", created.courseConfigUrl)
    }

    @Test
    fun `course configuration requires a canonical outbound URL`() {
        listOf(
            "https://user@templates.test/config.json",
            "https://templates.test/config.json#latest",
            "https://templates.test:65536/config.json",
            "https://templates.test/releases/../config.json",
        ).forEach { url ->
            assertFailsWith<CourseConfigurationValidationException>(url) {
                CourseConfigurationValidator.validate(testCourseConfiguration().copy(courseConfigUrl = url))
            }
        }

        val accepted =
            CourseConfigurationValidator.validate(
                testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/config.json?version=2"),
            )
        assertEquals("https://templates.test/config.json?version=2", accepted.courseConfigUrl)
    }

    @Test
    fun `LTI login URL must be an exact endpoint on the configured A plus origin`() {
        val origin = URI("https://plus.example")
        val valid =
            CourseConfigurationValidator.validate(
                testCourseConfiguration().copy(ltiLoginUrl = "https://plus.example/course/lti-login/7/"),
                aplusOrigin = origin,
            )
        assertEquals("https://plus.example/course/lti-login/7/", valid.ltiLoginUrl)

        listOf(
            "https://evil.example/course/lti-login/7/",
            "https://user@plus.example/course/lti-login/7/",
            "https://plus.example/course/lti-login/7/?next=evil",
            "https://plus.example/login",
        ).forEach { url ->
            assertFailsWith<CourseConfigurationValidationException>(url) {
                CourseConfigurationValidator.validate(
                    testCourseConfiguration().copy(ltiLoginUrl = url),
                    aplusOrigin = origin,
                )
            }
        }
    }

    @Test
    fun `rejects duplicate ids and slugs on create and replace`() {
        val repository =
            repositoryWith(
                testCourseConfiguration(),
                testCourseConfiguration().copy(id = 2, slug = "second", tags = emptyList(), visibleTagSlugs = emptyList()),
            )
        assertFailsWith<DuplicateCourseException> {
            repository.create(
                testCourseConfiguration().copy(id = 3, slug = "second", tags = emptyList(), visibleTagSlugs = emptyList()),
            )
        }
        assertFailsWith<CourseConfigurationValidationException> {
            repository.replace(
                courseId = 2,
                expectedRevision = 1,
                configuration = repository.get(2).configuration.copy(slug = "test-course"),
            )
        }
        assertEquals("second", repository.get(2).slug)
        assertEquals(1, repository.get(2).revision)
    }

    @Test
    fun `manual grading exercises are unique across courses`() {
        val repository =
            repositoryWith(
                testCourseConfiguration().copy(manualGradingExercises = listOf(100)),
                testCourseConfiguration().copy(
                    id = 2,
                    slug = "second",
                    tags = emptyList(),
                    visibleTagSlugs = emptyList(),
                    manualGradingExercises = listOf(200),
                ),
            )
        assertFailsWith<ManualGradingExerciseConflictException> {
            repository.create(
                testCourseConfiguration().copy(
                    id = 3,
                    slug = "third",
                    tags = emptyList(),
                    visibleTagSlugs = emptyList(),
                    manualGradingExercises = listOf(100),
                ),
            )
        }
        assertFailsWith<ManualGradingExerciseConflictException> {
            repository.replace(
                courseId = 2,
                expectedRevision = 1,
                configuration = repository.get(2).configuration.copy(manualGradingExercises = listOf(100, 200)),
            )
        }
        repository.replace(
            courseId = 1,
            expectedRevision = 1,
            configuration = repository.get(1).configuration.copy(manualGradingExercises = listOf(100, 101)),
        )
        assertEquals(listOf(100L, 101L), repository.get(1).manualGradingExercises)
    }

    @Test
    fun `rejects changing an existing course slug`() {
        val repository = repositoryWith(testCourseConfiguration())
        val slugError =
            assertFailsWith<CourseConfigurationValidationException> {
                repository.replace(
                    courseId = 1,
                    expectedRevision = 1,
                    configuration = repository.get(1).configuration.copy(slug = "renamed"),
                )
            }
        assertEquals("$.slug", slugError.path)
        val idError =
            assertFailsWith<CourseConfigurationValidationException> {
                repository.replace(
                    courseId = 1,
                    expectedRevision = 1,
                    configuration = repository.get(1).configuration.copy(id = 2),
                )
            }
        assertEquals("$.id", idError.path)
        assertEquals("test-course", repository.get(1).slug)
        assertEquals(1, repository.get(1).revision)
    }

    @Test
    fun `summary projection pages without decoding full configurations`() {
        val repository =
            repositoryWith(
                testCourseConfiguration().copy(name = "Alpha"),
                testCourseConfiguration().copy(
                    id = 2,
                    slug = "beta",
                    name = "Beta",
                    listed = false,
                    tags = emptyList(),
                    visibleTagSlugs = emptyList(),
                ),
                testCourseConfiguration().copy(
                    id = 3,
                    slug = "gamma",
                    name = "Gamma",
                    tags = emptyList(),
                    visibleTagSlugs = emptyList(),
                ),
            )

        val first = repository.publicSummaries(afterCourseId = null, limit = 1, search = null)
        assertEquals(listOf(1L), first.items.map { it.id })
        assertEquals(1L, first.nextCursor)
        val second = repository.publicSummaries(first.nextCursor, limit = 2, search = null)
        assertEquals(listOf(3L), second.items.map { it.id })
        assertEquals(null, second.nextCursor)
        assertEquals(
            listOf(3L),
            repository.publicSummaries(null, limit = 10, search = "AMM").items.map { it.id },
        )
        assertEquals(
            listOf(2L),
            repository
                .visibleSummaries(
                    courseIds = setOf(1, 2, 3),
                    alwaysVisibleCourseIds = setOf(2),
                    afterCourseId = 1,
                    limit = 1,
                    search = null,
                ).items
                .map { it.id },
        )
    }

    @Test
    fun `summary search storage accepts lowercase expansion at the name boundary`() {
        val name = "\u0130".repeat(CourseConfigurationValidator.MAX_NAME_CHARS)
        val repository =
            repositoryWith(
                testCourseConfiguration().copy(name = name),
            )

        assertEquals(name, repository.summary(1)?.name)
        assertEquals(listOf(1L), repository.publicSummaries(null, 10, "\u0130").items.map { it.id })
    }

    @Test
    fun `rejects identifiers outside the JavaScript safe integer contract`() {
        fun validationError(configuration: CourseConfiguration): CourseConfigurationValidationException = assertFailsWith<CourseConfigurationValidationException> { repositoryWith(configuration) }

        assertEquals(
            "$.id",
            validationError(testCourseConfiguration().copy(id = JAVASCRIPT_MAX_SAFE_INTEGER + 1)).path,
        )
        assertEquals(
            "$.graders[0].userId",
            validationError(
                testCourseConfiguration().copy(
                    graders =
                        listOf(
                            CourseGrader(
                                userId = JAVASCRIPT_MAX_SAFE_INTEGER + 1,
                                languages = listOf("en"),
                            ),
                        ),
                ),
            ).path,
        )
        assertEquals(
            "$.manualGradingExercises",
            validationError(
                testCourseConfiguration().copy(
                    manualGradingExercises = listOf(JAVASCRIPT_MAX_SAFE_INTEGER + 1),
                ),
            ).path,
        )
    }

    @Test
    fun `new database means no courses`() {
        val db = testDatabase("empty-${java.util.UUID.randomUUID()}")
        assertEquals(emptySet(), CourseConfigurationRepository(db).existingIds(listOf(1)))
    }

    @Test
    fun `unknown course id throws`() {
        assertFailsWith<UnknownCourseException> { repositoryWith().get(42) }
    }

    @Test
    fun `clamps language to the course languages`() {
        val entry =
            CourseEntry(
                CourseConfiguration(
                    id = 1,
                    slug = "x",
                    name = "X",
                    languages = listOf("fi", "en"),
                    highlightLanguages = listOf("python"),
                    templates = CourseTemplateSettings.automatic(),
                ),
                revision = 1,
            )
        assertEquals("en", entry.clampLang("en"))
        assertEquals("fi", entry.clampLang("sv"))
        assertEquals("fi", entry.clampLang(null))
    }
}
