package io.stillkey

import android.content.ContentResolver
import android.net.Uri
import org.apache.commons.csv.CSVFormat
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.*
import javax.crypto.spec.*

private val random = SecureRandom()
private fun pick(chars: String) = chars[random.nextInt(chars.length)]
fun generate(length: Int): String {
    val sets = listOf("abcdefghijklmnopqrstuvwxyz", "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "0123456789", "!@#$%&*+-=?_")
    val chars = sets.joinToString("")
    while (true) {
        val value = CharArray(length.coerceIn(16, 128)) { pick(chars) }.concatToString()
        if (sets.all { group -> value.any { it in group } }) return value
    }
}

data class Batch(val rows: List<Login>, val duplicates: Int, val skipped: Int)

fun parseCsv(raw: ByteArray, db: Db): Batch {
    val data = if (raw.size > 1 && raw.take(2).toSet() == setOf((-1).toByte(), (-2).toByte()))
        raw.toString(Charsets.UTF_16) else raw.decodeToString(throwOnInvalidSequence = true).removePrefix("\ufeff")
    val delimiter = listOf(',', ';', '\t').maxBy { c -> data.substringBefore('\n').count { it == c } }
    val seen = db.entries().map { Login(it.title, it.user, it.secret, it.url, it.notes) }.toMutableSet()
    val batch = mutableListOf<Login>()
    var dup = 0
    var skip = 0
    CSVFormat.DEFAULT.builder().setDelimiter(delimiter).build().parse(data.reader()).use {
        val rows = it.iterator()
        val h = rows.next().map { s -> s.trim().lowercase() }
        fun column(vararg keys: String) = h.indexOfFirst { name -> name in keys }
        val fields = listOf(column("name","title"), column("username","user name","login","user"),
            column("password"), column("url","website","origin"), column("notes","note"))
        ensure(h.distinct().size == h.size && -1 !in fields.subList(1,4), "Choose a browser CSV with username, password and URL.")
        for (row in rows) {
            if (row.size() != h.size) { skip++; continue }
            val (title, user, pass, url, notes) = fields.map { i -> if (i < 0) "" else row[i] }
            val name = title.trim().ifEmpty { runCatching { URI(url).host }.getOrNull() ?: url }
            val login = Login(name, user, pass, url, notes)
            try { login.checked() } catch (_: Problem) { skip++; continue }
            if (seen.add(login)) batch.add(login) else dup++
            ensure(batch.size <= 10000, "Import up to 10,000 logins.")
        }
    }
    return Batch(batch, dup, skip)
}

object Transfer {
    private const val PREFIX = "SK1."
    private const val CHARS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private fun cipher(mode: Int, code: String, salt: ByteArray, iv: ByteArray): Cipher {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(code.toCharArray(), salt, 600000, 256)).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(PREFIX.toByteArray())
            key.fill(0)
        }
    }
    fun seal(password: String): Pair<String, String> {
        val code = CharArray(20) { pick(CHARS) }.concatToString()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val body = JSONObject().put("password", password).put("expires", System.currentTimeMillis() / 1000 + 120)
        val blob = cipher(Cipher.ENCRYPT_MODE, code, salt, iv).doFinal(body.toString().toByteArray())
        val packet = PREFIX + Base64.getUrlEncoder().encodeToString(salt + iv + blob)
        ensure(packet.length <= 950, "Password too long for QR.")
        return packet to code.chunked(4).joinToString(" ")
    }
    fun open(packet: String, code: String): String {
        ensure(packet.startsWith(PREFIX) && packet.length in 64..950, "Choose an SK1 packet.")
        val bytes = Base64.getUrlDecoder().decode(packet.drop(4))
        val clear = cipher(Cipher.DECRYPT_MODE, code.replace(" ", "").uppercase(),
            bytes.copyOfRange(0, 16), bytes.copyOfRange(16, 28)).doFinal(bytes, 28, bytes.size - 28)
        val payload = JSONObject(clear.decodeToString())
        ensure(payload.getLong("expires") > System.currentTimeMillis() / 1000, "Transfer expired.")
        return payload.getString("password")
    }
}

fun ContentResolver.readFile(uri: Uri, max: Int = LIMIT): ByteArray {
    require(uri.scheme == "content")
    return requireNotNull(openInputStream(uri)).limited(max)
}

fun ContentResolver.export(uri: Uri, raw: ByteArray) {
    require(uri.scheme == "content")
    requireNotNull(openOutputStream(uri, "wt")).use { it.write(raw) }
    ensure(readFile(uri).contentEquals(raw), "Could not verify the exported copy.")
}

fun Vault.sync(resolver: ContentResolver, uri: Uri): Vault {
    checkLocal()
    val remote = resolver.readFile(uri)
    val state = File(dir, "sync-" + Base64.getUrlEncoder().encodeToString(uri.toString().toByteArray().sha()))
    val base = if (state.exists()) state.readBytes() else null
    val current = raw.sha()
    val other = remote.sha()
    val result = when {
        current.contentEquals(other) -> this
        other.contentEquals(base) -> {
            ensure(resolver.readFile(uri).contentEquals(remote), "Exchange file changed. Try again.")
            atomic(File(dir, "exchange.kdbx"), remote)
            resolver.export(uri, raw)
            this
        }
        current.contentEquals(base) -> {
            val imported = decode(remote, db.credentials)
            ensure(imported.content.group.uuid == db.content.group.uuid, "Different vault. Both files preserved.")
            ensure(resolver.readFile(uri).contentEquals(remote), "Exchange file changed. Try again.")
            adopt(imported, remote)
        }
        else -> throw Problem("Unknown or diverged copies. Both preserved. Restore a separate vault or merge offline.")
    }
    result.rememberExchange(uri)
    return result
}

fun Vault.rememberExchange(uri: Uri) {
    val id = Base64.getUrlEncoder().encodeToString(uri.toString().toByteArray().sha())
    atomic(File(dir, "sync-$id"), raw.sha())
}
