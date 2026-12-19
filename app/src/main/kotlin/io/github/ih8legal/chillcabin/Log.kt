package io.github.ih8legal.chillcabin

import android.util.Log as AndroidLog

internal var module: ChillCabinModule? = null

object Log {
    const val TAG = "ChillCabin"

    // Every line also goes to logcat, so `logcat -s ChillCabin` works without opening LSPosed's log.
    fun i(msg: String) {
        AndroidLog.i(TAG, msg)
        module?.log(AndroidLog.INFO, TAG, msg)
    }

    fun d(msg: String) {
        AndroidLog.d(TAG, msg)
        module?.log(AndroidLog.DEBUG, TAG, msg)
    }

    fun w(msg: String, t: Throwable? = null) {
        if (t != null) {
            AndroidLog.w(TAG, msg, t)
            module?.log(AndroidLog.WARN, TAG, msg, t)
        } else {
            AndroidLog.w(TAG, msg)
            module?.log(AndroidLog.WARN, TAG, msg)
        }
    }
}
