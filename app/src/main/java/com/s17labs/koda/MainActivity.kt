package com.s17labs.koda

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.s17labs.koda.editor.TextStats
import com.s17labs.koda.editor.UndoHistory
import com.s17labs.koda.io.DocumentIo
import com.s17labs.koda.io.FileAccess
import com.s17labs.koda.model.KodaMenuItem
import com.s17labs.koda.model.OpenFile
import com.s17labs.koda.model.SessionState
import com.s17labs.koda.session.AndroidPrefsStore
import com.s17labs.koda.session.LastFileRecord
import com.s17labs.koda.session.PersistResult
import com.s17labs.koda.session.SessionStore
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var textEditor: EditText
    private lateinit var editorContainer: LinearLayout
    private lateinit var editorScrollView: EditorScrollView
    private lateinit var textEmptyState: TextView
    private lateinit var startPage: View
    private lateinit var tabContainer: LinearLayout
    private lateinit var tabScrollView: HorizontalScrollView
    private lateinit var toolbarTitle: TextView
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var sessionStore: SessionStore
    private lateinit var documentIo: DocumentIo

    private val openFiles = mutableListOf<OpenFile>()
    private var currentFile: OpenFile? = null
    private var savedLanguage: String = ""
    private var discardSessionOnExit = false
    private val histories = mutableMapOf<String, UndoHistory>()
    private var applyingHistory = false
    private var lastKnownText = ""
    private var lastCursor = 0
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val persistExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val persistSessionTask = Runnable { persistSessionNow(showError = true) }
    private val refreshChromeTask = Runnable {
        updateStatusBar()
        updateLineNumbers()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("koda_prefs", Context.MODE_PRIVATE)
        sessionStore = SessionStore(filesDir, AndroidPrefsStore(prefs))
        documentIo = DocumentIo(contentResolver)

        savedLanguage = prefs.getString("language", "English") ?: "English"
        applyLocale()

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applySettings()

        setupViews()
        setupEditor()
        setupTabs()
        setupMenu()
        setupFindReplace()
        setupUndoRedo()
        setupEditorExtras()

        val migrated = sessionStore.migrateIfNeeded()
        if (!migrated.ok) {
            reportPersistFailure(migrated)
        }

        val recreated = savedInstanceState != null
        val restoredSession = if (recreated) restoreSession() else false
        if (recreated) {
            DebugLog.i("onCreate: recreated, restoredSession=$restoredSession")
            consumeIntentData(intent)
        }

        val incomingUri = if (recreated) null else intent?.data
        val openedFromIntent = incomingUri != null
        if (incomingUri != null) {
            DebugLog.intent("Opening file from intent", incomingUri.toString())
            restorePreviousUnsavedSession()
            openFileFromUri(incomingUri)
            consumeIntentData(intent)
        } else if (!recreated && intent?.action != null) {
            DebugLog.w("Intent received but no data: action=${intent?.action}")
            updateTabBarVisibility()
        }

        val openLastEnabled = prefs.getBoolean("open_last", false)
        val openNewEnabled = prefs.getBoolean("open_new", true)
        DebugLog.i("onCreate: openLastEnabled=$openLastEnabled, openNewEnabled=$openNewEnabled, openedFromIntent=$openedFromIntent, restoredSession=$restoredSession")

        val restoredUnsaved = if (!recreated && !openedFromIntent) restorePreviousUnsavedSession() else false
        if (!restoredSession && !openedFromIntent && !restoredUnsaved) {
            var newFile: OpenFile? = null

            if (openNewEnabled) {
                newFile = OpenFile()
                openFiles.add(newFile)
                addTab(newFile)
            }

            if (openLastEnabled) {
                openLastFile(activate = !openNewEnabled)
            }

            if (openNewEnabled && newFile != null) {
                switchToFile(newFile)
                DebugLog.i("switchToFile newFile")
            }

            if (openNewEnabled || openLastEnabled) {
                updateTabBarVisibility()
                showStartPage()
                return
            }
        }

        updateTabBarVisibility()
        showStartPage()
    }

    override fun onResume() {
        super.onResume()

        val currentLang = prefs.getString("language", "English") ?: "English"
        if (savedLanguage != currentLang) {
            savedLanguage = currentLang
            recreate()
            return
        }

        applySettings()
        applyEditorSettings()
        showStartPage()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val uri = intent.data
        if (uri != null) {
            DebugLog.intent("Opening file from new intent (app running)", uri.toString())
            openFileFromUri(uri)
            consumeIntentData(intent)
        } else {
            DebugLog.w("New intent received but no data: action=${intent.action}")
        }
    }

    private fun consumeIntentData(source: Intent?) {
        if (source == null) return
        val consumed = Intent(source).apply {
            data = null
            clipData = null
        }
        setIntent(consumed)
    }

    private fun applySettings() {
        if (prefs.getBoolean("wake_lock", false)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyLocale() {
        val language = prefs.getString("language", "English")
        val locale = when (language) {
            "Slovak" -> Locale("sk")
            else -> Locale.ENGLISH
        }

        val currentLocale = resources.configuration.locales[0]
        if (currentLocale.language != locale.language) {
            Locale.setDefault(locale)
            val config = Configuration(resources.configuration)
            config.setLocale(locale)
            resources.updateConfiguration(config, resources.displayMetrics)
        }
    }

    private fun openDefaultFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_SAVE_DEFAULT_FOLDER)
    }

    private fun openDirectoryPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_SAVE_DIRECTORY)
    }

    private fun applyEditorSettings() {
        val fontType = when (prefs.getString("font", "Monospace")) {
            "Serif" -> Typeface.SERIF
            "Sans Serif" -> Typeface.SANS_SERIF
            else -> Typeface.MONOSPACE
        }

        val fontSize = prefs.getString("font_size", "M")
        val fontSizeSp = when (fontSize) {
            "XS" -> 10f
            "S" -> 12f
            "M" -> 14f
            "ML" -> 16f
            "L" -> 18f
            "XL" -> 22f
            else -> 14f
        }

        textEditor.typeface = fontType
        textEditor.textSize = fontSizeSp

        val wrapLines = prefs.getBoolean("wrap_lines", true)
        applyWrapLinesSetting(wrapLines)
        if (::textEditor.isInitialized) updateLineNumbers()
    }

    private fun applyWrapLinesSetting(wrapLines: Boolean) {
        editorScrollView.wrapLines = wrapLines
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (openFiles.any { it.isModified }) {
            handleExit()
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        snapshotCurrentEditor()
        if (!discardSessionOnExit) {
            persistSessionNow(showError = true, wait = true)
        }
        if (prefs.getBoolean("auto_save", false)) {
            saveAllModifiedFiles()
        }
    }

    override fun onStop() {
        super.onStop()
        if (discardSessionOnExit) {
            sessionStore.clearSession()
            sessionStore.clearLastFile()
            return
        }
        snapshotCurrentEditor()
        saveLastFile()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(persistSessionTask)
        mainHandler.removeCallbacks(refreshChromeTask)
        ioExecutor.shutdown()
        persistExecutor.shutdown()
        super.onDestroy()
    }

    private fun snapshotCurrentEditor() {
        currentFile?.let { file ->
            file.content = textEditor.text.toString()
            file.isModified = file.content != file.originalContent
        }
    }

    private fun restoreSession(): Boolean {
        val session = sessionStore.loadSession() ?: return false
        restoreSessionFiles(session)
        return true
    }

    private fun restorePreviousUnsavedSession(): Boolean {
        val savedSession = sessionStore.loadSession()
        if (savedSession != null && savedSession.hasUnsavedChanges) {
            restoreSessionFiles(savedSession)
            schedulePersistSession()
            DebugLog.i("Restored previous unsaved session: tabs=${savedSession.files.size}, active=${savedSession.activeIndex}")
            return true
        }

        val lastFile = sessionStore.loadLastFile() ?: return false
        if (!lastFile.hasUnsavedChanges) return false
        val restored = OpenFile(
            name = lastFile.name,
            path = lastFile.path,
            content = lastFile.unsavedContent ?: "",
            originalContent = lastFile.originalContent ?: "",
            isModified = true,
            isNew = lastFile.path.isNullOrEmpty()
        )
        openFiles.add(restored)
        addTab(restored)
        schedulePersistSession()
        DebugLog.i("Restored previous unsaved last file: name=${lastFile.name}")
        return true
    }

    private fun restoreSessionFiles(session: SessionState) {
        openFiles.clear()
        histories.clear()
        tabContainer.removeAllViews()
        for (file in session.files) {
            openFiles.add(file)
            addTab(file)
        }
        val active = openFiles.getOrNull(session.activeIndex) ?: openFiles.firstOrNull()
        if (active != null) {
            switchToFile(active)
        } else {
            currentFile = null
            textEditor.setText("")
        }
    }

    private fun schedulePersistSession() {
        mainHandler.removeCallbacks(persistSessionTask)
        mainHandler.postDelayed(persistSessionTask, 400)
    }

    private fun persistSessionNow(showError: Boolean, wait: Boolean = false) {
        snapshotCurrentEditor()
        val session = SessionState(
            files = openFiles.toList(),
            activeIndex = currentFile?.let { openFiles.indexOf(it) } ?: -1
        )
        val task = persistExecutor.submit<PersistResult> { sessionStore.saveSession(session) }
        if (wait) {
            val result = try {
                task.get(4, TimeUnit.SECONDS)
            } catch (e: Exception) {
                PersistResult.failure(e.message ?: "Could not save the session")
            }
            if (!result.ok && showError) reportPersistFailure(result)
        } else {
            persistExecutor.execute {
                val result = try {
                    task.get()
                } catch (e: Exception) {
                    PersistResult.failure(e.message ?: "Could not save the session")
                }
                if (!result.ok && showError) {
                    runOnUiThread { reportPersistFailure(result) }
                }
            }
        }
    }

    private fun reportPersistFailure(result: PersistResult) {
        DebugLog.e("Session persist failed: ${result.error}")
        Toast.makeText(this, getString(R.string.session_save_failed, result.error ?: ""), Toast.LENGTH_LONG).show()
    }

    private fun saveLastFile() {
        currentFile?.let { file ->
            if (!file.isNew && file.path != null) {
                file.content = textEditor.text.toString()
                persistExecutor.execute {
                    val result = sessionStore.saveLastFile(
                        LastFileRecord(
                            name = file.name,
                            path = file.path,
                            unsavedContent = if (file.isModified) file.content else null,
                            originalContent = if (file.isModified) file.originalContent else null
                        )
                    )
                    if (!result.ok) runOnUiThread { reportPersistFailure(result) }
                }
            }
        }
    }

    private fun saveAllModifiedFiles() {
        for (file in openFiles) {
            if (file.isModified && !file.isNew && file.path != null) {
                writeToFile(file, showToast = false, checkExternalChange = false) { }
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_new -> {
                newFile()
                true
            }
            R.id.action_open -> {
                openFile()
                true
            }
            R.id.action_save -> {
                saveCurrentFile()
                true
            }
            R.id.action_save_as -> {
                saveFileAs()
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.action_exit -> {
                handleExit()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun setupViews() {
        textEditor = findViewById(R.id.textEditor)
        editorContainer = findViewById(R.id.editorContainer)
        textEmptyState = findViewById(R.id.textEmptyState)
        startPage = findViewById(R.id.startPage)
        tabContainer = findViewById(R.id.tabContainer)
        tabScrollView = findViewById(R.id.tabScrollView)
        toolbarTitle = findViewById(R.id.toolbarTitle)
        editorScrollView = findViewById(R.id.editorScrollView)
        textEditor.isVerticalScrollBarEnabled = false
        textEditor.isHorizontalScrollBarEnabled = false
        textEditor.overScrollMode = View.OVER_SCROLL_NEVER
        textEditor.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) updateLineNumbers()
        }

        setupStartPage()
        applyEditorSettings()
    }

    private fun setupStartPage() {
        startPage.findViewById<LinearLayout>(R.id.btnNewFile).setOnClickListener {
            hideStartPage()
            newFile()
            updateTabBarVisibility()
        }

        startPage.findViewById<LinearLayout>(R.id.btnOpenFile).setOnClickListener {
            hideStartPage()
            openFile()
        }

        startPage.findViewById<LinearLayout>(R.id.btnOpenMultiple).setOnClickListener {
            hideStartPage()
            openMultipleFiles()
        }

        startPage.findViewById<LinearLayout>(R.id.btnOpenLast).setOnClickListener {
            if (!prefs.getBoolean("open_last", false)) {
                return@setOnClickListener
            }
            hideStartPage()
            openLastFile(activate = true)
        }
    }

    private fun hideStartPage() {
        startPage.visibility = View.GONE
        toolbarTitle.visibility = View.VISIBLE
    }

    private fun setupEditor() {
        textEditor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                lastCursor = textEditor.selectionStart.coerceAtLeast(0)
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                currentFile?.let { file ->
                    val newContent = s?.toString() ?: ""
                    file.content = newContent
                    file.isModified = newContent != file.originalContent
                    updateTabTitle(file)
                    if (!applyingHistory && newContent != lastKnownText) {
                        historyFor(file).record(
                            lastKnownText,
                            newContent,
                            lastCursor,
                            textEditor.selectionStart.coerceAtLeast(0),
                            System.currentTimeMillis()
                        )
                    }
                    lastKnownText = newContent
                    scheduleChromeRefresh()
                    schedulePersistSession()
                }
            }
        })
    }

    private fun setupTabs() {
    }

    private fun showCustomMenu(anchorView: View) {
        val menuItems = listOf(
            KodaMenuItem(1, getString(R.string.menu_new), R.drawable.ic_menu_new) {
                hideStartPage()
                newFile()
            },
            KodaMenuItem(2, getString(R.string.menu_open), R.drawable.ic_menu_folder) {
                hideStartPage()
                openFile()
            },
            KodaMenuItem(7, getString(R.string.menu_open_multiple), R.drawable.ic_menu_folder) {
                hideStartPage()
                openMultipleFiles()
            },
            KodaMenuItem(3, getString(R.string.menu_save), R.drawable.ic_menu_save) { saveCurrentFile() },
            KodaMenuItem(4, getString(R.string.menu_save_as), R.drawable.ic_menu_save_as) { saveFileAs() },
            KodaMenuItem(9, getString(R.string.menu_recent), R.drawable.ic_menu_folder) { showRecentFiles() },
            KodaMenuItem(5, getString(R.string.menu_settings), R.drawable.ic_menu_settings) { startActivity(Intent(this, SettingsActivity::class.java)) },
            KodaMenuItem(6, getString(R.string.menu_exit), R.drawable.ic_menu_exit) { handleExit() }
        )

        showMenuPopup(anchorView, menuItems)
    }

    private fun showMenuPopup(anchorView: View, menuItems: List<KodaMenuItem>, enabled: List<Boolean> = menuItems.map { true }) {
        val popupView = layoutInflater.inflate(R.layout.popup_menu, null)
        val container = popupView.findViewById<LinearLayout>(R.id.customMenuContainer)
        for ((index, item) in menuItems.withIndex()) {
            val itemView = layoutInflater.inflate(R.layout.menu_item, container, false)
            itemView.findViewById<ImageView>(R.id.menuIcon).setImageResource(item.icon)
            itemView.findViewById<TextView>(R.id.menuText).text = item.title
            itemView.alpha = if (enabled[index]) 1f else 0.35f
            itemView.setOnClickListener {
                customMenuPopupWindow?.dismiss()
                if (enabled[index]) item.action()
            }
            container.addView(itemView)
        }

        val popupWindow = PopupWindow(popupView, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, true)
        popupWindow.setBackgroundDrawable(null)
        popupWindow.isFocusable = true
        popupWindow.elevation = 8f
        popupWindow.showAtLocation(anchorView, android.view.Gravity.TOP or android.view.Gravity.END, 16, anchorView.height + 8)
        customMenuPopupWindow = popupWindow
        popupWindow.setOnDismissListener { customMenuPopupWindow = null }
    }

    private var customMenuPopupWindow: PopupWindow? = null

    private fun toggleFindReplace() {
        val bar = findViewById<View>(R.id.findReplaceBar)
        if (bar.visibility == View.VISIBLE) {
            bar.visibility = View.GONE
        } else {
            bar.visibility = View.VISIBLE
            val sel = textEditor.text.substring(textEditor.selectionStart.coerceAtLeast(0), textEditor.selectionEnd.coerceAtLeast(0))
            val input = findViewById<EditText>(R.id.findInput)
            if (sel.isNotEmpty() && !sel.contains("\n")) input.setText(sel)
            input.requestFocus(); input.selectAll()
            updateFindCount()
        }
    }

    private fun updateFindCount() {
        val q = findViewById<EditText>(R.id.findInput).text.toString()
        val n = FindReplace.count(textEditor.text.toString(), q)
        val fc = findViewById<TextView>(R.id.findCount); fc.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE; fc.text = getString(R.string.find_matches, n)
    }

    private fun findNextMatch() {
        val q = findViewById<EditText>(R.id.findInput).text.toString()
        val text = textEditor.text.toString()
        val from = textEditor.selectionEnd.coerceAtLeast(0)
        val i = FindReplace.findNext(text, q, from)
        if (i < 0) { Toast.makeText(this, R.string.find_no_matches, Toast.LENGTH_SHORT).show(); return }
        textEditor.requestFocus()
        textEditor.setSelection(i, i + q.length)
        updateFindCount()
    }

    private fun setupFindReplace() {
        findViewById<ImageButton>(R.id.findClose).setOnClickListener { toggleFindReplace() }
        findViewById<Button>(R.id.btnFindNext).setOnClickListener { findNextMatch() }
        findViewById<EditText>(R.id.findInput).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { updateFindCount() }
        })
        findViewById<Button>(R.id.btnReplace).setOnClickListener {
            val q = findViewById<EditText>(R.id.findInput).text.toString()
            val r = findViewById<EditText>(R.id.replaceInput).text.toString()
            val start = textEditor.selectionStart; val end = textEditor.selectionEnd
            val sel = if (start >= 0 && end > start) textEditor.text.substring(start, end) else ""
            if (q.isNotEmpty() && sel.equals(q, ignoreCase = true)) {
                textEditor.text.replace(start, end, r)
                textEditor.setSelection(start + r.length)
            }
            findNextMatch()
        }
        findViewById<Button>(R.id.btnReplaceAll).setOnClickListener {
            val q = findViewById<EditText>(R.id.findInput).text.toString()
            val r = findViewById<EditText>(R.id.replaceInput).text.toString()
            val (newText, n) = FindReplace.replaceAll(textEditor.text.toString(), q, r)
            if (n == 0) { Toast.makeText(this, R.string.find_no_matches, Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            val cursor = textEditor.selectionStart.coerceIn(0, newText.length)
            textEditor.setText(newText)
            textEditor.setSelection(cursor)
            updateFindCount()
            Toast.makeText(this, getString(R.string.find_replaced, n), Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupUndoRedo() {
        findViewById<ImageButton>(R.id.btnEditMenu).setOnClickListener { view -> showEditMenu(view) }
    }

    private fun historyFor(file: OpenFile): UndoHistory =
        histories.getOrPut(file.id) { UndoHistory() }

    private fun doUndo() {
        val file = currentFile ?: return
        val result = historyFor(file).undo(textEditor.text.toString()) ?: return
        applyingHistory = true
        textEditor.setText(result.first)
        applyingHistory = false
        lastKnownText = result.first
        textEditor.setSelection(result.second)
        file.content = result.first
        file.isModified = file.content != file.originalContent
        updateTabTitle(file)
        updateStatusBar(); updateLineNumbers()
    }

    private fun doRedo() {
        val file = currentFile ?: return
        val result = historyFor(file).redo(textEditor.text.toString()) ?: return
        applyingHistory = true
        textEditor.setText(result.first)
        applyingHistory = false
        lastKnownText = result.first
        textEditor.setSelection(result.second)
        file.content = result.first
        file.isModified = file.content != file.originalContent
        updateTabTitle(file)
        updateStatusBar(); updateLineNumbers()
    }

    private fun setupEditorExtras() {
        textEditor.setOnClickListener { updateStatusBar() }
        (textEditor as? SelectionEditText)?.onCaretMoved = { updateStatusBar() }
        editorScrollView.viewTreeObserver.addOnScrollChangedListener {
            findViewById<TextView>(R.id.lineNumbers).scrollY = editorScrollView.scrollY
        }
        updateStatusBar(); updateLineNumbers()
    }

    private fun showEditMenu(anchorView: View) {
        val history = currentFile?.let { historyFor(it) }
        val items = listOf(
            KodaMenuItem(1, getString(R.string.undo), R.drawable.ic_undo) { doUndo() },
            KodaMenuItem(2, getString(R.string.redo), R.drawable.ic_redo) { doRedo() },
            KodaMenuItem(3, getString(R.string.menu_find_replace), R.drawable.ic_menu_search) { toggleFindReplace() }
        )
        showMenuPopup(anchorView, items, listOf(history?.canUndo == true, history?.canRedo == true, true))
    }

    private fun scheduleChromeRefresh() {
        mainHandler.removeCallbacks(refreshChromeTask)
        mainHandler.postDelayed(refreshChromeTask, 160)
    }

    private fun updateStatusBar() {
        val text = textEditor.text
        val cursor = textEditor.selectionStart.coerceIn(0, text.length)
        val line = TextStats.lineAt(text, cursor)
        val words = TextStats.wordCount(text)
        findViewById<TextView>(R.id.statusLine).text = getString(R.string.status_line, line)
        findViewById<TextView>(R.id.statusCounts).text = getString(R.string.status_counts, words, text.length)
    }

    private fun updateLineNumbers() {
        val gutter = findViewById<TextView>(R.id.lineNumbers)
        val hasFile = openFiles.isNotEmpty()
        val showStatus = prefs.getBoolean("status_bar", prefs.getBoolean("line_numbers", true)) && hasFile
        findViewById<View>(R.id.statusBar).visibility = if (showStatus) View.VISIBLE else View.GONE
        val show = prefs.getBoolean("line_numbers", true) && hasFile
        if (!show) { gutter.visibility = View.GONE; return }
        gutter.visibility = View.VISIBLE
        gutter.textSize = textEditor.textSize / resources.displayMetrics.scaledDensity
        gutter.setLineSpacing(textEditor.lineSpacingExtra, textEditor.lineSpacingMultiplier)
        val text = textEditor.text.toString()
        val layout = textEditor.layout
        if (layout == null) {
            textEditor.post { updateLineNumbers() }
            val lines = text.count { it == '\n' } + 1
            gutter.text = (1..lines).joinToString("\n")
            return
        }
        val rows = StringBuilder()
        var logical = 1
        var offset = 0
        while (true) {
            val visual = layout.getLineForOffset(offset)
            rows.append(logical)
            val nextBreak = text.indexOf('\n', offset)
            val endOffset = if (nextBreak == -1) text.length else nextBreak
            val endVisual = layout.getLineForOffset(endOffset)
            repeat(endVisual - visual) { rows.append("\n") }
            if (nextBreak == -1) break
            rows.append("\n")
            logical++
            offset = nextBreak + 1
        }
        gutter.text = rows.toString()
        gutter.scrollY = editorScrollView.scrollY
    }

    private fun recordRecent(name: String, path: String) {
        val existing = prefs.getString("recent_files", "")!!.lines().filter { it.isNotBlank() && !it.endsWith("|" + path) }
        val updated = (listOf(name + "|" + path) + existing).take(10)
        prefs.edit().putString("recent_files", updated.joinToString("\n")).apply()
    }

    private fun showRecentFiles() {
        val entries = prefs.getString("recent_files", "")!!.lines().filter { it.contains("|") }
        if (entries.isEmpty()) { Toast.makeText(this, R.string.recent_empty, Toast.LENGTH_SHORT).show(); return }
        CustomRecentFilesDialog(this)
            .setTitle(getString(R.string.menu_recent))
            .setEntries(entries.map { it.substringBefore("|") })
            .setOnPickListener { idx ->
                val path = entries[idx].substringAfter("|")
                hideStartPage()
                openFileFromUri(Uri.parse(path))
            }
            .setOnClearListener {
                prefs.edit().remove("recent_files").apply()
                Toast.makeText(this, R.string.recent_cleared, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun setupMenu() {
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener { view ->
            showCustomMenu(view)
        }
    }

    private fun newFile() {
        val newFile = OpenFile()
        openFiles.add(newFile)
        addTab(newFile)
    }

    private fun openFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQUEST_OPEN_FILE)
    }

    private fun openMultipleFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_OPEN_MULTIPLE_FILES)
    }

    private fun openLastFile(activate: Boolean) {
        val last = sessionStore.loadLastFile()
        val path = last?.path
        if (path.isNullOrBlank()) {
            showOpenError(getString(R.string.error_opening_missing))
            return
        }
        val existing = openFiles.find { it.path == path }
        if (existing != null) {
            if (activate) switchToFile(existing)
            return
        }
        openFileFromUri(Uri.parse(path), activate = activate)
    }

    private fun openFileFromUri(uri: Uri, activate: Boolean = true) {
        val existing = openFiles.find { it.path == uri.toString() }
        if (existing != null) {
            if (activate) switchToFile(existing)
            return
        }

        ioExecutor.execute {
            try {
                val persisted = documentIo.takePersistable(uri)
                val meta = documentIo.queryMeta(uri)
                if (FileAccess.exceedsMax(meta.sizeBytes)) {
                    runOnUiThread { showOpenError(getString(R.string.file_too_large)) }
                    return@execute
                }
                if (FileAccess.isLarge(meta.sizeBytes)) {
                    runOnUiThread {
                        CustomConfirmDialog(this)
                            .setTitle(getString(R.string.large_file_title))
                            .setMessage(getString(R.string.large_file_message, meta.name))
                            .setPositiveButton(getString(R.string.open_anyway)) {
                                readAndAttach(uri, meta.name, persisted, activate)
                            }
                            .setNegativeButton(getString(R.string.cancel)) { }
                            .show()
                    }
                } else {
                    readAndAttach(uri, meta.name, persisted, activate)
                }
            } catch (e: SecurityException) {
                runOnUiThread { promptReopen(uri) }
            } catch (e: Exception) {
                DebugLog.e("Error opening file", e)
                runOnUiThread { showOpenError(e.message ?: getString(R.string.error_opening_unknown)) }
            }
        }
    }

    private fun readAndAttach(uri: Uri, name: String, persisted: Boolean, activate: Boolean) {
        ioExecutor.execute {
            try {
                val content = if (uri.scheme == "file" || uri.scheme == "content") {
                    documentIo.readText(uri)
                } else {
                    throw IOException(getString(R.string.error_opening_unsupported))
                }
                runOnUiThread { attachOpenedFile(uri, name, content, persisted, activate) }
            } catch (e: SecurityException) {
                runOnUiThread { promptReopen(uri) }
            } catch (e: Exception) {
                DebugLog.e("Error opening file", e)
                runOnUiThread { showOpenError(e.message ?: getString(R.string.error_opening_unknown)) }
            }
        }
    }

    private fun attachOpenedFile(uri: Uri, name: String, content: String, persisted: Boolean, activate: Boolean) {
        val existing = openFiles.find { it.path == uri.toString() }
        if (existing != null) {
            if (activate) switchToFile(existing)
            return
        }
        val untitledFile = openFiles.find { it.isNew && !it.isModified && it.content.isEmpty() }
        val target = untitledFile ?: OpenFile()
        target.name = name
        target.path = uri.toString()
        target.content = content
        target.originalContent = content
        target.isNew = false
        target.isModified = false
        if (untitledFile == null) {
            openFiles.add(target)
            addTab(target)
        } else {
            updateTabTitle(target)
        }
        if (activate) switchToFile(target)
        recordRecent(name, uri.toString())
        persistExecutor.execute {
            sessionStore.saveLastFile(LastFileRecord(name = name, path = uri.toString()))
        }
        if (prefs.getBoolean("open_last", false)) {
            startPage.findViewById<LinearLayout>(R.id.btnOpenLast).visibility = View.VISIBLE
        }
        DebugLog.fileOpen(uri.toString(), name)
        if (!persisted && uri.scheme == "content") {
            Toast.makeText(this, R.string.permission_not_persisted, Toast.LENGTH_LONG).show()
        }
        hideStartPage()
        updateTabBarVisibility()
        schedulePersistSession()
    }

    private fun showOpenError(reason: String) {
        Toast.makeText(this, getString(R.string.error_opening, reason), Toast.LENGTH_LONG).show()
    }

    private fun promptReopen(uri: Uri) {
        CustomConfirmDialog(this)
            .setTitle(getString(R.string.reopen_file_title))
            .setMessage(getString(R.string.reopen_file_message, FileAccess.displayNameFromPath(uri.lastPathSegment)))
            .setPositiveButton(getString(R.string.reopen_file)) { openFile() }
            .setNegativeButton(getString(R.string.cancel)) { }
            .show()
    }

    private fun saveCurrentFile(isAutoSave: Boolean = false) {
        val file = currentFile ?: return
        if (isAutoSave) {
            if (file.isModified && !file.isNew && file.path != null) {
                writeToFile(file, false) { }
            }
            return
        }
        saveFile(file) { }
    }

    private fun saveFile(file: OpenFile, onComplete: (Boolean) -> Unit) {
        if (file == currentFile) {
            file.content = textEditor.text.toString()
            file.isModified = file.content != file.originalContent
        }
        if (!file.isNew && file.path != null) {
            writeToFile(file, true, checkExternalChange = true, onComplete = onComplete)
            return
        }
        pendingFileForSave = file
        pendingSaveCompletion = onComplete
        val defaultFolderUri = prefs.getString("default_save_folder_uri", null)
        if (defaultFolderUri != null) {
            pendingFileName = peekNewFileName()
            showFileNameInputForSave(Uri.parse(defaultFolderUri))
        } else {
            showFolderSetupPrompt()
        }
    }

    private fun showFolderSetupPrompt() {
        if (pendingFileForSave == null) {
            pendingFileForSave = currentFile
        }
        if (pendingFileName.isEmpty()) {
            pendingFileName = peekNewFileName()
        }
        CustomConfirmDialog(this)
            .setTitle(getString(R.string.setup_save_folder))
            .setMessage(getString(R.string.setup_save_folder_message))
            .setPositiveButton(getString(R.string.choose_folder)) {
                openDefaultFolderPicker()
            }
            .setNegativeButton(getString(R.string.later)) {
                completePendingSave(false)
            }
            .setOnCancelClickListener {
                completePendingSave(false)
            }
            .show()
    }

    private fun saveFilesThenExit(files: List<OpenFile>, index: Int = 0) {
        if (index >= files.size) {
            finish()
            return
        }
        saveFile(files[index]) { saved ->
            if (saved) {
                saveFilesThenExit(files, index + 1)
            }
        }
    }

    private fun peekNewFileName(): String {
        val counter = prefs.getInt("new_file_counter", 1)
        return "koda-file_$counter.txt"
    }

    private fun consumeNewFileName() {
        val counter = prefs.getInt("new_file_counter", 1)
        prefs.edit().putInt("new_file_counter", counter + 1).apply()
    }

    private fun showFileNameInputForSave(folderUri: Uri) {
        val file = pendingFileForSave ?: return
        val defaultName = if (pendingFileName.isNotEmpty()) pendingFileName else file.name
        CustomTextInputDialog(this)
            .setTitle(getString(R.string.enter_file_name))
            .setHint(getString(R.string.file_name_hint))
            .setDefaultText(defaultName)
            .setOnOkClickListener { fileName ->
                saveFileToDirectory(file, fileName, folderUri)
            }
            .setOnCancelClickListener {
                completePendingSave(false)
            }
            .show()
    }

    private fun saveToSelectedDirectory(directoryUri: Uri) {
        val file = pendingFileForSave ?: currentFile
        if (file == null) {
            completePendingSave(false)
            return
        }
        saveFileToDirectory(file, pendingFileName, directoryUri)
    }

    private fun saveFileToDirectory(file: OpenFile, fileName: String, directoryUri: Uri) {
        if (fileName.isEmpty()) {
            Toast.makeText(this, R.string.save_location_required, Toast.LENGTH_SHORT).show()
            completePendingSave(false)
            return
        }

        try {
            val directory = DocumentFile.fromTreeUri(this, directoryUri)
            if (directory == null || !directory.isDirectory) {
                Toast.makeText(this, R.string.save_location_required, Toast.LENGTH_SHORT).show()
                completePendingSave(false)
                return
            }

            val existingFile = directory.findFile(fileName)
            when {
                existingFile == null -> doSaveFileToDirectory(file, fileName, directoryUri)
                !existingFile.isFile -> {
                    Toast.makeText(this, R.string.folder_exists, Toast.LENGTH_SHORT).show()
                    completePendingSave(false)
                }
                else -> {
                    CustomConfirmDialog(this)
                        .setTitle(getString(R.string.file_exists, fileName))
                        .setMessage(getString(R.string.file_exists_message))
                        .setPositiveButton(getString(R.string.replace)) {
                            doSaveFileToDirectory(file, fileName, directoryUri)
                        }
                        .setNegativeButton(getString(R.string.cancel)) {
                            completePendingSave(false)
                        }
                        .setOnCancelClickListener {
                            completePendingSave(false)
                        }
                        .show()
                }
            }
        } catch (e: Exception) {
            DebugLog.e("Error saving file", e)
            Toast.makeText(this, getString(R.string.error_saving, e.message), Toast.LENGTH_SHORT).show()
            completePendingSave(false)
        }
    }

    private fun doSaveFileToDirectory(file: OpenFile, fileName: String, directoryUri: Uri) {
        ioExecutor.execute {
            var createdFile: DocumentFile? = null
            try {
                val directory = DocumentFile.fromTreeUri(this, directoryUri)
                    ?: throw IOException("Save folder is no longer available")

                val existingFile = directory.findFile(fileName)
                val targetFile: DocumentFile
                if (existingFile != null) {
                    if (!existingFile.isFile) {
                        runOnUiThread {
                            Toast.makeText(this, R.string.folder_exists, Toast.LENGTH_SHORT).show()
                            completePendingSave(false)
                        }
                        return@execute
                    }
                    targetFile = existingFile
                } else {
                    val mimeType = getMimeType(fileName)
                    createdFile = directory.createFile(mimeType, fileName)
                        ?: throw IOException("Could not create file")
                    targetFile = createdFile
                }

                documentIo.writeText(targetFile.uri, file.content)
                runOnUiThread {
                    file.name = targetFile.name ?: fileName
                    file.path = targetFile.uri.toString()
                    file.isModified = false
                    file.isNew = false
                    file.originalContent = file.content
                    consumeNewFileName()
                    updateTabTitle(file)
                    DebugLog.fileSave(file.name, targetFile.uri.toString())
                    Toast.makeText(this, R.string.file_saved, Toast.LENGTH_SHORT).show()
                    persistExecutor.execute {
                        sessionStore.saveLastFile(LastFileRecord(file.name, file.path))
                    }
                    completePendingSave(true)
                    schedulePersistSession()
                }
            } catch (e: Exception) {
                try {
                    createdFile?.delete()
                } catch (_: Exception) {
                }
                DebugLog.e("Error saving file", e)
                runOnUiThread {
                    Toast.makeText(this, getString(R.string.error_saving, e.message), Toast.LENGTH_SHORT).show()
                    completePendingSave(false)
                }
            }
        }
    }

    private fun getMimeType(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "")
        return when (extension.lowercase()) {
            "txt" -> "text/plain"
            "html", "htm" -> "text/html"
            "xml" -> "application/xml"
            "json" -> "application/json"
            "md" -> "text/markdown"
            "css" -> "text/css"
            "js" -> "application/javascript"
            "java" -> "text/x-java-source"
            "kt" -> "text/x-kotlin"
            "py" -> "text/x-python"
            "c" -> "text/x-c"
            "cpp" -> "text/x-c++"
            "h" -> "text/x-chdr"
            "sh" -> "application/x-sh"
            "csv" -> "text/csv"
            "log" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun writeToFile(
        openFile: OpenFile,
        showToast: Boolean = true,
        checkExternalChange: Boolean = true,
        onComplete: (Boolean) -> Unit
    ) {
        val path = openFile.path
        if (path == null) {
            onComplete(false)
            return
        }
        ioExecutor.execute {
            try {
                if (checkExternalChange && path.startsWith("content://")) {
                    val disk = try {
                        documentIo.readText(Uri.parse(path))
                    } catch (e: SecurityException) {
                        runOnUiThread {
                            promptReopen(Uri.parse(path))
                            onComplete(false)
                        }
                        return@execute
                    }
                    if (FileAccess.contentsDiffer(disk, openFile.originalContent) && disk != openFile.content) {
                        runOnUiThread {
                            CustomConfirmDialog(this)
                                .setTitle(getString(R.string.file_changed_title))
                                .setMessage(getString(R.string.file_changed_message, openFile.name))
                                .setPositiveButton(getString(R.string.overwrite)) {
                                    writeToFile(openFile, showToast, checkExternalChange = false, onComplete)
                                }
                                .setNegativeButton(getString(R.string.cancel)) { onComplete(false) }
                                .setOnCancelClickListener { onComplete(false) }
                                .show()
                        }
                        return@execute
                    }
                }
                if (path.startsWith("content://") || path.startsWith("file://")) {
                    documentIo.writeText(Uri.parse(path), openFile.content)
                } else {
                    FileWriter(File(path)).use { it.write(openFile.content) }
                }
                runOnUiThread {
                    openFile.isModified = false
                    openFile.isNew = false
                    recordRecent(openFile.name, path)
                    openFile.originalContent = openFile.content
                    updateTabTitle(openFile)
                    DebugLog.fileSave(openFile.name, path)
                    if (showToast) {
                        Toast.makeText(this, R.string.file_saved, Toast.LENGTH_SHORT).show()
                    }
                    persistExecutor.execute {
                        sessionStore.saveLastFile(LastFileRecord(openFile.name, path))
                    }
                    schedulePersistSession()
                    onComplete(true)
                }
            } catch (e: SecurityException) {
                runOnUiThread {
                    promptReopen(Uri.parse(path))
                    onComplete(false)
                }
            } catch (e: Exception) {
                DebugLog.e("Error saving file", e)
                runOnUiThread {
                    Toast.makeText(this, getString(R.string.error_saving, e.message), Toast.LENGTH_SHORT).show()
                    onComplete(false)
                }
            }
        }
    }

    private fun switchToFile(file: OpenFile) {
        snapshotCurrentEditor()
        currentFile = file
        lastKnownText = file.content
        applyingHistory = true
        textEditor.setText(file.content)
        applyingHistory = false
        updateStatusBar(); updateLineNumbers()
        editorScrollView.resetScroll()

        for (i in 0 until tabContainer.childCount) {
            val tab = tabContainer.getChildAt(i)
            val isActive = tab.tag == file.id
            tab.setBackgroundColor(
                ContextCompat.getColor(this, if (isActive) R.color.kodaTabActive else R.color.kodaTabInactive)
            )
            if (isActive) {
                tab.post {
                    tabScrollView.smoothScrollTo(tab.left, 0)
                }
            }
        }
    }

    private fun addTab(file: OpenFile) {
        val tab = layoutInflater.inflate(R.layout.item_tab, tabContainer, false)
        tab.tag = file.id

        val title = tab.findViewById<TextView>(R.id.tabTitle)
        title.text = if (file.isModified) "${file.name}*" else file.name

        val closeBtn = tab.findViewById<ImageButton>(R.id.tabClose)
        closeBtn.setOnClickListener { closeTab(file) }

        tab.setOnClickListener { switchToFile(file) }
        tabContainer.addView(tab)

        switchToFile(file)
        updateTabBarVisibility()

        tabScrollView.post {
            tabScrollView.fullScroll(View.FOCUS_RIGHT)
        }
    }

    private fun closeTab(file: OpenFile) {
        if (file.isModified) {
            CustomConfirmDialog(this)
                .setTitle(getString(R.string.unsaved_changes))
                .setMessage(getString(R.string.save_changes, file.name))
                .setPositiveButton(getString(R.string.save)) {
                    saveFile(file) { saved ->
                        if (saved) {
                            removeTab(file)
                        }
                    }
                }
                .setNegativeButton(getString(R.string.dont_save)) {
                    removeTab(file)
                }
                .show()
        } else {
            removeTab(file)
        }
    }

    private fun saveFileAs() {
        val file = currentFile ?: return
        pendingFileForSave = file
        pendingSaveCompletion = null
        CustomTextInputDialog(this)
            .setTitle(getString(R.string.enter_file_name))
            .setHint(getString(R.string.file_name_hint))
            .setDefaultText(file.name)
            .setOnOkClickListener { fileName ->
                pendingFileName = fileName
                openDirectoryPicker()
            }
            .setOnCancelClickListener {
                completePendingSave(false)
            }
            .show()
    }

    private var pendingFileForSave: OpenFile? = null
    private var pendingFileName: String = ""
    private var pendingSaveCompletion: ((Boolean) -> Unit)? = null

    private fun completePendingSave(saved: Boolean) {
        val completion = pendingSaveCompletion
        pendingSaveCompletion = null
        pendingFileForSave = null
        pendingFileName = ""
        completion?.invoke(saved)
    }

    private fun removeTab(file: OpenFile) {
        val index = openFiles.indexOf(file)
        openFiles.remove(file)
        histories.remove(file.id)

        val tabIndex = (0 until tabContainer.childCount).find { tabContainer.getChildAt(it).tag == file.id }
        tabIndex?.let { tabContainer.removeViewAt(it) }

        when {
            openFiles.isEmpty() -> {
                currentFile = null
                textEditor.setText("")
                hideKeyboard()
            }
            currentFile == file -> switchToFile(openFiles[minOf(index, openFiles.size - 1)])
        }
        updateTabBarVisibility()
        showStartPage()
        schedulePersistSession()
    }

    private fun updateTabTitle(file: OpenFile) {
        for (i in 0 until tabContainer.childCount) {
            val tab = tabContainer.getChildAt(i)
            if (tab.tag == file.id) {
                val title = tab.findViewById<TextView>(R.id.tabTitle)
                title.text = if (file.isModified) "${file.name}*" else file.name
                break
            }
        }
    }

    private fun updateTabBarVisibility() {
        val hasFiles = openFiles.isNotEmpty()
        tabScrollView.visibility = if (hasFiles) View.VISIBLE else View.GONE
        editorContainer.visibility = if (hasFiles) View.VISIBLE else View.GONE
        textEmptyState.visibility = if (hasFiles) View.GONE else View.VISIBLE
    }

    private fun showStartPage() {
        if (openFiles.isNotEmpty()) {
            startPage.visibility = View.GONE
            toolbarTitle.visibility = View.VISIBLE
            return
        }
        val openLast = prefs.getBoolean("open_last", false)
        val hasLastFile = sessionStore.hasLastFile()

        startPage.visibility = View.VISIBLE
        updateLineNumbers()
        textEmptyState.visibility = View.GONE
        toolbarTitle.visibility = View.GONE

        startPage.findViewById<LinearLayout>(R.id.btnOpenLast).visibility = if (openLast && hasLastFile) View.VISIBLE else View.GONE
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SAVE_DIRECTORY) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            if (uri != null) {
                try {
                    val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    contentResolver.takePersistableUriPermission(uri, takeFlags)
                } catch (e: Exception) {
                    DebugLog.w("Could not take persistable permission")
                }
                saveToSelectedDirectory(uri)
            } else {
                completePendingSave(false)
            }
        }
        if (requestCode == REQUEST_SAVE_DEFAULT_FOLDER) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            if (uri != null) {
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    contentResolver.takePersistableUriPermission(uri, takeFlags)
                } catch (e: Exception) {
                    DebugLog.w("Could not take persistable permission")
                }
                prefs.edit().putString("default_save_folder_uri", uri.toString()).apply()

                if (pendingFileForSave != null) {
                    showFileNameInputForSave(uri)
                } else {
                    val folderName = formatFolderPath(uri)
                    Toast.makeText(this, getString(R.string.folder_selected_to, folderName), Toast.LENGTH_SHORT).show()
                }
            } else {
                completePendingSave(false)
            }
        }
        if (requestCode == REQUEST_OPEN_FILE && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                openFileFromUri(uri)
            }
        }
        if (requestCode == REQUEST_OPEN_MULTIPLE_FILES && resultCode == RESULT_OK) {
            hideStartPage()
            val clipData = data?.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    openFileFromUri(clipData.getItemAt(i).uri, activate = i == clipData.itemCount - 1)
                }
            } else {
                data?.data?.let { uri ->
                    openFileFromUri(uri)
                }
            }
            updateTabBarVisibility()
        }
    }

    private fun handleExit() {
        if (openFiles.any { it.isModified }) {
            CustomConfirmDialog(this)
                .setTitle(getString(R.string.unsaved_changes))
                .setMessage(getString(R.string.unsaved_changes_message))
                .setPositiveButton(getString(R.string.save_and_exit)) {
                    saveFilesThenExit(openFiles.filter { it.isModified })
                }
                .setNegativeButton(getString(R.string.exit_without_saving)) {
                    discardSessionOnExit = true
                    finish()
                }
                .show()
        } else {
            finish()
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let {
            imm.hideSoftInputFromWindow(it.windowToken, 0)
        }
    }

    private fun formatFolderPath(uri: Uri): String {
        val encodedPath = uri.encodedPath ?: return "Custom Folder"

        val decodedPath = encodedPath
            .substringAfter("tree/", "")
            .replace("%3A", "/")
            .replace("%2F", "/")
            .replace("%20", " ")

        return if (decodedPath.startsWith("primary/")) {
            "Internal Storage/" + decodedPath.substringAfter("primary/")
        } else {
            decodedPath
        }
    }

    companion object {
        private const val REQUEST_SAVE_DIRECTORY = 100
        private const val REQUEST_OPEN_FILE = 102
        private const val REQUEST_OPEN_MULTIPLE_FILES = 104
        private const val REQUEST_SAVE_DEFAULT_FOLDER = 105
    }
}
