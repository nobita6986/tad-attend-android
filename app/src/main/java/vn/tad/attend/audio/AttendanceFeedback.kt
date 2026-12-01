package vn.tad.attend.audio

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Provides audible confirmation chime + Vietnamese TTS greeting after attendance punches.
 * Gracefully degrades if audio hardware or Vietnamese TTS engine is unavailable.
 */
class AttendanceFeedback(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()

    private var tts: TextToSpeech? = null
    private var toneGenerator: ToneGenerator? = null
    private var ttsReady = false
    private var isShutdown = false
    private var pendingUtterance: String? = null
    private var pendingUtteranceAtMs: Long = 0L

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            val instance = TextToSpeech(appContext) { status ->
                onTtsInitialized(status)
            }
            synchronized(lock) {
                if (isShutdown) {
                    runCatching { instance.shutdown() }
                } else {
                    tts = instance
                }
            }
        }
    }

    private fun onTtsInitialized(status: Int) {
        val utteranceToFlush: String?
        synchronized(lock) {
            val engine = tts
            if (isShutdown || engine == null) {
                runCatching { engine?.shutdown() }
                return
            }
            if (status != TextToSpeech.SUCCESS) {
                ttsReady = false
                return
            }
            val viVnResult = runCatching {
                engine.setLanguage(Locale.forLanguageTag("vi-VN"))
            }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            val langResult = if (viVnResult == TextToSpeech.LANG_MISSING_DATA ||
                viVnResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                runCatching {
                    engine.setLanguage(Locale.forLanguageTag("vi"))
                }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            } else {
                viVnResult
            }
            if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                langResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                ttsReady = false
                pendingUtterance = null
                return
            }
            runCatching { engine.setSpeechRate(1.0f) }
            ttsReady = true
            val ageMs = System.currentTimeMillis() - pendingUtteranceAtMs
            utteranceToFlush = if (ageMs in 0..PENDING_SPEECH_MAX_AGE_MS) {
                pendingUtterance
            } else {
                null
            }
            pendingUtterance = null
        }

        if (!utteranceToFlush.isNullOrBlank()) {
            speakText(utteranceToFlush)
        }
    }

    /**
     * Plays a short confirmation chime and optionally speaks the Vietnamese greeting.
     */
    fun playSuccess(employeeName: String, voiceEnabled: Boolean = true) {
        playChime()
        if (voiceEnabled) {
            speakGreeting(employeeName)
        }
    }

    fun playChime() {
        synchronized(lock) {
            if (isShutdown) return
            val generator = toneGenerator ?: runCatching {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, CHIME_VOLUME)
            }.getOrNull().also { toneGenerator = it }
            if (generator != null) {
                runCatching {
                    generator.startTone(ToneGenerator.TONE_PROP_ACK, CHIME_DURATION_MS)
                }
            }
        }
    }

    fun speakGreeting(employeeName: String) {
        val cleanName = employeeName.trim()
        val text = if (cleanName.isNotEmpty()) {
            "Xin chào anh/chị $cleanName, chấm công thành công"
        } else {
            "Chấm công thành công"
        }
        speakText(text)
    }

    private fun speakText(text: String) {
        synchronized(lock) {
            if (isShutdown) return
            val engine = tts ?: return
            if (!ttsReady) {
                pendingUtterance = text
                pendingUtteranceAtMs = System.currentTimeMillis()
                return
            }
            runCatching {
                engine.speak(
                    text,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "tad_attend_${System.currentTimeMillis()}",
                )
            }
        }
    }

    fun shutdown() {
        synchronized(lock) {
            if (isShutdown) return
            isShutdown = true
            ttsReady = false
            pendingUtterance = null
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            runCatching {
                toneGenerator?.release()
            }
            toneGenerator = null
        }
    }

    companion object {
        private const val CHIME_VOLUME = 85
        private const val CHIME_DURATION_MS = 160
        private const val PENDING_SPEECH_MAX_AGE_MS = 3_000L
    }
}
