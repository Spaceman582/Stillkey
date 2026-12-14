package io.stillkey

import android.content.pm.ActivityInfo
import android.graphics.*
import android.view.*
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class ScreensTest {
    private val env = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: MainActivity
    private fun ui(action: MainActivity.() -> Unit) = env.runOnMainSync { activity.action() }
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun MainActivity.buttonText(s: String) = views(root).filterIsInstance<TextView>().first { it.text.toString() == s }
    private fun MainActivity.fields() = views(root).filterIsInstance<EditText>()
    private fun await(text: String) {
        repeat(150) {
            var ready = false
            ui { ready = runCatching { buttonText(text).isEnabled }.getOrDefault(false) }
            if (ready) return
            Thread.sleep(100)
        }
        fail("Missing view: $text")
    }
    private fun snap(file: String) {
        Thread.sleep(350)
        ui {
            assertTrue(root.height > root.width && root.width > 0)
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(cacheDir, "ui-$file.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun gateEditorThemesLock() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity = it }
            val pass = "Autumn paper lantern meadow cedar sample"
            val demo = "Demo " + UUID.randomUUID().toString().take(6)
            ui {
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, requestedOrientation)
                assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                prefs.edit().putString("theme","Dark").apply()
                gate(true)
                fields()[0].setText(demo)
                fields()[1].setText(pass)
                fields()[2].setText(pass)
                buttonText("Create vault").performClick()
            }
            await("Logins")
            ui { buttonText("＋  New").performClick() }
            ui {
                fields()[0].setText("Design studio")
                fields()[1].setText("demo@example.org")
                fields()[2].setText("fictional")
                fields()[3].setText("https://example.org")
                fields()[4].setText("Personal workspace")
                buttonText("Save login").performClick()
            }
            await("Copy password")
            snap("detail")
            ui {
                buttonText("Show").performClick()
                assertTrue(buttonText("fictional").isShown)
                buttonText("Hide").performClick()
                val fake = listOf("Cloud storage", "Email", "Home server", "Music", "Notes", "Work")
                change({ it.add(fake.map { name -> Login(name, "demo@example.org", "demo", "", "") }) })
            }
            await("Logins")
            snap("dark")
            ui {
                fields()[0].setText("Design")
                assertTrue(buttonText("1 login").isShown)
                fields()[0].setText("")
                settings()
                buttonText("Light").performClick()
                assertFalse(dark)
                logins()
            }
            snap("light")
            ui { buttonText("Lock").performClick() }
            await("Unlock vault")
            Thread.sleep(1450)
            for (ms in listOf(210, 670, 1090, 1320)) {
                ui { root.findViewWithTag<Dial>("dial").seek(ms) }
                snap("phase-$ms")
            }
            snap("gate")
            ui {
                assertTrue(fields().single().text.isEmpty())
                fields().single().setText(pass)
                buttonText("Unlock").performClick()
            }
            await("Logins")
            ui {
                assertEquals(7, current.db.entries().size)
                assertEquals(demo, name(current.dir))
                settings()
                buttonText("Dark").performClick()
                assertTrue(dark)
                lock()
            }
        }
    }

    @Test fun desktopMotion() {
        assertEquals(-112f, Phase(0).turn, 0f)
        assertEquals(30f, Phase(670).turn, .001f)
        assertEquals(1f, Phase(670).lift, .001f)
        assertEquals(0f, Phase(1090).lift, 0f)
        assertTrue(Phase(1090).pulse in .58f.. .60f)
        assertEquals(0f, Phase(1320).turn, 0f)
        assertEquals(1f, Phase(1320).pulse, 0f)
    }

    @Test fun csvQrAndBiometricComponent() {
        val pass = "Autumn paper lantern meadow cedar sample"
        val db = fresh(credentials(pass))
        val data = "name,url,username,password\nDemo,https://example.org,user,fake\nDemo,https://example.org,user,fake\nx,,,"
        val batch = parseCsv(data.toByteArray(), db)
        assertEquals(1, batch.rows.size)
        assertEquals(1, batch.duplicates)
        assertEquals(1, batch.skipped)
        val (qr, code) = Transfer.seal("demo-🔑")
        assertEquals("demo-🔑", Transfer.open(qr, code))
        val dir = File(env.targetContext.cacheDir, UUID.randomUUID().toString())
        val v = Vault(dir, db, byteArrayOf()).save(db.add(batch.rows))
        val creds = app.keemobile.kotpass.database.Credentials.from(keyData = pass.toByteArray().sha())
        val biometric = decode(v.raw, creds)
        assertEquals("fake", biometric.entries().single().secret)
        val saved = v.save(biometric)
        assertEquals("fake", decode(saved.raw, credentials(pass)).entries().single().secret)
    }
}
