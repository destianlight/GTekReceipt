@file:OptIn(ExperimentalMaterial3Api::class)

package com.gtek.gtekreceipt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.util.Br
import com.gtek.gtekreceipt.util.DateFilter
import com.gtek.gtekreceipt.util.DatePreset
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The date filter chips (Today … Custom) plus the custom range picker. Used by Receipts and Reports. */
@Composable
fun DateFilterBar(filter: DateFilter, onChange: (DateFilter) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(DatePreset.entries) { p ->
            val selected = filter.preset == p
            FilterChip(
                selected = selected,
                onClick = { if (p == DatePreset.CUSTOM) showPicker = true else onChange(filter.copy(preset = p)) },
                label = { Text(if (p == DatePreset.CUSTOM && selected) filterLabel(filter) else presetLabel(p)) },
                leadingIcon = if (p == DatePreset.CUSTOM) {
                    { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)) }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                border = null,
            )
        }
    }

    if (showPicker) {
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = filter.customStart?.utcMillis(),
            initialSelectedEndDateMillis = filter.customEnd?.utcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    enabled = picker.selectedStartDateMillis != null,
                    onClick = {
                        val start = picker.selectedStartDateMillis!!.utcDate()
                        val end = (picker.selectedEndDateMillis ?: picker.selectedStartDateMillis!!).utcDate()
                        onChange(DateFilter(DatePreset.CUSTOM, start, end))
                        showPicker = false
                    },
                ) { Text(stringResource(R.string.action_apply)) }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) {
            DateRangePicker(
                state = picker,
                modifier = Modifier.weight(1f),
                title = { Text(stringResource(R.string.pick_range_title), Modifier.padding(start = 24.dp, top = 16.dp)) },
                showModeToggle = true,
            )
        }
    }
}

private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
fun presetLabel(p: DatePreset): String = stringResource(
    when (p) {
        DatePreset.TODAY -> R.string.filter_today
        DatePreset.WEEK -> R.string.filter_week
        DatePreset.MONTH -> R.string.filter_month
        DatePreset.LAST_MONTH -> R.string.filter_last_month
        DatePreset.YEAR -> R.string.filter_year
        DatePreset.ALL -> R.string.filter_all
        DatePreset.CUSTOM -> R.string.filter_custom
    }
)

/** "1 Dec 2026 – 13 Dec 2026" for custom ranges, the preset name otherwise. */
@Composable
fun filterLabel(f: DateFilter): String {
    val locale = appLocale()
    return if (f.preset == DatePreset.CUSTOM && f.customStart != null && f.customEnd != null) {
        if (f.customStart == f.customEnd) Br.shortDate(f.customStart, locale)
        else "${Br.shortDate(f.customStart, locale)} – ${Br.shortDate(f.customEnd, locale)}"
    } else presetLabel(f.preset)
}
