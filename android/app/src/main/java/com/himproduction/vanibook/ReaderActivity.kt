package com.himproduction.vanibook

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.ImageViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

class ReaderActivity : AppCompatActivity() {

    private lateinit var readerRoot: LinearLayout
    private lateinit var readerTopBar: LinearLayout
    private lateinit var readerTopDivider: View
    private lateinit var readerDockDivider: View
    private lateinit var readerBottomDock: LinearLayout
    private lateinit var btnReaderBack: ImageButton
    private lateinit var btnReaderVoices: ImageButton
    private lateinit var btnReaderSettings: ImageButton
    private lateinit var tvReaderTitle: TextView
    private lateinit var tvReaderStatus: TextView
    private lateinit var rvParagraphs: RecyclerView
    private lateinit var tvParaCounter: TextView
    private lateinit var tvSleepBadge: TextView
    private lateinit var seekBookPosition: SeekBar
    private lateinit var btnQuickSpeed: TextView
    private lateinit var btnQuickVoices: TextView
    private lateinit var btnQuickMode: TextView
    private lateinit var btnQuickDisplay: TextView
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
        readerTopDivider = findViewById(R.id.readerTopDivider)
        readerDockDivider = findViewById(R.id.readerDockDivider)
        readerBottomDock = findViewById(R.id.readerBottomDock)
        btnReaderBack = findViewById(R.id.btnReaderBack)
        btnReaderVoices = findViewById(R.id.btnReaderVoices)
        btnReaderSettings = findViewById(R.id.btnReaderSettings)
        tvReaderTitle = findViewById(R.id.tvReaderTitle)
        tvReaderStatus = findViewById(R.id.tvReaderStatus)
        rvParagraphs = findViewById(R.id.rvParagraphs)
        tvParaCounter = findViewById(R.id.tvParaCounter)
        tvSleepBadge = findViewById(R.id.tvSleepBadge)
        seekBookPosition = findViewById(R.id.seekBookPosition)
        btnQuickSpeed = findViewById(R.id.btnQuickSpeed)
        btnQuickVoices = findViewById(R.id.btnQuickVoices)
        btnQuickMode = findViewById(R.id.btnQuickMode)
        btnQuickDisplay = findViewById(R.id.btnQuickDisplay)
        btnPrevPara = findViewById(R.id.btnPrevPara)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNextPara = findViewById(R.id.btnNextPara)

        // Apply Android 14/15/16 status bar & gesture nav bar safe insets
        val topPadH = dp(8)
        val topPadV = dp(6)
        val dockPadH = dp(14)
        val dockPadTop = dp(10)
        val dockPadBot = dp(12)
        ViewCompat.setOnApplyWindowInsetsListener(readerRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            readerTopBar.setPadding(topPadH, topPadV + bars.top, topPadH, topPadV)
            readerBottomDock.setPadding(dockPadH, dockPadTop, dockPadH, dockPadBot + bars.bottom)
            insets
        }

        layoutManager = LinearLayoutManager(this)
        rvParagraphs.layoutManager = layoutManager

        btnReaderBack.setOnClickListener { finish() }
        btnReaderVoices.setOnClickListener { VoiceManagerSheet.show(this, initialHindi = true) }
        btnReaderSettings.setOnClickListener { showControlsSheet() }

        btnQuickSpeed.setOnClickListener { showControlsSheet() }
        btnQuickVoices.setOnClickListener { VoiceManagerSheet.show(this, initialHindi = true) }
        btnQuickMode.setOnClickListener { cycleReadingMode() }
        btnQuickDisplay.setOnClickListener { showControlsSheet() }

        btnPlayPause.setOnClickListener {
            val st = PlaybackController.state.value
            if (st.bookId == bookId && PlaybackController.isServiceAlive) {
                AudiobookService.togglePlay(this)
            } else {
                AudiobookService.playBook(this, bookId, activeParaIdx)
            }
        }

        btnPrevPara.setOnClickListener {
            val st = PlaybackController.state.value
            if (st.bookId == bookId && PlaybackController.isServiceAlive) {
                AudiobookService.prevParagraph(this)
            } else {
                val target = (activeParaIdx - 1).coerceAtLeast(0)
                setLocalPosition(target, autoPlay = false)
            }
        }

        btnNextPara.setOnClickListener {
            val st = PlaybackController.state.value
            val maxIdx = ((bookRecord?.totalParagraphs ?: 1) - 1).coerceAtLeast(0)
            if (st.bookId == bookId && PlaybackController.isServiceAlive) {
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val incomingId = intent.getLongExtra(EXTRA_BOOK_ID, -1L)
        if (incomingId > 0L && incomingId != bookId) {
            bookId = incomingId
            loadBook()
        }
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
            layoutManager.scrollToPositionWithOffset(activeParaIdx, dp(24))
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
        layoutManager.scrollToPositionWithOffset(clamped, dp(32))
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
                    tvSleepBadge.text = "%d:%02d".format(Locale.US, m, s)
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
            layoutManager.scrollToPositionWithOffset(idx, dp(36))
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
        Toast.makeText(this, next.title, Toast.LENGTH_SHORT).show()
        AudiobookService.refreshSettings(this, retranslate = true)
    }

    private fun makeDockPillDrawable(fillColor: Int, strokeColor: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
            cornerRadius = radiusDp * resources.displayMetrics.density
        }
    }

    private fun applyReaderAppearance() {
        val theme = PrefsStore.getReaderTheme(this)
        val bgColor: Int
        val barColor: Int
        val surfColor: Int
        val borderColor: Int
        val textColor: Int
        val mutedColor: Int
        when (theme) {
            ReaderTheme.PAPER -> {
                bgColor = ContextCompat.getColor(this, R.color.theme_paper_bg)
                barColor = ContextCompat.getColor(this, R.color.theme_paper_bar)
                surfColor = ContextCompat.getColor(this, R.color.theme_paper_surface)
                borderColor = ContextCompat.getColor(this, R.color.theme_paper_border)
                textColor = ContextCompat.getColor(this, R.color.theme_paper_text)
                mutedColor = ContextCompat.getColor(this, R.color.theme_paper_muted)
            }
            ReaderTheme.DARK -> {
                bgColor = ContextCompat.getColor(this, R.color.theme_dark_bg)
                barColor = ContextCompat.getColor(this, R.color.theme_dark_bar)
                surfColor = ContextCompat.getColor(this, R.color.theme_dark_surface)
                borderColor = ContextCompat.getColor(this, R.color.theme_dark_border)
                textColor = ContextCompat.getColor(this, R.color.theme_dark_text)
                mutedColor = ContextCompat.getColor(this, R.color.theme_dark_muted)
            }
            ReaderTheme.LIGHT -> {
                bgColor = ContextCompat.getColor(this, R.color.theme_light_bg)
                barColor = ContextCompat.getColor(this, R.color.theme_light_bar)
                surfColor = ContextCompat.getColor(this, R.color.theme_light_surface)
                borderColor = ContextCompat.getColor(this, R.color.theme_light_border)
                textColor = ContextCompat.getColor(this, R.color.theme_light_text)
                mutedColor = ContextCompat.getColor(this, R.color.theme_light_muted)
            }
        }

        readerRoot.setBackgroundColor(bgColor)
        readerTopBar.setBackgroundColor(barColor)
        readerBottomDock.setBackgroundColor(barColor)
        readerTopDivider.setBackgroundColor(borderColor)
        readerDockDivider.setBackgroundColor(borderColor)

        tvReaderTitle.setTextColor(textColor)
        tvReaderStatus.setTextColor(mutedColor)
        tvParaCounter.setTextColor(mutedColor)

        val tint = ColorStateList.valueOf(textColor)
        ImageViewCompat.setImageTintList(btnReaderBack, tint)
        ImageViewCompat.setImageTintList(btnReaderVoices, tint)
        ImageViewCompat.setImageTintList(btnReaderSettings, tint)
        ImageViewCompat.setImageTintList(btnPrevPara, tint)
        ImageViewCompat.setImageTintList(btnNextPara, tint)

        btnPrevPara.background = makeDockPillDrawable(surfColor, borderColor, 99f)
        btnNextPara.background = makeDockPillDrawable(surfColor, borderColor, 99f)

        for (chip in listOf(btnQuickSpeed, btnQuickVoices, btnQuickMode, btnQuickDisplay)) {
            chip.background = makeDockPillDrawable(surfColor, borderColor, 10f)
            chip.setTextColor(textColor)
        }

        if (::paraAdapter.isInitialized) {
            paraAdapter.theme = theme
            paraAdapter.fontSizeSp = PrefsStore.getFontSizeSp(this)
            paraAdapter.notifyDataSetChanged()
        }
    }

    private fun showControlsSheet() {
        val sheet = BottomSheetDialog(this, R.style.Theme_VaniBook_BottomSheet)
        val v = LayoutInflater.from(this).inflate(R.layout.sheet_reader_controls, null)
        sheet.setContentView(v)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true

        v.findViewById<TextView>(R.id.btnCloseControls).setOnClickListener { sheet.dismiss() }

        val tvSpeedVal = v.findViewById<TextView>(R.id.tvSpeedVal)
        val seekSpeed = v.findViewById<SeekBar>(R.id.seekSpeed)
        val tvPitchVal = v.findViewById<TextView>(R.id.tvPitchVal)
        val seekPitch = v.findViewById<SeekBar>(R.id.seekPitch)
        val tvCurHindi = v.findViewById<TextView>(R.id.tvCurrentHindiVoice)
        val tvCurEnglish = v.findViewById<TextView>(R.id.tvCurrentEnglishVoice)
        val modeContainer = v.findViewById<LinearLayout>(R.id.modeOptionsContainer)
        val tvFontSizeVal = v.findViewById<TextView>(R.id.tvFontSizeVal)
        val seekFontSize = v.findViewById<SeekBar>(R.id.seekFontSize)

        val speedChips: List<Pair<Float, TextView>> = listOf(
            0.75f to v.findViewById(R.id.chipSpd075),
            1.0f to v.findViewById(R.id.chipSpd10),
            1.25f to v.findViewById(R.id.chipSpd125),
            1.5f to v.findViewById(R.id.chipSpd15),
            2.0f to v.findViewById(R.id.chipSpd20),
            2.5f to v.findViewById(R.id.chipSpd25),
            3.0f to v.findViewById(R.id.chipSpd30),
            4.0f to v.findViewById(R.id.chipSpd40)
        )

        val whiteColor = Color.WHITE
        val normalText = ContextCompat.getColor(this, R.color.vb_text)
        val mutedText = ContextCompat.getColor(this, R.color.vb_muted)
        val accentColor = ContextCompat.getColor(this, R.color.vb_accent)
        val borderColor = ContextCompat.getColor(this, R.color.vb_border)

        fun highlightSpeedChips(activeRate: Float) {
            for ((rateVal, chip) in speedChips) {
                val active = abs(activeRate - rateVal) < 0.03f
                chip.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip_idle)
                chip.setTextColor(if (active) whiteColor else normalText)
            }
        }

        fun applySpeed(rate: Float, updateSlider: Boolean) {
            val clamped = rate.coerceIn(0.5f, 4.0f)
            PrefsStore.setSpeechRate(this, clamped)
            val label = formatRate(clamped)
            tvSpeedVal.text = label
            btnQuickSpeed.text = label
            highlightSpeedChips(clamped)
            if (updateSlider) {
                seekSpeed.progress = ((clamped - 0.5f) * 10f).toInt().coerceIn(0, 35)
            }
            AudiobookService.refreshSettings(this, retranslate = false)
        }

        val curRate = PrefsStore.getSpeechRate(this)
        tvSpeedVal.text = formatRate(curRate)
        seekSpeed.progress = ((curRate - 0.5f) * 10f).toInt().coerceIn(0, 35)
        highlightSpeedChips(curRate)

        for ((rateVal, chip) in speedChips) {
            chip.setOnClickListener { applySpeed(rateVal, updateSlider = true) }
        }

        seekSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val rate = 0.5f + (progress / 10f)
                    tvSpeedVal.text = formatRate(rate)
                    highlightSpeedChips(rate)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val rate = 0.5f + ((sb?.progress ?: 5) / 10f)
                applySpeed(rate, updateSlider = false)
            }
        })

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

        // Current Android Voices summary + instant VoiceManagerSheet buttons
        fun refreshVoiceLabels() {
            val hiLabel = VoiceCatalog.friendlyVoiceName(PrefsStore.getHindiVoice(this), isHindi = true)
            val enLabel = VoiceCatalog.friendlyVoiceName(PrefsStore.getEnglishVoice(this), isHindi = false)
            tvCurHindi.text = "Hindi: $hiLabel"
            tvCurEnglish.text = "English: $enLabel"
        }
        refreshVoiceLabels()

        v.findViewById<TextView>(R.id.btnOpenHindiVoices).setOnClickListener {
            VoiceManagerSheet.show(this, initialHindi = true) { refreshVoiceLabels() }
        }
        v.findViewById<TextView>(R.id.btnOpenEnglishVoices).setOnClickListener {
            VoiceManagerSheet.show(this, initialHindi = false) { refreshVoiceLabels() }
        }

        // Clear Selectable Language & Offline Translation Mode Cards (Replaces ugly Spinner!)
        fun renderModeRows() {
            modeContainer.removeAllViews()
            val selected = PrefsStore.getReadingMode(this)
            val modes = ReadingMode.values()
            for ((idx, m) in modes.withIndex()) {
                val isSelected = (m == selected)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(if (isSelected) R.drawable.bg_option_row_active else R.drawable.bg_option_row_idle)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx < modes.lastIndex) bottomMargin = dp(8)
                    }
                }
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val titleTv = TextView(this).apply {
                    text = m.title
                    setTextColor(normalText)
                    textSize = 13.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
                val subTv = TextView(this).apply {
                    text = m.subtitle
                    setTextColor(mutedText)
                    textSize = 11.5f
                    setPadding(0, dp(2), 0, 0)
                }
                col.addView(titleTv)
                col.addView(subTv)
                row.addView(col)

                if (isSelected) {
                    val check = ImageView(this).apply {
                        setImageResource(R.drawable.ic_check)
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                            marginStart = dp(10)
                        }
                    }
                    row.addView(check)
                }

                row.setOnClickListener {
                    if (m != PrefsStore.getReadingMode(this)) {
                        PrefsStore.setReadingMode(this, m)
                        btnQuickMode.text = m.shortLabel
                        if (::paraAdapter.isInitialized) {
                            paraAdapter.readingMode = m
                            paraAdapter.notifyDataSetChanged()
                        }
                        AudiobookService.refreshSettings(this, retranslate = true)
                        renderModeRows()
                    }
                }
                modeContainer.addView(row)
            }
        }
        renderModeRows()

        // Theme Preview Cards with Clear Active Crimson Border
        val chipPaper = v.findViewById<TextView>(R.id.chipThemePaper)
        val chipDark = v.findViewById<TextView>(R.id.chipThemeDark)
        val chipLight = v.findViewById<TextView>(R.id.chipThemeLight)

        fun styleThemeChip(chip: TextView, fillHex: String, textHex: String, active: Boolean) {
            val gd = GradientDrawable().apply {
                setColor(Color.parseColor(fillHex))
                cornerRadius = dp(10).toFloat()
                setStroke(if (active) dp(2) else dp(1), if (active) accentColor else borderColor)
            }
            chip.background = gd
            chip.setTextColor(Color.parseColor(textHex))
        }

        fun refreshThemeChips() {
            val cur = PrefsStore.getReaderTheme(this)
            styleThemeChip(chipPaper, "#F5ECD7", "#2B2118", cur == ReaderTheme.PAPER)
            styleThemeChip(chipDark, "#111216", "#ECEEF2", cur == ReaderTheme.DARK)
            styleThemeChip(chipLight, "#FFFFFF", "#18181B", cur == ReaderTheme.LIGHT)
        }
        refreshThemeChips()

        chipPaper.setOnClickListener {
            PrefsStore.setReaderTheme(this, ReaderTheme.PAPER)
            applyReaderAppearance()
            refreshThemeChips()
        }
        chipDark.setOnClickListener {
            PrefsStore.setReaderTheme(this, ReaderTheme.DARK)
            applyReaderAppearance()
            refreshThemeChips()
        }
        chipLight.setOnClickListener {
            PrefsStore.setReaderTheme(this, ReaderTheme.LIGHT)
            applyReaderAppearance()
            refreshThemeChips()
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

        // Sleep Timer Chips with Active Highlight
        val sleepChips: List<Pair<Int, TextView>> = listOf(
            0 to v.findViewById(R.id.chipSleepOff),
            15 to v.findViewById(R.id.chipSleep15),
            30 to v.findViewById(R.id.chipSleep30),
            60 to v.findViewById(R.id.chipSleep60)
        )

        fun highlightSleepChips(activeMinutes: Int) {
            for ((mins, chip) in sleepChips) {
                val active = (mins == activeMinutes)
                chip.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip_idle)
                chip.setTextColor(if (active) whiteColor else normalText)
            }
        }

        val currentSleepMin = when {
            PlaybackController.state.value.sleepRemainingSec <= 0 -> 0
            PlaybackController.state.value.sleepRemainingSec <= 15 * 60 -> 15
            PlaybackController.state.value.sleepRemainingSec <= 30 * 60 -> 30
            else -> 60
        }
        highlightSleepChips(currentSleepMin)

        for ((mins, chip) in sleepChips) {
            chip.setOnClickListener {
                AudiobookService.setSleepTimer(this, mins)
                highlightSleepChips(mins)
                val msg = if (mins == 0) "Sleep timer turned off" else "Sleep timer: $mins minutes"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }

        sheet.show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatRate(rate: Float): String {
        val rounded = (rate * 100).toInt()
        return when {
            rounded % 100 == 0 -> "${rounded / 100}.0x"
            rounded % 10 == 0 -> "%.1fx".format(Locale.US, rate)
            else -> "%.2fx".format(Locale.US, rate)
        }
    }

    /**
     * Memory-safe batched SQLite RecyclerView adapter.
     * Supports unlimited paragraphs with 400-item LRU cache and 30-row batch prefetching.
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

        private fun getOrPrefetch(position: Int): ParagraphRecord? {
            cache.get(position)?.let { return it }
            val start = (position - 5).coerceAtLeast(0)
            val end = (position + 25).coerceAtMost((totalCount - 1).coerceAtLeast(0))
            val batch = db.getParagraphRange(bookId, start, end)
            for (rec in batch) {
                cache.put(rec.idx, rec)
            }
            return cache.get(position)
        }

        override fun getItemCount(): Int = totalCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_paragraph, parent, false)
            return Holder(v)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val record = getOrPrefetch(position)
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

            // Accurate PDF page marker (works scrolling both down AND up)
            val pageNum = record?.pageNum ?: 0
            val prevPage = if (position > 0) getOrPrefetch(position - 1)?.pageNum ?: 0 else 0
            if (pageNum > 0 && (position == 0 || prevPage != pageNum)) {
                holder.tvPageLabel.visibility = View.VISIBLE
                holder.tvPageLabel.text = "Page $pageNum"
                holder.tvPageLabel.setTextColor(mutedColor)
            } else {
                holder.tvPageLabel.visibility = View.GONE
            }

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
