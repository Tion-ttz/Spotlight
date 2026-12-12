package com.spotlight.app.search

import com.spotlight.app.core.DictionaryMode
import com.spotlight.app.core.Prefs
import com.spotlight.app.core.SearchEngine
import com.spotlight.app.core.TranslationMode

data class SearchOptions(
    val apps: Boolean = true,
    val dictionary: Boolean = true,
    val translation: Boolean = true,
    val calculator: Boolean = true,
    val web: Boolean = true,
    val engine: SearchEngine = SearchEngine.GOOGLE,
    val dictionaryMode: DictionaryMode = DictionaryMode.OFFLINE_FIRST,
    val translationMode: TranslationMode = TranslationMode.OFFLINE_FIRST,
    val pack: String = "",
    val automaticOnline: Boolean = false,
)

/** 自动联网、主动点按和仅离线的边界。来自系统或其它应用的预填内容始终等用户点按。 */
internal data class SearchPolicy(val query: String, val options: SearchOptions, val external: Boolean) {
    val math = Calculator.looksLikeExpression(query)
    val language = !math && Translator.hasLetters(query)
    val localLookup = language && (options.dictionary || options.translation) &&
        query.length <= 120 && query.count { it == ' ' } <= 5
    val canDefine = language && query.length <= 40 && query.count { it == ' ' } <= 2 &&
        options.dictionaryMode != DictionaryMode.OFFLINE_ONLY
    val canTranslate = language && options.translation && options.translationMode != TranslationMode.OFFLINE_ONLY
    val auto = options.automaticOnline && !external && query.length >= 2 && language &&
        query.all { it.isLetter() || it in " '-’。，！？,?!" }

    fun canExplainOnline(word: String) = word.isNotBlank() && word.length <= 40 &&
        word.any(Char::isLetter) && options.dictionaryMode != DictionaryMode.OFFLINE_ONLY
}

internal fun DictionaryLookup.preview(): Translation? {
    val hit = primary ?: return null
    val fromChinese = Translator.containsChinese(query)
    if (!fromChinese && !Translator.containsChinese(hit.meaning)) return null
    return Translation(
        query = query,
        text = if (fromChinese) hit.word else hit.meaning,
        sourceLang = if (fromChinese) "zh-CN" else "en",
        targetLang = if (fromChinese) "en" else "zh-CN",
        provider = "离线词典",
    )
}

/** 截断时避免留下半个代理对，同时保证单行输入。 */
internal fun singleLineQuery(raw: String): String {
    val end = minOf(raw.length, 120)
    val take = if (end > 0 && raw[end - 1].isHighSurrogate()) end - 1 else end
    return raw.take(take).replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
}

internal fun Prefs.searchOptions() = SearchOptions(
    apps = searchAppsEnabled,
    dictionary = dictionaryEnabled,
    translation = translationEnabled,
    calculator = calculatorEnabled,
    web = webSearchEnabled,
    engine = searchEngine,
    dictionaryMode = dictionaryMode,
    translationMode = translationMode,
    pack = dictionaryPackPath,
    automaticOnline = automaticOnline,
)
