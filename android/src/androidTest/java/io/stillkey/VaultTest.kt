package io.stillkey

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class VaultTest {
    private val env = InstrumentationRegistry.getInstrumentation()
    private val creds = credentials("Autumn paper lantern meadow cedar sample")

    @Test fun siteIcon() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        val png = Icons.fetch("github.com")
        val db = Icons.put(fresh(creds), "github.com", png)
        val dir = File(env.targetContext.cacheDir, UUID.randomUUID().toString())
        val raw = Vault(dir, db, byteArrayOf()).save(db).raw
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains("github.com"))
        assertFalse(raw.toString(Charsets.ISO_8859_1).contains("PNG\r\n"))
        val reopened = decode(raw, creds)
        assertNotNull(Icons.get(reopened, "github.com"))
        assertNull(Icons.get(Icons.put(reopened, "github.com", null), "github.com"))
        File(env.targetContext.cacheDir, "icon.kdbx").writeBytes(raw)
    }

    @Test fun iconHosts() {
        assertNull(Icons.host("http://127.0.0.1"))
        assertNull(Icons.host("https://user:pass@example.org"))
        assertNull(Icons.host("localhost"))
        assertNull(Icons.host("https://example.org:8080"))
        assertEquals("example.org", Icons.host("https://Example.org/path?q=1"))
    }

    @Test fun createEditLock() {
        val dir = File(env.targetContext.cacheDir, UUID.randomUUID().toString())
        val db = fresh(creds)
        val demo = Login("Demo", "user", "fake", "https://example.org", "line\n2")
        val v = Vault(dir, db, byteArrayOf()).save(db.add(listOf(demo)))
        val reopened = decode(v.raw, creds)
        assertEquals("fake", reopened.entries().single().secret)
        assertTrue(runCatching { decode(v.raw, credentials("wrong")) }.isFailure)
        assertTrue(runCatching { decode(v.raw + 0.toByte(), creds) }.isFailure)
        val deleted = v.save(reopened.edit(reopened.entries().single(), null))
        assertTrue(decode(deleted.raw, creds).entries().isEmpty())
        assertArrayEquals(v.raw, deleted.previous.readBytes())
        assertTrue(runCatching { v.save(db) }.isFailure)
        File(env.targetContext.cacheDir, "new.kdbx").writeBytes(v.raw)
    }

    @Test fun desktopExchange() {
        val assets = env.context.assets
        org.junit.Assume.assumeTrue("desktop.kdbx" in assets.list("")!!)
        val raw = assets.open("desktop.kdbx").limited()
        val db = decode(raw, creds)
        val e = db.entries().single()
        assertEquals("synthetic-🔑", e.secret)
        assertEquals("two\nlines", e.notes)
        val host = Icons.host(e.url)
        assertEquals("example.org", host)
        val image = requireNotNull(Icons.get(db, host))
        assertEquals(64, image.width)
        val updated = db.edit(e, Login(e.title, "Mobile", e.secret, e.url, e.notes))
        val dir = File(env.targetContext.cacheDir, UUID.randomUUID().toString())
        val v = Vault(dir, db, byteArrayOf()).save(updated)
        assertNotNull(Icons.get(decode(v.raw, creds), host))
        File(env.targetContext.cacheDir, "return.kdbx").writeBytes(v.raw)
    }
}
