package com.spotlight.app.search

import org.json.JSONArray
import org.json.JSONObject

data class OnlineDefinition(val definition: String, val example: String?)

data class OnlineSense(val partOfSpeech: String, val definitions: List<OnlineDefinition>)

data class OnlineWord(
    val word: String,
    val phonetic: String?,
    val senses: List<OnlineSense>,
    /** 释义来源，界面据此显示徽章，例如「有道词典」。 */
    val provider: String = "在线词典",
)

/** 有道词典 jsonapi：免费、无需 key，返回英汉双解释义。 */
object YoudaoDictionary {

    private val posPattern = Regex("^([a-zA-Z]{1,8}\\.)\\s*(.+)$")

    suspend fun lookup(query: String): OnlineWord? {
        val url = "https://dict.youdao.com/jsonapi?q=${Http.encode(query)}"
        val body = Http.getText(url, timeoutMs = 4000) ?: return null
        return parse(body, query)
    }

    /** 解析 jsonapi 返回体，方便单元测试。 */
    internal fun parse(body: String, query: String): OnlineWord? {
        return try {
            val root = JSONObject(body)
            parseEc(root, query) ?: parseFanyi(root, query)
        } catch (_: Exception) {
            null
        }
    }

    /** 词条：ec.word[0] 里有音标和按词性分组的释义。 */
    private fun parseEc(root: JSONObject, query: String): OnlineWord? {
        val words = root.optJSONObject("ec")?.optJSONArray("word") ?: return null
        if (words.length() == 0) return null
        val entry = words.optJSONObject(0) ?: return null
        val phonetic = entry.optString("usphone").takeIf { it.isNotBlank() }
            ?: entry.optString("ukphone").takeIf { it.isNotBlank() }
        val trs = entry.optJSONArray("trs") ?: return null

        val senses = mutableListOf<OnlineSense>()
        for (i in 0 until minOf(8, trs.length())) {
            val tr = trs.optJSONObject(i)?.optJSONArray("tr") ?: continue
            val definitions = mutableListOf<OnlineDefinition>()
            var partOfSpeech = ""
            for (j in 0 until minOf(4, tr.length())) {
                val items = tr.optJSONObject(j)
                    ?.optJSONObject("l")
                    ?.optJSONArray("i") ?: continue
                for (k in 0 until minOf(4, items.length())) {
                    var text = (items.opt(k) as? String)?.trim()?.take(1024) ?: continue
                    if (text.isEmpty()) continue
                    val match = posPattern.find(text)
                    if (match != null) {
                        partOfSpeech = match.groupValues[1]
                        text = match.groupValues[2]
                    }
                    definitions += OnlineDefinition(text, null)
                }
            }
            if (definitions.isNotEmpty()) senses += OnlineSense(partOfSpeech, definitions)
        }
        if (senses.isEmpty()) return null
        return OnlineWord(word = query, phonetic = phonetic, senses = senses, provider = "有道词典")
    }

    /** 短语/句子：jsonapi 的 fanyi.tran 给出整句译文。 */
    private fun parseFanyi(root: JSONObject, query: String): OnlineWord? {
        val tran = (root.optJSONObject("fanyi")?.opt("tran") as? String)?.take(1024)?.takeIf { it.isNotBlank() } ?: return null
        return OnlineWord(
            word = query,
            phonetic = null,
            senses = listOf(OnlineSense("", listOf(OnlineDefinition(tran, null)))),
            provider = "有道翻译",
        )
    }
}

/** dictionaryapi.dev：免费英文释义 API，作为有道不可用时的兜底。 */
object DictionaryApi {

    suspend fun lookup(word: String): OnlineWord? {
        val url = "https://api.dictionaryapi.dev/api/v2/entries/en/${Http.encode(word)}"
        val body = Http.getText(url) ?: return null
        return try {
            val array = JSONArray(body)
            if (array.length() == 0) return null
            val first = array.getJSONObject(0)
            val phonetic = first.optString("phonetic").takeIf { it.isNotBlank() }
                ?: first.optJSONArray("phonetics")?.let { phonetics ->
                    (0 until phonetics.length())
                        .map { phonetics.optJSONObject(it)?.optString("text") ?: "" }
                        .firstOrNull { it.isNotBlank() }
                }
            val senses = mutableListOf<OnlineSense>()
            val meanings = first.optJSONArray("meanings")
            if (meanings != null) {
                for (i in 0 until meanings.length()) {
                    val meaning = meanings.optJSONObject(i) ?: continue
                    val partOfSpeech = meaning.optString("partOfSpeech")
                    val defs = mutableListOf<OnlineDefinition>()
                    val definitions = meaning.optJSONArray("definitions") ?: continue
                    for (j in 0 until definitions.length()) {
                        val def = definitions.optJSONObject(j) ?: continue
                        val text = def.optString("definition").takeIf { it.isNotBlank() } ?: continue
                        defs += OnlineDefinition(text, def.optString("example").takeIf { it.isNotBlank() })
                        if (defs.size >= 3) break
                    }
                    if (defs.isNotEmpty()) senses += OnlineSense(partOfSpeech, defs)
                    if (senses.size >= 3) break
                }
            }
            if (senses.isEmpty()) null
            else OnlineWord(
                word = first.optString("word", word),
                phonetic = phonetic,
                senses = senses,
                provider = "Dictionary API",
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** 把离线词条转成「词语解释」：中文多义按「；」拆开，读起来更像完整解释。 */
internal fun OfflineWord.toExplanation(): WordExplanation {
    val parts = meaning
        .split('；', ';')
        .map { it.trim().trimEnd('。', '.') }
        .filter { it.isNotEmpty() }
    val definitions = parts.map { OnlineDefinition(it, null) }
    return WordExplanation(
        word = word,
        phonetic = phonetic.takeIf { it.isNotBlank() },
        provider = "离线词典",
        senses = if (definitions.isEmpty()) {
            emptyList()
        } else {
            listOf(OnlineSense(partOfSpeech, definitions))
        },
        example = example.takeIf { it.isNotBlank() },
    )
}

/** 把在线词条转成「词语解释」。 */
internal fun OnlineWord.toExplanation(fallbackWord: String): WordExplanation = WordExplanation(
    word = word.ifBlank { fallbackWord },
    phonetic = phonetic,
    provider = provider,
    senses = senses,
)

/**
 * 在线释义回来后替换本地那份；在线没结果就保留本地内容，只把 loading 关掉。
 */
internal fun mergeExplanation(
    local: WordExplanation,
    online: OnlineWord?,
): WordExplanation {
    if (online == null || online.senses.isEmpty()) return local.copy(loading = false)
    val remote = online.toExplanation(local.word)
    return remote.copy(
        // 在线没给音标时沿用本地的
        phonetic = remote.phonetic ?: local.phonetic,
        example = remote.example ?: local.example,
        loading = false,
    )
}


data class DictionaryLookup(
    val query: String,
    val offline: List<OfflineWord>,
    val online: OnlineWord?,
    val primary: OfflineWord?,
) {
    val isEmpty: Boolean get() = offline.isEmpty() && online == null
}
