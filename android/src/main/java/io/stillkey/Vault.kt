package io.stillkey

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.cryptography.format.*
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.*
import com.lambdapioneer.argon2kt.*
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.time.Instant
import java.util.*
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

typealias Db = KeePassDatabase.Ver4x
const val LIMIT = 32 * 1024 * 1024
class Problem(message: String) : Exception(message)
fun ensure(ok: Boolean, reason: String) { if (!ok) throw Problem(reason) }

fun InputStream.limited(limit: Int = LIMIT): ByteArray = use {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        ensure(result.size() + n <= limit, "File too large.")
        result.write(buffer, 0, n)
    }
    result.toByteArray()
}

fun ByteArray.sha() = MessageDigest.getInstance("SHA-256").digest(this)
fun credentials(password: String) = Credentials.from(EncryptedValue.fromString(password))
fun validate(pass: String, repeat: String) {
    ensure(pass == repeat, "The master passwords do not match.")
    ensure(pass.trim().length >= 16 && pass.toSet().size >= 6 && pass.length <= 1024 &&
        pass.none { it in "\u0000\r\n" }, "Use 16–1,024 characters. Try six random words.")
}

// Reject unsupported work factors before invoking Argon2, including on imported files.
class VaultKdf : KdfProvider {
    override fun transformKey(kdfParameters: KdfParameters, compositeKey: ByteArray): ByteArray {
        val p = kdfParameters as? KdfParameters.Argon2 ?: throw Problem("Use Argon2id.")
        ensure(p.variant == KdfParameters.Argon2.Variant.Argon2id && p.version == 19u &&
            p.parallelism in 1u..8u && p.iterations in 3uL..20uL &&
            p.memory in 67108864uL..268435456uL && p.salt.size in 16..64 &&
            p.secretKey == null && p.associatedData == null, "Unsupported Argon2id parameters.")
        return Argon2Kt().hash(Argon2Mode.ARGON2_ID, compositeKey, p.salt.toByteArray(),
            p.iterations.toInt(), (p.memory / 1024uL).toInt(), p.parallelism.toInt(), 32).rawHashAsByteArray()
    }
}

// Kotpass validates nonempty blocks. Also verify the final empty block and exact EOF.
private fun checkEnd(bytes: ByteArray, transformed: ByteArray) {
    val input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
    input.position(12)
    var seed: ByteArray? = null
    while (true) {
        val id = input.get().toInt()
        val size = input.int
        require(size in 0..65536 && input.position() + size <= 65536)
        if (id == 4) seed = ByteArray(size).also { input.get(it) }
        else input.position(input.position() + size)
        if (id == 0) break
    }
    input.position(input.position() + 64)
    var index = 0L
    while (true) {
        val tag = ByteArray(32).also { input.get(it) }
        val count = input.int
        require(count in 0..input.remaining())
        if (count == 0) {
            require(!input.hasRemaining() && index > 0)
            val digest = MessageDigest.getInstance("SHA-512")
            val key = digest.digest(requireNotNull(seed) + transformed + byteArrayOf(1))
            val idx = ByteBuffer.allocate(8).order(LITTLE_ENDIAN).putLong(index).array()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(digest.digest(idx + key), "HmacSHA256"))
            require(MessageDigest.isEqual(tag, mac.doFinal(idx + ByteArray(4))))
            return
        }
        input.position(input.position() + count)
        index++
    }
}

fun decode(raw: ByteArray, creds: Credentials, provider: KdfProvider = VaultKdf()): Db {
    try {
        require(raw.size in 128..LIMIT && ByteBuffer.wrap(raw).order(LITTLE_ENDIAN).getInt(8) in 0x40000..0x40001)
        val checked = object : KdfProvider {
            override fun transformKey(kdfParameters: KdfParameters, compositeKey: ByteArray) =
                provider.transformKey(kdfParameters, compositeKey).also { checkEnd(raw, it) }
        }
        return KeePassDatabase.decode(raw.inputStream(), creds, kdfProvider = checked,
            cipherProviders = listOf(BaseCiphers.Aes)) as Db
    } catch (e: Problem) { throw e }
    catch (_: Exception) { throw Problem("Cannot unlock. Check your password and KDBX 4 file.") }
}

fun fresh(creds: Credentials): Db {
    val db = Db.create("Stillkey", Meta(name = "Stillkey", recycleBinUuid = UUID(0, 0)), creds)
    val p = db.header.kdfParameters as KdfParameters.Argon2
    return db.copy(header = db.header.copy(kdfParameters = p.copy(
        variant = KdfParameters.Argon2.Variant.Argon2id, memory = 134217728uL, iterations = 4uL)))
}

fun Db.entries(): List<Entry> = buildList {
    fun collect(group: Group) {
        if (group.uuid == content.meta.recycleBinUuid) return
        addAll(group.entries)
        group.groups.forEach(::collect)
    }
    collect(content.group)
}

val Entry.title get() = fields.title?.content.orEmpty()
val Entry.user get() = fields.userName?.content.orEmpty()
val Entry.secret get() = fields.password?.content.orEmpty()
val Entry.url get() = fields.url?.content.orEmpty()
val Entry.notes get() = fields.notes?.content.orEmpty()

data class Login(val title: String, val user: String, val secret: String, val url: String, val notes: String) {
    fun checked(): Login {
        ensure(title.isNotBlank() && secret.isNotEmpty(), "Enter a title and password.")
        ensure(listOf(title, user, secret, url, notes).all { s -> s.length <= 32000 &&
            s.none { (it < ' ' && it !in "\t\n\r") || it == '\ufffe' || it == '\uffff' } },
            "Unsupported characters or entry too long.")
        return this
    }

    fun entry(previous: Entry = Entry(UUID.randomUUID())): Entry {
        checked()
        val fields = previous.fields + mapOf(
            "Title" to EntryValue.Plain(title), "UserName" to EntryValue.Plain(user),
            "Password" to EntryValue.Encrypted(EncryptedValue.fromString(secret)),
            "URL" to EntryValue.Plain(url), "Notes" to EntryValue.Plain(notes))
        return previous.copy(fields = fields, times = previous.times?.copy(lastModificationTime = Instant.now()))
    }
}

fun Db.add(logins: List<Login>): Db {
    val root = content.group
    return copy(content = content.copy(group = root.copy(entries = root.entries + logins.map { it.entry() })))
}

fun Db.edit(item: Entry, replacement: Login?): Db {
    require(entries().any { it.uuid == item.uuid })
    val bin = content.meta.recycleBinUuid
    var found = false
    fun update(group: Group): Group {
        if (group.uuid == bin) {
            found = true
            return if (replacement == null) group.copy(entries = group.entries + item) else group
        }
        return group.copy(groups = group.groups.map(::update), entries = group.entries.mapNotNull {
            if (it.uuid == item.uuid) replacement?.entry(it) else it
        })
    }
    var root = update(content.group)
    var meta = content.meta
    if (replacement == null && !found) {
        val trash = Group(UUID.randomUUID(), "Recycle Bin", entries = listOf(item))
        root = root.copy(groups = root.groups + trash)
        meta = meta.copy(recycleBinEnabled = true, recycleBinUuid = trash.uuid, recycleBinChanged = Instant.now())
    }
    return copy(content = content.copy(group = root, meta = meta))
}

fun atomic(file: File, bytes: ByteArray) {
    file.parentFile!!.mkdirs()
    val tmp = File.createTempFile("txn", null, file.parentFile)
    try {
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE)
    } finally { tmp.delete() }
}

data class Vault(val dir: File, val db: Db, val raw: ByteArray) {
    val path get() = File(dir, "vault.kdbx")
    val previous get() = File(dir, "previous.kdbx")
    fun verify(password: String) {
        ensure(MessageDigest.isEqual((db.credentials.passphrase ?: db.credentials.key!!).getBinary(), password.toByteArray().sha()),
            "Check your master password.")
    }

    fun checkLocal() {
        ensure(if (raw.isEmpty()) !path.exists() else path.inputStream().limited().contentEquals(raw),
            "Local vault changed. Lock and reopen.")
    }

    fun adopt(next: Db, bytes: ByteArray): Vault {
        checkLocal()
        if (raw.isNotEmpty()) atomic(previous, raw)
        atomic(path, bytes)
        return Vault(dir, next, bytes)
    }

    fun save(next: Db, provider: KdfProvider = VaultKdf()): Vault {
        val out = ByteArrayOutputStream()
        val encoded = next.encode(out, kdfProvider = provider) as Db
        ensure(out.size() <= LIMIT, "Vault exceeds 32 MiB.")
        return adopt(encoded, out.toByteArray())
    }
}
