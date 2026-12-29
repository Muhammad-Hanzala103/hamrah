// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.SystemClock
import app.hamrah.prayer.BuildConfig
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Notes what went wrong, so that a phone out of reach can still tell. A report names kinds of errors
 * and places in the code. It never holds a message, a name, a value or anything a person entered,
 * and it leaves the phone only when its owner shares it.
 */
object CrashLog {
    private const val KEPT = 6
    private const val FRAMES = 14

    /** Two starts in a row that end this early mean that the app cannot open. */
    private const val EARLY_MILLIS = 15_000L
    private const val TROUBLED = 2

    private fun folder(context: Context) = File(context.filesDir, "reports").apply { mkdirs() }
    private fun marks(context: Context) = context.getSharedPreferences("start_guard", Context.MODE_PRIVATE)

    /** Has to run before anything else of the app. */
    fun install(context: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val age = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
                val marks = marks(context)
                if (age < EARLY_MILLIS) marks.edit().putInt("early", marks.getInt("early", 0) + 1).commit()
                marks.edit().putBoolean("unseen", true).commit()
                write(context, "stopped after ${age / 1000} s", error)
            } catch (_: Exception) {
                // Nothing here may hide the first problem.
            }
            before?.uncaughtException(thread, error)
        }
    }

    /** A problem the app got over by itself. */
    fun note(context: Context, where: String, error: Throwable) = write(context, "went on after: $where", error)

    fun isTroubled(context: Context) = marks(context).getInt("early", 0) >= TROUBLED

    /** The app is open and stayed open, or its owner wants to try again. */
    fun startedWell(context: Context) = marks(context).edit().remove("early").apply()

    /** True once after the app stopped by itself. */
    fun hasUnseen(context: Context) = marks(context).getBoolean("unseen", false)
    fun seen(context: Context) = marks(context).edit().remove("unseen").apply()

    fun forget(context: Context) {
        folder(context).listFiles()?.forEach(File::delete)
        seen(context)
    }

    private fun write(context: Context, what: String, error: Throwable) {
        try {
            val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
            File(folder(context), "$now".replace(":", "-") + ".txt").writeText("$now $what\n" + describe(error))
            files(context).drop(KEPT).forEach(File::delete)
        } catch (_: IOException) {
            // A full phone keeps no report.
        }
    }

    private fun files(context: Context) = folder(context).listFiles().orEmpty().sortedByDescending { it.name }

    /** Classes and lines only: messages can hold a file name, an address or something that was typed. */
    fun describe(error: Throwable): String = buildString {
        var cause: Throwable? = error
        val seen = mutableSetOf<Throwable>()
        while (cause != null && seen.add(cause)) {
            appendLine((if (seen.size > 1) "caused by " else "") + cause.javaClass.name)
            cause.stackTrace.take(FRAMES).forEach { appendLine("  ${it.className}.${it.methodName}:${it.lineNumber}") }
            cause = cause.cause
        }
    }

    /** Everything a person needs to pass on to have the app repaired. */
    fun report(context: Context): String = buildString {
        appendLine("Hamrah ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("Free storage: ${context.filesDir.usableSpace / 1_000_000} MB")
        exits(context).forEach(::appendLine)
        files(context).forEach { file ->
            appendLine()
            append(file.readText())
        }
    }

    /** How Android remembers the last times the app ended, also when it never got to write a report. */
    private fun exits(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return try {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 5).map { exit ->
                val reason = when (exit.reason) {
                    ApplicationExitInfo.REASON_ANR -> "did not answer"
                    ApplicationExitInfo.REASON_CRASH -> "error"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "error in native code"
                    ApplicationExitInfo.REASON_LOW_MEMORY -> "too little memory"
                    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "could not start"
                    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "a service it needs ended"
                    ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "closed by the user or an update"
                    else -> "reason ${exit.reason}"
                }
                "Ended ${Instant.ofEpochMilli(exit.timestamp).truncatedTo(ChronoUnit.SECONDS)}: $reason, ${exit.pss / 1024} MB"
            }
        } catch (_: RuntimeException) {
            emptyList()
        }
    }
}