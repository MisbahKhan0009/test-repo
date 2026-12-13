package app.unsaid

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.unsaid.security.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Exercises the real Android Keystore wrapping layer and file-persisted throttle state. */
@RunWith(AndroidJUnit4::class)
class AuthInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val file = File(ctx.filesDir, "auth-test-${System.nanoTime()}.json")
    private val alias = "unsaid_test_${System.nanoTime()}"
    private val protector = AndroidKeystoreProtector(alias)
    private fun mgr(now: () -> Long = System::currentTimeMillis) = AuthManager(FileSecurityStore(file), protector, 10_000, now)

    @After fun tearDown() { protector.destroy(); file.delete() }

    @Test fun setupUnlockWrongAndPersistedThrottle() {
        val code = "482915".toCharArray()
        val keys = mgr().setup(code)
        val db = keys.databaseKey()
        assertTrue(mgr().unlock(code) is UnlockResult.Success)
        repeat(5) { mgr().unlock("000009".toCharArray()) }
        assertTrue("throttle survives a fresh manager (process restart)", mgr().unlock(code) is UnlockResult.Throttled)
        var t = System.currentTimeMillis() + 31_000
        val r = mgr { t }.unlock(code)
        assertTrue(r is UnlockResult.Success)
        assertArrayEquals(db, (r as UnlockResult.Success).keys.databaseKey())
    }

    @Test fun keystoreWrapMeansMetadataAloneIsUseless() {
        val code = "482915".toCharArray()
        mgr().setup(code)
        protector.destroy() // simulate the Keystore key being lost
        assertFalse(mgr().unlock(code) is UnlockResult.Success)
    }

    @Test fun changePasscodePreservesKeys() {
        val a = "482915".toCharArray(); val b = "907315".toCharArray()
        val k = mgr().setup(a); val db = k.databaseKey()
        assertTrue(mgr().changePasscode(a, b) is UnlockResult.Success)
        assertTrue(mgr().unlock(a) is UnlockResult.Wrong)
        assertArrayEquals(db, ((mgr().unlock(b)) as UnlockResult.Success).keys.databaseKey())
    }
}
