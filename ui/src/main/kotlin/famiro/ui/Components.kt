package famiro.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = if (onBack == null) 24.dp else 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
fun PillButton(
    text: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.padding(horizontal = 32.dp),
    compact: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(32.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = Color.White,
            disabledContainerColor = color.copy(alpha = 0.35f),
            disabledContentColor = Color.White.copy(alpha = 0.8f),
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(if (compact) 48.dp else 64.dp),
    ) {
        Text(text, fontSize = if (compact) 16.sp else 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Dial(color: Color, busy: Boolean, onClick: (() -> Unit)?, size: Dp = 248.dp, content: @Composable () -> Unit) {
    val angle = if (busy) spinAngle() else null
    Box(
        Modifier
            .size(size + 72.dp)
            .drawBehind { drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent))) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .then(if (onClick != null) Modifier.clickable(enabled = !busy, onClick = onClick) else Modifier)
                .drawBehind { ring(color, angle) },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
private fun spinAngle(): Float {
    val transition = rememberInfiniteTransition(label = "spin")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing)), label = "angle")
    return angle
}

private fun DrawScope.ring(color: Color, angle: Float?) {
    val stroke = 6.dp.toPx()
    val inset = stroke / 2
    drawCircle(color.copy(alpha = 0.10f))
    drawCircle(color.copy(alpha = if (angle == null) 1f else 0.25f), radius = size.minDimension / 2 - inset, style = Stroke(stroke))
    if (angle == null) return
    drawArc(
        color, angle - 90f, 90f, useCenter = false,
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
}

@Composable
fun FamiroDialog(
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    title: String? = null,
    content: (@Composable () -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(horizontal = 32.dp).widthIn(max = 320.dp).fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 4.dp)) {
                Column(Modifier.padding(end = 12.dp)) {
                    if (title != null) {
                        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    if (title != null && content != null) Spacer(Modifier.height(12.dp))
                    content?.invoke()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { buttons() }
            }
        }
    }
}

@Composable
fun FreeLine(text: String, ending: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Text(
        text = text,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        color = if (ending) palette.ending else palette.free,
        modifier = modifier,
    )
}
