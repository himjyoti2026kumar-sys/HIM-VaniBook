package com.himproduction.vanibook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class AudiobookService : Service(), TextToSpeech.OnInitListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionCounter = AtomicLong(0L)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingStartAfterInit = false

    private var bookId: Long = -1L
    private var bookTitle: String = ""
    private var totalParagraphs: Int = 0
    private var currentParagraphIdx: Int = 0

    private var currentChunks: List<String> = emptyList()
    private var currentChunkIdx: Int = 0
    private var isPlaying = false
    private var isForeground = false

    private var speakJob: Job? = null
    private var sleepJob: Job? = null

    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying) {
                pausePlayback()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (isPlaying) pausePlayback()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        PlaybackController.isServiceAlive = true
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        ensureNotificationChannel()
        initTtsEngine()
        registerNoisyReceiver()
    }

    private fun initTtsEngine() {
        ttsReady = false
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        val enginePkg = PrefsStore.getTtsEngine(applicationContext)
        tts = if (enginePkg.isNullOrBlank()) {
            TextToSpeech(applicationContext, this)
        } else {
            TextToSpeech(applicationContext, this, enginePkg)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    val expected = "vb_${sessionCounter.get()}"
                    if (utteranceId == expected) {
                        scope.launch { onChunkFinished() }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    val expected = "vb_${sessionCounter.get()}"
                    if (utteranceId == expected) {
                        scope.launch { onChunkFinished() }
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    val expected = "vb_${sessionCounter.get()}"
                    if (utteranceId == expected) {
                        scope.launch { onChunkFinished() }
                    }
                }
            })
            refreshAvailableVoices()
            if (pendingStartAfterInit && bookId > 0L) {
                pendingStartAfterInit = false
                startSpeakingParagraph(currentParagraphIdx)
            }
        } else {
            ttsReady = false
            PlaybackController.update {
                it.copy(isPlaying = false, statusText = "Android TTS engine unavailable")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        when (action) {
            ACTION_PLAY_BOOK -> {
                val id = intent.getLongExtra(EXTRA_BOOK_ID, -1L)
                val startPara = intent.getIntExtra(EXTRA_PARAGRAPH_IDX, -1)
                if (id > 0L) {
                    loadAndPlay(id, startPara)
                }
            }
            ACTION_TOGGLE_PLAY -> {
                if (isPlaying) pausePlayback() else resumePlayback()
            }
            ACTION_PAUSE -> pausePlayback()
            ACTION_NEXT_PARA -> jumpParagraph(currentParagraphIdx + 1)
            ACTION_PREV_PARA -> jumpParagraph((currentParagraphIdx - 1).coerceAtLeast(0))
            ACTION_REFRESH_SETTINGS -> {
                val rate = PrefsStore.getSpeechRate(this)
                val mode = PrefsStore.getReadingMode(this)
                PlaybackController.update { it.copy(speechRate = rate, readingMode = mode) }
                if (isPlaying) {
                    restartActiveParagraphOrChunk(intent.getBooleanExtra(EXTRA_RETRANSLATE, false))
                }
            }
            ACTION_RELOAD_ENGINE -> {
                val wasPlaying = isPlaying
                sessionCounter.incrementAndGet()
                pendingStartAfterInit = wasPlaying
                initTtsEngine()
            }
            ACTION_SET_SLEEP -> {
                val minutes = intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0)
                setSleepTimer(minutes)
            }
            ACTION_STOP -> stopCompletely()
        }
        return START_NOT_STICKY
    }

    private fun loadAndPlay(targetBookId: Long, requestedPara: Int) {
        scope.launch {
            val book = withContext(Dispatchers.IO) { BookDatabase.get(applicationContext).getBook(targetBookId) }
            if (book == null || book.totalParagraphs <= 0) return@launch

            bookId = book.id
            bookTitle = book.title
            totalParagraphs = book.totalParagraphs
            currentParagraphIdx = if (requestedPara >= 0) {
                requestedPara.coerceIn(0, totalParagraphs - 1)
            } else {
                book.currentParagraph.coerceIn(0, totalParagraphs - 1)
            }
            currentChunks = emptyList()
            currentChunkIdx = 0

            val rate = PrefsStore.getSpeechRate(applicationContext)
            val mode = PrefsStore.getReadingMode(applicationContext)
            PlaybackController.update {
                it.copy(
                    bookId = bookId,
                    bookTitle = bookTitle,
                    totalParagraphs = totalParagraphs,
                    currentParagraph = currentParagraphIdx,
                    isPlaying = true,
                    speechRate = rate,
                    readingMode = mode,
                    statusText = "Starting narration…"
                )
            }
            if (!ttsReady) {
                pendingStartAfterInit = true
                promoteForeground()
            } else {
                startSpeakingParagraph(currentParagraphIdx)
            }
        }
    }

    private fun resumePlayback() {
        if (bookId <= 0L) return
        if (!ttsReady) {
            pendingStartAfterInit = true
            return
        }
        if (currentChunks.isNotEmpty() && currentChunkIdx in currentChunks.indices) {
            isPlaying = true
            requestFocus()
            promoteForeground()
            speakCurrentChunk()
        } else {
            startSpeakingParagraph(currentParagraphIdx)
        }
    }

    private fun pausePlayback() {
        isPlaying = false
        pendingStartAfterInit = false
        sessionCounter.incrementAndGet()
        speakJob?.cancel()
        try { tts?.stop() } catch (_: Exception) {}
        abandonFocus()
        PlaybackController.update { it.copy(isPlaying = false, statusText = "Paused") }
        updateNotification()
    }

    private fun stopCompletely() {
        isPlaying = false
        pendingStartAfterInit = false
        sessionCounter.incrementAndGet()
        speakJob?.cancel()
        sleepJob?.cancel()
        try { tts?.stop() } catch (_: Exception) {}
        abandonFocus()
        bookId = -1L
        totalParagraphs = 0
        PlaybackController.update {
            PlaybackState(
                speechRate = PrefsStore.getSpeechRate(applicationContext),
                readingMode = PrefsStore.getReadingMode(applicationContext),
                statusText = "Stopped"
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        isForeground = false
        stopSelf()
    }

    private fun jumpParagraph(targetIdx: Int) {
        if (bookId <= 0L || totalParagraphs <= 0) return
        val clamped = targetIdx.coerceIn(0, totalParagraphs - 1)
        currentParagraphIdx = clamped
        currentChunks = emptyList()
        currentChunkIdx = 0
        if (isPlaying) {
            startSpeakingParagraph(clamped)
        } else {
            scope.launch(Dispatchers.IO) {
                BookDatabase.get(applicationContext).updateReadingPosition(bookId, clamped)
            }
            PlaybackController.update { it.copy(currentParagraph = clamped) }
            updateNotification()
        }
    }

    private fun restartActiveParagraphOrChunk(retranslate: Boolean) {
        if (!isPlaying || bookId <= 0L) return
        if (retranslate || currentChunks.isEmpty()) {
            startSpeakingParagraph(currentParagraphIdx)
        } else {
            speakCurrentChunk()
        }
    }

    private fun startSpeakingParagraph(paraIdx: Int) {
        if (bookId <= 0L) return
        speakJob?.cancel()
        val mySession = sessionCounter.incrementAndGet()
        isPlaying = true
        requestFocus()
        promoteForeground()

        speakJob = scope.launch {
            val db = BookDatabase.get(applicationContext)
            val para = withContext(Dispatchers.IO) {
                db.updateReadingPosition(bookId, paraIdx)
                db.getParagraph(bookId, paraIdx)
            }
            if (!isPlaying || sessionCounter.get() != mySession) return@launch

            if (para == null) {
                isPlaying = false
                abandonFocus()
                PlaybackController.update {
                    it.copy(isPlaying = false, statusText = "Finished book")
                }
                updateNotification()
                return@launch
            }

            currentParagraphIdx = paraIdx
            val mode = PrefsStore.getReadingMode(applicationContext)
            val rate = PrefsStore.getSpeechRate(applicationContext)
            PlaybackController.update {
                it.copy(
                    currentParagraph = paraIdx,
                    isPlaying = true,
                    speechRate = rate,
                    readingMode = mode,
                    statusText = "Para ${paraIdx + 1} of $totalParagraphs · ${mode.shortLabel}"
                )
            }
            updateNotification()

            val textToSpeak = resolveTextForMode(para, mode)
            if (!isPlaying || sessionCounter.get() != mySession) return@launch

            currentChunks = TextChunker.splitIntoSpeechChunks(textToSpeak)
            currentChunkIdx = 0
            if (currentChunks.isEmpty()) {
                if (paraIdx + 1 < totalParagraphs) {
                    startSpeakingParagraph(paraIdx + 1)
                } else {
                    pausePlayback()
                }
            } else {
                speakCurrentChunk()
            }
        }
    }

    private suspend fun resolveTextForMode(para: ParagraphRecord, mode: ReadingMode): String {
        val db = BookDatabase.get(applicationContext)
        return when (mode) {
            ReadingMode.TRANSLATE_TO_EN -> {
                if (!para.translatedEn.isNullOrBlank()) {
                    para.translatedEn
                } else if (TextChunker.detectLanguage(para.text) == ScriptLang.ENGLISH && !TextChunker.containsDevanagari(para.text)) {
                    para.text
                } else {
                    PlaybackController.update { it.copy(statusText = "Translating Hindi → English offline…") }
                    val res = OfflineTranslator.translate(para.text, toEnglish = true) { msg ->
                        PlaybackController.update { it.copy(statusText = msg) }
                    }
                    val translated = res.getOrElse {
                        PlaybackController.update { st ->
                            st.copy(statusText = "Offline pack needed (reading original)")
                        }
                        para.text
                    }
                    if (res.isSuccess && translated.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            db.saveTranslation(bookId, para.idx, toEnglish = true, translated = translated)
                        }
                        PlaybackController.update {
                            it.copy(
                                translationRevision = it.translationRevision + 1L,
                                statusText = "Hindi → English · ${formatRate(PrefsStore.getSpeechRate(applicationContext))}"
                            )
                        }
                    }
                    translated
                }
            }

            ReadingMode.TRANSLATE_TO_HI -> {
                if (!para.translatedHi.isNullOrBlank()) {
                    para.translatedHi
                } else if (TextChunker.detectLanguage(para.text) == ScriptLang.HINDI) {
                    para.text
                } else {
                    PlaybackController.update { it.copy(statusText = "Translating English → Hindi offline…") }
                    val res = OfflineTranslator.translate(para.text, toEnglish = false) { msg ->
                        PlaybackController.update { it.copy(statusText = msg) }
                    }
                    val translated = res.getOrElse {
                        PlaybackController.update { st ->
                            st.copy(statusText = "Offline pack needed (reading original)")
                        }
                        para.text
                    }
                    if (res.isSuccess && translated.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            db.saveTranslation(bookId, para.idx, toEnglish = false, translated = translated)
                        }
                        PlaybackController.update {
                            it.copy(
                                translationRevision = it.translationRevision + 1L,
                                statusText = "English → Hindi · ${formatRate(PrefsStore.getSpeechRate(applicationContext))}"
                            )
                        }
                    }
                    translated
                }
            }

            else -> para.text
        }
    }

    private fun speakCurrentChunk() {
        val engine = tts ?: return
        if (!ttsReady || !isPlaying) return
        if (currentChunkIdx !in currentChunks.indices) return

        val chunk = currentChunks[currentChunkIdx]
        val mode = PrefsStore.getReadingMode(applicationContext)
        val targetLang = when (mode) {
            ReadingMode.HINDI_ONLY, ReadingMode.TRANSLATE_TO_HI -> ScriptLang.HINDI
            ReadingMode.ENGLISH_ONLY, ReadingMode.TRANSLATE_TO_EN -> ScriptLang.ENGLISH
            ReadingMode.AUTO -> TextChunker.detectLanguage(chunk)
        }

        applyVoiceForLang(engine, targetLang)
        val rate = PrefsStore.getSpeechRate(applicationContext)
        val pitch = PrefsStore.getSpeechPitch(applicationContext)
        engine.setSpeechRate(rate)
        engine.setPitch(pitch)

        val session = sessionCounter.incrementAndGet()
        val uttId = "vb_$session"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, uttId)
        }

        val langTag = if (targetLang == ScriptLang.HINDI) "Hindi" else "English"
        PlaybackController.update {
            it.copy(
                isPlaying = true,
                speechRate = rate,
                statusText = "$langTag · ${formatRate(rate)} · Para ${currentParagraphIdx + 1}/$totalParagraphs"
            )
        }
        updateNotification()
        engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, params, uttId)
    }

    private fun onChunkFinished() {
        if (!isPlaying) return
        if (currentChunkIdx + 1 < currentChunks.size) {
            currentChunkIdx++
            speakCurrentChunk()
        } else if (currentParagraphIdx + 1 < totalParagraphs) {
            startSpeakingParagraph(currentParagraphIdx + 1)
        } else {
            isPlaying = false
            abandonFocus()
            PlaybackController.update {
                it.copy(isPlaying = false, statusText = "Finished reading book")
            }
            updateNotification()
        }
    }

    private fun applyVoiceForLang(engine: TextToSpeech, lang: ScriptLang) {
        val preferredName = if (lang == ScriptLang.HINDI) {
            PrefsStore.getHindiVoice(applicationContext)
        } else {
            PrefsStore.getEnglishVoice(applicationContext)
        }

        val voices = try { engine.voices } catch (_: Exception) { null }
        if (preferredName != null && voices != null) {
            val match = voices.firstOrNull { it.name == preferredName }
            if (match != null) {
                engine.voice = match
                return
            }
        }

        if (lang == ScriptLang.HINDI) {
            val hiLocale = Locale("hi", "IN")
            val bestHi = voices?.firstOrNull {
                it.locale.language.equals("hi", ignoreCase = true) && !it.isNetworkConnectionRequired
            } ?: voices?.firstOrNull {
                it.locale.language.equals("hi", ignoreCase = true)
            }
            if (bestHi != null) {
                engine.voice = bestHi
            } else {
                engine.language = hiLocale
            }
        } else {
            val enIn = Locale("en", "IN")
            val bestEn = voices?.firstOrNull {
                it.locale.language.equals("en", ignoreCase = true) &&
                    it.locale.country.equals("IN", ignoreCase = true) &&
                    !it.isNetworkConnectionRequired
            } ?: voices?.firstOrNull {
                it.locale.language.equals("en", ignoreCase = true) && !it.isNetworkConnectionRequired
            }
            if (bestEn != null) {
                engine.voice = bestEn
            } else {
                val res = engine.setLanguage(enIn)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.language = Locale.US
                }
            }
        }
    }

    private fun refreshAvailableVoices() {
        val engine = tts ?: return
        val (hiList, enList) = VoiceCatalog.extractVoices(engine)
        PlaybackController.setVoices(hiList, enList)
    }

    private fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            PlaybackController.update { it.copy(sleepRemainingSec = 0) }
            return
        }
        sleepJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0) {
                PlaybackController.update { it.copy(sleepRemainingSec = remaining) }
                delay(1000L)
                remaining--
            }
            PlaybackController.update { it.copy(sleepRemainingSec = 0) }
            if (isPlaying) pausePlayback()
        }
    }

    private fun requestFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        } catch (_: Exception) {}
    }

    private fun abandonFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(audioFocusListener)
            }
        } catch (_: Exception) {}
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        try {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(becomingNoisyReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(becomingNoisyReceiver, filter)
            }
            noisyReceiverRegistered = true
        } catch (_: Exception) {}
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "VaniBook Audiobook Player",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Lock-screen & background audiobook playback controls"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun promoteForeground() {
        val notif = buildNotification()
        if (!isForeground) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            isForeground = true
        } else {
            updateNotification()
        }
    }

    private fun updateNotification() {
        if (!isForeground) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 10,
            Intent(this, ReaderActivity::class.java).apply {
                putExtra(ReaderActivity.EXTRA_BOOK_ID, bookId)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        fun svcIntent(code: Int, action: String): PendingIntent {
            return PendingIntent.getService(
                this,
                code,
                Intent(this, AudiobookService::class.java).apply { this.action = action },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val playPauseIcon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        val playPauseLabel = if (isPlaying) "Pause" else "Play"
        val rate = formatRate(PrefsStore.getSpeechRate(this))
        val sub = "Para ${currentParagraphIdx + 1} / ${totalParagraphs.coerceAtLeast(1)} · $rate"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_book)
            .setContentTitle(bookTitle.ifBlank { "VaniBook" })
            .setContentText(sub)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_prev, "Prev", svcIntent(11, ACTION_PREV_PARA))
            .addAction(playPauseIcon, playPauseLabel, svcIntent(12, ACTION_TOGGLE_PLAY))
            .addAction(R.drawable.ic_next, "Next", svcIntent(13, ACTION_NEXT_PARA))
            .addAction(R.drawable.ic_stop, "Stop", svcIntent(14, ACTION_STOP))
            .setStyle(MediaNotificationCompat.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun formatRate(rate: Float): String {
        val rounded = (rate * 100).toInt()
        return when {
            rounded % 100 == 0 -> "${rounded / 100}.0x"
            rounded % 10 == 0 -> "%.1fx".format(Locale.US, rate)
            else -> "%.2fx".format(Locale.US, rate)
        }
    }

    override fun onDestroy() {
        PlaybackController.isServiceAlive = false
        if (noisyReceiverRegistered) {
            try { unregisterReceiver(becomingNoisyReceiver) } catch (_: Exception) {}
        }
        abandonFocus()
        speakJob?.cancel()
        sleepJob?.cancel()
        scope.cancel()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "vanibook_playback"
        private const val NOTIF_ID = 41088

        const val ACTION_PLAY_BOOK = "com.himproduction.vanibook.PLAY_BOOK"
        const val ACTION_TOGGLE_PLAY = "com.himproduction.vanibook.TOGGLE_PLAY"
        const val ACTION_PAUSE = "com.himproduction.vanibook.PAUSE"
        const val ACTION_NEXT_PARA = "com.himproduction.vanibook.NEXT_PARA"
        const val ACTION_PREV_PARA = "com.himproduction.vanibook.PREV_PARA"
        const val ACTION_REFRESH_SETTINGS = "com.himproduction.vanibook.REFRESH_SETTINGS"
        const val ACTION_RELOAD_ENGINE = "com.himproduction.vanibook.RELOAD_ENGINE"
        const val ACTION_SET_SLEEP = "com.himproduction.vanibook.SET_SLEEP"
        const val ACTION_STOP = "com.himproduction.vanibook.STOP"

        const val EXTRA_BOOK_ID = "extra_book_id"
        const val EXTRA_PARAGRAPH_IDX = "extra_paragraph_idx"
        const val EXTRA_RETRANSLATE = "extra_retranslate"
        const val EXTRA_SLEEP_MINUTES = "extra_sleep_minutes"

        private fun dispatch(context: Context, intent: Intent, foreground: Boolean) {
            try {
                if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun playBook(context: Context, bookId: Long, paragraphIdx: Int = -1) {
            val intent = Intent(context, AudiobookService::class.java).apply {
                action = ACTION_PLAY_BOOK
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_PARAGRAPH_IDX, paragraphIdx)
            }
            dispatch(context, intent, foreground = true)
        }

        fun togglePlay(context: Context) {
            if (!PlaybackController.isServiceAlive) return
            dispatch(
                context,
                Intent(context, AudiobookService::class.java).apply { action = ACTION_TOGGLE_PLAY },
                foreground = false
            )
        }

        fun nextParagraph(context: Context) {
            if (!PlaybackController.isServiceAlive) return
            dispatch(
                context,
                Intent(context, AudiobookService::class.java).apply { action = ACTION_NEXT_PARA },
                foreground = false
            )
        }

        fun prevParagraph(context: Context) {
            if (!PlaybackController.isServiceAlive) return
            dispatch(
                context,
                Intent(context, AudiobookService::class.java).apply { action = ACTION_PREV_PARA },
                foreground = false
            )
        }

        fun refreshSettings(context: Context, retranslate: Boolean = false) {
            if (!PlaybackController.isServiceAlive) return
            val intent = Intent(context, AudiobookService::class.java).apply {
                action = ACTION_REFRESH_SETTINGS
                putExtra(EXTRA_RETRANSLATE, retranslate)
            }
            dispatch(context, intent, foreground = false)
        }

        fun reloadEngine(context: Context) {
            if (!PlaybackController.isServiceAlive) return
            dispatch(
                context,
                Intent(context, AudiobookService::class.java).apply { action = ACTION_RELOAD_ENGINE },
                foreground = false
            )
        }

        fun setSleepTimer(context: Context, minutes: Int) {
            if (!PlaybackController.isServiceAlive) {
                PlaybackController.update { it.copy(sleepRemainingSec = if (minutes > 0) minutes * 60 else 0) }
                return
            }
            val intent = Intent(context, AudiobookService::class.java).apply {
                action = ACTION_SET_SLEEP
                putExtra(EXTRA_SLEEP_MINUTES, minutes)
            }
            dispatch(context, intent, foreground = false)
        }

        fun stopIfPlayingBook(context: Context, deletedBookId: Long) {
            if (PlaybackController.isServiceAlive && PlaybackController.state.value.bookId == deletedBookId) {
                dispatch(
                    context,
                    Intent(context, AudiobookService::class.java).apply { action = ACTION_STOP },
                    foreground = false
                )
            }
        }
    }
}
