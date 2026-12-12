package com.spotlight.app.search

enum class RemoteState { DISABLED, AVAILABLE, LOADING, SUCCESS, FAILED }

data class SpotlightResults(
    val query: String = "",
    val apps: List<AppResult> = emptyList(),
    val dictionary: DictionaryLookup? = null,
    val translation: Translation? = null,
    val calculation: String? = null,
    val localLoading: Boolean = false,
    val dictionaryState: RemoteState = RemoteState.DISABLED,
    val translationState: RemoteState = RemoteState.DISABLED,
    val explanation: WordExplanation? = null,
    val dictionaryFallback: Boolean = false,
) {
    val dictionaryLoading: Boolean get() = dictionaryState == RemoteState.LOADING
    val translationLoading: Boolean get() = translationState == RemoteState.LOADING
    val hasAnything: Boolean
        get() = apps.isNotEmpty() || dictionary?.isEmpty == false ||
            translation != null || calculation != null || explanation != null
}

data class WordExplanation(
    val word: String,
    val phonetic: String? = null,
    val provider: String = "",
    val senses: List<OnlineSense> = emptyList(),
    val example: String? = null,
    val loading: Boolean = false,
    val onlineState: RemoteState = RemoteState.DISABLED,
) {
    val isEmpty: Boolean get() = senses.isEmpty()
}
