package soc.athara.app.modules.partner.home.components

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.PostPublisher

/**
 * Saves a new post from the Add post form straight into the store and sends it to the backend feed, for callers that
 * don't hold [PostScreen]'s in-memory list (Home's "Create post" buttons). The local save happens first; a failed
 * publish only shows a notice, and editing the post later retries because it still has no remoteId.
 */
internal fun createPostFromDraft(context: Context, scope: CoroutineScope, ownerKey: String, d: ShowcaseCardDraft) {
    // Reload first: the Showcase list screen (opened from the form) writes the store itself.
    val stored = ShowcaseCardStore.load(context, ownerKey).toMutableList()
    val nextId = maxOf(System.currentTimeMillis(), (stored.maxOfOrNull { it.id } ?: 0L) + 1)
    val created = ShowcaseCard(
        nextId, d.header, d.tagline, imagePath = d.imagePath,
        location = d.location, showcasePaths = d.showcasePaths, categories = d.categories,
        ctaType = d.ctaType, ctaLabel = d.ctaLabel, ctaValue = d.ctaValue,
        ctaIcon = d.ctaIcon, ctaStyle = d.ctaStyle, ctaColor = d.ctaColor, ctaExternal = d.ctaExternal,
        scope = d.scope, createdAt = System.currentTimeMillis() / 1000, places = d.places,
    )
    stored.add(0, created)
    ShowcaseCardStore.save(context, ownerKey, stored)
    scope.launch {
        val id = PostPublisher.publish(created.tagline, listOfNotNull(created.imagePath) + created.showcasePaths, created.location, created.places)
        if (id != null) {
            // Re-read: the list may have changed while the upload was running.
            val fresh = ShowcaseCardStore.load(context, ownerKey).toMutableList()
            val i = fresh.indexOfFirst { it.id == created.id }
            if (i >= 0) { fresh[i] = fresh[i].copy(remoteId = id); ShowcaseCardStore.save(context, ownerKey, fresh) }
        } else if (created.tagline.isNotBlank() || created.imagePath != null) {
            Toast.makeText(context, R.string.partner_showcase_card_sync_failed, Toast.LENGTH_LONG).show()
        }
    }
}
