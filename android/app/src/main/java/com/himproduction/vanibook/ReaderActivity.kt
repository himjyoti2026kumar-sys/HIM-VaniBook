package com.himproduction.vanibook

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class ReaderActivity : AppCompatActivity() {

    private lateinit var readerRoot: LinearLayout
    private lateinit var readerTopBar: LinearLayout
    private lateinit var readerBottomDock: LinearLayout
    private lateinit var btnReaderBack: ImageButton
    private lateinit var btnReaderSettings: ImageButton
    private lateinit var tvReaderTitle: TextView
    private lateinit var tvReaderStatus: TextView
    private lateinit var rvParagraphs: RecyclerView
    private lateinit var tvParaCounter: TextView
    private lateinit var tvSleepBadge: TextView
    private lateinit var seekBookPosition: SeekBar
    private lateinit var btnQuickSpeed: TextView
    private lateinit var btnQuickMode: TextView
    private lateinit var btnPrevPara: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNextPara: ImageButton

    private var bookId: Long = -1L
    private var bookRecord: BookRecord? = null
    private var activeParaIdx: Int = 0
    private var userDraggingSeek = false
    private var lastTranslationRev = -1L

    private lateinit var layoutManager: LinearLayoutManager
    private lateinit var paraAdapter: PagedParagraphAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        bookId = intent.getLongExtra(EXTRA_BOOK_ID, -1L)
        if (bookId <= 0L) {
            finish()
            return
        }

        readerRoot = findViewById(R.id.readerRoot)
        readerTopBar = findViewById(R.id.readerTopBar)
        readerBottomDock = findViewById(R.id.readerBottomDock)
        btnReaderBack = findViewById(R.id.btnReaderBack)
        btnReaderSettings = findViewById(R.id.btnReaderSettings)
        tvReaderTitle = findViewById(R.id.tvReaderTitle)
        tvReaderStatus = findViewById(R.id.tvReaderStatus)
        rvParagraphs = findViewById(R.id.rvParagraphs)
        tvParaCounter = findViewById(R.id.tvParaCounter)
        tvSleepBadge = findViewById(R.id.tvSleepBadge)
        seekBookPosition = findViewById(R.id.seekBookPosition)
        btnQuickSpeed = findViewById(R.id.btnQuickSpeed)
        btnQuickMode = findViewById(R.id.btnQuickMode)
        btnPrevPara = findViewById(R.id.btnPrevPara)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNextPara = findViewById(R.id.btnNextPara)

        layoutManager = LinearLayoutManager(this)
        rvParagraphs.layoutManager = layoutManager

        btnReaderBack.setOnClickListener { finish() }
        btnReaderSettings.setOnClickListener { showControlsSheet() }
        btnQuickSpeed.setOnClickListener { showControlsSheet() }
        btnQuickMode.setOnClickListener { cycleReadingMode() }

        btnPlayPause.setOnClickListener {
            val st = PlaybackController.state.value
            if (st.bookId == bookId) {
                AudiobookService.togglePlay(this)
            } else {
                AudiobookService.playBook(this, bookId, activeParaIdx)
            }
        }

        btnPrevPara.setOnClickListener {
            val st = PlaybackController.state.value
            if (st.bookId == bookId) {
                AudiobookService.prevParagraph(this)
            } else {
                val target = (activeParaIdx - 1).coerceAtLeast(0)
                setLocalPosition(target, autoPlay = false)
            }
        }

        btnNextPara.setOnClickListener {
            val st = PlaybackController.state.value
            val maxIdx = ((bookRecord?.totalParagraphs ?: 1) - 1).coerceAtLeast(0)
            if (st.bookId == bookId) {
                AudiobookService.nextParagraph(this)
            } else {
                val target = (activeParaIdx + 1).coerceAtMost(maxIdx)
                setLocalPosition(target, autoPlay = false)
            }
        }

        seekBookPosition.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val total = (bookRecord?.totalParagraphs ?: 1).coerceAtLeast(1)
                    tvParaCounter.text = "${progress + 1} / $total"
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { userDraggingSeek = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                userDraggingSeek = false
                val target = sb?.progress ?: 0
                val isSamePlaying = PlaybackController.state.value.bookId == bookId &&
                    PlaybackController.state.value.isPlaying
                setLocalPosition(target, autoPlay = isSamePlaying)
            }
        })

        loadBook()
        applyReaderAppearance()
        observePlaybackState()
    }

    private fun loadBook() {
        lifecycleScope.launch {
            val book = withContext(Dispatchers.IO) {
                BookDatabase.get(applicationContext).getBook(bookId)
            }
            if (book == null) {
                Toast.makeText(this@ReaderActivity, "Book not found", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            bookRecord = book
            activeParaIdx = book.currentParagraph.coerceIn(0, (book.totalParagraphs - 1).coerceAtLeast(0))
            tvReaderTitle.text = book.title
            seekBookPosition.max = (book.totalParagraphs - 1).coerceAtLeast(0)
            seekBookPosition.progress = activeParaIdx
            tvParaCounter.text = "${activeParaIdx + 1} / ${book.totalParagraphs}"

            paraAdapter = PagedParagraphAdapter(
                db = BookDatabase.get(applicationContext),
                bookId = book.id,
                totalCount = book.totalParagraphs,
                onTapParagraph = { idx ->
                    setLocalPosition(idx, autoPlay = true)
                }
            )
            paraAdapter.activeIdx = activeParaIdx
            paraAdapter.readingMode = PrefsStore.getReadingMode(this@ReaderActivity)
            paraAdapter.fontSizeSp = PrefsStore.getFontSizeSp(this@ReaderActivity)
            paraAdapter.theme = PrefsStore.getReaderTheme(this@ReaderActivity)
            rvParagraphs.adapter = paraAdapter
            layoutManager.scrollToPositionWithOffset(activeParaIdx, 80)
        }
    }

    private fun setLocalPosition(idx: Int, autoPlay: Boolean) {
        val total = (bookRecord?.totalParagraphs ?: 1).coerceAtLeast(1)
        val clamped = idx.coerceIn(0, total - 1)
        activeParaIdx = clamped
        if (::paraAdapter.isInitialized) {
            val prev = paraAdapter.activeIdx
            paraAdapter.activeIdx = clamped
            if (prev != clamped) paraAdapter.notifyItemChanged(prev)
            paraAdapter.notifyItemChanged(clamped)
        }
        if (!userDraggingSeek) {
            seekBookPosition.progress = clamped
            tvParaCounter.text = "${clamped + 1} / $total"
        }
        rvParagraphs.smoothScrollToPosition(clamped)
        if (autoPlay) {
            AudiobookService.playBook(this, bookId, clamped)
        } else {
            lifecycleScope.launch(Dispatchers.IO) {
                BookDatabase.get(applicationContext).updateReadingPosition(bookId, clamped)
            }
        }
    }

    private fun observePlaybackState() {
        lifecycleScope.launch {
            PlaybackController.state.collect { st ->
                btnQuickSpeed.text = formatRate(PrefsStore.getSpeechRate(this@ReaderActivity))
                btnQuickMode.text = PrefsStore.getReadingMode(this@ReaderActivity).shortLabel

                if (st.sleepRemainingSec > 0) {
                    val m = st.sleepRemainingSec / 60
                    val s = st.sleepRemainingSec % 60
                    tvSleepBadge.text = "ZZZ %d:%02d".format(Locale.US, m, s)
                } else {
                    tvSleepBadge.text = ""
                }

                if (st.bookId == bookId) {
                    tvReaderStatus.text = st.statusText
                    btnPlayPause.setImageResource(
                        if (st.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    )

                    if (::paraAdapter.isInitialized) {
                        if (st.translationRevision != lastTranslationRev) {
                            lastTranslationRev = st.translationRevision
                            paraAdapter.invalidateCache(st.currentParagraph)
                            paraAdapter.readingMode = st.readingMode
                            paraAdapter.notifyItemChanged(st.currentParagraph)
                        }
                        if (activeParaIdx != st.currentParagraph) {
                            val prev = activeParaIdx
                            activeParaIdx = st.currentParagraph
                            paraAdapter.activeIdx = activeParaIdx
                            paraAdapter.notifyItemChanged(prev)
                            paraAdapter.notifyItemChanged(activeParaIdx)
                            scrollToActiveIfNeeded(activeParaIdx)
                        }
                    }

                    if (!userDraggingSeek && st.totalParagraphs > 0) {
                        seekBookPosition.progress = st.currentParagraph
                        tvParaCounter.text = "${st.currentParagraph + 1} / ${st.totalParagraphs}"
                    }
                } else {
                    btnPlayPause.setImageResource(R.drawable.ic_play)
                }
            }
        }
    }

    private fun scrollToActiveIfNeeded(idx: Int) {
        val first = layoutManager.findFirstCompletelyVisibleItemPosition()
        val last = layoutManager.findLastCompletelyVisibleItemPosition()
        if (idx < first || idx > last) {
            layoutManager.scrollToPositionWithOffset(idx, 120)
        }
    }

    private fun cycleReadingMode() {
        val modes = ReadingMode.values()
        val current = PrefsStore.getReadingMode(this)
        val next = modes[(current.ordinal + 1) % modes.size]
        PrefsStore.setReadingMode(this, next)
        btnQuickMode.text = next.shortLabel
        if (::paraAdapter.isInitialized) {
            paraAdapter.readingMode = next
            paraAdapter.notifyDataSetChanged()
        }
        Toast.makeText(this, next.displayName, Toast.LENGTH_SHORT).show()
        AudiobookService.refreshSettings(this, retranslate = true)
    }

    private fun applyReaderAppearance() {
        val theme = PrefsStore.getReaderTheme(this)
        val bgColor: Int
        val barColor: Int
        val textColor: Int
        val mutedColor: Int
        when (theme) {
            ReaderTheme.PAPER -> {
                bgColor = ContextCompat.getColor(this, R.color.theme_paper_bg)
                barColor = ContextCompat.getColor(this, R.color.theme_paper_bar)
                textColor = ContextCompat.getColor(this, R.color.theme_paper_text)
                mutedColor = ContextCompat.getColor(this, R.color.theme_paper_muted)
            }
            ReaderTheme.DARK -> {
                bgColor = ContextCompat.getColor(this, R.color.theme_dark_bg)
                barColor = ContextCompat.getColor(this, R.color.theme_dark_bar)
                textColor = ContextCompat.getColor(this, R.color.theme_dark_text)
                mutedColor = ContextCompat.getColor(this, R.color.theme_dark_muted)
            }
            ReaderTheme.LIGHT -> {
                bgColor = ContextCompat.getColor(this, R.color.theme_light_bg)
                barColor = ContextCompat.getColor(this, R.color.theme_light_bar)
                textColor = ContextCompat.getColor(this, R.color.theme_light_text)
                mutedColor = ContextCompat.getColor(this, R.color.theme_light_muted)
            }
        }

        readerRoot.setBackgroundColor(bgColor)
        readerTopBar.setBackgroundColor(barColor)
        readerBottomDock.setBackgroundColor(barColor)
        tvReaderTitle.setTextColor(textColor)
        tvReaderStatus.setTextColor(mutedColor)
        tvParaCounter.setTextColor(mutedColor)
        ImageViewCompat.setImageTintList(btnReaderBack, ColorStateList.valueOf(textColor))
        ImageViewCompat.setImageTintList(btnReaderSettings, ColorStateList.valueOf(textColor))

        if (::paraAdapter.isInitialized) {
            paraAdapter.theme = theme
            paraAdapter.fontSizeSp = PrefsStore.getFontSizeSp(this)
            paraAdapter.notifyDataSetChanged()
        }
    }

    private fun showControlsSheet() {
        val sheet = BottomSheetDialog(this)
        val v = LayoutInflater.from(this).inflate(R.layout.sheet_reader_controls, null)
        sheet.setContentView(v)

        val tvSpeedVal = v.findViewById<TextView>(R.id.tvSpeedVal)
        val seekSpeed = v.findViewById<SeekBar>(R.id.seekSpeed)
        val tvPitchVal = v.findViewById<TextView>(R.id.tvPitchVal)
        val seekPitch = v.findViewById<SeekBar>(R.id.seekPitch)
        val spMode = v.findViewById<Spinner>(R.id.spReadingMode)
        val tvFontSizeVal = v.findViewById<TextView>(R.id.tvFontSizeVal)
        val seekFontSize = v.findViewById<SeekBar>(R.id.seekFontSize)

        fun applySpeed(rate: Float, updateSlider: Boolean) {
            val clamped = rate.coerceIn(0.5f, 4.0f)
            PrefsStore.setSpeechRate(this, clamped)
            val label = formatRate(clamped)
            tvSpeedVal.text = label
            btnQuickSpeed.text = label
            if (updateSlider) {
                seekSpeed.progress = ((clamped - 0.5f) * 10f).toInt().coerceIn(0, 35)
            }
            AudiobookService.refreshSettings(this, retranslate = false)
        }

        val curRate = PrefsStore.getSpeechRate(this)
        tvSpeedVal.text = formatRate(curRate)
        seekSpeed.progress = ((curRate - 0.5f) * 10f).toInt().coerceIn(0, 35)
        seekSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val rate = 0.5f + (progress / 10f)
                    tvSpeedVal.text = formatRate(rate)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val rate = 0.5f + ((sb?.progress ?: 5) / 10f)
                applySpeed(rate, updateSlider = false)
            }
        })

        // 8 instant speed presets (0.75x, 1x, 1.25x, 1.5x, 2x, 2.5x, 3x, 4x)
        v.findViewById<Button>(R.id.btnSpd075).setOnClickListener { applySpeed(0.75f, true) }
        v.findViewById<Button>(R.id.btnSpd10).setOnClickListener { applySpeed(1.0f, true) }
        v.findViewById<Button>(R.id.btnSpd125).setOnClickListener { applySpeed(1.25f, true) }
        v.findViewById<Button>(R.id.btnSpd15).setOnClickListener { applySpeed(1.5f, true) }
        v.findViewById<Button>(R.id.btnSpd20).setOnClickListener { applySpeed(2.0f, true) }
        v.findViewById<Button>(R.id.btnSpd25).setOnClickListener { applySpeed(2.5f, true) }
        v.findViewById<Button>(R.id.btnSpd30).setOnClickListener { applySpeed(3.0f, true) }
        v.findViewById<Button>(R.id.btnSpd40).setOnClickListener { applySpeed(4.0f, true) }

        // Pitch slider (0.7x - 1.5x)
        val curPitch = PrefsStore.getSpeechPitch(this)
        tvPitchVal.text = "%.1fx".format(Locale.US, curPitch)
        seekPitch.progress = ((curPitch - 0.7f) * 10f).toInt().coerceIn(0, 8)
        seekPitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) tvPitchVal.text = "%.1fx".format(Locale.US, 0.7f + progress / 10f)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val pitch = 0.7f + ((sb?.progress ?: 3) / 10f)
                PrefsStore.setSpeechPitch(this@ReaderActivity, pitch)
                AudiobookService.refreshSettings(this@ReaderActivity, retranslate = false)
            }
        })

        // Reading & Offline Translation Mode Spinner
        val modes = ReadingMode.values()
        val modeAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            modes.map { it.displayName }
        )
        spMode.adapter = modeAdapter
        spMode.setSelection(PrefsStore.getReadingMode(this).ordinal, false)
        spMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = modes[position]
                if (chosen != PrefsStore.getReadingMode(this@ReaderActivity)) {
                    PrefsStore.setReadingMode(this@ReaderActivity, chosen)
                    btnQuickMode.text = chosen.shortLabel
                    if (::paraAdapter.isInitialized) {
                        paraAdapter.readingMode = chosen
                        paraAdapter.notifyDataSetChanged()
                    }
                    AudiobookService.refreshSettings(this@ReaderActivity, retranslate = true)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Book Theme Buttons
        v.findViewById<Button>(R.id.btnThemePaper).setOnClickListener {
            PrefsStore.setReaderTheme(this, ReaderTheme.PAPER)
            applyReaderAppearance()
        }
        v.findViewById<Button>(R.id.btnThemeDark).setOnClickListener {
            PrefsStore.setReaderTheme(this, ReaderTheme.DARK)
            applyReaderAppearance()
        }
        v.findViewById<Button>(R.id.btnThemeLight).setOnClickListener {
            PrefsStore.setReaderTheme(this, ReaderTheme.LIGHT)
            applyReaderAppearance()
        }

        // Font Size Slider (14sp - 28sp)
        val curFont = PrefsStore.getFontSizeSp(this)
        tvFontSizeVal.text = "${curFont}sp"
        seekFontSize.progress = (curFont - 14).coerceIn(0, 14)
        seekFontSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val sz = 14 + progress
                    tvFontSizeVal.text = "${sz}sp"
                    PrefsStore.setFontSizeSp(this@ReaderActivity, sz)
                    if (::paraAdapter.isInitialized) {
                        paraAdapter.fontSizeSp = sz
                        paraAdapter.notifyDataSetChanged()
                    }
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        // Sleep Timer
        v.findViewById<Button>(R.id.btnSleepOff).setOnClickListener {
            AudiobookService.setSleepTimer(this, 0)
            Toast.makeText(this, "Sleep timer turned off", Toast.LENGTH_SHORT).show()
        }
        v.findViewById<Button>(R.id.btnSleep15).setOnClickListener {
            AudiobookService.setSleepTimer(this, 15)
            Toast.makeText(this, "Sleep timer: 15 minutes", Toast.LENGTH_SHORT).show()
        }
        v.findViewById<Button>(R.id.btnSleep30).setOnClickListener {
            AudiobookService.setSleepTimer(this, 30)
            Toast.makeText(this, "Sleep timer: 30 minutes", Toast.LENGTH_SHORT).show()
        }
        v.findViewById<Button>(R.id.btnSleep60).setOnClickListener {
            AudiobookService.setSleepTimer(this, 60)
            Toast.makeText(this, "Sleep timer: 60 minutes", Toast.LENGTH_SHORT).show()
        }

        // Voice pickers
        v.findViewById<Button>(R.id.btnPickHindiVoice).setOnClickListener {
            showVoicePickerDialog(isHindi = true)
        }
        v.findViewById<Button>(R.id.btnPickEnglishVoice).setOnClickListener {
            showVoicePickerDialog(isHindi = false)
        }
        v.findViewById<Button>(R.id.btnInstallTtsVoices).setOnClickListener {
            try {
                startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Android Settings → Text-to-Speech", Toast.LENGTH_LONG).show()
            }
        }

        sheet.show()
    }

    private fun showVoicePickerDialog(isHindi: Boolean) {
        val list = if (isHindi) PlaybackController.hindiVoices.value else PlaybackController.englishVoices.value
        if (list.isEmpty()) {
            Toast.makeText(
                this,
                "Press Play once or tap 'Download More Free Offline Voices' to load voices",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val labels = (listOf("System Default (Auto)") + list.map { it.label }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (isHindi) "Choose Hindi Voice" else "Choose English Voice")
            .setItems(labels) { _, which ->
                val chosenName = if (which == 0) null else list[which - 1].name
                if (isHindi) PrefsStore.setHindiVoice(this, chosenName)
                else PrefsStore.setEnglishVoice(this, chosenName)
                AudiobookService.refreshSettings(this, retranslate = false)
                Toast.makeText(this, "Voice updated", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun formatRate(rate: Float): String {
        val rounded = (rate * 100).toInt()
        return when {
            rounded % 100 == 0 -> "${rounded / 100}.0x"
            rounded % 10 == 0 -> "%.1fx".format(Locale.US, rate)
            else -> "%.2fx".format(Locale.US, rate)
        }
    }

    /**
     * Memory-safe paged SQLite RecyclerView adapter.
     * Supports 100,000+ paragraphs (zero input limit) using a tiny 400-item LRU cache.
     */
    private class PagedParagraphAdapter(
        private val db: BookDatabase,
        private val bookId: Long,
        private val totalCount: Int,
        private val onTapParagraph: (Int) -> Unit
    ) : RecyclerView.Adapter<PagedParagraphAdapter.Holder>() {

        private val cache = LruCache<Int, ParagraphRecord>(400)
        var activeIdx: Int = 0
        var fontSizeSp: Int = 18
        var theme: ReaderTheme = ReaderTheme.PAPER
        var readingMode: ReadingMode = ReadingMode.AUTO

        fun invalidateCache(idx: Int) {
            cache.remove(idx)
        }

        override fun getItemCount(): Int = totalCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_paragraph, parent, false)
            return Holder(v)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val record = cache.get(position) ?: db.getParagraph(bookId, position)?.also {
                cache.put(position, it)
            }
            val ctx = holder.itemView.context

            val textColor: Int
            val mutedColor: Int
            val highlightColor: Int
            when (theme) {
                ReaderTheme.PAPER -> {
                    textColor = ContextCompat.getColor(ctx, R.color.theme_paper_text)
                    mutedColor = ContextCompat.getColor(ctx, R.color.theme_paper_muted)
                    highlightColor = ContextCompat.getColor(ctx, R.color.theme_paper_highlight)
                }
                ReaderTheme.DARK -> {
                    textColor = ContextCompat.getColor(ctx, R.color.theme_dark_text)
                    mutedColor = ContextCompat.getColor(ctx, R.color.theme_dark_muted)
                    highlightColor = ContextCompat.getColor(ctx, R.color.theme_dark_highlight)
                }
                ReaderTheme.LIGHT -> {
                    textColor = ContextCompat.getColor(ctx, R.color.theme_light_text)
                    mutedColor = ContextCompat.getColor(ctx, R.color.theme_light_muted)
                    highlightColor = ContextCompat.getColor(ctx, R.color.theme_light_highlight)
                }
            }

            holder.tvText.text = record?.text ?: ""
            holder.tvText.textSize = fontSizeSp.toFloat()
            holder.tvText.setTextColor(textColor)

            // Show subtle page marker on first paragraph of each PDF page
            val pageNum = record?.pageNum ?: 0
            val prevPage = if (position > 0) cache.get(position - 1)?.pageNum else -1
            if (pageNum > 0 && (position == 0 || (prevPage != null && prevPage != pageNum))) {
                holder.tvPageLabel.visibility = View.VISIBLE
                holder.tvPageLabel.text = "Page $pageNum"
                holder.tvPageLabel.setTextColor(mutedColor)
            } else {
                holder.tvPageLabel.visibility = View.GONE
            }

            // Show cached offline translation underneath when Translate & Read mode is active
            val translatedText = when (readingMode) {
                ReadingMode.TRANSLATE_TO_EN -> record?.translatedEn
                ReadingMode.TRANSLATE_TO_HI -> record?.translatedHi
                else -> null
            }
            if (!translatedText.isNullOrBlank()) {
                holder.tvTranslated.visibility = View.VISIBLE
                holder.tvTranslated.text = translatedText
                holder.tvTranslated.textSize = (fontSizeSp - 2).coerceAtLeast(13).toFloat()
                holder.tvTranslated.setTextColor(mutedColor)
            } else {
                holder.tvTranslated.visibility = View.GONE
            }

            // Active paragraph highlight
            if (position == activeIdx) {
                val bg = GradientDrawable().apply {
                    setColor(highlightColor)
                    cornerRadius = 24f
                    setStroke(3, ContextCompat.getColor(ctx, R.color.vb_accent))
                }
                holder.container.background = bg
            } else {
                holder.container.setBackgroundColor(Color.TRANSPARENT)
            }

            holder.container.setOnClickListener { onTapParagraph(position) }
        }

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val container: LinearLayout = v.findViewById(R.id.paraContainer)
            val tvPageLabel: TextView = v.findViewById(R.id.tvParaPageLabel)
            val tvText: TextView = v.findViewById(R.id.tvParaText)
            val tvTranslated: TextView = v.findViewById(R.id.tvParaTranslated)
        }
    }

    companion object {
        const val EXTRA_BOOK_ID = "extra_book_id"
    }
}
