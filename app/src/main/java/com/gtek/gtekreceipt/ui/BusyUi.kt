package com.gtek.gtekreceipt.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R

/**
 * Thin strip under the Home top bar that shows what the AI is doing:
 * sorting items (with progress), no key, or all providers failed. Hidden when there's nothing to say.
 */
@Composable
fun AiStatusStrip(vm: AppViewModel) {
    val st by vm.categoryStatus.collectAsStateWithLifecycle()
    val kind = when {
        st.running -> 0
        st.noKeys && st.uncategorised > 0 -> 1
        st.lastError != null && st.uncategorised > 0 -> 2
        else -> -1
    }
    AnimatedVisibility(visible = kind >= 0, enter = expandVertically(), exit = shrinkVertically()) {
        val color = when (kind) { 0 -> Brand.Yellow; 1 -> Brand.Sky; else -> Brand.Danger }
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(color.copy(alpha = 0.12f))
                .clickable {
                    when (kind) {
                        1 -> vm.go(Screen.AiSettings)
                        2 -> vm.categorise()
                        else -> vm.go(Screen.Categories)
                    }
                }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (kind) {
                0 -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = color)
                1 -> Icon(Icons.Rounded.Key, null, Modifier.size(16.dp), tint = color)
                else -> Icon(Icons.Rounded.CloudOff, null, Modifier.size(16.dp), tint = color)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                when (kind) {
                    0 -> if (st.total > 0) stringResource(R.string.busy_categorising_n, st.done, st.total)
                    else stringResource(R.string.cat_running)
                    1 -> stringResource(R.string.busy_no_key)
                    else -> stringResource(R.string.busy_failed)
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (kind == 0 && st.total > 0) {
                LinearProgressIndicator(
                    progress = { (st.done.toFloat() / st.total).coerceIn(0f, 1f) },
                    modifier = Modifier.width(56.dp),
                    color = color,
                    trackColor = color.copy(alpha = 0.2f),
                )
            }
        }
    }
}

/** Pulsing "Categorizando…" chip for an item the AI is still sorting. */
@Composable
fun PendingCategoryChip() {
    val a by rememberInfiniteTransition(label = "pending").animateFloat(
        initialValue = 0.45f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a",
    )
    Row(
        Modifier.clip(CircleShape).background(Brand.Yellow.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(12.dp).alpha(a), tint = Brand.Yellow)
        Spacer(Modifier.width(5.dp))
        Text(stringResource(R.string.chip_categorising), style = MaterialTheme.typography.labelSmall, color = Brand.Yellow.copy(alpha = a))
    }
}

/** Small note for screens whose numbers may still change while the AI sorts items. */
@Composable
fun StillSortingNote(vm: AppViewModel, modifier: Modifier = Modifier) {
    val st by vm.categoryStatus.collectAsStateWithLifecycle()
    if (!st.running) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Brand.Yellow)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.busy_values_may_change), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8C2D3))
    }
}
