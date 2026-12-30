package com.nearmount.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.nearmount.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nearmount.R
import com.nearmount.State
import com.nearmount.Tokens

// ---------------------------------------------------------------- background

@Composable
fun AppBackdrop() {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Brand.BgDeep, Brand.Bg, Color(0xFF0B1220))
                )
            )
    ) {
        AmbientOrb(
            size = 460.dp,
            color = scheme.primary,
            alpha = 0.20f,
            modifier = Modifier.offset(x = (-120).dp, y = (-80).dp),
        )
        AmbientOrb(
            size = 420.dp,
            color = Brand.Violet,
            alpha = 0.16f,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 150.dp, y = 120.dp),
        )
        AmbientOrb(
            size = 520.dp,
            color = scheme.tertiary,
            alpha = 0.14f,
            modifier = Modifier.align(Alignment.BottomStart).offset(x = (-160).dp, y = 220.dp),
        )
    }
}

/** Soft colour wash that fades to transparent inside its own bounds. */
@Composable
private fun AmbientOrb(
    size: Dp,
    color: Color,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(size)
            .drawBehind {
                val radius = this.size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), Color.Transparent),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            }
    )
}

// ---------------------------------------------------------------- surface

/** Opaque surface with a hairline border and a soft shadow. No transparency, no blur. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    radius: Dp = Tokens.cardRadius,
    raised: Boolean = false,
    floating: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    val fill = if (raised) Brand.Raised else Brand.Surface
    Box(
        modifier = modifier
            .then(if (floating) Modifier.shadow(10.dp, shape) else Modifier)
            .clip(shape)
            .background(fill)
            .border(1.dp, Brand.Line, shape),
        content = content,
    )
}

// ---------------------------------------------------------------- badge

@Composable
fun StatusBadge(state: State, label: String) {
    val tone = when (state) {
        State.Mounted, State.Connected -> Brand.Success
        State.Error -> Brand.Danger
        State.Permission, State.Closing -> Brand.Warning
        State.Discover -> MaterialTheme.colorScheme.primary
    }
    val shape = RoundedCornerShape(percent = 50)
    Row(
        modifier = Modifier
            .drawBehind {
                // The only glow in the app: a soft halo behind the status pill.
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(tone.copy(alpha = 0.30f), tone.copy(alpha = 0.10f), Color.Transparent),
                        center = center,
                        radius = size.height * 1.9f,
                    ),
                    radius = size.height * 1.9f,
                    center = center,
                )
            }
            .clip(shape)
            .background(Brand.BgDeep)
            .border(1.dp, tone, shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(tone, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, color = tone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------- button

@Composable
fun GlowButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    val shape = RoundedCornerShape(14.dp)
    val accent = MaterialTheme.colorScheme.primary
    val fill = if (primary) accent else Brand.Raised
    val textColor = if (primary) Brand.OnAccent else Brand.Text
    val border = if (primary) accent.copy(alpha = 0.9f) else Brand.LineStrong

    Box(
        modifier = modifier
            .height(Tokens.actionHeight)
            .then(
                if (primary && enabled) {
                    Modifier.shadow(16.dp, shape, ambientColor = accent, spotColor = accent)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(if (enabled) fill else fill.copy(alpha = 0.45f))
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = label,
                color = if (enabled) textColor else textColor.copy(alpha = 0.6f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// ---------------------------------------------------------------- metrics

@Composable
fun MetricTile(
    label: String,
    value: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(Tokens.metricHeight)
            .clip(RoundedCornerShape(12.dp))
            .background(Brand.BgDeep)
            .border(1.dp, Brand.Line, RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = Brand.Muted,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(label, color = Brand.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            color = Brand.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------- brand

@Composable
fun BrandMark(size: Dp = 32.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, Brand.Violet, Brand.Success))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_link),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

@Composable
fun ProgressDots(progress: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (index in 0 until 4) {
            Box(
                Modifier
                    .size(6.dp)
                    .background(
                        if (index < progress) MaterialTheme.colorScheme.primary else Brand.Line,
                        CircleShape,
                    )
            )
        }
    }
}

// ---------------------------------------------------------------- file access

@Composable
fun FileAccessRow(
    allFiles: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Panel(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(if (allFiles) R.drawable.ic_folder else R.drawable.ic_shield),
                contentDescription = null,
                tint = if (allFiles) Brand.Success else Brand.Warning,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (allFiles) "Tüm dosyalar paylaşılıyor" else "Yalnızca uygulama klasörü",
                    color = Brand.Text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    if (allFiles) "Cihazınızdaki tüm dosyalara erişim etkindir." else "Tüm dosyaları paylaşmak için izin verin.",
                    color = Brand.Muted,
                    fontSize = 12.sp,
                )
            }
            if (!allFiles) {
                Text("›", color = Brand.Muted, fontSize = 20.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- activity

@Composable
fun ActivityList(items: List<String>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        if (items.isEmpty()) {
            Text("Henüz işlem kaydı bulunmamaktadır.", color = Brand.Muted, fontSize = 12.sp)
        }
        items.take(6).forEachIndexed { index, line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(5.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = line,
                    color = Brand.Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (index != items.take(6).lastIndex) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Brand.Line))
            }
        }
    }
}
