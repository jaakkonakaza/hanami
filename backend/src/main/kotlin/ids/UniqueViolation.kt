package fi.aalto.cs.hanami.ids

import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import java.sql.SQLException
import java.sql.SQLIntegrityConstraintViolationException

/** Drivers signal a duplicate key either by SQLSTATE or by exception type, so both paths count. */
internal fun ExposedSQLException.isUniqueViolation(): Boolean =
    generateSequence<Throwable>(this) { it.cause }.any {
        it is SQLIntegrityConstraintViolationException || (it as? SQLException)?.sqlState == "23505"
    }
