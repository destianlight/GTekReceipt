package com.gtek.gtekreceipt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gtek.gtekreceipt.util.Br
import java.math.BigDecimal
import java.text.NumberFormat

/** Colours for charts without their own (chat results). */
val CHART_COLORS = listOf(
    Color(0xFF2FD39A), Color(0xFF6EA8FF), Color(0xFFFF8A65), Color(0xFFFFC83D),
    Color(0xFFB388FF), Color(0xFFFF6B9A), Color(0xFF4DD0E1), Color(0xFFAED581),
)

/** Column names that hold money (R$) in chat results. */
private val MONEY_COL = Regex("total|valor|preco|preço|gasto|soma|media|média|desconto|tributo|custo|r\\$", RegexOption.IGNORE_CASE)

fun isMoneyColumn(col: String) = MONEY_COL.containsMatchIn(col) && !Regex("qtd|quant|itens|count|n_|numero", RegexOption.IGNORE_CASE).containsMatchIn(col)

/** A result cell as text: R$ for money columns, Brazilian numbers, dates as they are. */
fun formatCell(col: String, v: Any?): String = when (v) {
    null -> "—"
    is Number -> if (isMoneyColumn(col)) Br.money(BigDecimal.valueOf(v.toDouble()).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong())
    else NumberFormat.getNumberInstance(Br.LOCALE).apply { maximumFractionDigits = 3 }.format(v.toDouble())
    else -> v.toString()
}

fun Any?.asDouble(): Double? = when (this) {
    is Number -> toDouble()
    is String -> replace(",", ".").toDoubleOrNull()
    else -> null
}

/** Horizontal bars with labels (easy to read on a phone). */
@Composable
fun MiniBars(labels: List<String>, values: List<Double>, format: (Double) -> String, color: Color = Brand.Mint) {
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1e-9)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.zip(values).take(20).forEach { (l, v) ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(l, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(format(v), style = MaterialTheme.typography.bodySmall.merge(MoneyStyle))
                }
                Spacer(Modifier.height(3.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth((v / max).toFloat().coerceIn(0.02f, 1f))
                            .clip(RoundedCornerShape(50)).background(color),
                    )
                }
            }
        }
    }
}

/** Line over time with dots, first/last labels and the latest value. */
@Composable
fun MiniLine(labels: List<String>, values: List<Double>, format: (Double) -> String, color: Color = Brand.Yellow) {
    if (values.isEmpty()) return
    val min = values.min()
    val max = values.max()
    val span = (max - min).takeIf { it > 1e-9 } ?: 1.0
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column {
        Row {
            Text(format(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(format(values.last()), style = MaterialTheme.typography.labelMedium.merge(MoneyStyle), color = color)
        }
        Canvas(Modifier.fillMaxWidth().height(130.dp).padding(vertical = 8.dp)) {
            for (k in 0..2) {
                val y = size.height * k / 2f
                drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            val pts = values.mapIndexed { i, v ->
                val x = if (values.size == 1) size.width / 2 else size.width * i / (values.size - 1)
                Offset(x, size.height - ((v - min) / span * size.height).toFloat())
            }
            val path = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
            drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            pts.forEach { drawCircle(color, 4.dp.toPx(), it) }
        }
        Row {
            Text(labels.firstOrNull().orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(format(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(labels.lastOrNull().orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Simple donut with a legend (chat results). Up to 6 slices + the rest. */
@Composable
fun MiniDonut(labels: List<String>, values: List<Double>, format: (Double) -> String, restLabel: String) {
    val pairs = labels.zip(values).filter { it.second > 0 }.sortedByDescending { it.second }
    val shown = pairs.take(6) + (if (pairs.size > 6) listOf(restLabel to pairs.drop(6).sumOf { it.second }) else emptyList())
    val total = shown.sumOf { it.second }.coerceAtLeast(1e-9)
    Column {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(160.dp)) {
                val stroke = size.minDimension * 0.17f
                val inset = stroke / 2
                var start = -90f
                shown.forEachIndexed { i, (_, v) ->
                    val sweep = (360.0 * v / total).toFloat()
                    drawArc(
                        CHART_COLORS[i % CHART_COLORS.size], start + 1f, (sweep - 2f).coerceAtLeast(0.5f), false,
                        Offset(inset, inset), Size(size.width - stroke, size.height - stroke), style = Stroke(width = stroke),
                    )
                    start += sweep
                }
            }
            Text(format(total), style = MaterialTheme.typography.titleSmall.merge(MoneyStyle))
        }
        Spacer(Modifier.height(10.dp))
        shown.forEachIndexed { i, (l, v) ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(CHART_COLORS[i % CHART_COLORS.size]))
                Spacer(Modifier.width(8.dp))
                Text(l, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${Math.round(v * 100 / total)}%  ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(format(v), style = MaterialTheme.typography.bodySmall.merge(MoneyStyle))
            }
        }
    }
}
