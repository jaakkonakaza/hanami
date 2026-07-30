package fi.aalto.cs.hanami.aplus

internal class AplusProjectionException(
    val projectionCode: String,
    cause: Throwable? = null,
) : AplusException("A+ returned invalid projected data: $projectionCode", cause)

internal fun requireAplusProjection(
    condition: Boolean,
    code: String,
) {
    if (!condition) throw AplusProjectionException(code)
}
