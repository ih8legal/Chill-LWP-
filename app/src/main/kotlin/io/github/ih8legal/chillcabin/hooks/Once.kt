package io.github.ih8legal.chillcabin.hooks

/** STUB (Task 8 RED). */
class Once<T : Any> {
    fun get(compute: () -> T): T = compute()
    val valueOrNull: T? get() = null
}

/** STUB (Task 8 RED). */
class Throttled<T>(private val intervalMs: Long, private val clockMs: () -> Long, private val read: () -> T) {
    fun value(): T = read()
}

/** STUB (Task 8 RED). */
object DexApks {
    fun select(paths: List<String>, hasDex: (String) -> Boolean): List<String> = emptyList()
}
