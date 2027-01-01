package dev.ferro.commander

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

private const val SETTINGS_PREFS_NAME = "settings"
private const val KEY_LANGUAGE = "language"

enum class AppLanguage(val id: String, val tag: String?) {
    System("system", null),
    English("en", "en"),
    TraditionalChinese("zh-Hant", "zh-Hant"),
    SimplifiedChinese("zh-Hans", "zh-Hans");

    companion object {
        fun fromId(id: String?): AppLanguage = entries.firstOrNull { it.id == id } ?: System

        fun fromTag(tag: String?): AppLanguage {
            if (tag.isNullOrBlank()) return System
            val locale = Locale.forLanguageTag(tag)
            return when (locale.language.lowercase(Locale.ROOT)) {
                "en" -> English
                "zh" -> when {
                    locale.script.equals("Hans", ignoreCase = true) -> SimplifiedChinese
                    locale.script.equals("Hant", ignoreCase = true) -> TraditionalChinese
                    locale.country.uppercase(Locale.ROOT) in setOf("CN", "SG") -> SimplifiedChinese
                    else -> TraditionalChinese
                }
                else -> System
            }
        }
    }
}

object AppLocaleManager {
    fun current(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (locales.isEmpty) return AppLanguage.System
            return AppLanguage.fromTag(locales[0].toLanguageTag())
        }
        val stored = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, null)
        return AppLanguage.fromId(stored)
    }

    fun apply(activity: Activity, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = activity.getSystemService(LocaleManager::class.java)
            val next = if (language.tag == null) LocaleList.getEmptyLocaleList()
            else LocaleList.forLanguageTags(language.tag)
            if (manager.applicationLocales != next) {
                manager.applicationLocales = next
            }
            return
        }
        val previous = current(activity)
        activity.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) { putString(KEY_LANGUAGE, language.id) }
        syncDefaultLocale(language)
        if (previous != language) {
            activity.recreate()
        }
    }

    fun wrapContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val language = current(base)
        syncDefaultLocale(language)
        val tag = language.tag ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(tag))
        return base.createConfigurationContext(config)
    }

    private fun syncDefaultLocale(language: AppLanguage) {
        val target = language.tag?.let(Locale::forLanguageTag)
            ?: Resources.getSystem().configuration.locales.takeIf { !it.isEmpty }?.get(0)
            ?: return
        Locale.setDefault(target)
    }
}

fun Context.localizedContext(): Context = AppLocaleManager.wrapContext(this)

fun Context.activeLocale(): Locale =
    resources.configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
