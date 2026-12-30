package com.nearmount.language

import android.content.Context
import com.nearmount.language.en.EnStrings
import com.nearmount.language.tr.TrStrings

enum class AppLang(val code: String) {
    EN("en"),
    TR("tr");

    companion object {
        fun from(code: String?): AppLang = if (code == "tr") TR else EN
    }
}

/** Interface language manager; English is the default, Turkish is optional. */
object AppLanguage {
    private const val PREFS = "nearmount_prefs"
    private const val KEY = "language"

    @Volatile
    var current: AppLang = AppLang.EN
        private set

    fun init(context: Context) {
        current = AppLang.from(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "en"))
    }

    fun set(context: Context, lang: AppLang) {
        current = lang
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, lang.code).apply()
    }

    /**
     * Translate a canonical Turkish literal or `{0}`-style template.
     * Templates are translated before their placeholders are substituted, so dynamic
     * values (device names, counts, errors) never break localization.
     */
    fun tr(source: String, vararg args: Any?): String {
        val template = if (current == AppLang.TR) {
            source
        } else {
            val key = Catalog.TR_TO_KEY[source]
            if (key != null) EnStrings.EXACT[key] ?: source else source
        }
        if (args.isEmpty()) return template
        var result = template
        for ((index, value) in args.withIndex()) {
            result = result.replace("{$index}", value.toString())
        }
        return result
    }
}
