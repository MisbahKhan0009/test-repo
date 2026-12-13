package app.unsaid.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Holds PIN digits in a wipeable CharArray rather than an immutable String. */
class PasscodeBuffer(val max: Int) {
    private val chars = CharArray(max)
    var length by mutableIntStateOf(0)
        private set

    fun append(c: Char): Boolean { if (length >= max) return false; chars[length] = c; length++; return true }
    fun backspace() { if (length > 0) { length--; chars[length] = '0' } }
    fun toCharArray(): CharArray = chars.copyOf(length)
    fun clear() { chars.fill('0'); length = 0 }
}
