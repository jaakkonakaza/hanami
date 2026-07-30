package fi.aalto.cs.hanami.courses

internal object CourseStructureLimits {
    const val MAX_COURSE_CONFIG_NAME_CHARS = 255
    const val MAX_WEEKS = 512
    const val MAX_WEEK_NAME_CHARS = 255
    const val MAX_EXERCISES = 2_048
    const val MAX_EXERCISE_NAME_CHARS = 255
    const val MAX_FORM_FIELDS_PER_EXERCISE = 512
    const val MAX_FORM_FIELD_TYPE_CHARS = 32
    const val MAX_FILE_FIELDS = 10_000
    const val MAX_FILE_FIELD_KEY_CHARS = 255
    const val MAX_FILENAME_CHARS = 1_024
    const val MAX_SUBMISSIONS_PER_EXERCISE = 10_000
    const val MAX_SUBMISSIONS = 20_000
    const val MAX_SUBMISSION_TIMESTAMP_CHARS = 64
    const val MAX_UPSTREAM_REFERENCE_CHARS = CourseConfigurationValidator.MAX_URL_CHARS
    const val MAX_DIFFICULTIES = 256
    const val MAX_DIFFICULTY_NAME_CHARS = 64
    const val MAX_SERIALIZED_SNAPSHOT_BYTES = CourseConfigurationValidator.MAX_ENCODED_BYTES
}
