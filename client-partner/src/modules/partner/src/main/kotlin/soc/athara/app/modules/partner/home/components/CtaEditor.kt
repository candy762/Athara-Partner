package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.SubdirectoryArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R

internal const val CtaLabelMax = 30

/** Everything the partner can customise on the post's button, kept while the form is open. */
@Stable
internal class CtaFormState(initial: ShowcaseCard?) {
    var dest by mutableStateOf(CtaDest.from(initial?.ctaType.orEmpty()))
    var value by mutableStateOf(initial?.ctaValue.orEmpty())
    var label by mutableStateOf(initial?.ctaLabel.orEmpty())
    var icon by mutableStateOf(initial?.ctaIcon?.takeIf { it.isNotBlank() } ?: dest.defaultIcon)
    /** Website only. Off = opens inside the app; on = opens in the traveler's chosen browser. */
    var external by mutableStateOf(initial?.ctaExternal ?: false)
    // Suggested label/icon follow the destination until the partner picks their own.
    var labelEdited by mutableStateOf(!initial?.ctaLabel.isNullOrBlank())
    var iconAuto by mutableStateOf(initial?.ctaIcon.isNullOrBlank())
    var touched by mutableStateOf(false)

    val error: Int? get() = ctaInputError(dest, value)
    val isValid: Boolean get() = label.isNotBlank() && error == null && (dest.input != CtaInput.Screen || value.isNotBlank())

    fun pick(d: CtaDest, defaultLabel: String) {
        dest = d
        value = if (d.input == CtaInput.Screen) CtaScreen.Profile.key else ""
        touched = false
        if (iconAuto) icon = d.defaultIcon
        if (!labelEdited) label = defaultLabel
    }
}


@Composable
internal fun CtaEditor(s: CtaFormState) {
    val context = LocalContext.current
    var iconsDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CtaStep(1, R.string.partner_cta_step_where)
        CtaDest.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { d ->
                    DestCard(d, selected = d == s.dest, modifier = Modifier.weight(1f)) {
                        s.pick(d, context.getString(d.suggestions.first()))
                    }
                }
            }
        }

        when (s.dest.input) {
            CtaInput.Url, CtaInput.Phone, CtaInput.Email -> {
                val (hint, keyboard) = when (s.dest.input) {
                    CtaInput.Phone -> R.string.partner_cta_hint_phone to KeyboardType.Phone
                    CtaInput.Email -> R.string.partner_cta_hint_email to KeyboardType.Email
                    else -> R.string.partner_cta_hint_url to KeyboardType.Uri
                }
                FormTextField(
                    s.value, { s.value = it.take(200); s.touched = true }, stringResource(hint),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                    isError = s.touched && s.error != null,
                )
                if (s.touched && s.error != null) {
                    Text(stringResource(s.error!!), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
            CtaInput.Screen -> CtaTextOptions(
                CtaScreen.entries.map { sc -> CtaOption(stringResource(sc.label), selected = sc.key == s.value) { s.value = sc.key } },
            )
            CtaInput.None -> Unit
        }

        // Tells the partner exactly what travelers get.
        val outlineShape = RoundedCornerShape(10.dp)
        val outcomeRes = if (s.dest == CtaDest.Web && !s.external) R.string.partner_cta_out_app else s.dest.outcome
        Row(
            Modifier.fillMaxWidth().clip(outlineShape).border(1.dp, ctaOutline(), outlineShape).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.SubdirectoryArrowRight, null, tint = PartnerColors.accent, modifier = Modifier.padding(end = 8.dp).size(18.dp))
            val shown = if (s.dest.input in listOf(CtaInput.Url, CtaInput.Phone, CtaInput.Email) && s.value.isNotBlank()) " · ${s.value.trim()}" else ""
            Text(stringResource(outcomeRes) + shown, color = PartnerColors.textSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
            if (s.dest == CtaDest.Web) BrowserPill(stringResource(R.string.partner_cta_browser), on = s.external) { s.external = !s.external }
        }

        CtaStep(2, R.string.partner_cta_step_say)
        FormTextField(
            s.label, { s.label = it.take(CtaLabelMax); s.labelEdited = true }, stringResource(R.string.partner_showcase_card_cta_label_hint),
            footer = "${s.label.length} / $CtaLabelMax", isError = s.label.isBlank() && s.labelEdited,
        )
        CtaTextOptions(
            s.dest.suggestions.map { res ->
                val text = stringResource(res)
                CtaOption(text, selected = s.label == text) { s.label = text; s.labelEdited = false }
            },
        )

        CtaSubtitle(R.string.partner_cta_icon)
        WrapRow(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val shown = if (s.icon !in CtaPrimaryIcons && ctaIcon(s.icon) != null) listOf(s.icon) + CtaPrimaryIcons else CtaPrimaryIcons
            shown.forEach { key ->
                IconTile(selected = s.icon == key, description = key, onClick = { s.icon = key; s.iconAuto = false }) {
                    ctaIcon(key)?.let { Icon(it, null, modifier = Modifier.size(22.dp)) }
                }
                IconDivider()
            }
            IconTile(selected = s.icon == CtaNoIcon, description = stringResource(R.string.partner_cta_no_icon), onClick = { s.icon = CtaNoIcon; s.iconAuto = false }) {
                Icon(Icons.Outlined.Block, null, modifier = Modifier.size(22.dp))
            }
            IconDivider()
            PlusTile(stringResource(R.string.partner_cta_more_icons)) { iconsDialog = true }
        }
    }

    if (iconsDialog) {
        AlertDialog(
            onDismissRequest = { iconsDialog = false },
            title = { Text(stringResource(R.string.partner_cta_more_icons)) },
            text = {
                WrapRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CtaMoreIcons.forEach { key ->
                        IconTile(selected = s.icon == key, description = key, onClick = { s.icon = key; s.iconAuto = false; iconsDialog = false }) {
                            ctaIcon(key)?.let { Icon(it, null, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ iconsDialog = false }) { Text(stringResource(R.string.partner_cta_done)) } },
        )
    }
}


@Composable
private fun CtaStep(n: Int, label: Int) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(PartnerColors.tealMid), contentAlignment = Alignment.Center) {
            Text("$n", color = PartnerColors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(stringResource(label), color = PartnerColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun CtaSubtitle(label: Int) {
    Text(stringResource(label), color = PartnerColors.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun DestCard(dest: CtaDest, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.heightIn48()
            .shadow(3.dp, shape, ambientColor = Color.Black.copy(alpha = 0.12f), spotColor = Color.Black.copy(alpha = 0.18f))
            .clip(shape)
            .background(if (selected) PartnerColors.tealLight else PartnerColors.cardSurface)
            .border(if (selected) 2.dp else 1.dp, if (selected) PartnerColors.accent else ctaOutline(), shape)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(dest.icon, null, tint = if (selected) PartnerColors.accent else PartnerColors.textPrimary, modifier = Modifier.size(20.dp))
        Text(stringResource(dest.label), color = PartnerColors.textPrimary, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
    }
}

private fun Modifier.heightIn48(): Modifier = this.height(52.dp)

@Composable
private fun IconTile(selected: Boolean, description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.size(44.dp).clip(shape).background(if (selected) PartnerColors.tealMid else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides PartnerColors.accent,
        ) { content() }
    }
}

@Composable
private fun IconDivider() {
    Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(20.dp).background(ctaOutline()))
}

@Composable
private fun PlusTile(description: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val size = 44.dp
    Box(
        Modifier.size(size).clip(shape).border(1.dp, PartnerColors.divider, shape)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Add, null, tint = PartnerColors.textPrimary, modifier = Modifier.size(20.dp)) }
}

/** Light gray outline used by the CTA placeholders. */
@Composable
private fun ctaOutline(): Color = if (PartnerColors.isDark) PartnerColors.divider else Color(0xFFD3D9DA)

private class CtaOption(val text: String, val selected: Boolean, val onClick: () -> Unit)

/** Text-only options separated by thin vertical lines; teal text, selected one highlighted. */
@Composable
private fun CtaTextOptions(options: List<CtaOption>) {
    val shape = RoundedCornerShape(8.dp)
    WrapRow(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, o ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(shape).background(if (o.selected) PartnerColors.tealMid else Color.Transparent)
                        .clickable(role = Role.Button, onClick = o.onClick).padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Text(o.text, color = PartnerColors.accent, fontSize = 14.sp, fontWeight = if (o.selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
                if (i < options.lastIndex) Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(16.dp).background(ctaOutline()))
            }
        }
    }
}

/** Toggle: filled teal = opens in the traveler's chosen browser; outlined = opens inside the app (default). */
@Composable
private fun BrowserPill(text: String, on: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val onAccent = if (PartnerColors.isDark) Color(0xFF0F1415) else Color.White
    Box(
        Modifier.height(30.dp).clip(shape)
            .background(if (on) PartnerColors.accent else Color.Transparent)
            .border(1.dp, if (on) PartnerColors.accent else ctaOutline(), shape)
            .clickable(role = Role.Switch, onClick = onToggle).semantics { stateDescription = if (on) "On" else "Off" }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (on) onAccent else PartnerColors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}
