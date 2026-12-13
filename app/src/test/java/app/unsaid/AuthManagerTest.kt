package app.unsaid

import app.unsaid.security.*
import org.junit.Assert.*
import org.junit.Test

class AuthManagerTest {
    private var now = 1_000_000L
    private val store = InMemorySecurityStore()
    private val protector = SoftwareKeyProtector()
    private fun mgr(p: KeyProtector = protector) = AuthManager(store, p, iterations = 1000, clock = { now })
    private val good = "482915".toCharArray()

    @Test fun setupThenUnlock() {
        val m = mgr(); val k = m.setup(good)
        val dbKey = k.databaseKey()
        val r = m.unlock(good)
        assertTrue(r is UnlockResult.Success)
        assertArrayEquals(dbKey, (r as UnlockResult.Success).keys.databaseKey())
    }

    @Test fun storedMetadataContainsNoPlaintextSecrets() {
        val m = mgr(); val k = m.setup(good)
        val meta = store.load()!!
        val master = k.masterCopyForTest()
        assertFalse(String(meta.wrappedMasterKey, Charsets.ISO_8859_1).contains("482915"))
        assertFalse(meta.wrappedMasterKey.toList().windowed(master.size).any { it.toByteArray().contentEquals(master) })
    }

    @Test fun wrongPasscodeDoesNotUnlock() {
        val m = mgr(); m.setup(good)
        assertTrue(m.unlock("111222".toCharArray()) is UnlockResult.Wrong)
    }

    @Test fun throttlingEscalatesAndPersists() {
        val m = mgr(); m.setup(good)
        repeat(4) { assertEquals(0L, (m.unlock("000001".toCharArray()) as UnlockResult.Wrong).lockedForMs) }
        assertEquals(30_000L, (m.unlock("000001".toCharArray()) as UnlockResult.Wrong).lockedForMs)
        // New manager instance (simulates force-close): lockout persists, even for the right code.
        val m2 = mgr()
        assertTrue(m2.unlock(good) is UnlockResult.Throttled)
        now += 30_001
        assertTrue(m2.unlock(good) is UnlockResult.Success)
        assertEquals(0, store.load()!!.failedAttempts)
    }

    @Test fun delayIncreasesMonotonically() {
        var prev = 0L
        for (i in 1..12) { val d = Throttle.delayMsFor(i); assertTrue(d >= prev); prev = d }
        assertTrue(Throttle.delayMsFor(9) > Throttle.delayMsFor(5))
    }

    @Test fun clockMovedBackCannotExtendLockBeyondMax() {
        assertEquals(Throttle.maxDelayMs(), Throttle.remainingMs(Long.MAX_VALUE, 0))
    }

    @Test fun changePasscodeKeepsSameKeys() {
        val m = mgr(); val k = m.setup(good)
        val dbKey = k.databaseKey()
        val r = m.changePasscode(good, "907315".toCharArray())
        assertTrue(r is UnlockResult.Success)
        assertTrue(m.unlock(good) is UnlockResult.Wrong)
        val ok = m.unlock("907315".toCharArray()) as UnlockResult.Success
        assertArrayEquals(dbKey, ok.keys.databaseKey())
    }

    @Test fun changePasscodeRequiresCurrent() {
        val m = mgr(); m.setup(good)
        assertTrue(m.changePasscode("000009".toCharArray(), "907315".toCharArray()) is UnlockResult.Wrong)
        assertTrue(m.unlock(good) is UnlockResult.Success)
    }

    @Test fun destroyedKeystoreMakesDataUnrecoverable() {
        val m = mgr(); m.setup(good)
        val other = mgr(SoftwareKeyProtector()) // a different keystore key, as after reset/restore elsewhere
        assertTrue(other.unlock(good) is UnlockResult.Wrong)
    }

    @Test fun destroyCredentialsClearsState() {
        val m = mgr(); m.setup(good); m.destroyCredentials()
        assertFalse(m.isSetUp())
    }

    @Test fun sessionCloseBlocksKeyAccess() {
        val k = mgr().setup(good); k.close()
        assertFalse(k.isOpen)
        assertThrows(IllegalStateException::class.java) { k.databaseKey() }
    }

    @Test fun subKeysAreIndependent() {
        val k = mgr().setup(good)
        assertFalse(k.databaseKey().contentEquals(k.audioKey("x")))
        assertFalse(k.audioKey("x").contentEquals(k.audioKey("y")))
    }

    @Test fun passcodePolicy() {
        assertNull(PasscodePolicy.validate("482915".toCharArray()))
        assertEquals(PasscodePolicy.Problem.ALL_SAME, PasscodePolicy.validate("111111".toCharArray()))
        assertEquals(PasscodePolicy.Problem.SEQUENTIAL, PasscodePolicy.validate("123456".toCharArray()))
        assertEquals(PasscodePolicy.Problem.SEQUENTIAL, PasscodePolicy.validate("987654".toCharArray()))
        assertEquals(PasscodePolicy.Problem.TOO_SHORT, PasscodePolicy.validate("123".toCharArray()))
        assertEquals(PasscodePolicy.Problem.TOO_LONG, PasscodePolicy.validate("1357913579135".toCharArray()))
        assertEquals(PasscodePolicy.Problem.NOT_DIGITS, PasscodePolicy.validate("12ab56".toCharArray()))
        assertNull(PasscodePolicy.validate("4829".toCharArray()))
        assertNull(PasscodePolicy.validate("482915730184".toCharArray()))
    }

    @Test fun autoLockPolicyCalculation() {
        assertTrue(AutoLockPolicy.IMMEDIATE.shouldLock(0))
        assertFalse(AutoLockPolicy.THIRTY_SECONDS.shouldLock(29_999))
        assertTrue(AutoLockPolicy.THIRTY_SECONDS.shouldLock(30_000))
        assertFalse(AutoLockPolicy.ONE_MINUTE.shouldLock(59_000))
        assertTrue(AutoLockPolicy.FIVE_MINUTES.shouldLock(300_000))
        assertFalse(AutoLockPolicy.FIVE_MINUTES.shouldLock(299_999))
    }

    @Test fun fileStoreRoundTrip() {
        val f = java.io.File.createTempFile("sec", ".json")
        try {
            val s = FileSecurityStore(f)
            val m = AuthManager(s, protector, 1000); m.setup(good)
            m.saveBiometric(BiometricBlob(byteArrayOf(1, 2), byteArrayOf(3, 4)))
            val loaded = FileSecurityStore(f).load()!!
            assertEquals(6, loaded.passcodeLength)
            assertArrayEquals(byteArrayOf(3, 4), loaded.biometric!!.blob)
            assertTrue(AuthManager(FileSecurityStore(f), protector, 1000).unlock(good) is UnlockResult.Success)
        } finally { f.delete() }
    }
}

private fun SessionKeys.masterCopyForTest(): ByteArray {
    val m = SessionKeys::class.java.getDeclaredMethod("masterCopy\$app_debug")
    m.isAccessible = true
    return m.invoke(this) as ByteArray
}
