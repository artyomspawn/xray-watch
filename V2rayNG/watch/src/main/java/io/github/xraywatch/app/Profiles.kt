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
) {
    val selected: ProfileNode? get() = nodes.firstOrNull { it.id == selectedId }

    fun select(id: String): Profiles {
        require(nodes.any { it.id == id })
        return Profiles(nodes, id, subscription)
    }

    fun replaceSubscription(url: String, updated: List<ProfileNode>): Profiles {
        require(updated.isNotEmpty())
        val selection = selectedId?.takeIf { id -> updated.any { it.id == id } }
        return Profiles(updated, selection, url)
    }

    companion object {
        fun single(link: String): Profiles {
            val node = ProfileNode(link)
            return Profiles(listOf(node), node.id)
        }
    }
}
