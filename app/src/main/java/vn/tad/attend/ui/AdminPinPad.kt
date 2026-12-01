package vn.tad.attend.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PinBrandGreen = Color(0xFF087647)
private val PinKeyBorder = Color(0xFFDCE5F0)
private val PinPadRows = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("", "0", "DEL"),
)

/**
 * Tactile 6-dot numeric PIN keypad matching iOS `PINPadView` with haptic feedback.
 * Works for both Admin Unlock and two-step First-Time PIN Setup.
 */
@Composable
fun AdminPinPad(
    title: String,
    subtitle: String,
    errorMessage: String?,
    digitsCount: Int,
    pinLength: Int = 6,
    showResetAction: Boolean = false,
    resetActionLabel: String = "Nhập lại từ đầu",
    onResetAction: (() -> Unit)? = null,
    onDigit: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .clip(CircleShape)
                .background(PinBrandGreen.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = PinBrandGreen,
                modifier = Modifier.size(30.dp),
            )
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF142946),
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF52657B),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        Spacer(Modifier.height(22.dp))

        // 6-dot passcode indicator
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (idx in 0 until pinLength) {
                val filled = idx < digitsCount
                val scale by animateFloatAsState(
                    targetValue = if (filled) 1.12f else 1.0f,
                    animationSpec = spring(dampingRatio = 0.65f),
                    label = "pinDotScale",
                )
                val fillColor by animateColorAsState(
                    targetValue = if (filled) PinBrandGreen else Color.Transparent,
                    label = "pinDotFill",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (filled) PinBrandGreen else Color(0xFF94A3B8),
                    label = "pinDotBorder",
                )
                Box(
                    modifier = Modifier
                        .size(15.dp)
                        .scale(scale)
                        .clip(CircleShape)
                        .background(fillColor)
                        .border(1.5.dp, borderColor, CircleShape),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!errorMessage.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Numeric keypad
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PinPadRows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row.forEach { key ->
                        when {
                            key.isEmpty() -> {
                                Spacer(modifier = Modifier.size(72.dp))
                            }

                            key == "DEL" -> {
                                val enabled = digitsCount > 0
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = enabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onDelete()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Xóa số",
                                        tint = if (enabled) Color(0xFF334155) else Color(0xFFCBD5E1),
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }

                            else -> {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.White,
                                    border = BorderStroke(1.dp, PinKeyBorder),
                                    shadowElevation = 1.dp,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onDigit(key)
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = key,
                                            fontSize = 26.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF142946),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showResetAction && onResetAction != null) {
            Spacer(Modifier.height(14.dp))
            TextButton(onClick = onResetAction) {
                Text(resetActionLabel)
            }
        }
    }
}
