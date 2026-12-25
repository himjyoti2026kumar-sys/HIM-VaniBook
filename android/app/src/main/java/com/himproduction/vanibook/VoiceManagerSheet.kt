package com.himproduction.vanibook

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.Locale

object VoiceManagerSheet {

    fun show(
        context: Context,
        initialHindi: Boolean = true,
        onVoicesChanged: () -> Unit = {}
    ) {
        val sheet = BottomSheetDialog(context, R.style.Theme_VaniBook_BottomSheet)
        val root = LayoutInflater.from(context).inflate(R.layout.sheet_voice_manager, null)
        sheet.setContentView(root)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true

        val tvEngineLabel = root.findViewById<TextView>(R.id.tvVoiceEngineLabel)
        val rowEngineSwitcher = root.findViewById<LinearLayout>(R.id.rowEngineSwitcher)
        val tvActiveEngineName = root.findViewById<TextView>(R.id.tvActiveEngineName)
        val btnSwitchEngine = root.findViewById<TextView>(R.id.btnSwitchEngine)
        val tabHindi = root.findViewById<TextView>(R.id.tabHindiVoices)
        val tabEnglish = root.findViewById<TextView>(R.id.tabEnglishVoices)
        val listContainer = root.findViewById<LinearLayout>(R.id.voiceListContainer)
        val btnClose = root.findViewById<TextView>(R.id.btnCloseVoices)
        val btnSystemTts = root.findViewById<TextView>(R.id.btnSystemTtsSettings)
        val btnInstallMore = root.findViewById<TextView>(R.id.btnInstallMoreVoices)

        var showingHindi = initialHindi
        var previewTts: TextToSpeech? = null
        var ttsReady = false
        var hindiVoices: List<VoiceOption> = PlaybackController.hindiVoices.value
        var englishVoices: List<VoiceOption> = PlaybackController.englishVoices.value

        fun updateTabStyles() {
            val white = ContextCompat.getColor(context, android.R.color.white)
            val muted = ContextCompat.getColor(context, R.color.vb_text)
            tabHindi.text = "Hindi (${hindiVoices.size})"
            tabEnglish.text = "English (${englishVoices.size})"
            if (showingHindi) {
                tabHindi.setBackgroundResource(R.drawable.bg_chip_active)
                tabHindi.setTextColor(white)
                tabEnglish.setBackgroundResource(R.drawable.bg_chip_idle)
                tabEnglish.setTextColor(muted)
            } else {
                tabHindi.setBackgroundResource(R.drawable.bg_chip_idle)
                tabHindi.setTextColor(muted)
                tabEnglish.setBackgroundResource(R.drawable.bg_chip_active)
                tabEnglish.setTextColor(white)
            }
        }

        fun speakPreview(voiceName: String?, isHindi: Boolean) {
            val engine = previewTts
            if (engine == null || !ttsReady) {
                Toast.makeText(context, "Voice engine is loading…", Toast.LENGTH_SHORT).show()
                return
            }
            try {
                engine.stop()
                val voices = engine.voices
                if (voiceName != null && voices != null) {
                    val match = voices.firstOrNull { it.name == voiceName }
                    if (match != null) engine.voice = match
                } else {
                    engine.language = if (isHindi) Locale("hi", "IN") else Locale("en", "IN")
                }
                engine.setSpeechRate(PrefsStore.getSpeechRate(context))
                engine.setPitch(PrefsStore.getSpeechPitch(context))

                val sample = if (isHindi) {
                    "नमस्ते, यह वानीबुक की हिंदी आवाज़ का परीक्षण है।"
                } else {
                    "Hello, this is a preview of your VaniBook English voice."
                }
                val params = Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "vb_preview")
                }
                engine.speak(sample, TextToSpeech.QUEUE_FLUSH, params, "vb_preview")
            } catch (_: Exception) {
                Toast.makeText(context, "Could not preview this voice", Toast.LENGTH_SHORT).show()
            }
        }

        fun renderVoiceCards() {
            updateTabStyles()
            listContainer.removeAllViews()
            val list = if (showingHindi) hindiVoices else englishVoices
            val selectedName = if (showingHindi) PrefsStore.getHindiVoice(context) else PrefsStore.getEnglishVoice(context)
            val inflater = LayoutInflater.from(context)

            // 1. Always show "System Default (Auto)" card at top
            val defView = inflater.inflate(R.layout.item_voice_option, listContainer, false)
            val defRoot = defView.findViewById<LinearLayout>(R.id.voiceCardRoot)
            val defTitle = defView.findViewById<TextView>(R.id.tvVoiceTitle)
            val defBadge = defView.findViewById<TextView>(R.id.tvVoiceBadgeNet)
            val defSub = defView.findViewById<TextView>(R.id.tvVoiceSub)
            val defTest = defView.findViewById<TextView>(R.id.btnTestVoice)
            val defCheck = defView.findViewById<ImageView>(R.id.ivVoiceSelected)

            val isDefaultSelected = selectedName == null
            defRoot.setBackgroundResource(if (isDefaultSelected) R.drawable.bg_option_row_active else R.drawable.bg_option_row_idle)
            defTitle.text = if (showingHindi) "System Default Hindi (Auto)" else "System Default English (Auto)"
            defBadge.text = "AUTO"
            defBadge.setBackgroundResource(R.drawable.bg_badge_offline)
            defBadge.setTextColor(ContextCompat.getColor(context, R.color.vb_green))
            defSub.text = "Picks best offline voice automatically"
            defCheck.visibility = if (isDefaultSelected) View.VISIBLE else View.GONE

            defRoot.setOnClickListener {
                if (showingHindi) PrefsStore.setHindiVoice(context, null)
                else PrefsStore.setEnglishVoice(context, null)
                AudiobookService.refreshSettings(context, retranslate = false)
                onVoicesChanged()
                renderVoiceCards()
            }
            defTest.setOnClickListener { speakPreview(null, showingHindi) }
            listContainer.addView(defView)

            // 2. Render every installed Android voice for this language
            if (list.isEmpty()) {
                val emptyTv = TextView(context).apply {
                    text = if (ttsReady) {
                        "No extra ${if (showingHindi) "Hindi" else "English"} voices installed yet. Tap 'Install More Offline Voices' below to download 3–4+ free Google voices."
                    } else {
                        "Loading installed Android voices…"
                    }
                    setTextColor(ContextCompat.getColor(context, R.color.vb_muted))
                    textSize = 13f
                    setPadding(8, 18, 8, 18)
                }
                listContainer.addView(emptyTv)
                return
            }

            for (opt in list) {
                val card = inflater.inflate(R.layout.item_voice_option, listContainer, false)
                val cRoot = card.findViewById<LinearLayout>(R.id.voiceCardRoot)
                val cTitle = card.findViewById<TextView>(R.id.tvVoiceTitle)
                val cBadge = card.findViewById<TextView>(R.id.tvVoiceBadgeNet)
                val cSub = card.findViewById<TextView>(R.id.tvVoiceSub)
                val cTest = card.findViewById<TextView>(R.id.btnTestVoice)
                val cCheck = card.findViewById<ImageView>(R.id.ivVoiceSelected)

                val isSelected = selectedName == opt.name
                cRoot.setBackgroundResource(if (isSelected) R.drawable.bg_option_row_active else R.drawable.bg_option_row_idle)
                cTitle.text = opt.title
                cSub.text = opt.subtitle
                if (opt.isOffline) {
                    cBadge.text = "OFFLINE"
                    cBadge.setBackgroundResource(R.drawable.bg_badge_offline)
                    cBadge.setTextColor(ContextCompat.getColor(context, R.color.vb_green))
                } else {
                    cBadge.text = "ONLINE"
                    cBadge.setBackgroundResource(R.drawable.bg_badge_online)
                    cBadge.setTextColor(ContextCompat.getColor(context, R.color.vb_amber))
                }
                cCheck.visibility = if (isSelected) View.VISIBLE else View.GONE

                cRoot.setOnClickListener {
                    if (showingHindi) PrefsStore.setHindiVoice(context, opt.name)
                    else PrefsStore.setEnglishVoice(context, opt.name)
                    AudiobookService.refreshSettings(context, retranslate = false)
                    onVoicesChanged()
                    renderVoiceCards()
                    speakPreview(opt.name, showingHindi)
                }
                cTest.setOnClickListener {
                    speakPreview(opt.name, showingHindi)
                }
                listContainer.addView(card)
            }
        }

        fun initPreviewEngine(enginePkg: String?) {
            ttsReady = false
            try {
                previewTts?.stop()
                previewTts?.shutdown()
            } catch (_: Exception) {}
            previewTts = null
            tvEngineLabel.text = "Scanning installed Android voices…"

            val listener = TextToSpeech.OnInitListener { status ->
                val engine = previewTts ?: return@OnInitListener
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    val (hi, en) = VoiceCatalog.extractVoices(engine)
                    hindiVoices = hi
                    englishVoices = en
                    PlaybackController.setVoices(hi, en)

                    val engines = try { engine.engines ?: emptyList() } catch (_: Exception) { emptyList() }
                    val activePkg = enginePkg ?: engine.defaultEngine
                    val activeLabel = engines.firstOrNull { it.name == activePkg }?.label ?: "Android TTS"

                    root.post {
                        tvEngineLabel.text = "Tap any voice to select & preview (${hi.size} Hindi · ${en.size} English)"
                        if (engines.size > 1) {
                            rowEngineSwitcher.visibility = View.VISIBLE
                            tvActiveEngineName.text = "Engine: $activeLabel"
                            btnSwitchEngine.setOnClickListener {
                                val labels = engines.map { it.label }.toTypedArray()
                                AlertDialog.Builder(context)
                                    .setTitle("Choose Android TTS Engine")
                                    .setItems(labels) { _, which ->
                                        val picked = engines[which]
                                        PrefsStore.setTtsEngine(context, picked.name)
                                        // Reset custom voices since voice IDs differ across engines
                                        PrefsStore.setHindiVoice(context, null)
                                        PrefsStore.setEnglishVoice(context, null)
                                        AudiobookService.reloadEngine(context)
                                        onVoicesChanged()
                                        initPreviewEngine(picked.name)
                                    }
                                    .show()
                            }
                        } else {
                            rowEngineSwitcher.visibility = View.GONE
                        }
                        renderVoiceCards()
                    }
                } else {
                    root.post {
                        tvEngineLabel.text = "Could not load TTS engine — check Android TTS settings"
                        renderVoiceCards()
                    }
                }
            }

            previewTts = if (enginePkg.isNullOrBlank()) {
                TextToSpeech(context.applicationContext, listener)
            } else {
                TextToSpeech(context.applicationContext, listener, enginePkg)
            }
        }

        tabHindi.setOnClickListener {
            showingHindi = true
            renderVoiceCards()
        }
        tabEnglish.setOnClickListener {
            showingHindi = false
            renderVoiceCards()
        }
        btnClose.setOnClickListener { sheet.dismiss() }

        btnSystemTts.setOnClickListener {
            try {
                context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: Exception) {
                Toast.makeText(context, "Open Phone Settings → Text-to-speech output", Toast.LENGTH_LONG).show()
            }
        }

        btnInstallMore.setOnClickListener {
            try {
                context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
            } catch (_: Exception) {
                try {
                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (_: Exception) {
                    Toast.makeText(context, "Open Phone Settings → Text-to-speech to install voice data", Toast.LENGTH_LONG).show()
                }
            }
        }

        sheet.setOnDismissListener {
            try {
                previewTts?.stop()
                previewTts?.shutdown()
            } catch (_: Exception) {}
            previewTts = null
        }

        renderVoiceCards()
        initPreviewEngine(PrefsStore.getTtsEngine(context))
        sheet.show()
    }
}
