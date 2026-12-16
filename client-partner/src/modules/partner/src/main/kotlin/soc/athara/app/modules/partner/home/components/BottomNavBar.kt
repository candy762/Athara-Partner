package soc.athara.app.modules.partner.home.components

import androidx.compose.animation.animateColorAsState
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import soc.athara.app.modules.partner.R
import soc.athara.app.shared.designsystem.theme.TealSoft

internal enum class NavTab { Home, Partner, Menu, Profile }


private val NavCharcoal = Color(0xFF2B2B2B)

private val NavWhite = Color(0xFFF5F5F5)
private val GlassBlur = 32.dp
private val PartnerPaymentSize = 46.dp
private val ItemSize = 40.dp





@Composable
internal fun BottomNavBar(
    selected: NavTab,
    modifier: Modifier = Modifier,
    onPartnerPaymentClick: () -> Unit = {},
    onHomeClick: () -> Unit = {},
    onPartnerClick: () -> Unit = {},
    onMenuClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    
    profilePhotoPath: String? = null,
    partnerPaymentIcon: Painter = painterResource(R.drawable.partner_ic_partner_payment),
    partnerPaymentLabel: String = stringResource(R.string.partner_payment_button),
    partnerPaymentVisibility: () -> Float = { 1f },
    hazeState: HazeState? = null,
) {
    
    val navInset by animateDpAsState(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(), tween(300), label = "navInset",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 22.dp + navInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        
        NavPill(
            selected = selected,
            profilePhotoPath = profilePhotoPath,
            onTabClick = { tab ->
                when (tab) {
                    NavTab.Home -> onHomeClick()
                    NavTab.Partner -> onPartnerClick()
                    NavTab.Menu -> onMenuClick()
                    NavTab.Profile -> onProfileClick()
                }
            },
        )
        
        PartnerPaymentButton(
            onClick = onPartnerPaymentClick,
            visibility = partnerPaymentVisibility,
            icon = partnerPaymentIcon,
            contentDescription = partnerPaymentLabel,
            iconSize = 30.dp,
            modifier = Modifier
                .shadow(8.dp, CircleShape, ambientColor = Color(0x40000000), spotColor = Color(0x66000000))
                .size(PartnerPaymentSize),
            container = Modifier.background(NavCharcoal, CircleShape),
            iconBrush = Brush.horizontalGradient(listOf(PartnerColors.paymentIconTeal, PartnerColors.paymentIconOrange)),
        )
    }
}

private val NavIconSize = 22.dp
private val NavItemPadding = 10.dp
private val NavLabelGap = 6.dp
private val NavItemSpacing = 4.dp

private class NavSpec(val icon: @Composable (tint: Color, selected: Boolean) -> Unit, val labelRes: Int, val tab: NavTab)

@Composable
private fun NavPill(selected: NavTab, profilePhotoPath: String?, onTabClick: (NavTab) -> Unit) {
    val specs = remember(profilePhotoPath) {
        listOf(
            NavSpec(
                { tint, _ -> Icon(rememberVectorPainter(Icons.Outlined.Home), null, tint = tint, modifier = Modifier.size(NavIconSize)) },
                R.string.partner_nav_home, NavTab.Home,
            ),
            NavSpec(
                { tint, _ -> Icon(painterResource(R.drawable.partner_ic_partner), null, tint = tint, modifier = Modifier.size(NavIconSize)) },
                R.string.partner_nav_partner, NavTab.Partner,
            ),
            NavSpec(
                { tint, _ -> Icon(painterResource(R.drawable.partner_ic_menu), null, tint = tint, modifier = Modifier.size(NavIconSize)) },
                R.string.partner_nav_menu, NavTab.Menu,
            ),
            NavSpec({ tint, sel -> ProfileNavIcon(profilePhotoPath, sel, tint) }, R.string.partner_nav_profile, NavTab.Profile),
        )
    }
    val density = LocalDensity.current
    val thumb = remember { JellyThumb() }
    val slotWidth = remember { mutableStateMapOf<Int, Float>() } 
    val selIndex = specs.indexOfFirst { it.tab == selected }
    
    
    val target: Pair<Float, Float>? = if (slotWidth.size < specs.size) null else {
        val collapsed = with(density) { maxOf(ItemSize, NavIconSize + NavItemPadding * 2).toPx() }
        val spacing = with(density) { NavItemSpacing.toPx() }
        var x = 0f
        var result = 0f to 0f
        specs.forEachIndexed { i, _ ->
            val w = collapsed + if (i == selIndex) slotWidth.getValue(i) else 0f
            if (i == selIndex) result = x to x + w
            x += w + spacing
        }
        result
    }
    LaunchedEffect(selIndex, target) { target?.let { thumb.moveTo(selIndex, it.first, it.second) } }
    Box(
        modifier = Modifier
            .shadow(8.dp, CircleShape, ambientColor = Color(0x40000000), spotColor = Color(0x66000000))
            .background(NavCharcoal, CircleShape)
            .padding(5.dp),
    ) {
        Box(Modifier.matchParentSize().drawJellyThumb(thumb, solid = true, solidColor = NavWhite))
        Row(horizontalArrangement = Arrangement.spacedBy(NavItemSpacing)) {
            specs.forEachIndexed { i, spec ->
                NavItem(
                    icon = { tint -> spec.icon(tint, spec.tab == selected) },
                    label = stringResource(spec.labelRes),
                    selected = spec.tab == selected,
                    onClick = { onTabClick(spec.tab) },
                    onSlotWidth = { w -> if (slotWidth[i] != w) slotWidth[i] = w },
                    thumb = thumb,
                )
            }
        }
    }
}

@Composable
private fun NavItem(
    icon: @Composable (tint: Color) -> Unit,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onSlotWidth: (Float) -> Unit,
    thumb: JellyThumb,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    LaunchedEffect(pressed) { thumb.setPressed(pressed) }
    
    val grow by animateFloatAsState(if (selected) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "navGrow")
    val labelAlpha = ((grow - 0.45f) / 0.55f).coerceIn(0f, 1f)
    val tint by animateColorAsState(if (selected) NavCharcoal else NavWhite, label = "navTint")
    Row(
        modifier = Modifier
            .height(ItemSize)
            .widthIn(min = ItemSize)
            .clip(CircleShape)
            .selectable(
                selected = selected, interactionSource = interaction, indication = LocalIndication.current,
                role = Role.Tab, onClick = onClick,
            )
            .semantics { if (!selected) contentDescription = label }
            .padding(horizontal = NavItemPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon(tint)
        Box(
            Modifier
                .clipToBounds()
                .layout { measurable, _ ->
                    val p = measurable.measure(Constraints())
                    onSlotWidth(p.width.toFloat())
                    layout((p.width * grow).roundToInt(), p.height) { p.placeRelative(0, 0) }
                },
        ) {
            Text(
                label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                modifier = Modifier
                    .padding(start = NavLabelGap)
                    .graphicsLayer {
                        alpha = labelAlpha
                        translationX = -(1f - labelAlpha) * 10.dp.toPx()
                    },
            )
        }
    }
}

private val ProfileInner = 14.dp






@Composable
private fun ProfileNavIcon(photoPath: String?, selected: Boolean, tint: Color) {
    val photo = rememberProfilePhoto(photoPath)
    val surface by animateColorAsState(if (selected) NavWhite else NavCharcoal, label = "profileSurface")
    val lightEdge by animateColorAsState(if (selected) Color.White else Color.White.copy(alpha = 0.18f), label = "profileLight")
    val darkEdge by animateColorAsState(
        if (selected) Color.Black.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.80f), label = "profileDark",
    )
    Box(
        modifier = Modifier
            .size(NavIconSize)
            .drawBehind {
                val ringWidth = 1.6.dp.toPx()
                val ringRadius = size.minDimension / 2f - ringWidth / 2f
                val innerRadius = ProfileInner.toPx() / 2f
                
                neuCircle(center, ringRadius, 0.9.dp.toPx(), 0.9.dp.toPx(), 1.6.dp.toPx(), darkEdge, ringWidth)
                neuCircle(center, ringRadius, -0.8.dp.toPx(), -0.8.dp.toPx(), 1.4.dp.toPx(), lightEdge, ringWidth)
                drawCircle(tint, ringRadius, center, style = Stroke(ringWidth))
                
                neuCircle(center, innerRadius, 1.6.dp.toPx(), 1.6.dp.toPx(), 3.dp.toPx(), darkEdge)
                neuCircle(center, innerRadius, -1.4.dp.toPx(), -1.4.dp.toPx(), 2.6.dp.toPx(), lightEdge)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(ProfileInner).clip(CircleShape).background(surface), contentAlignment = Alignment.Center) {
            if (photo != null) {
                Image(photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Filled.Person, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
            }
        }
    }
}


private fun DrawScope.neuCircle(center: Offset, radius: Float, dx: Float, dy: Float, blur: Float, color: Color, stroke: Float = 0f) {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            if (stroke > 0f) {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = stroke
            }
            maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawCircle(center.x + dx, center.y + dy, radius, paint)
    }
}


@Composable
private fun rememberProfilePhoto(path: String?): ImageBitmap? {
    val photo = produceState<ImageBitmap?>(null, path) {
        value = if (path.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 128 && bounds.outHeight / (sample * 2) >= 128) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return photo.value
}
