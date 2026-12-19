package io.github.ih8legal.chillcabin

import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * Entry point. Runs inside Chill Live Wallpaper. Hooks are installed from `Application.attach`,
 * right after it returns, when the app's own class loader and context exist.
 */
class ChillCabinModule : XposedModule() {
    private var processName: String = ""

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        module = this
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != BuildConfig.TARGET_PACKAGE ||
            processName != BuildConfig.TARGET_PACKAGE ||
            !param.isFirstPackage
        ) {
            return
        }
        try {
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            attach.isAccessible = true
            val classLoader = param.classLoader
            var installed = false
            hook(attach)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val app = chain.thisObject as? Application
                    if (app != null && !installed) {
                        installed = true
                        install(app, classLoader)
                    }
                    result
                }
        } catch (t: Throwable) {
            Log.w("bootstrap hook installation failed", t)
        }
    }

    private fun install(app: Application, cl: ClassLoader) {
        Log.i("ChillCabin loaded ${BuildConfig.VERSION_NAME}")
    }
}
