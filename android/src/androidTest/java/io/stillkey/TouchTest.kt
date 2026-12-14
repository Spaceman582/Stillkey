package io.stillkey

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Opt in with -e touch yes only when the device owner is ready. */
class TouchTest {
    @Test fun physicalAuthentication() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("touch") == "yes")
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, UUID.randomUUID().toString())
        val db = fresh(credentials(UUID.randomUUID().toString()))
        val v = Vault(dir, db, byteArrayOf()).save(db.add(listOf(Login("Test", "", "temporary", "", ""))))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var binding: Fingerprint
            scenario.onActivity { a ->
                binding = Fingerprint(a, dir)
                a.screen()
                a.header("Fingerprint test")
                a.page.addView(a.label("Temporary test vault. Touch the sensor once to enable access and again to unlock."))
            }
            try {
                for (first in listOf(true, false)) {
                    val latch = CountDownLatch(1)
                    var error: String? = null
                    var result: app.keemobile.kotpass.database.Credentials? = null
                    scenario.onActivity {
                        binding.prompt(if (first) v else null, { e -> error = e; latch.countDown() }) {
                            result = it
                            latch.countDown()
                        }
                    }
                    assertTrue("Sensor timed out", latch.await(60, TimeUnit.SECONDS))
                    assertNull(error)
                    assertTrue(binding.paired)
                    if (first) SystemClock.sleep(1200)
                    else assertEquals("temporary", decode(v.raw, result!!).entries().single().secret)
                }
            } finally { binding.cancel(); binding.revoke() }
            assertFalse(binding.paired)
        }
    }
}
