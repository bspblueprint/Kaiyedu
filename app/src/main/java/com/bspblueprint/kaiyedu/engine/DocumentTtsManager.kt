package com.bspblueprint.kaiyedu.engine

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** Feature 1: reads documents aloud, in short pieces cut at sentence ends. */
class DocumentTtsManager(context: Context) {

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking

    private val _speechRate = MutableStateFlow(1.0f)
    val speechRate: StateFlow<Float> = _speechRate

    private val _progressPercent = MutableStateFlow(0f)
    val progressPercent: StateFlow<Float> = _progressPercent

    /** Why reading could not start, for the screen to show. */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem

    private val lock = Any()
    private var ready = false
    private var failed = false
    private var waiting: Pair<String, String?>? = null
    private var chunks: List<String> = emptyList()
    private var current = 0
    private var session = 0

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> onEngine(status) }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                synchronized(lock) { if (utteranceId == id()) _progressPercent.value = (current + 1f) / chunks.size }
            }

            override fun onDone(utteranceId: String?) {
                synchronized(lock) {
                    if (utteranceId != id()) return // from a reading that was stopped or restarted
                    if (current + 1 < chunks.size) { current++; speak() } else _isSpeaking.value = false
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                synchronized(lock) {
                    if (utteranceId != id()) return
                    _isSpeaking.value = false
                    _problem.value = "The phone's voice stopped with an error."
                }
            }
        })
    }

    private fun id() = "DOC_${session}_$current"

    private fun onEngine(status: Int) {
        val next = synchronized(lock) {
            if (status == TextToSpeech.SUCCESS) ready = true else failed = true
            waiting.also { waiting = null }
        }
        if (next != null) startReading(next.first, next.second)
    }

    /** [languageTag] is the text's language if known; otherwise it is worked out from the letters. */
    fun startReading(fullText: String, languageTag: String? = null) {
        if (fullText.isBlank()) { _problem.value = "There is no text to read."; return }
        synchronized(lock) {
            if (failed) { _problem.value = "No text-to-speech voice is installed on this phone."; return }
            if (!ready) { waiting = fullText to languageTag; return }
            val locale = (languageTag ?: SpeechText.languageOf(fullText))?.let(Locale::forLanguageTag) ?: Locale.getDefault()
            if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
                _problem.value = "The ${locale.displayLanguage} voice is not installed. Add it in Settings, Text-to-speech."
                return
            }
            tts.setSpeechRate(_speechRate.value)
            session++
            chunks = SpeechText.split(fullText)
            current = 0
            _progressPercent.value = 0f
            _isSpeaking.value = true
            speak()
        }
    }

    fun setRate(newRate: Float) = synchronized(lock) {
        _speechRate.value = newRate
        if (ready) tts.setSpeechRate(newRate)
        if (_isSpeaking.value) { session++; speak() } // repeats the current piece at the new speed
    }

    private fun speak() {
        if (tts.speak(chunks[current], TextToSpeech.QUEUE_FLUSH, null, id()) != TextToSpeech.SUCCESS) {
            _isSpeaking.value = false
            _problem.value = "The phone's voice could not start."
        }
    }

    fun clearProblem() { _problem.value = null }

    fun stop() = synchronized(lock) {
        session++
        waiting = null
        tts.stop()
        _isSpeaking.value = false
        _progressPercent.value = 0f
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
