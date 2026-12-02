package io.github.xraywatch.app

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class ProfileFileTest {
    @TempDir
    lateinit var directory: File

    @Test
    fun `missing incoming file leaves the saved profile alone`() {
        val saved = File(directory, "profile.txt")
        saved.writeText("previous profile")
        assertNull(ProfileFile(directory).importPending())
        assertEquals("previous profile", saved.readText())
    }

    @Test
    fun `unusable incoming profiles are rejected before replacing the saved profile`() {
        val saved = File(directory, "profile.txt")
        saved.writeText("previous profile")
        val incoming = File(directory, "incoming-profile.txt")
        for (contents in listOf("https://example.test/subscription", "x".repeat(VlessProfile.MAX_LINK_LENGTH + 1))) {
            incoming.writeText(contents)
            assertThrows<IllegalArgumentException> { ProfileFile(directory).importPending() }
            assertEquals("previous profile", saved.readText())
        }
    }
}
