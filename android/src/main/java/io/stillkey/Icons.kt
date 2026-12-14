package io.stillkey

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.keemobile.kotpass.models.CustomDataValue
import okhttp3.*
import java.io.ByteArrayOutputStream
import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.Base64
import java.util.concurrent.TimeUnit

object Icons {
    private const val PREFIX = "Stillkey.Favicon.v1."
    private val domain = Regex("""(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}""")
    fun host(url: String): String? = runCatching {
        val uri = URI(if ("://" in url) url.trim() else "https://" + url.trim())
        require(uri.scheme.lowercase() in listOf("https", "http") && uri.userInfo == null &&
            uri.port in listOf(-1, 80, 443))
        val name = IDN.toASCII(uri.rawAuthority.substringBefore(':').trimEnd('.')).lowercase()
        require(domain.matches(name) && name.length <= 253 &&
            listOf(".local", ".lan", ".internal", ".localhost", ".onion", ".home.arpa").none(name::endsWith))
        name
    }.getOrNull()

    fun get(db: Db, host: String?): Bitmap? = runCatching {
        val encoded = db.content.meta.customData[PREFIX + host]?.value ?: return null
        require(encoded.length <= 44000)
        png(Base64.getDecoder().decode(encoded), 64)
    }.getOrNull()

    fun put(db: Db, host: String, data: ByteArray?): Db {
        require(host == host(host))
        val meta = db.content.meta
        val icons = meta.customData.toMutableMap()
        if (data == null) icons.remove(PREFIX + host)
        else {
            require(data.size <= 32768)
            icons[PREFIX + host] = CustomDataValue(Base64.getEncoder().encodeToString(data))
        }
        return db.copy(content = db.content.copy(meta = meta.copy(customData = icons)))
    }

    private fun png(bytes: ByteArray, max: Int): Bitmap {
        require(ByteBuffer.wrap(bytes).long == 0x89504e470d0a1a0auL.toLong())
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..max && bounds.outHeight in 1..max)
        return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
    }

    // ICO may carry PNG frames or bottom-up, uncompressed BGRA bitmaps.
    private fun ico(bytes: ByteArray): Bitmap {
        val b = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        require(b.int == 65536)
        val count = b.short.toInt()
        require(count in 1..64 && bytes.size >= 6 + 16 * count)
        val frames = (0 until count).map { 6 + 16 * it }
        for (i in frames.sortedByDescending { (b.get(it).toInt() - 1) and 255 }) {
            val size = b.getInt(i + 8)
            val offset = b.getInt(i + 12)
            if (size !in 40..bytes.size || offset !in 0..bytes.size - size) continue
            if (b.getInt(offset) != 40) {
                runCatching { png(bytes.copyOfRange(offset, offset + size), 256) }.getOrNull()?.let { return it }
                continue
            }
            val w = b.getInt(offset + 4)
            val h = b.getInt(offset + 8) / 2
            if (w !in 1..256 || h !in 1..256 || b.getShort(offset + 14).toInt() != 32 ||
                b.getInt(offset + 16) != 0 || size < 40 + w * h * 4) continue
            val pixels = IntArray(w * h) { n -> b.getInt(offset + 40 + ((h - 1 - n / w) * w + n % w) * 4) }
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
        throw Problem("Unsupported icon format.")
    }

    fun normalize(bytes: ByteArray): ByteArray {
        val image = if (bytes.first() == 0.toByte()) ico(bytes) else png(bytes, 512)
        val out = ByteArrayOutputStream()
        val scale = 64f / maxOf(image.width, image.height)
        Bitmap.createScaledBitmap(image, maxOf(1, (image.width * scale).toInt()),
            maxOf(1, (image.height * scale).toInt()), true).compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray().also { require(it.size in 1..32768) }
    }

    private val client by lazy {
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .callTimeout(10, TimeUnit.SECONDS).dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    Dns.SYSTEM.lookup(hostname).filter {
                        val a = it.address.map { b -> b.toInt() and 255 }
                        !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isSiteLocalAddress &&
                            !it.isLinkLocalAddress && !it.isMulticastAddress &&
                            if (a.size == 16) a[0] in 32..63
                            else a[0] in 1..223 && !(a[0] == 100 && a[1] in 64..127) &&
                                !(a[0] == 198 && a[1] in 18..19)
                    }.ifEmpty { throw UnknownHostException() }
            }).build()
    }

    fun fetch(name: String): ByteArray {
        require(host(name) == name)
        val req = Request.Builder().url("https://$name/favicon.ico").build()
        return try {
            client.newCall(req).execute().use {
                require(it.code == 200)
                normalize(it.body!!.byteStream().limited(256 * 1024))
            }
        } catch (_: Exception) { throw Problem("No supported icon found. Existing icon kept.") }
    }
}
