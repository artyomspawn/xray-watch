package io.github.xraywatch.app

import java.security.MessageDigest
import java.util.Base64

internal class ProfileNode(val link: String) {
    val profile = VlessProfile.parse(link)
    val id: String = Base64.getUrlEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(link.substringBefore('#').toByteArray()),
    )
}

internal class Profiles(
    val nodes: List<ProfileNode> = emptyList(),
    val selectedId: String? = null,
    val subscription: String? = null,
    val favorites: Set<String> = emptySet(),
) {
    val selected: ProfileNode? get() = nodes.firstOrNull { it.id == selectedId }

    fun select(id: String?): Profiles {
        require(id == null || nodes.any { it.id == id })
        return Profiles(nodes, id, subscription, favorites)
    }

    fun toggleFavorite(id: String): Profiles {
        require(nodes.any { it.id == id })
        val next = if (id in favorites) favorites - id else favorites + id
        return Profiles(nodes, selectedId, subscription, next)
    }

    fun ranked(latency: Map<String, Long>, exclude: String? = null): List<ProfileNode> =
        nodes.filter { it.id != exclude && it.id in latency }.sortedBy { latency.getValue(it.id) }

    fun refreshIfUnchanged(before: Profiles, updated: List<ProfileNode>): Profiles {
        if (subscription == null || subscription != before.subscription ||
            nodes.map { it.link } != before.nodes.map { it.link }
        ) return this
        return replaceSubscription(subscription, updated)
    }

    fun replaceSubscription(url: String, updated: List<ProfileNode>): Profiles {
        require(updated.isNotEmpty())
        val selection = selectedId?.takeIf { id -> updated.any { it.id == id } }
        return Profiles(updated, selection, url, favorites.intersect(updated.map { it.id }.toSet()))
    }

    companion object {
        fun single(link: String): Profiles {
            val node = ProfileNode(link)
            return Profiles(listOf(node), node.id)
        }
    }
}
