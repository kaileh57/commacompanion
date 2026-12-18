package app.comma.navigation

import android.content.Context
import android.media.*
import android.speech.tts.*
import app.comma.core.*
import java.util.Locale

/** A single navigation voice shared between the phone and Android Auto. */
class VoiceGuidance(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener {
            if (it == AudioManager.AUDIOFOCUS_LOSS) stop()
        }.build()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var previous: String? = null
    private var count = 0

    fun update(trip: Trip, g: Guidance, enabled: Boolean) {
        // The car chimes and speaks its own prompts; the phone speaking too would say each one twice.
        if (!enabled || trip.carRoute != null) { stop(); previous = null; return }
        val id = "${trip.started}:${g.step}:${g.arrived}"
        if (id == previous) return
        previous = id
        if (tts == null) {
            tts = TextToSpeech(context) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.US
                    tts?.setAudioAttributes(attributes)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) = Unit
                        override fun onDone(id: String?) { audio.abandonAudioFocusRequest(focus) }
                        @Deprecated("TTS legacy callback")
                        override fun onError(id: String?) { onDone(id) }
                    })
                    pending?.let(::speak)
                }
            }
        }
        pending = g.voice
        if (ready) speak(g.voice)
    }

    private fun speak(text: String) {
        pending = null
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        if (tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, (++count).toString()) != TextToSpeech.SUCCESS) {
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private fun stop() {
        pending = null
        tts?.stop()
        audio.abandonAudioFocusRequest(focus)
    }
    fun close() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
        previous = null
    }
}
