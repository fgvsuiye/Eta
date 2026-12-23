package io.github.mangi.eta.agent.voice

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

// 独立朗读（消息工具条）使用的系统 TTS 音色筛选辅助：自 Time-IU SystemSpeechPlayback 提取，
// 不依赖本地语音识别（A 块）组件。

/** Canonicalize ISO3 language/country *before* BCP47 parsing: zho-CHN otherwise parses as chn. */
internal fun systemTtsLocale(tag: String): Locale {
    val parts = tag.trim().replace('_', '-').split('-').toMutableList()
    if (parts.isEmpty()) return Locale.ROOT
    parts[0] = canonicalTtsLanguage(parts[0])
    for (i in 1 until parts.size) {
        if (parts[i].length == 3 && parts[i].all(Char::isLetter)) {
            parts[i] = canonicalTtsCountry(parts[i])
        }
    }
    return Locale.forLanguageTag(parts.joinToString("-"))
}

private fun canonicalTtsLanguage(language: String): String = when (language.lowercase(Locale.ROOT)) {
    "zho", "cmn", "chi" -> "zh"
    "eng" -> "en"
    else -> language.lowercase(Locale.ROOT)
}

private fun canonicalTtsCountry(country: String): String {
    val upper = country.uppercase(Locale.ROOT)
    return if (upper.length == 3) Locale.getISOCountries().firstOrNull {
        runCatching { Locale("", it).isO3Country == upper }.getOrDefault(false)
    } ?: upper else upper
}

/** Only this proven Oplus metadata bug: APK builds voices from zho-CHN / eng-USA.
 * Android interprets those malformed tags as extlangs chn / usa, losing language/region.
 * Never apply these country-as-language aliases to unrelated engines or arbitrary languages.
 */
internal fun normalizedSystemVoiceLocale(locale: Locale, engine: String?): Locale {
    if (engine == "com.oplus.ttsaccessibilityengine" && locale.country.isEmpty() && locale.script.isEmpty()) {
        when (locale.language.lowercase(Locale.ROOT)) {
            "chn" -> return Locale.SIMPLIFIED_CHINESE
            "usa" -> return Locale.US
        }
    }
    return systemTtsLocale(locale.toLanguageTag().let {
        if (locale.country.length == 3) "${locale.language}-${locale.country}" else it
    })
}

internal fun isInstalledOfflineSystemVoice(voice: Voice): Boolean =
    !voice.isNetworkConnectionRequired &&
        TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS !in voice.features.orEmpty() &&
        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()

internal fun chooseOfflineSystemVoice(
    voices: Set<Voice>, locale: Locale, defaultName: String?, engine: String? = null,
): Voice? {
    val target = normalizedSystemVoiceLocale(locale, null)
    return voices.asSequence().filter {
        val candidate = normalizedSystemVoiceLocale(it.locale, engine)
        isInstalledOfflineSystemVoice(it) && target.language.isNotBlank() &&
            candidate.language == target.language &&
            (target.script.isEmpty() || candidate.script.isEmpty() || target.script == candidate.script)
    }.sortedWith(compareByDescending<Voice> { normalizedSystemVoiceLocale(it.locale, engine) == target }
        .thenByDescending { it.name == defaultName }
        .thenBy { it.name }).firstOrNull()
}

internal fun offlineSystemVoiceFailure(voices: Set<Voice>, locale: Locale, engine: String?): String = when {
    voices.isEmpty() -> "引擎未提供音色元数据，无法确认离线；可在系统朗读设置中显式允许使用系统默认（联网由引擎决定）"
    voices.any { normalizedSystemVoiceLocale(it.locale, engine).language == locale.language &&
        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() } ->
        "引擎将该语言音色标记为未安装，不能确认可离线使用；请在系统文字转语音设置中检查语音数据"
    else -> "引擎未提供该语言可确认已安装的离线音色；不会自动下载或切换联网音色，请检查系统文字转语音设置"
}