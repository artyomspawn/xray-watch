package io.github.xraywatch.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ServerChoiceTest {
    private fun node(host: String) = ProfileNode(
        "vless://11111111-2222-4333-8444-555555555555@$host.example:443" +
            "?security=reality&sni=front.example&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    )

    private val first = node("first")
    private val fast = node("fast")
    private val down = node("down")
    private val profiles = Profiles(listOf(first, down, fast), subscription = "https://example.test/a")
    private val delays = mapOf(first.id to 200L, fast.id to 45L)

    @Test
    fun automaticUsesLowestLatencyAndExcludesFailedServer() {
        assertEquals(listOf(fast, first), profiles.ranked(delays))
        assertEquals(listOf(first), profiles.ranked(delays, fast.id))
        assertEquals(emptyList<ProfileNode>(), profiles.ranked(emptyMap()))
    }

    @Test
    fun manualChoiceTakesPriorityAndCanBeReset() {
        val pinned = profiles.select(first.id)
        assertEquals(first, pinned.selected)
        assertNull(pinned.select(null).selected)
        assertThrows<IllegalArgumentException> { profiles.select("missing") }
    }

    @Test
    fun backgroundRefreshPreservesManualChangesAndRejectsStaleDownloads() {
        val changed = profiles.select(fast.id).toggleFavorite(fast.id)
        val refreshed = changed.refreshIfUnchanged(profiles, listOf(fast, first))
        assertEquals(fast, refreshed.selected)
        assertEquals(setOf(fast.id), refreshed.favorites)
        assertEquals(refreshed, refreshed.refreshIfUnchanged(profiles, listOf(down)))
        val other = profiles.replaceSubscription("https://example.test/other", profiles.nodes)
        assertEquals(other, other.refreshIfUnchanged(profiles, listOf(first)))
    }

    @Test
    fun refreshKeepsOnlyExistingFavoritesAndResetsMissingSelection() {
        val pinned = profiles.select(first.id).toggleFavorite(first.id).toggleFavorite(fast.id)
        val next = pinned.replaceSubscription(requireNotNull(profiles.subscription), listOf(fast))
        assertNull(next.selected)
        assertEquals(setOf(fast.id), next.favorites)
        assertEquals(emptySet<String>(), next.toggleFavorite(fast.id).favorites)
        assertThrows<IllegalArgumentException> { next.toggleFavorite(first.id) }
    }
}
