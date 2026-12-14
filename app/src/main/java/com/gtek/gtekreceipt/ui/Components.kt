package com.gtek.gtekreceipt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.data.TrustStatus
import java.util.Locale

/** The app's current language, for formatting dates. */
@Composable
fun appLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

@Composable
fun Logo(size: Dp = 40.dp) {
    Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(size))
}

@Composable
fun LedgerDot(color: Int, size: Dp = 12.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(color)))
}

/** A rounded card on the dark background. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

data class StatusLook(val icon: ImageVector, val color: Color, val label: Int)

@Composable
fun statusLook(status: TrustStatus) = when (status) {
    TrustStatus.VERIFIED -> StatusLook(Icons.Rounded.Verified, Brand.Mint, R.string.status_verified)
    TrustStatus.CHECKED -> StatusLook(Icons.Rounded.DoneAll, Brand.Sky, R.string.status_checked)
    TrustStatus.UNVERIFIED -> StatusLook(Icons.Rounded.WarningAmber, Brand.Yellow, R.string.status_unverified)
}

/** Small pill showing how much we trust the numbers. */
@Composable
fun StatusBadge(status: TrustStatus, compact: Boolean = false) {
    val look = statusLook(status)
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(look.color.copy(alpha = 0.14f))
            .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(look.icon, null, tint = look.color, modifier = Modifier.size(if (compact) 14.dp else 16.dp))
        if (!compact) {
            Spacer(Modifier.size(6.dp))
            Text(stringResource(look.label), style = MaterialTheme.typography.labelMedium, color = look.color)
        }
    }
}

/** Big friendly message for empty lists. */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}

/** The yellow scan corners from the app icon, drawn around a square. */
@Composable
fun ScanCorners(modifier: Modifier = Modifier, color: Color = Brand.Yellow, stroke: Dp = 5.dp, arm: Dp = 36.dp) {
    Canvas(modifier) {
        val s = stroke.toPx()
        val a = arm.toPx()
        val w = size.width
        val h = size.height
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = s, cap = StrokeCap.Round)
        val p = s / 2
        line(p, p, p + a, p); line(p, p, p, p + a)
        line(w - p, p, w - p - a, p); line(w - p, p, w - p, p + a)
        line(p, h - p, p + a, h - p); line(p, h - p, p, h - p - a)
        line(w - p, h - p, w - p - a, h - p); line(w - p, h - p, w - p, h - p - a)
    }
}

/** Label + value row used on the detail screen. */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(
            label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f),
        )
        Text(
            value, style = MaterialTheme.typography.bodyMedium, color = valueColor,
            textAlign = TextAlign.End, modifier = Modifier.weight(0.6f),
        )
    }
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))
