package com.f7goods.agg

import android.app.Application
import com.huanchengfly.tieba.post.App
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

@HiltAndroidApp
class F7App : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        App.bootstrap(this)
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val text = buildString {
                    appendLine("time=" + System.currentTimeMillis())
                    appendLine("thread=" + thread.name)
                    appendLine(sw.toString())
                }
                File(filesDir, "crash-last.txt").writeText(text)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
