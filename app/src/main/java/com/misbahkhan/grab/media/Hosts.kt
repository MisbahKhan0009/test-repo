package com.misbahkhan.grab.media

/** A large host list kept as sorted 64 bit hashes, about 8 bytes a name. */
class Hosts(private val hashes: LongArray) {
    /** True if the host or one of its parent domains is listed. */
    fun contains(host: String): Boolean {
        var name = host.lowercase()
        while ('.' in name) {
            if (hashes.binarySearch(hash(name)) >= 0) return true
            name = name.substringAfter('.')
        }
        return false
    }

    companion object {
        /** FNV-1a, the same as tools/build_blocklist.py. */
        fun hash(text: String): Long {
            var value = -0x340d631b7bdddcdbL
            for (byte in text.toByteArray()) {
                value = (value xor (byte.toLong() and 0xff)) * 0x100000001b3L
            }
            return value
        }
    }
}
