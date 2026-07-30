package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfiguration
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.persistence.Persistence
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.AfterTest

open class DatabaseTestSupport {
    private val databaseHandles = ArrayDeque<Persistence.Handle>()
    private val databaseDispatchers = mutableMapOf<Database, CoroutineDispatcher>()

    protected fun testDatabase(name: String): Database =
        Persistence
            .connectInMemoryHandle(name)
            .also { handle ->
                databaseHandles.addFirst(handle)
                databaseDispatchers[handle.database] = handle.dispatcher
            }.database

    protected fun testDatabaseDispatcher(database: Database): CoroutineDispatcher = requireNotNull(databaseDispatchers[database]) { "Database is not owned by this test" }

    protected val testRefreshDispatcher: CoroutineDispatcher = Dispatchers.IO

    protected fun databaseWithCourse(name: String): Database =
        testDatabase(name).also { database ->
            CourseConfigurationRepository(database).create(databaseCourseConfiguration())
        }

    protected open fun databaseCourseConfiguration(): CourseConfiguration = testCourseConfiguration()

    internal fun repositoryWith(vararg configurations: CourseConfiguration): CourseConfigurationRepository =
        CourseConfigurationRepository(testDatabase("registry-${java.util.UUID.randomUUID()}")).also { repository ->
            configurations.forEach(repository::create)
        }

    @AfterTest
    fun closeTestDatabases() {
        databaseHandles.forEach(Persistence.Handle::close)
        databaseHandles.clear()
        databaseDispatchers.clear()
    }
}
