package io.github.ih8legal.chillcabin.resolve

import org.json.JSONObject
import java.io.File

/**
 * Resolved targets remembered per app build. [dir] is device-protected storage so a start before
 * first unlock can still read it. A result is saved only when there were no resolver errors,
 * real Resources were used and the smoke targets are complete ([ResolvedTargets.cacheable]); a missing optional target still caches, a result
 * with nothing usable is searched again next start. JSON is org.json (real implementation on the
 * unit-test classpath via testImplementation).
 */
class ResolverCache(private val dir: File) {
    /** [buildId] is unique per module build (git SHA in CI), so a rebuilt module never reads an older build's result. */
    fun key(appVersionCode: Long, lastUpdate: Long, moduleVersionCode: Int, buildId: String): String =
        "$appVersionCode:$lastUpdate:$moduleVersionCode:$buildId"

    fun load(key: String): ResolvedTargets? {
        val f = file()
        if (!f.isFile) return null
        return try {
            val root = JSONObject(f.readText())
            if (root.getString("key") != key) null else ResolvedTargets.fromJson(root.getJSONObject("targets"))
        } catch (_: Exception) {
            null
        }
    }

    fun save(key: String, t: ResolvedTargets) {
        if (!t.cacheable) return
        try {
            dir.mkdirs()
            val f = file()
            val tmp = File(dir, f.name + ".tmp")
            tmp.writeText(JSONObject().put("key", key).put("targets", t.toJson()).toString())
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (_: Exception) {
            // A cache that cannot be written only costs a re-search next start.
        }
    }

    private fun file() = File(dir, "chillcabin-targets.json")
}
