package com.nuvio.app.core.ui

internal data class DuplicateSafeLazyEntry<T>(
    val value: T,
    val lazyKey: Any,
)

internal fun <T> List<T>.withDuplicateSafeLazyKeys(key: (T) -> Any): List<DuplicateSafeLazyEntry<T>> {
    val baseKeys = map(key)
    val keyCounts = baseKeys.groupingBy { it }.eachCount()
    val occurrences = mutableMapOf<Any, Int>()

    return mapIndexed { index, entry ->
        val baseKey = baseKeys[index]
        val lazyKey = if (keyCounts[baseKey] == 1) {
            baseKey
        } else {
            val occurrence = occurrences.getOrElse(baseKey) { 0 }
            occurrences[baseKey] = occurrence + 1
            "$baseKey#$occurrence"
        }
        DuplicateSafeLazyEntry(value = entry, lazyKey = lazyKey)
    }
}
