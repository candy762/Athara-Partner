package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.location.ui.PostLocationStep

/**
 * Edit post, opened from the Edit button on [PartnerPostCard]. Like [AddPostScreen] it has two steps: the post content, then
 * the map with the post's current places already on it. Save on the map step saves the whole post; going back returns to
 * step 1 with the edits intact.
 */
@Composable
internal fun EditPostScreen(
    post: ShowcaseCard,
    /** Whose posts "Choose from my posts" lists. */
    ownerKey: String,
    defaultLocation: String,
    onDismiss: () -> Unit,
    onSave: (ShowcaseCardDraft) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Set when step 1's Next is tapped; its presence is what shows step 2. Step 1 stays composed underneath.
    var content by remember { mutableStateOf<ShowcaseCardDraft?>(null) }

    Box(modifier.fillMaxSize()) {
        PostForm(
            titleRes = R.string.partner_edit_post_title,
            actionRes = R.string.partner_add_post_next,
            initial = post, ownerKey = ownerKey, defaultLocation = defaultLocation,
            onDismiss = onDismiss, onSave = { content = it }, onDelete = onDelete,
            askLocation = false, stepLabel = stringResource(R.string.partner_add_post_step1),
        )

        content?.let { draft ->
            // A post whose location is plain text (no map places) keeps that text unless a place is added.
            val keptLocation = post.location.ifBlank { defaultLocation }.trim()
            PostLocationStep(
                onBack = { content = null },
                fallbackLocation = keptLocation,
                initialPlaces = post.places,
                publishLabel = R.string.partner_edit_post_save,
                onPublish = { places ->
                    onSave(
                        if (places.isEmpty()) draft.copy(location = keptLocation, places = emptyList())
                        else draft.copy(location = places.first().name, places = places),
                    )
                },
            )
        }
    }
}
