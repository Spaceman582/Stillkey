package io.stillkey

import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.widget.*
import app.keemobile.kotpass.models.Entry
import com.google.zxing.*
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

fun MainActivity.confirm(title: String, description: String, action: String, cancel: () -> Unit, done: () -> Unit) {
    screen(onBack = cancel)
    header(title)
    page.space(24)
    page.add(label(description, 17))
    page.space(24)
    page.add(button(action, primary = true, action = done))
    page.add(button("Cancel", flat = true, action = cancel))
}

fun MainActivity.details(e: Entry) {
    val db = current.db
    val host = Icons.host(e.url)
    val icon = Icons.get(db, host)
    screen(onBack = ::logins)
    header("").add(button("Edit") { editor(e) }, wrap)
    page.space(24)
    page.add(row()).apply {
        add(avatar(e.title, icon), dp(64), dp(64))
        space(14)
        flex(label(e.title, 24, bold = true))
    }
    page.rule()
    page.add(label("Username", 14, bold = true))
    page.add(row()).apply {
        flex(label(e.user.ifEmpty { "None" }, 17))
        if (e.user.isNotEmpty()) add(button("Copy") { copy(e.user) }, wrap)
    }
    page.space(18)
    page.add(label("Password", 14, bold = true))
    val mask = "••••••••••••"
    val password = label(mask, 17).apply { typeface = Typeface.MONOSPACE }
    val version = revision
    lateinit var reveal: TextView
    val hide = Runnable { password.text = mask; reveal.text = "Show" }
    page.add(row()).apply {
        flex(password)
        reveal = add(button("Show", flat = true) {
            if (reveal.text == "Show") {
                password.text = e.secret
                reveal.text = "Hide"
                handler.postDelayed(hide, 12000)
            } else hide.run()
        }, wrap)
        add(button("Copy password", primary = true) { copy(e.secret) }, wrap)
    }
    page.rule()
    page.add(label("Website", 14, bold = true))
    page.space(8)
    page.add(label(e.url.ifEmpty { "None" }, 16, if (host == null) muted else accent))
    if (host != null) {
        page.space(6)
        page.add(row()).apply {
            add(button(if (icon == null) "Get icon" else "Refresh icon", flat = true) {
                confirm("Website icon", "Contact $host over HTTPS for /favicon.ico? The site will see your IP address. All logins for this host share one encrypted icon.",
                    "Download", { details(e) }) {
                    change({ Icons.put(it, host, Icons.fetch(host)) }) { details(e) }
                }
            }, wrap)
            if (icon != null) add(button("Remove icon", flat = true) {
                change({ Icons.put(it, host, null) }) { details(e) }
            }, wrap)
        }
    }
    page.rule()
    page.add(label("Notes", 14, bold = true))
    page.space(8)
    page.add(label(e.notes.ifEmpty { "No notes" }, 16))
    page.rule()
    page.add(row()).apply {
        add(button("Transfer via QR") {
            work({ Transfer.seal(e.secret) }) { (packet, code) -> if (revision == version) share(e, packet, code) }
        }, wrap)
        flex(Space(context))
        add(button("Delete") {
            confirm("Delete login", "Move “${e.title}” to the KDBX recycle bin?", "Delete",
                { details(e) }) { change({ it.edit(e, null) }) }
        }, wrap)
    }
}

fun MainActivity.editor(item: Entry? = null) {
    fun cancel() { if (item == null) logins() else details(item) }
    screen(onBack = ::cancel)
    header(if (item == null) "New login" else "Edit login")
    val title = field("Title", value = item?.title.orEmpty())
    val user = field("Username", value = item?.user.orEmpty())
    val pass = field("Password", true, item?.secret.orEmpty())
    var length = 24
    page.space(6)
    page.add(row()).apply {
        lateinit var show: TextView
        show = add(button("Show", flat = true) {
            val reveal = pass.transformationMethod != null
            pass.transformationMethod = if (reveal) null else PasswordTransformationMethod.getInstance()
            show.text = if (reveal) "Hide" else "Show"
            pass.setSelection(pass.length())
        }, wrap)
        flex(Space(context))
        lateinit var size: TextView
        size = add(button("24 ▾", flat = true) {
            menu(size, listOf(16, 20, 24, 32, 48, 64, 96, 128).associate { n ->
                n.toString() to { length = n; size.text = "$n ▾" }
            })
        }, wrap)
        add(button("Generate") { pass.setText(generate(length)) }, wrap)
    }
    val url = field("Website", value = item?.url.orEmpty(), hint = "https://")
    val notes = field("Notes", value = item?.notes.orEmpty(), multi = true)
    page.space(20)
    page.add(button("Save login", primary = true) {
        val login = Login(title.text.toString().trim(), user.text.toString(), pass.text.toString(),
            url.text.toString(), notes.text.toString())
        change({ if (item == null) it.add(listOf(login)) else it.edit(item, login) }) { v ->
            query = ""
            details(if (item == null) v.db.content.group.entries.last() else v.db.entries().first { it.uuid == item.uuid })
        }
    })
    page.add(button("Cancel", flat = true, action = ::cancel))
}

fun MainActivity.settings() {
    val v = current
    screen(onBack = ::logins)
    header("Vault settings")
    page.space(24)
    page.add(label(name(v.dir), 22, bold = true))
    page.rule()
    page.add(label("Appearance", 14, bold = true))
    page.space()
    page.add(row()).apply {
        listOf("Light", "Dark", "System").forEach { mode ->
            flex(button(mode, primary = prefs.getString("theme","Dark") == mode) {
                prefs.edit().putString("theme", mode).apply()
                settings()
            })
            if (mode != "System") space(6)
        }
    }
    page.rule()
    val binding = Fingerprint(this, v.dir)
    page.add(label("Fingerprint unlock", 17, bold = true))
    page.space(6)
    page.add(label("Android verifies a strong biometric for each unlock. Keep your master password for recovery.", 14, muted))
    page.space()
    if (binding.paired) page.add(button("Disable fingerprint") {
        runCatching { binding.revoke() }.onSuccess { settings() }.onFailure { message("Unable to remove pairing.") }
    }) else page.add(button("Enable fingerprint") {
        screen(onBack = ::settings)
        header("Enable fingerprint")
        val password = field("Master password", true)
        page.space()
        page.add(button("Continue", primary = true) {
            try {
                v.verify(password.text.toString())
                password.text.clear()
                authenticate(v)
            } catch (e: Problem) { message(e.message!!) }
        })
    })
    page.rule()
    page.add(button("Change master password") {
        screen(onBack = ::settings)
        header("Change password")
        val old = field("Current master password", true)
        val new = field("New master password", true)
        val repeat = field("Confirm master password", true)
        page.space()
        page.add(label("This removes fingerprint unlock. Older external backups keep their old password.", 14, muted))
        page.space()
        page.add(button("Change and lock", primary = true) {
            val a = old.text.toString()
            val b = new.text.toString()
            val c = repeat.text.toString()
            work({
                v.verify(a)
                validate(b, c)
                val updated = v.save(v.db.copy(credentials = credentials(b)))
                runCatching {
                    atomic(v.previous, updated.raw)
                    File(v.dir, "exchange.kdbx").takeIf { it.exists() }?.let { atomic(it, updated.raw) }
                    if (binding.paired) binding.revoke()
                }.isSuccess
            }) {
                lock()
                message(if (it) "Password changed. Update your backups."
                    else "Password changed. Old backup or pairing may remain.")
            }
        })
    })
    page.space()
    page.add(button("Save encrypted backup") { pick(BACKUP) })
    page.space()
    page.add(button("Sync with PC") { pick(SYNC) })
    page.space()
    page.add(label("Choose the same exchanged KDBX file each time. Start with a restored or identical copy. Divergent copies are preserved.", 14, muted))
    page.space()
    page.add(button("Import CSV") { pick(CSV) })
    page.space()
    page.add(button("Lock vault", primary = true) { lock() })
}

const val RESTORE = 1
const val BACKUP = 2
const val CSV = 3
const val SYNC = 4
const val QR = 5

@Suppress("DEPRECATION")
fun MainActivity.pick(action: Int) {
    pickerFor = selected
    val intent = Intent(if (action == BACKUP) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(when (action) { BACKUP -> "application/octet-stream"; QR -> "image/*"; else -> "*/*" })
        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    if (action == BACKUP) intent.putExtra(Intent.EXTRA_TITLE, "Stillkey.kdbx")
    try { startActivityForResult(intent, action) }
    catch (_: Exception) { message("No file picker available.") }
}

fun MainActivity.handleFile(action: Int, uri: Uri) {
    val v = current
    when (action) {
        BACKUP -> work({ contentResolver.export(uri, v.raw); v.rememberExchange(uri) }) {
            message("Encrypted copy verified.")
        }
        CSV -> work({ parseCsv(contentResolver.readFile(uri, 8 * 1024 * 1024), v.db) }) { batch ->
            if (batch.rows.isEmpty()) message("Nothing to import. ${batch.duplicates} duplicates, ${batch.skipped} skipped.")
            else confirm("Import CSV", "${batch.rows.size} new logins\n${batch.duplicates} duplicates\n${batch.skipped} skipped\n\nRemove the plaintext CSV after verification.",
                "Import", ::logins) { change({ it.add(batch.rows) }) }
        }
        SYNC -> work({ v.sync(contentResolver, uri) }) {
            replace(it); logins(); message("Both encrypted copies match.")
        }
        QR -> work({ readQr(contentResolver.readFile(uri, 8 * 1024 * 1024)) }) { receive(it) }
    }
}

fun MainActivity.share(e: Entry, packet: String, code: String) {
    screen(onBack = { details(e) })
    header("Transfer via QR")
    val matrix = MultiFormatWriter().encode(packet, BarcodeFormat.QR_CODE, 900, 900,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val pixels = IntArray(900 * 900) { if (matrix[it % 900, it / 900]) Color.BLACK else Color.WHITE }
    val bitmap = Bitmap.createBitmap(pixels, 900, 900, Bitmap.Config.ARGB_8888)
    page.space()
    page.add(ImageView(this).apply { setImageBitmap(bitmap); adjustViewBounds = true })
    page.space()
    page.add(label("Expires in two minutes. Share the code separately.", 15, muted))
    page.space()
    lateinit var reveal: TextView
    reveal = page.add(button("Reveal code") {
        reveal.visibility = android.view.View.GONE
        page.add(label(code, 19, accent, true).apply { gravity = Gravity.CENTER })
    })
    val id = revision
    handler.postDelayed({ if (revision == id) details(e) }, 120000)
}

private fun readQr(bytes: ByteArray): String {
    val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opt)
    require(opt.outWidth in 1..12000 && opt.outHeight in 1..12000)
    while (maxOf(opt.outWidth, opt.outHeight) / opt.inSampleSize.coerceAtLeast(1) > 2048)
        opt.inSampleSize = opt.inSampleSize.coerceAtLeast(1) * 2
    opt.inJustDecodeBounds = false
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opt)!!
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val binary = BinaryBitmap(com.google.zxing.common.HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
    return com.google.zxing.qrcode.QRCodeReader().decode(binary).text.also { require(it.startsWith("SK1.")) }
}

fun MainActivity.receive(value: String = "") {
    screen(onBack = ::logins)
    header("Receive via QR")
    page.space()
    page.add(button("Choose QR image") { pick(QR) })
    val packet = field("Or paste SK1 packet", value = value)
    val code = field("Separate code", true)
    page.space()
    page.add(button("Decrypt", primary = true) {
        val raw = packet.text.toString().trim()
        val pin = code.text.toString()
        work({ Transfer.open(raw, pin) }) { password ->
            screen(onBack = ::logins)
            header("Received password")
            page.add(label(password, 18))
            page.add(button("Copy password") { copy(password) })
            val id = revision
            handler.postDelayed({ if (revision == id) logins() }, 20000)
        }
    })
}
