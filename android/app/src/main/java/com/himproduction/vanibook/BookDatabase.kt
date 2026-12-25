package com.himproduction.vanibook

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class BookRecord(
    val id: Long,
    val title: String,
    val sourceType: String,
    val totalParagraphs: Int,
    val wordCount: Int,
    val currentParagraph: Int,
    val updatedAt: Long
) {
    fun progressPercent(): Int {
        if (totalParagraphs <= 1) return if (currentParagraph > 0) 100 else 0
        return ((currentParagraph * 100) / (totalParagraphs - 1)).coerceIn(0, 100)
    }
}

data class ParagraphRecord(
    val idx: Int,
    val text: String,
    val pageNum: Int,
    val translatedEn: String?,
    val translatedHi: String?
)

class BookDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE books (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                source_type TEXT NOT NULL,
                total_paragraphs INTEGER NOT NULL DEFAULT 0,
                word_count INTEGER NOT NULL DEFAULT 0,
                current_paragraph INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE paragraphs (
                book_id INTEGER NOT NULL,
                idx INTEGER NOT NULL,
                text_content TEXT NOT NULL,
                page_num INTEGER NOT NULL DEFAULT 0,
                translated_en TEXT,
                translated_hi TEXT,
                PRIMARY KEY (book_id, idx),
                FOREIGN KEY (book_id) REFERENCES books(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 schema
    }

    fun createEmptyBook(title: String, sourceType: String): Long {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("title", title)
            put("source_type", sourceType)
            put("total_paragraphs", 0)
            put("word_count", 0)
            put("current_paragraph", 0)
            put("created_at", now)
            put("updated_at", now)
        }
        return writableDatabase.insert("books", null, cv)
    }

    fun insertParagraphBatch(bookId: Long, startIdx: Int, items: List<Pair<String, Int>>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                "INSERT INTO paragraphs (book_id, idx, text_content, page_num) VALUES (?, ?, ?, ?)"
            )
            var idx = startIdx
            for ((text, pageNum) in items) {
                stmt.clearBindings()
                stmt.bindLong(1, bookId)
                stmt.bindLong(2, idx.toLong())
                stmt.bindString(3, text)
                stmt.bindLong(4, pageNum.toLong())
                stmt.executeInsert()
                idx++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun finalizeBookMeta(bookId: Long, totalParagraphs: Int, wordCount: Int) {
        val cv = ContentValues().apply {
            put("total_paragraphs", totalParagraphs)
            put("word_count", wordCount)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("books", cv, "id = ?", arrayOf(bookId.toString()))
    }

    fun renameBook(bookId: Long, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val cv = ContentValues().apply {
            put("title", clean)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("books", cv, "id = ?", arrayOf(bookId.toString()))
    }

    fun updateReadingPosition(bookId: Long, paragraphIdx: Int) {
        val cv = ContentValues().apply {
            put("current_paragraph", paragraphIdx)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("books", cv, "id = ?", arrayOf(bookId.toString()))
    }

    fun saveTranslation(bookId: Long, idx: Int, toEnglish: Boolean, translated: String) {
        val col = if (toEnglish) "translated_en" else "translated_hi"
        val cv = ContentValues().apply { put(col, translated) }
        writableDatabase.update(
            "paragraphs",
            cv,
            "book_id = ? AND idx = ?",
            arrayOf(bookId.toString(), idx.toString())
        )
    }

    fun deleteBook(bookId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("paragraphs", "book_id = ?", arrayOf(bookId.toString()))
            db.delete("books", "id = ?", arrayOf(bookId.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getBook(bookId: Long): BookRecord? {
        readableDatabase.rawQuery(
            "SELECT id, title, source_type, total_paragraphs, word_count, current_paragraph, updated_at FROM books WHERE id = ?",
            arrayOf(bookId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return BookRecord(
                id = c.getLong(0),
                title = c.getString(1),
                sourceType = c.getString(2),
                totalParagraphs = c.getInt(3),
                wordCount = c.getInt(4),
                currentParagraph = c.getInt(5),
                updatedAt = c.getLong(6)
            )
        }
    }

    fun listBooks(searchQuery: String = ""): List<BookRecord> {
        val out = ArrayList<BookRecord>()
        val clean = searchQuery.trim()
        val cursor = if (clean.isEmpty()) {
            readableDatabase.rawQuery(
                "SELECT id, title, source_type, total_paragraphs, word_count, current_paragraph, updated_at FROM books ORDER BY updated_at DESC",
                null
            )
        } else {
            readableDatabase.rawQuery(
                "SELECT id, title, source_type, total_paragraphs, word_count, current_paragraph, updated_at FROM books WHERE title LIKE ? ORDER BY updated_at DESC",
                arrayOf("%$clean%")
            )
        }
        cursor.use { c ->
            while (c.moveToNext()) {
                out.add(
                    BookRecord(
                        id = c.getLong(0),
                        title = c.getString(1),
                        sourceType = c.getString(2),
                        totalParagraphs = c.getInt(3),
                        wordCount = c.getInt(4),
                        currentParagraph = c.getInt(5),
                        updatedAt = c.getLong(6)
                    )
                )
            }
        }
        return out
    }

    fun getParagraph(bookId: Long, idx: Int): ParagraphRecord? {
        readableDatabase.rawQuery(
            "SELECT idx, text_content, page_num, translated_en, translated_hi FROM paragraphs WHERE book_id = ? AND idx = ?",
            arrayOf(bookId.toString(), idx.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ParagraphRecord(
                idx = c.getInt(0),
                text = c.getString(1),
                pageNum = c.getInt(2),
                translatedEn = if (c.isNull(3)) null else c.getString(3),
                translatedHi = if (c.isNull(4)) null else c.getString(4)
            )
        }
    }

    fun getParagraphRange(bookId: Long, startIdx: Int, endIdxInclusive: Int): List<ParagraphRecord> {
        val out = ArrayList<ParagraphRecord>()
        readableDatabase.rawQuery(
            "SELECT idx, text_content, page_num, translated_en, translated_hi FROM paragraphs WHERE book_id = ? AND idx BETWEEN ? AND ? ORDER BY idx ASC",
            arrayOf(bookId.toString(), startIdx.toString(), endIdxInclusive.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ParagraphRecord(
                        idx = c.getInt(0),
                        text = c.getString(1),
                        pageNum = c.getInt(2),
                        translatedEn = if (c.isNull(3)) null else c.getString(3),
                        translatedHi = if (c.isNull(4)) null else c.getString(4)
                    )
                )
            }
        }
        return out
    }

    companion object {
        private const val DB_NAME = "vanibook_library.db"
        private const val DB_VERSION = 1

        @Volatile
        private var instance: BookDatabase? = null

        fun get(context: Context): BookDatabase {
            return instance ?: synchronized(this) {
                instance ?: BookDatabase(context.applicationContext).also { instance = it }
            }
        }
    }
}
