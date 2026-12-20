package fyi.moriyuzu.tracker

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Speaks one line at a time, in order. Yuzu's own voice through the yuzu-voice Worker when it's
 * set up and reachable; the phone's voice when it isn't (no signal, no key), so a split is never lost.
 */
class Voice(private val ctx: Context) {
    private val prefs = Prefs(ctx)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs)
        .build()

    init {
        tts = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setLanguage(Locale.UK)
                tts?.setAudioAttributes(attrs)
                ttsReady = true
            }
        }
        scope.launch { for (line in queue) speakNow(line) }
    }

    fun say(text: String) {
        if (prefs.voiceOn && text.isNotBlank()) queue.trySend(text)
    }

    private suspend fun speakNow(text: String) {
        audio.requestAudioFocus(focus)
        try {
            val usedYuzu = prefs.yuzuVoice && prefs.voiceKey.isNotEmpty() && try {
                val f = File(ctx.cacheDir, "line.mp3")
                Api.yuzuSpeech(prefs, text, f)
                play(f)
                true
            } catch (e: Exception) {
                false
            }
            if (!usedYuzu) phone(text)
        } finally {
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private suspend fun play(f: File) = suspendCancellableCoroutine<Unit> { cont ->
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { it.release(); if (cont.isActive) cont.resume(Unit) }
            mp.setOnErrorListener { p, _, _ -> p.release(); if (cont.isActive) cont.resume(Unit); true }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            mp.release()
            if (cont.isActive) cont.resume(Unit)
        }
    }

    private suspend fun phone(text: String) {
        if (!ttsReady) return
        suspendCancellableCoroutine<Unit> { cont ->
            val id = System.nanoTime().toString()
            tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (cont.isActive) cont.resume(Unit) }
                @Deprecated("old API")
                override fun onError(utteranceId: String?) { if (cont.isActive) cont.resume(Unit) }
            })
            tts?.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    fun shutdown() {
        queue.close()
        tts?.shutdown()
    }
}
