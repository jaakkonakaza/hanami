package fi.aalto.cs.hanami.concurrency

internal fun <K, V> MutableMap<K, V>.pruneExpiredToSize(
    maxEntries: Int,
    expired: (V) -> Boolean,
) {
    if (size <= maxEntries) return
    entries.removeIf { expired(it.value) }
    val iterator = keys.iterator()
    while (size > maxEntries && iterator.hasNext()) {
        iterator.next()
        iterator.remove()
    }
}
