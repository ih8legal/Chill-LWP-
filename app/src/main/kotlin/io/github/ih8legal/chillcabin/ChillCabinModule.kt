package io.github.ih8legal.chillcabin

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import io.github.ih8legal.chillcabin.hooks.DexApks
import io.github.ih8legal.chillcabin.hooks.EffectsHooks
import io.github.ih8legal.chillcabin.hooks.Once
import io.github.ih8legal.chillcabin.hooks.SavedState
import io.github.ih8legal.chillcabin.hooks.SceneHooks
import io.github.ih8legal.chillcabin.resolve.ResolvedTargets
import io.github.ih8legal.chillcabin.resolve.Resolver
import io.github.ih8legal.chillcabin.resolve.ResolverCache
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlin.concurrent.thread

private const val SAVED_LOADER = "loader"
private const val SAVED_RENDERERS = "renderers"
private const val SAVED_SCENES = "scenes"
private const val SAVED_RETIRED = "retired"
private const val SAVED_HANDLES = "handles"

/**
 * Entry point. Runs inside Chill Live Wallpaper. Hooks are installed from `Application.attach`,
 * right after it returns, when the app's own class loader and context exist.
 *
 * One install path ([install]) serves the first start and a hot reload (libxposed API 102). The
 * DexKit search runs on a background thread so a cache miss never blocks the app's main thread;
 * the hooks cope with arriving late (GL objects are created lazily, the scene id falls back to the
 * app's pref).
 */
class ChillCabinModule : XposedModule() {
    private var processName: String = ""

    /** The app's class loader, kept so a hot reload can install again without a new Application. */
    @Volatile private var appLoader: ClassLoader? = null

    @Volatile private var installInProgress = false

    /** Reload state handed to this instance by an aborted hot reload, passed on to the next one. */
    @Volatile private var carried: Map<*, *>? = null

    /** Old hook handles an aborted hot reload could not remove, retried by the next one. */
    @Volatile private var carriedHandles: List<HookHandle> = emptyList()

    /** Resolve once per process (module load), even if two callers race. */
    private val targetsOnce = Once<ResolvedTargets>()

    /** Resolved targets, for other feature installers (the Effects screen row, Task 9). Null until resolved. */
    val targets: ResolvedTargets? get() = targetsOnce.valueOrNull

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        module = this
        processName = param.processName
        FileLog.header(processName, "module loaded") // TEMPORARY
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != BuildConfig.TARGET_PACKAGE ||
            processName != BuildConfig.TARGET_PACKAGE ||
            !param.isFirstPackage
        ) {
            return
        }
        appLoader = param.classLoader
        try {
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            attach.isAccessible = true
            val bootstrap = Bootstrap(this, param.classLoader)
            hook(attach)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain -> bootstrap.intercept(chain) }
        } catch (t: Throwable) {
            Log.w("bootstrap hook installation failed", t)
        }
    }

    private class Bootstrap(private val module: ChillCabinModule, private val classLoader: ClassLoader) {
        @Volatile private var installed = false

        fun intercept(chain: XposedInterface.Chain): Any? {
            val result = chain.proceed()
            if (installed) return result
            synchronized(this) {
                if (installed) return result
                installed = true
            }
            (chain.thisObject as? Application)?.let { module.install(it, classLoader, null) }
            return result
        }
    }

    /**
     * Before the framework swaps in a newer build. Saves only what the app alone can recreate: its
     * class loader, the live renderer objects and the landscape -> scene id map (app objects and
     * boxed Ints, never module classes), plus a JDK Runnable that stops this generation's pref
     * listener and any old hook handles a previous aborted reload left behind. Nothing is shut down
     * here: the new code runs the Runnable only once it has removed every old hook, so an aborted
     * reload leaves this generation's smoke working. A false return leaves the old code running.
     */
    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val loader = appLoader
        Log.i("onHotReloading called: installInProgress=$installInProgress loader=${loader != null} carried=${carried != null} carriedHandles=${carriedHandles.size}")
        if (installInProgress || loader == null) {
            Log.i("hot reload REFUSED: installInProgress=$installInProgress loaderNull=${loader == null}")
            return false
        }
        val renderers = ArrayList<Any>(SceneHooks.liveRenderers())
        val scenes = HashMap<Any, Int>(SceneHooks.sceneIds())
        // An aborted reload installed nothing here: hand the previous generation's state on.
        carried?.let { c ->
            (c[SAVED_RENDERERS] as? List<*>)?.forEach { if (it != null && it !in renderers) renderers += it }
            (c[SAVED_SCENES] as? Map<*, *>)?.forEach { (k, v) -> if (k != null && v is Int) scenes.putIfAbsent(k, v) }
        }
        // JDK AtomicBooleans only: this generation's flag plus any left by an aborted reload.
        val retired = ArrayList<Any>()
        (carried?.get(SAVED_RETIRED) as? List<*>)?.forEach { if (it is AtomicBoolean) retired += it }
        retired += SceneHooks.retired
        val state = hashMapOf<String, Any?>(
            SAVED_LOADER to loader, SAVED_RENDERERS to renderers, SAVED_SCENES to scenes,
            SAVED_RETIRED to retired, SAVED_HANDLES to ArrayList(carriedHandles),
        )
        val offender = SavedState.findModuleObject(state, ChillCabinModule::class.java.classLoader!!)
        if (offender != null) {
            Log.i("hot reload REFUSED: saved state holds a module object, class=${offender.javaClass.name}")
            return false
        }
        param.setSavedInstanceState(state)
        Log.i(
            "hot reload ACCEPTED: saved loader + ${renderers.size} renderer(s), ${scenes.size} scene(s), " +
                "${retired.size} retired flag(s), ${carriedHandles.size} carried handle(s); no module object in state",
        )
        return true
    }

    /**
     * In the new code: re-assign globals, remove every old hook (abort if any sticks), then retire
     * the old generation and install again. On an abort the old generation keeps running and its
     * state is carried, so a later reload is still accepted and finishes the hand-over.
     */
    override fun onHotReloaded(param: HotReloadedParam) {
        module = this
        processName = param.processName
        FileLog.header(processName, "hot reloaded") // TEMPORARY
        val saved = param.savedInstanceState as? Map<*, *>
        val loader = saved?.get(SAVED_LOADER) as? ClassLoader
        if (loader != null) appLoader = loader
        carried = saved
        Log.i("onHotReloaded: saved state ${if (saved == null) "MISSING" else "keys=${saved.keys}"} loader=${loader != null} appLoaderKept=${appLoader != null}")
        val old = ArrayList<HookHandle>(param.oldHookHandles)
        val fromParam = old.size
        (saved?.get(SAVED_HANDLES) as? List<*>)?.forEach { if (it is HookHandle) old += it }
        Log.i("onHotReloaded: ${old.size} old hook handle(s) to remove ($fromParam from the framework, ${old.size - fromParam} carried)")
        val application = runningApplication()
        Log.i("onHotReloaded: running application=${application?.javaClass?.name}")
        if (loader == null || application == null) {
            carriedHandles = old
            Log.w("hot reload aborted: loader=${loader != null} application=${application != null}; old code keeps running")
            return
        }
        Log.i("hot reload: new code running, removing ${old.size} old hooks")
        val stuck = old.filterIndexed { i, h -> !unhookQuietly(i, h) }
        if (stuck.isNotEmpty()) {
            carriedHandles = stuck
            Log.w("hot reload aborted: ${stuck.size} old hooks could not be removed; old code keeps running")
            return
        }
        val flags = (saved?.get(SAVED_RETIRED) as? List<*>)?.filterIsInstance<AtomicBoolean>().orEmpty()
        flags.forEach { it.set(true) }
        Log.i("hot reload: all ${old.size} old hooks removed; retired ${flags.size} old generation flag(s); starting install")
        carried = null
        carriedHandles = emptyList()
        install(application, loader, saved)
    }

    private fun unhookQuietly(index: Int, handle: HookHandle): Boolean =
        try {
            handle.unhook()
            Log.i("old hook #$index unhook ok")
            true
        } catch (t: Throwable) {
            Log.w("old hook #$index could not be removed", t)
            false
        }

    @SuppressLint("PrivateApi")
    private fun runningApplication(): Application? =
        try {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
        } catch (t: Throwable) {
            Log.w("no running application", t)
            null
        }

    /**
     * The one install path. [saved] is null on a first start and the reload state otherwise.
     * Startup-only work (the attach hook, the "loaded" line) does not run on reload. Each feature
     * group is guarded on its own.
     */
    private fun install(app: Application, cl: ClassLoader, saved: Map<*, *>?) {
        installInProgress = true
        FileLog.attach(app) // TEMPORARY
        val origin = if (saved == null) "boot" else "reload"
        Log.i("install start ($origin)")
        if (saved == null) Log.i("ChillCabin loaded ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        try {
            thread(name = "ChillCabin-install", isDaemon = true) {
                try {
                    val t = targetsOnce.get { resolveTargets(app) }
                    group("smoke") {
                        val handles = SceneHooks.install(this, cl, t, app)
                        Log.i("smoke group: ${handles.size} hook(s) installed ($origin)")
                        if (handles.isNotEmpty() && saved != null) {
                            SceneHooks.restore(saved[SAVED_RENDERERS] as? List<*>, saved[SAVED_SCENES] as? Map<*, *>)
                        }
                    }
                    group("effects") { Log.i("effects group: ${EffectsHooks.install(this, cl, t, app).size} hook(s) installed ($origin)") }
                    Log.i("install done ($origin)")
                } catch (e: Throwable) {
                    Log.w("install failed ($origin)", e)
                } finally {
                    installInProgress = false
                }
            }
        } catch (e: Throwable) {
            installInProgress = false
            Log.w("install thread could not start", e)
        }
    }

    private inline fun group(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            Log.w("feature '$name' not installed", e)
        }
    }

    private fun resolveTargets(app: Application): ResolvedTargets {
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        // Device-protected storage, so a start before first unlock can still read the cache.
        val cache = ResolverCache(File(app.applicationInfo.deviceProtectedDataDir))
        val key = cache.key(info.longVersionCode, info.lastUpdateTime, BuildConfig.VERSION_CODE, BuildConfig.BUILD_ID)
        Log.i("resolver cache key=$key")
        cache.load(key)?.let {
            Log.i("resolver cache HIT: targets from cache for ${info.versionName} (${info.longVersionCode})")
            return it
        }
        Log.i("resolver cache MISS: running DexKit")
        val ai = app.applicationInfo
        val paths = DexApks.select(listOf(ai.sourceDir) + (ai.splitSourceDirs?.toList() ?: emptyList()), ::hasDex)
        val started = System.currentTimeMillis()
        val t = Resolver.resolve(paths, app.resources, app.packageName)
        cache.save(key, t)
        Log.i(
            "targets resolved by DexKit in ${System.currentTimeMillis() - started} ms for ${info.versionName} " +
                "(${info.longVersionCode}) apks=${paths.size} cached=${t.cacheable} missing=${t.missingRequired()}",
        )
        if (t.errors.isNotEmpty()) Log.w("resolver errors: ${t.errors.joinToString("; ")}")
        if (t.optionalErrors.isNotEmpty()) Log.w("resolver Effects errors (not blocking the cache): ${t.optionalErrors.joinToString("; ")}")
        return t
    }

    private fun hasDex(path: String): Boolean =
        ZipFile(path).use { z -> z.entries().asSequence().any { DEX.matches(it.name) } }

    private companion object {
        val DEX = Regex("classes\\d*\\.dex")
    }
}
