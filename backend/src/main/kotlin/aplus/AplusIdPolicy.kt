package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger

internal fun Long.requireFrontendSafeAplusId(label: String): Long =
    takeIf(Long::isJavaScriptSafePositiveInteger)
        ?: throw AplusException("A+ returned an invalid $label")
