// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import app.hamrah.prayer.container
import app.hamrah.prayer.widget.HamrahWidget
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.system.exitProcess
import kotlinx.coroutines.launch

/**
 * App language, independent of the phone's. Kept in SharedPreferences because it is needed
 * synchronously, before anything else of the app exists.
 */
enum class Language(val tag: String?) {
    PHONE(null), ENGLISH("en"), URDU("ur"), ROMAN("ur-Latn"), ARABIC("ar");

    companion object {
        private const val KEY = "language"
        private fun prefs(context: Context) = context.getSharedPreferences("language", Context.MODE_PRIVATE)

        fun current(context: Context): Language {
            val name = prefs(context).getString(KEY, null)
            return entries.firstOrNull { it.name == name } ?: PHONE
        }

        /**
         * The locale of a language, always with the figures 0 to 9. Many numbers of the app are written
         * without a locale, and two kinds of figures on one page would be hard to read.
         */
        private fun localeOf(language: Language, phone: Locale): Locale {
            val locale = language.tag?.let(Locale::forLanguageTag) ?: phone
            if (DecimalFormatSymbols.getInstance(locale).zeroDigit == '0') return locale
            return Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "latn").build()
        }

        fun wrap(base: Context): Context {
            val phone = base.resources.configuration.locales[0]
            val locale = localeOf(current(base), phone)
            Locale.setDefault(Locale.Category.FORMAT, locale)
            if (locale == phone) return base
            val configuration = Configuration(base.resources.configuration)
            configuration.setLocale(locale)
            return base.createConfigurationContext(configuration)
        }

        /** The same page appears again in the new language; widget and notifications follow. */
        fun change(activity: Activity, language: Language) {
            if (language == current(activity)) return
            prefs(activity).edit().putString(KEY, language.name).commit()
            val app = activity.applicationContext
            val configuration = Configuration(app.resources.configuration)
            val locale = localeOf(language, Resources.getSystem().configuration.locales[0])
            Locale.setDefault(Locale.Category.FORMAT, locale)
            configuration.setLocale(locale)
            @Suppress("DEPRECATION") // The only way to reach the application's own texts without a restart.
            app.resources.updateConfiguration(configuration, app.resources.displayMetrics)
            app.container.scope.launch { HamrahWidget.refresh(app) }
            activity.recreate()
        }
    }
}

/** Starts the app anew, for changes that reach down to the database. */
fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    exitProcess(0)
}
