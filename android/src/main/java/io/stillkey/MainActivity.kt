package io.stillkey

import android.content.*
import android.graphics.Bitmap
import android.net.Uri
import android.os.*
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import app.keemobile.kotpass.database.Credentials
import app.keemobile.kotpass.models.Entry
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Design() {
    private val worker = Executors.newSingleThreadExecutor()
    val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var busy = false
    private var finger: Fingerprint? = null
    private val timeout = Runnable { lock() }
    private var lastTouch = SystemClock.elapsedRealtime()
    private var tag: String? = null
    private var vault: Vault? = null
    val current get() = requireNotNull(vault)
    val profiles get() = File(noBackupFilesDir, "vaults")
    private val dirs get() = profiles.listFiles().orEmpty().filter {
        it.isDirectory && File(it, "vault.kdbx").isFile
    }.sortedBy { it.lastModified() }
    var selected: File? = null
    var pending: Pair<Int, Uri>? = null
    var query = ""
    var pickerFor: File? = null

    fun name(dir: File) = runCatching { File(dir, "name").readText() }.getOrDefault("Main vault")
    fun message(text: String) {
        if (text.isNotBlank()) Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        selected = dirs.firstOrNull { it.name == prefs.getString("last", null) } ?: dirs.firstOrNull()
        gate()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (vault != null && SystemClock.elapsedRealtime() - lastTouch >= 180000) lock()
        touch()
    }

    fun touch() {
        lastTouch = SystemClock.elapsedRealtime()
        handler.removeCallbacks(timeout)
        if (vault != null) handler.postDelayed(timeout, 180000)
    }

    override fun onStop() {
        if (!isFinishing) lock()
        super.onStop()
    }

    override fun onRestart() {
        super.onRestart()
        if (vault == null) (root.findViewWithTag<View>("dial") as? Dial)?.play()
    }

    override fun onDestroy() {
        finger?.cancel()
        generation++
        worker.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun navigateBack() {
        if (busy) { lock(); return }
        if (back == null && vault != null) lock() else super.navigateBack()
    }

    fun lock() {
        generation++
        finger?.cancel()
        finger = null
        busy = false
        clearClip()
        vault = null
        query = ""
        pending = null
        handler.removeCallbacksAndMessages(null)
        gate()
    }

    private val clipboard get() = getSystemService(ClipboardManager::class.java)
    private fun clearClip() {
        val own = tag ?: return
        if (!hasWindowFocus()) return
        if (clipboard.primaryClipDescription?.label == own) clipboard.clearPrimaryClip()
        tag = null
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && vault == null) clearClip()
    }
    fun copy(value: String) {
        val own = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(own, value)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        clipboard.setPrimaryClip(clip)
        tag = own
        handler.postDelayed({ if (tag == own) clearClip() }, 20000)
        message("Copied. Stillkey clears its copy after 20 seconds while active.")
    }

    fun <T> work(task: () -> T, done: (T) -> Unit) {
        if (busy) return
        val ticket = generation
        busy = true
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        root.addView(progress, 0, LinearLayout.LayoutParams(full, dp(5)))
        fun enable(view: View, flag: Boolean) {
            view.isEnabled = flag
            if (view is ViewGroup) for (i in 0 until view.childCount) enable(view.getChildAt(i), flag)
        }
        enable(root.getChildAt(1), false)
        worker.execute {
            val result = runCatching(task)
            handler.post {
                if (ticket != generation || isDestroyed) return@post
                busy = false
                root.removeView(progress)
                enable(root.getChildAt(0), true)
                result.fold(done) { e ->
                    message(if (e is Problem) e.message!! else "Operation failed. Check the file, permissions and available space.")
                }
            }
        }
    }

    fun replace(v: Vault) { vault = v; touch() }
    fun change(edit: (Db) -> Db, next: (Vault) -> Unit = { logins() }) {
        val v = current
        work({ v.save(edit(v.db)) }) { replace(it); next(it) }
    }

    fun authenticate(enroll: Vault? = null) {
        val dir = selected ?: return
        val binding = Fingerprint(this, dir)
        finger?.cancel()
        finger = binding
        binding.prompt(enroll, ::message) {
            finger = null
            if (it != null) unlock(dir, it)
            else { settings(); message("Fingerprint unlock enabled.") }
        }
    }

    private fun unlock(dir: File, creds: Credentials) {
        work({
            val raw = File(dir, "vault.kdbx").inputStream().limited()
            Vault(dir, decode(raw, creds), raw)
        }, ::opened)
    }

    private fun opened(v: Vault) {
        replace(v)
        selected = v.dir
        prefs.edit().putString("last", v.dir.name).apply()
        val action = pending
        pending = null
        logins()
        if (action != null) handleFile(action.first, action.second)
    }

    fun themeMenu(anchor: View, refresh: () -> Unit) {
        menu(anchor, listOf("Light", "Dark", "System").associateWith { mode ->
            { prefs.edit().putString("theme", mode).apply(); refresh() }
        })
    }

    fun menu(anchor: View, choices: Map<String, () -> Unit>) {
        val theme = if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
        PopupMenu(ContextThemeWrapper(this, theme), anchor).apply {
            choices.forEach { (text, action) -> menu.add(text).setOnMenuItemClickListener { action(); true } }
            show()
        }
    }

    fun gate(create: Boolean = false, restore: Uri? = null, saved: List<String> = emptyList()) {
        val dir = selected
        val making = create || dir == null || restore != null
        val first = dir == null
        val content = screen(gate = true, onBack = if (restore != null || (create && !first) || pending != null)
            ({ pending = null; gate() }) else null)
        page = content.add(column().apply {
            tag = "hero"
            setBackgroundColor(tone("#0b302d", "#103e39"))
        })
        lateinit var theme: TextView
        val form = mutableListOf<EditText>()
        val brand = header().apply {
            (getChildAt(2) as TextView).setTextColor(android.graphics.Color.WHITE)
            theme = add(button(prefs.getString("theme", "Dark") + "  ▾") {
                themeMenu(theme) { gate(create, restore, form.map { it.text.toString() }) }
            }, wrap)
        }
        val height = resources.configuration.screenHeightDp
        val diameter = (height - (if (making) 650 else 580)).coerceIn(138, 286)
        val dial = page.add(Dial(this).apply { tag = "dial" }, full, dp(diameter))
        val caption = page.add(column().apply {
            space(6)
            add(label("Local by design", 16, 0xfff3fffb.toInt(), true).apply { gravity = Gravity.CENTER })
            add(label("KDBX 4     /     AES-256     /     Argon2id", 12, 0xffa9d8cb.toInt()).apply { gravity = Gravity.CENTER })
        })
        dial.overlays = { f ->
            for (i in listOf(0, 2)) {
                brand.getChildAt(i).alpha = f.intro
                brand.getChildAt(i).translationY = dp(7) * (1 - f.intro)
            }
            caption.alpha = f.caption
            caption.translationY = dp(9) * (1 - f.caption)
        }
        if (saved.isEmpty()) dial.play()
        page = content.add(column().apply { setPadding(dp(24), dp(18), dp(24), dp(8)) })
        page.add(label(when {
            restore != null -> "Restore vault"
            making -> "Create your vault"
            else -> "Unlock vault"
        }, 26, bold = true).apply { gravity = Gravity.CENTER })
        if (pending != null) page.add(label("Unlock to continue the selected file operation.", 14, muted))
        val nameInput = if (making) field("Vault name", value = saved.getOrNull(0) ?: if (first) "Main vault" else "")
            .also(form::add) else null
        if (!making) {
            page.space()
            page.add(label("Vault", 14, bold = true))
            page.space(6)
            lateinit var chooser: TextView
            chooser = page.add(button(name(dir) + "   ▾") {
                menu(chooser, dirs.associate { folder ->
                    name(folder) to { selected = folder; pending = null; gate() }
                })
            }.apply { gravity = Gravity.CENTER_VERTICAL })
        }
        val pass = field("Master password", true, saved.getOrNull(form.size).orEmpty(),
            if (making && restore == null) "At least 16 characters" else "Enter master password").also(form::add)
        val repeat = if (making && restore == null)
            field("Confirm master password", true, saved.getOrNull(form.size).orEmpty(), "Repeat master password")
                .also(form::add) else null
        page.space(18)
        val submit = page.add(button(if (!making) "Unlock" else if (restore == null) "Create vault" else "Restore",
            primary = true) {
            val password = pass.text.toString()
            if (!making) unlock(dir!!, credentials(password))
            else {
                val title = nameInput!!.text.toString().trim()
                val confirm = repeat?.text.toString().orEmpty()
                work({
                    ensure(title.length in 1..48 && dirs.none { name(it).equals(title, true) },
                        "Use a unique vault name up to 48 characters.")
                    val folder = File(profiles, UUID.randomUUID().toString())
                    val creds = credentials(password)
                    val raw = restore?.let { contentResolver.readFile(it) }
                    val db = if (raw != null) decode(raw, creds) else {
                        validate(password, confirm)
                        fresh(creds)
                    }
                    val v = Vault(folder, db, byteArrayOf())
                    atomic(File(folder, "name"), title.toByteArray())
                    if (raw != null) {
                        val restored = v.adopt(db, raw)
                        restored.rememberExchange(restore)
                        restored
                    } else v.save(db)
                }, ::opened)
            }
        })
        (repeat ?: pass).setOnEditorActionListener { _, _, _ -> submit.performClick() }
        if (!making) {
            if (Fingerprint(this, dir!!).paired) {
                page.space(6)
                page.add(button("Use fingerprint", flat = true) { authenticate() }.apply {
                    setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.fingerprint, 0, 0, 0)
                    compoundDrawablesRelative[0].setTint(accent)
                    compoundDrawablePadding = dp(10)
                }, wrap).also { (it.layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL }
            }
            page.rule()
            page.add(button("Create new vault", flat = true) { pending = null; gate(true) })
        } else if (restore == null) {
            page.space()
            page.add(label("Keep your passphrase safe. There is no password reset.", 14, muted))
        }
        if (restore == null) page.add(button("Restore from a backup", flat = true) {
            pending = null; pick(RESTORE)
        })
        if (back != null) page.add(button("Cancel", flat = true) { navigateBack() })
    }

    fun logins() {
        val v = current
        screen(false)
        header().apply {
            add(button("Lock", flat = true) { lock() }, wrap)
            lateinit var more: TextView
            more = add(button("⋮", flat = true) {
                menu(more, linkedMapOf("Import CSV" to { pick(CSV) }, "Sync with PC" to { pick(SYNC) },
                    "Receive via QR" to { receive() }, "Vault settings" to { settings() }))
            }.apply { textSize = 25f; contentDescription = "More options" }, dp(48))
        }
        page.space(16)
        page.add(row()).apply {
            flex(label("Logins", 24, bold = true))
            add(button("＋  New", primary = true) { editor() }, wrap)
        }
        page.space()
        val search = page.add(input("Search logins", value = query))
        page.space(14)
        val count = page.add(label("", 14, muted))
        page.space(6)
        val entries = v.db.entries().sortedWith(compareBy({ it.title.lowercase() }, { it.user.lowercase() }))
        var filtered = entries
        val icons = mutableMapOf<String?, Bitmap?>()
        val list = page.add(ListView(this).apply { divider = null; isVerticalScrollBarEnabled = false }, full, 0, 1f)
        val adapter = object : BaseAdapter() {
            override fun getCount() = filtered.size
            override fun getItem(i: Int) = filtered[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, recycled: View?, parent: ViewGroup): View {
                val item = getItem(i)
                val host = Icons.host(item.url)
                if (host !in icons) icons[host] = Icons.get(v.db, host)
                return row().apply {
                    minimumHeight = dp(72)
                    add(avatar(item.title, icons[host]), dp(46), dp(46))
                    space(13)
                    flex(column().apply {
                        add(single(item.title.ifBlank { "Untitled" }, 17, ink, true))
                        space(3)
                        add(single(item.user.ifBlank { item.url.ifBlank { "No username" } }, 14, muted))
                    })
                    add(label("›", 24, muted), wrap)
                }
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ -> details(filtered[i]) }
        fun filter() {
            val q = query.trim()
            filtered = entries.filter { it.title.contains(q, true) || it.url.contains(q, true) || it.user.contains(q, true) }
            count.text = when {
                entries.isEmpty() -> "No logins yet. Tap New or import a CSV from ⋮."
                filtered.isEmpty() -> "No matches. Try a username or website."
                filtered.size == 1 -> "1 login"
                else -> "${filtered.size} logins"
            }
            adapter.notifyDataSetChanged()
        }
        filter()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s.toString(); filter() }
        })
        page.add(View(this).apply { setBackgroundColor(line) }, full, dp(1))
        page.space()
        page.add(single("●   " + name(v.dir), 14, accent))
    }

    @Deprecated("Storage Access Framework result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val file = data?.data
        if (resultCode != RESULT_OK || file?.scheme != "content") return
        if (requestCode == RESTORE) gate(true, file)
        else if (pickerFor == selected) {
            if (vault == null) { pending = requestCode to file; gate() }
            else handleFile(requestCode, file)
        }
    }
}
