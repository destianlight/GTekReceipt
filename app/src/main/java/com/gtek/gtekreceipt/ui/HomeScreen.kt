@file:OptIn(ExperimentalMaterial3Api::class)

package com.gtek.gtekreceipt.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.data.Ledger
import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.util.Br
import com.gtek.gtekreceipt.util.DateFilter
import com.gtek.gtekreceipt.util.DatePreset
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun HomeScreen(vm: AppViewModel) {
    val state by vm.home.collectAsStateWithLifecycle()
    var showLedgerSheet by remember { mutableStateOf(false) }
    var showNewLedger by remember { mutableStateOf(false) }
    var showRangePicker by remember { mutableStateOf(false) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.scanImage(uri)
    }
    fun openGallery() = pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    if (!state.loaded) return
    val current = state.current
    if (current == null) {
        WelcomeScreen(onCreate = { showNewLedger = true })
        if (showNewLedger) {
            LedgerEditDialog(null, onDismiss = { showNewLedger = false }) { name, color ->
                vm.createLedger(name, color); showNewLedger = false
            }
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HomeTopBar(
                ledger = current,
                onSwitch = { showLedgerSheet = true },
                onSettings = { vm.go(Screen.Settings) },
            )
        },
        floatingActionButton = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(
                    onClick = { openGallery() },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) { Icon(Icons.Rounded.PhotoLibrary, stringResource(R.string.action_gallery)) }
                ExtendedFloatingActionButton(
                    onClick = { vm.go(Screen.Scanner) },
                    icon = { Icon(Icons.Rounded.QrCodeScanner, null) },
                    text = { Text(stringResource(R.string.action_scan)) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        val groups = remember(state.receipts) {
            state.receipts.groupBy { Instant.ofEpochMilli(it.issuedAt).atZone(Br.ZONE).toLocalDate() }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 96.dp,
            ),
        ) {
            item { SummaryCard(state.filter, state.summary.totalCents, state.summary.count) }
            item {
                FilterRow(state.filter, onPreset = { p ->
                    if (p == DatePreset.CUSTOM) showRangePicker = true else vm.setFilter(state.filter.copy(preset = p))
                })
            }
            if (state.receipts.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.Receipt,
                        stringResource(R.string.empty_receipts_title),
                        stringResource(R.string.empty_receipts_body),
                    )
                }
            }
            groups.forEach { (day, list) ->
                item(key = "h$day") { DayHeader(day, list) }
                items(list, key = { it.id }) { r ->
                    ReceiptRow(r, onClick = { vm.go(Screen.Detail(r.id)) })
                }
            }
        }
    }

    if (showLedgerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLedgerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LedgerSheet(
                ledgers = state.ledgers,
                currentId = current.id,
                onPick = { vm.selectLedger(it); showLedgerSheet = false },
                onNew = { showLedgerSheet = false; showNewLedger = true },
                onManage = { showLedgerSheet = false; vm.go(Screen.Ledgers) },
            )
        }
    }

    if (showNewLedger) {
        LedgerEditDialog(null, onDismiss = { showNewLedger = false }) { name, color ->
            vm.createLedger(name, color); showNewLedger = false
        }
    }

    if (showRangePicker) {
        val f = state.filter
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = f.customStart?.utcMillis(),
            initialSelectedEndDateMillis = f.customEnd?.utcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(
                    enabled = picker.selectedStartDateMillis != null,
                    onClick = {
                        val start = picker.selectedStartDateMillis!!.utcDate()
                        val end = (picker.selectedEndDateMillis ?: picker.selectedStartDateMillis!!).utcDate()
                        vm.setFilter(DateFilter(DatePreset.CUSTOM, start, end))
                        showRangePicker = false
                    },
                ) { Text(stringResource(R.string.action_apply)) }
            },
            dismissButton = { TextButton(onClick = { showRangePicker = false }) { Text(stringResource(R.string.action_cancel)) } },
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
private fun HomeTopBar(ledger: Ledger, onSwitch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo(36.dp)
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onSwitch)
                .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LedgerDot(ledger.color, 10.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                ledger.name, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Rounded.ExpandMore, stringResource(R.string.action_switch_ledger))
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings_title)) }
    }
}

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

@Composable
private fun SummaryCard(filter: DateFilter, totalCents: Long, count: Int) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brand.gradient)
            .padding(20.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarMonth, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(filterLabel(filter), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
            }
            Spacer(Modifier.height(10.dp))
            Text(Br.money(totalCents), style = MaterialTheme.typography.displaySmall.merge(MoneyStyle), color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text(
                ctx.resources.getQuantityString(R.plurals.receipts_count, count, count),
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun FilterRow(filter: DateFilter, onPreset: (DatePreset) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(DatePreset.entries) { p ->
            val selected = filter.preset == p
            FilterChip(
                selected = selected,
                onClick = { onPreset(p) },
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
}

@Composable
private fun DayHeader(day: LocalDate, list: List<Receipt>) {
    val locale = appLocale()
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Br.shortDate(day, locale), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
        Text(
            Br.money(list.sumOf { it.totalCents ?: 0L }), style = MaterialTheme.typography.labelLarge.merge(MoneyStyle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReceiptRow(r: Receipt, onClick: () -> Unit) {
    val locale = appLocale()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Surface(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Storefront, null, tint = MaterialTheme.colorScheme.secondary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    r.storeName ?: stringResource(R.string.unknown_store),
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(
                        Br.time(r.issuedAt, locale),
                        ctx.resources.getQuantityString(R.plurals.items_count, r.itemsCount, r.itemsCount),
                        r.displayId,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 72.dp)) {
                Text(Br.money(r.totalCents), style = MaterialTheme.typography.titleSmall.merge(MoneyStyle))
                Spacer(Modifier.height(4.dp))
                StatusBadge(r.status, compact = true)
            }
        }
    }
}

@Composable
private fun LedgerSheet(
    ledgers: List<Ledger>,
    currentId: Long,
    onPick: (Long) -> Unit,
    onNew: () -> Unit,
    onManage: () -> Unit,
) {
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            stringResource(R.string.ledgers_title), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        ledgers.forEach { l ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(l.id) }.padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LedgerDot(l.color, 14.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Text(
                        ctx.resources.getQuantityString(R.plurals.receipts_count, l.receiptCount, l.receiptCount) +
                            " · " + Br.money(l.totalCents),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (l.id == currentId) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onNew).padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.action_new_ledger), style = MaterialTheme.typography.titleMedium)
        }
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onManage).padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.action_manage_ledgers), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun WelcomeScreen(onCreate: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(112.dp)
            Spacer(Modifier.height(28.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.welcome_body), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Rounded.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_create_first_ledger))
            }
        }
    }
}
