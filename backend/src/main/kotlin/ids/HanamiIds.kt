package fi.aalto.cs.hanami.ids

import java.security.SecureRandom

internal object HanamiIds {
    const val LENGTH = 12
    const val PATTERN = "^[0-9A-Za-z]{$LENGTH}$"
    const val CREATE_ATTEMPTS = 5

    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private val valid = Regex(PATTERN)
    private val random = SecureRandom()

    fun generate(): String =
        buildString(LENGTH) {
            repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }

    fun isValid(value: String): Boolean = valid.matches(value)
}
