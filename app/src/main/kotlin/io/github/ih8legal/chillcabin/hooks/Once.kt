package io.github.ih8legal.chillcabin.hooks

/**
 * Computes a value at most once per process (per module load), behind a lock, so the wallpaper
 * engine and the in-app preview cannot run two DexKit searches at once. A failed compute is not
 * remembered; the next caller tries again.
 */
class Once<T : Any> {
    @Volatile private var value: T? = null
    private val lock = Any()

    val valueOrNull: T? get() = value

    fun get(compute: () -> T): T {
        value?.let { return it }
        synchronized(lock) {
            value?.let { return it }
            return compute().also { value = it }
        }
    }
}

/**
 * Re-reads a value only every [intervalMs] (by [clockMs]); a failing read keeps the last value.
 * Used for battery level and power-save mode, which are binder calls and must not run every frame.
 */
class Throttled<T>(private val intervalMs: Long, private val clockMs: () -> Long, private val read: () -> T) {
    private var has = false
    private var at = 0L
    private var cached: T? = null

    /** Synchronized: one instance is shared by every GL thread (wallpaper engine and previews). */
    @Synchronized
    @Suppress("UNCHECKED_CAST")
    fun value(): T {
        val now = clockMs()
        if (!has || now - at >= intervalMs) {
            try {
                cached = read()
                has = true
            } catch (e: Exception) {
                if (!has) throw e
            }
            at = now
        }
        return cached as T
    }
}

/**
 * Which APKs to give DexKit: the base always, plus each split that holds dex. Resource-only config
 * splits are dropped, so their open failures cannot block the cache. A split that cannot be
 * inspected is kept (the resolver then records why).
 */
object DexApks {
    fun select(paths: List<String>, hasDex: (String) -> Boolean): List<String> {
        val distinct = paths.distinct()
        return distinct.filterIndexed { i, p ->
            i == 0 || try { hasDex(p) } catch (_: Exception) { true }
        }
    }
}
