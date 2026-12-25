package com.himproduction.vanibook

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat

class MainActivity : AppCompatActivity() {

    private lateinit var rvBooks: RecyclerView
    private lateinit var emptyLibraryView: LinearLayout
    private lateinit var tvLibraryCount: TextView
    private lateinit var etSearchBooks: EditText
    private lateinit var importOverlay: LinearLayout
    private lateinit var tvImportStatus: TextView
    private lateinit var splashOverlay: LinearLayout
    private lateinit var miniPlayerBar: LinearLayout
    private lateinit var tvMiniTitle: TextView
    private lateinit var tvMiniSubtitle: TextView
    private lateinit var btnMiniPlayPause: ImageButton

    private val adapter = BookListAdapter(
        onOpen = { book -> openReader(book.id) },
        onRename = { book -> showRenameDialog(book) },
        onDelete = { book -> confirmDeleteBook(book) }
    )

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    private val docPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importFileUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val mainRoot = findViewById<LinearLayout>(R.id.mainContentRoot)
        val basePadH = (16 * resources.displayMetrics.density).toInt()
        val basePadV = (14 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(mainRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(basePadH, basePadV + bars.top, basePadH, basePadV + bars.bottom)
            insets
        }

        rvBooks = findViewById(R.id.rvBooks)
        emptyLibraryView = findViewById(R.id.emptyLibraryView)
        tvLibraryCount = findViewById(R.id.tvLibraryCount)
        etSearchBooks = findViewById(R.id.etSearchBooks)
        importOverlay = findViewById(R.id.importOverlay)
        tvImportStatus = findViewById(R.id.tvImportStatus)
        splashOverlay = findViewById(R.id.splashOverlay)
        miniPlayerBar = findViewById(R.id.miniPlayerBar)
        tvMiniTitle = findViewById(R.id.tvMiniTitle)
        tvMiniSubtitle = findViewById(R.id.tvMiniSubtitle)
        btnMiniPlayPause = findViewById(R.id.btnMiniPlayPause)

        rvBooks.layoutManager = LinearLayoutManager(this)
        rvBooks.adapter = adapter

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        findViewById<View>(R.id.btnPasteText).setOnClickListener { showPasteTextDialog() }
        findViewById<View>(R.id.btnImportDoc).setOnClickListener { launchDocPicker() }
        findViewById<View>(R.id.btnTopVoices).setOnClickListener {
            VoiceManagerSheet.show(this, initialHindi = true)
        }

        miniPlayerBar.setOnClickListener {
            val activeId = PlaybackController.state.value.bookId
            if (activeId > 0L) openReader(activeId)
        }
        btnMiniPlayPause.setOnClickListener {
            AudiobookService.togglePlay(this)
        }

        etSearchBooks.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                loadLibrary(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        observePlaybackMiniBar()
        runSmoothSplash()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        loadLibrary(etSearchBooks.text?.toString().orEmpty())
    }

    private fun runSmoothSplash() {
        if (hasShownSplash) {
            splashOverlay.visibility = View.GONE
            return
        }
        hasShownSplash = true
        try {
            val mp = MediaPlayer.create(this, R.raw.intro_chime)
            mp?.setOnCompletionListener { it.release() }
            mp?.start()
        } catch (_: Exception) {}

        splashOverlay.setOnClickListener { dismissSplash() }
        lifecycleScope.launch {
            delay(1300L)
            dismissSplash()
        }
    }

    private fun dismissSplash() {
        if (splashOverlay.visibility != View.VISIBLE) return
        splashOverlay.animate()
            .alpha(0f)
            .setDuration(350L)
            .withEndAction { splashOverlay.visibility = View.GONE }
            .start()
    }

    private fun handleIncomingIntent(inIntent: Intent?) {
        val action = inIntent?.action ?: return
        if (action == Intent.ACTION_SEND && inIntent.type == "text/plain") {
            val shared = inIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
            if (shared.isNotEmpty()) {
                val subject = inIntent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
                importRawText(subject, shared)
            }
        } else if (action == Intent.ACTION_VIEW) {
            val uri = inIntent.data
            if (uri != null) {
                importFileUri(uri)
            }
        }
    }

    private fun launchDocPicker() {
        docPickerLauncher.launch(
            arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/msword",
                "text/plain",
                "*/*"
            )
        )
    }

    private fun showPasteTextDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_paste_text, null)
        val etTitle = view.findViewById<EditText>(R.id.etPasteTitle)
        val etBody = view.findViewById<EditText>(R.id.etPasteBody)
        val tvStats = view.findViewById<TextView>(R.id.tvPasteStats)
        val btnPaste = view.findViewById<Button>(R.id.btnPasteClipboard)

        etBody.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val words = TextChunker.countWords(s?.toString().orEmpty())
                tvStats.text = "${NumberFormat.getIntegerInstance().format(words)} words"
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnPaste.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            val text = if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
            } else ""
            if (text.isBlank()) {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            } else {
                etBody.setText(text)
                etBody.setSelection(text.length)
            }
        }

        AlertDialog.Builder(this)
            .setView(view)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create Book & Read") { _, _ ->
                val title = etTitle.text?.toString().orEmpty()
                val body = etBody.text?.toString().orEmpty()
                if (body.isBlank()) {
                    Toast.makeText(this, "Please paste or type some text first", Toast.LENGTH_SHORT).show()
                } else {
                    importRawText(title, body)
                }
            }
            .show()
    }

    private fun importRawText(title: String, body: String) {
        importOverlay.visibility = View.VISIBLE
        tvImportStatus.text = "Saving unlimited book to library…"
        lifecycleScope.launch {
            val res = DocumentImporter.importPlainText(this@MainActivity, title, body) { msg ->
                runOnUiThread { tvImportStatus.text = msg }
            }
            importOverlay.visibility = View.GONE
            res.onSuccess { bookId ->
                loadLibrary(etSearchBooks.text?.toString().orEmpty())
                openReader(bookId)
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, err.message ?: "Import failed", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun importFileUri(uri: Uri) {
        importOverlay.visibility = View.VISIBLE
        tvImportStatus.text = "Opening document…"
        lifecycleScope.launch {
            val res = DocumentImporter.importDocumentUri(this@MainActivity, uri) { msg ->
                runOnUiThread { tvImportStatus.text = msg }
            }
            importOverlay.visibility = View.GONE
            res.onSuccess { bookId ->
                loadLibrary(etSearchBooks.text?.toString().orEmpty())
                openReader(bookId)
            }.onFailure { err ->
                Toast.makeText(
                    this@MainActivity,
                    err.message ?: "Could not read file",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun loadLibrary(query: String) {
        lifecycleScope.launch {
            val books = withContext(Dispatchers.IO) {
                BookDatabase.get(applicationContext).listBooks(query)
            }
            adapter.submit(books)
            tvLibraryCount.text = "Your Library (${books.size})"
            if (books.isEmpty()) {
                rvBooks.visibility = View.GONE
                emptyLibraryView.visibility = View.VISIBLE
            } else {
                rvBooks.visibility = View.VISIBLE
                emptyLibraryView.visibility = View.GONE
            }
        }
    }

    private fun showRenameDialog(book: BookRecord) {
        val pad = (18 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            setText(book.title)
            setSelection(book.title.length)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.vb_text))
            setBackgroundResource(R.drawable.bg_input)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val box = LinearLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle("Rename Book")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text?.toString()?.trim().orEmpty()
                if (newName.isNotEmpty()) {
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            BookDatabase.get(applicationContext).renameBook(book.id, newName)
                        }
                        loadLibrary(etSearchBooks.text?.toString().orEmpty())
                    }
                }
            }
            .show()
    }

    private fun confirmDeleteBook(book: BookRecord) {
        AlertDialog.Builder(this)
            .setTitle("Delete Book?")
            .setMessage("Remove \"${book.title}\" from your library?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                AudiobookService.stopIfPlayingBook(this, book.id)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        BookDatabase.get(applicationContext).deleteBook(book.id)
                    }
                    loadLibrary(etSearchBooks.text?.toString().orEmpty())
                }
            }
            .show()
    }

    private fun openReader(bookId: Long) {
        startActivity(
            Intent(this, ReaderActivity::class.java).apply {
                putExtra(ReaderActivity.EXTRA_BOOK_ID, bookId)
            }
        )
    }

    private fun observePlaybackMiniBar() {
        lifecycleScope.launch {
            PlaybackController.state.collect { st ->
                if (st.bookId > 0L && st.totalParagraphs > 0) {
                    miniPlayerBar.visibility = View.VISIBLE
                    tvMiniTitle.text = st.bookTitle
                    tvMiniSubtitle.text = st.statusText
                    btnMiniPlayPause.setImageResource(
                        if (st.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    )
                } else {
                    miniPlayerBar.visibility = View.GONE
                }
            }
        }
    }

    private class BookListAdapter(
        private val onOpen: (BookRecord) -> Unit,
        private val onRename: (BookRecord) -> Unit,
        private val onDelete: (BookRecord) -> Unit
    ) : RecyclerView.Adapter<BookListAdapter.Holder>() {

        private val items = ArrayList<BookRecord>()

        fun submit(list: List<BookRecord>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_book, parent, false)
            return Holder(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val book = items[position]
            val nf = NumberFormat.getIntegerInstance()
            val pct = book.progressPercent()
            holder.tvBadge.text = book.sourceType
            holder.tvMeta.text = "${nf.format(book.wordCount)} words · ${nf.format(book.totalParagraphs)} paras"
            holder.tvTitle.text = book.title
            holder.pbProgress.progress = pct
            holder.tvPct.text = "$pct%"
            holder.itemView.setOnClickListener { onOpen(book) }
            holder.btnRename.setOnClickListener { onRename(book) }
            holder.btnDelete.setOnClickListener { onDelete(book) }
        }

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val tvBadge: TextView = v.findViewById(R.id.tvBookTypeBadge)
            val tvMeta: TextView = v.findViewById(R.id.tvBookMeta)
            val tvTitle: TextView = v.findViewById(R.id.tvBookTitle)
            val pbProgress: ProgressBar = v.findViewById(R.id.pbBookProgress)
            val tvPct: TextView = v.findViewById(R.id.tvBookProgressPct)
            val btnRename: ImageButton = v.findViewById(R.id.btnRenameBook)
            val btnDelete: ImageButton = v.findViewById(R.id.btnDeleteBook)
        }
    }

    companion object {
        private var hasShownSplash = false
    }
}
