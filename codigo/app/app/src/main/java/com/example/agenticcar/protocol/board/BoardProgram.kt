package com.example.agenticcar.protocol.board

import java.security.MessageDigest

/** A program for the board, as built by ESP-IDF: the file that replaces the one in the board's memory. */
class BoardProgram private constructor(val bytes: ByteArray, val version: String) {

    /** Whether it is newer than [installed], written like "0.1.7". Anything unreadable counts as not newer. */
    fun isNewerThan(installed: String): Boolean {
        val mine = numbers(version) ?: return false
        val theirs = numbers(installed) ?: return false
        return compareValuesBy(mine, theirs, { it[0] }, { it[1] }, { it[2] }) > 0
    }

    companion object {
        private const val VERSION_AT = 48
        private const val NAME_AT = 80
        private const val TEXT_SIZE = 32
        private const val DIGEST_SIZE = 32
        private const val ESP32_S3 = 9
        private const val NAME = "leitor-xj"

        /** Null when [bytes] is not a whole program for this board. The board checks all of this again. */
        fun parse(bytes: ByteArray): BoardProgram? {
            if (bytes.size < NAME_AT + TEXT_SIZE + DIGEST_SIZE) return null
            if (bytes[0] != 0xE9.toByte() || bytes[12].toInt() != ESP32_S3 || text(bytes, NAME_AT) != NAME) return null
            val body = bytes.size - DIGEST_SIZE
            val digest = MessageDigest.getInstance("SHA-256").apply { update(bytes, 0, body) }.digest()
            if (!digest.contentEquals(bytes.copyOfRange(body, bytes.size))) return null
            return BoardProgram(bytes, text(bytes, VERSION_AT))
        }

        private fun text(b: ByteArray, at: Int) = String(b, at, TEXT_SIZE, Charsets.ISO_8859_1).substringBefore('\u0000')

        private fun numbers(version: String): List<Int>? =
            version.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }
    }
}
