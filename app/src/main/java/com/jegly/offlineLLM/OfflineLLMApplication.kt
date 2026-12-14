package com.jegly.offlineLLM

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class OfflineLLMApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Keep the platform's existing fatal-exception handling. Persist a bounded,
        // local-only report first so a crash can be diagnosed after the next launch.
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { com.jegly.offlineLLM.utils.CrashReportStore.record(this, thread, throwable) }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
