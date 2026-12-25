package com.clipsaver.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipsaver.app.R
import com.clipsaver.app.model.VideoFormat
import com.clipsaver.app.util.UrlUtils

object ClipSaverPalette {
    val BgObsidian = Color(0xFF121214)
    val SheetDark = Color(0xFF1A1B1E)
    val CardDark = Color(0xFF1E1F22)
    val CardBorder = Color(0xFF2C2D33)
    val FieldBg = Color(0xFF16171A)
    val FieldBorder = Color(0xFF2E3036)
    val DividerSubtle = Color(0xFF26282E)
    val ChipUnselectedBg = Color(0xFF24252A)
    val ChipUnselectedBorder = Color(0xFF33353D)
    val Crimson = Color(0xFFE11D5A)
    val CrimsonGradStart = Color(0xFFF42B68)
    val CrimsonGradEnd = Color(0xFFD41450)
    val CrimsonSoftText = Color(0xFFFFD6E4)
    val CyanAccent = Color(0xFF25F4EE)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF8E929B)
    val SuccessGreen = Color(0xFF10B981)
    val TrackDark = Color(0xFF2A2C33)
}

@Composable
fun CompactFileNameField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Nombre del archivo",
    placeholder: String = "video_sin_titulo"
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = ClipSaverPalette.TextSecondary,
            modifier = Modifier.padding(start = 2.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ClipSaverPalette.FieldBg)
                .border(1.dp, ClipSaverPalette.FieldBorder, RoundedCornerShape(12.dp))
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = null,
                tint = ClipSaverPalette.TextSecondary,
                modifier = Modifier.size(15.dp)
            )
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 13.5.sp,
                        color = ClipSaverPalette.TextSecondary.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = ClipSaverPalette.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    cursorBrush = SolidColor(ClipSaverPalette.Crimson),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Limpiar nombre",
                        tint = ClipSaverPalette.TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun FormatSelectorPill(
    format: VideoFormat,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            ClipSaverPalette.Crimson.copy(alpha = 0.18f)
        } else {
            ClipSaverPalette.ChipUnselectedBg
        },
        animationSpec = tween(180),
        label = "pillBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            ClipSaverPalette.Crimson
        } else {
            ClipSaverPalette.ChipUnselectedBorder
        },
        animationSpec = tween(180),
        label = "pillBorder"
    )
    val titleColor by animateColorAsState(
        targetValue = if (selected) {
            ClipSaverPalette.CrimsonSoftText
        } else {
            ClipSaverPalette.TextPrimary.copy(alpha = 0.88f)
        },
        animationSpec = tween(180),
        label = "pillText"
    )

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (selected) 1.2.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            when {
                format.isAudio -> Icon(
                    painter = painterResource(R.drawable.ic_audio),
                    contentDescription = null,
                    tint = if (selected) ClipSaverPalette.CrimsonGradStart else ClipSaverPalette.CyanAccent.copy(alpha = 0.85f),
                    modifier = Modifier.size(15.dp)
                )
                selected -> Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = ClipSaverPalette.CrimsonGradStart,
                    modifier = Modifier.size(15.dp)
                )
                else -> Icon(
                    painter = painterResource(R.drawable.ic_video),
                    contentDescription = null,
                    tint = ClipSaverPalette.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }

            Text(
                text = if (format.isAudio) format.label else format.resolution,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = titleColor,
                maxLines = 1
            )

            format.fileSizeBytes?.let { bytes ->
                Surface(
                    color = if (selected) {
                        ClipSaverPalette.Crimson.copy(alpha = 0.28f)
                    } else {
                        Color.White.copy(alpha = 0.06f)
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = UrlUtils.formatBytes(bytes),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (selected) Color.White else ClipSaverPalette.TextSecondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun SleekToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) ClipSaverPalette.Crimson else Color(0xFF34363E),
        animationSpec = tween(180),
        label = "toggleTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = tween(180),
        label = "toggleThumb"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(width = 40.dp, height = 22.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
fun CrimsonGradientButton(
    text: String,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val brush = if (enabled) {
        Brush.horizontalGradient(
            listOf(ClipSaverPalette.CrimsonGradStart, ClipSaverPalette.CrimsonGradEnd)
        )
    } else {
        SolidColor(ClipSaverPalette.Crimson.copy(alpha = 0.4f))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(brush)
            .clickable(enabled = enabled) { onClick() }
            .alpha(if (enabled) 1f else 0.7f),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.1.sp
            )
        }
    }
}

fun formatAuthorHandle(author: String): String {
    val trimmed = author.trim()
    if (trimmed.isEmpty() || trimmed.equals("Autor desconocido", ignoreCase = true)) {
        return trimmed
    }
    return if (trimmed.startsWith("@")) trimmed else "@$trimmed"
}
