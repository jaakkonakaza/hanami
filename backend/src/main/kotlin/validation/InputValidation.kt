package fi.aalto.cs.hanami.validation

const val JAVASCRIPT_MAX_SAFE_INTEGER = 9_007_199_254_740_991L

fun Long.isJavaScriptSafePositiveInteger(): Boolean = this in 1..JAVASCRIPT_MAX_SAFE_INTEGER

open class InputValidationException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

inline fun validateInput(
    condition: Boolean,
    lazyMessage: () -> String,
) {
    if (!condition) throw InputValidationException(lazyMessage())
}
