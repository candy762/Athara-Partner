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
 * New post in two steps, opened from the + button on [PostScreen] and from the Home "Create post" buttons.
 * Step 1 is the post content ([PostForm] without its Location row); step 2 ([PostLocationStep]) picks the places on a map and
 * publishes. Going back from step 2 returns to step 1 with everything still filled in. [EditPostScreen] keeps the single form.
 */
@Composable
internal fun AddPostScreen(
    /** Whose posts "Choose from my posts" lists. */
    ownerKey: String,
    defaultLocation: String,
    onDismiss: () -> Unit,
    onSave: (ShowcaseCardDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Set when step 1's Next is tapped; its presence is what shows step 2. Step 1 stays composed underneath, so going back
    // finds the photos and text exactly as they were.
    var content by remember { mutableStateOf<ShowcaseCardDraft?>(null) }

    Box(modifier.fillMaxSize()) {
        PostForm(
            titleRes = R.string.partner_add_post_title,
            actionRes = R.string.partner_add_post_next,
            initial = null, ownerKey = ownerKey, defaultLocation = defaultLocation,
            onDismiss = onDismiss, onSave = { content = it }, onDelete = null,
            askLocation = false, stepLabel = stringResource(R.string.partner_add_post_step1),
        )

        content?.let { draft ->
            PostLocationStep(
                onBack = { content = null },
                fallbackLocation = defaultLocation,
                onPublish = { places ->
                    onSave(
                        // No place added: the post keeps the profile location as plain text, as it did before the map step.
                        if (places.isEmpty()) draft.copy(location = defaultLocation.trim(), places = emptyList())
                        else draft.copy(location = places.first().name, places = places),
                    )
                },
            )
        }
    }
}
