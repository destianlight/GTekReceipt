@file:OptIn(ExperimentalMaterial3Api::class)

package com.gtek.gtekreceipt.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.export.ExportLabels
import com.gtek.gtekreceipt.ai.Categorize
import com.gtek.gtekreceipt.data.ItemKind
import com.gtek.gtekreceipt.data.ItemQuery
import com.gtek.gtekreceipt.data.ReceiptKind
import com.gtek.gtekreceipt.data.ReceiptQuery
import com.gtek.gtekreceipt.nfce.StepError
import com.gtek.gtekreceipt.report.Bucket
import com.gtek.gtekreceipt.report.Granularity
import com.gtek.gtekreceipt.report.GroupTotal
import com.gtek.gtekreceipt.report.ItemTotal
import com.gtek.gtekreceipt.report.Report
import com.gtek.gtekreceipt.util.Br
import kotlinx.coroutines.launch
import java.io.File
import java.time.format.DateTimeFormatter

@Composable
fun ReportsScreen(vm: AppViewModel) {
    val state by vm.report.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val categoryColors = remember(cats) { cats.associate { it.name to it.color } }
    val groupList by vm.groups.collectAsStateWithLifecycle()
    val groupColors = remember(groupList) { groupList.associate { it.name to it.color } }
    // Group tapped on the donut (name, or NO_GROUP); filters the category list below it.
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    val noGroupTitle = stringResource(R.string.no_group)
    val noCategoryTitle = stringResource(R.string.no_category)
    val unknownStoreTitle = stringResource(R.string.unknown_store)
    val unknownPaymentTitle = stringResource(R.string.unknown_payment)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showExport by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<File?>(null) }

    val saveXlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.XLSX.mime)) { uri ->
        val f = pendingFile
        if (uri != null && f != null) vm.saveExport(f, uri)
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.CSV.mime)) { uri ->
        val f = pendingFile
        if (uri != null && f != null) vm.saveExport(f, uri)
    }

    // Built here (not in the ViewModel) so the words follow the app's language.
    val labels = exportLabels()
    val period = filterLabel(state.filter)

    fun runExport(format: ExportFormat, share: Boolean) {
        if (exporting) return
        exporting = true
        scope.launch {
            try {
                val file = vm.export(format, state.filter, labels, period)
                pendingFile = file
                if (share) {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = format.mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, context.getString(R.string.action_share)))
                } else {
                    if (format == ExportFormat.XLSX) saveXlsx.launch(file.name) else saveCsv.launch(file.name)
                }
                showExport = false
            } catch (t: Throwable) {
                vm.message(UiMessage(R.string.msg_export_failed, details = StepError("Export", t).full()))
            } finally {
                exporting = false
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.reports_title), style = MaterialTheme.typography.titleMedium)
                        state.ledger?.let {
                            Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    IconButton(onClick = { showExport = true }, enabled = state.report?.isEmpty == false) {
                        Icon(Icons.Rounded.FileDownload, stringResource(R.string.action_export))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val report = state.report
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { DateFilterBar(state.filter, onChange = { vm.setReportFilter(it) }) }
            if (!state.loaded || report == null) {
                item { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else if (report.isEmpty) {
                item {
                    EmptyState(
                        Icons.Rounded.BarChart, stringResource(R.string.report_empty_title), stringResource(R.string.report_empty_body),
                    )
                }
            } else {
                item { ReportSummary(report, period) }
                item { StillSortingNote(vm, Modifier.padding(horizontal = 20.dp)) }
                if (report.unverifiedCount > 0) item { UnverifiedNote(report.unverifiedCount) }
                item { ChartPanel(report) }
                if (report.groups.isNotEmpty()) {
                    item {
                        DonutPanel(
                            groups = report.groups,
                            colorOf = { name -> name?.let { groupColors[it] }?.let { Color(it) } ?: Color(0xFF5B6B85) },
                            selected = selectedGroup,
                            onSelect = { selectedGroup = if (selectedGroup == it) null else it },
                            onOpen = { key ->
                                val q = if (key == NO_GROUP) ItemQuery(ItemKind.NO_GROUP, noGroupTitle)
                                else ItemQuery(ItemKind.GROUP, key, id = groupList.firstOrNull { it.name == key }?.id)
                                vm.go(Screen.Items(q, state.filter))
                            },
                        )
                    }
                }
                if (report.categories.isNotEmpty()) {
                    item {
                        val colors = categoryColors
                        val sel = selectedGroup
                        val list = if (sel == null) report.categories else report.categories.filter { (it.detail ?: NO_GROUP) == sel }
                        val title = stringResource(R.string.report_categories) +
                            (sel?.let { " · " + (if (it == NO_GROUP) stringResource(R.string.no_group) else it) } ?: "")
                        GroupPanel(
                            title, list,
                            unknown = stringResource(R.string.no_category),
                            color = Brand.Mint,
                            countPlural = R.plurals.items_count,
                            colorFor = { g -> g.name?.let { n -> colors[n] }?.let { Color(it) } ?: Color(0xFF5B6B85) },
                            onClick = { g ->
                                val q = if (g.name == null) ItemQuery(ItemKind.UNCATEGORISED, noCategoryTitle)
                                else ItemQuery(ItemKind.CATEGORY, g.name, id = cats.firstOrNull { it.name == g.name }?.id)
                                vm.go(Screen.Items(q, state.filter))
                            },
                        )
                    }
                }
                item {
                    GroupPanel(
                        stringResource(R.string.report_stores), report.stores.take(8),
                        unknown = stringResource(R.string.unknown_store),
                        color = Brand.Sky,
                        onClick = { g ->
                            vm.go(Screen.ReceiptList(ReceiptQuery(ReceiptKind.STORE, g.name ?: unknownStoreTitle, value = g.name, cnpj = g.detail), state.filter))
                        },
                    )
                }
                item {
                    GroupPanel(
                        stringResource(R.string.report_payments), report.payments,
                        unknown = stringResource(R.string.unknown_payment),
                        color = Brand.Yellow,
                        onClick = { g ->
                            vm.go(Screen.ReceiptList(ReceiptQuery(ReceiptKind.PAYMENT, g.name ?: unknownPaymentTitle, value = g.name), state.filter))
                        },
                    )
                }
                if (report.topItems.isNotEmpty()) {
                    item {
                        TopItemsPanel(report.topItems) { t ->
                            vm.go(Screen.Items(ItemQuery(ItemKind.PRODUCT, t.name, key = Categorize.productKey(t.name)), state.filter))
                        }
                    }
                }
            }
        }
    }

    if (showExport) {
        ModalBottomSheet(
            onDismissRequest = { if (!exporting) showExport = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.export_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.export_subtitle, state.ledger?.name ?: "", period),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExportOption(
                    icon = Icons.Rounded.GridOn, color = Brand.Mint,
                    title = stringResource(R.string.export_xlsx), body = stringResource(R.string.export_xlsx_body),
                    busy = exporting,
                    onShare = { runExport(ExportFormat.XLSX, share = true) },
                    onSave = { runExport(ExportFormat.XLSX, share = false) },
                )
                ExportOption(
                    icon = Icons.Rounded.Description, color = Brand.Sky,
                    title = stringResource(R.string.export_csv), body = stringResource(R.string.export_csv_body),
                    busy = exporting,
                    onShare = { runExport(ExportFormat.CSV, share = true) },
                    onSave = { runExport(ExportFormat.CSV, share = false) },
                )
            }
        }
    }
}

@Composable
private fun exportLabels(): ExportLabels {
    val res = LocalContext.current.resources
    return ExportLabels(
        sheetReceipts = stringResource(R.string.export_sheet_receipts),
        sheetItems = stringResource(R.string.export_sheet_items),
        sheetSummary = stringResource(R.string.export_sheet_summary),
        receiptCols = res.getStringArray(R.array.export_receipt_cols).toList(),
        itemCols = res.getStringArray(R.array.export_item_cols).toList(),
        csvCols = res.getStringArray(R.array.export_csv_cols).toList(),
        summaryRows = res.getStringArray(R.array.export_summary_rows).toList(),
        yes = stringResource(R.string.yes),
        no = stringResource(R.string.no),
        unknownStore = stringResource(R.string.unknown_store),
        statusNames = mapOf(
            "VERIFIED" to stringResource(R.string.status_verified),
            "CHECKED" to stringResource(R.string.status_checked),
            "UNVERIFIED" to stringResource(R.string.status_unverified),
        ),
        sourceNames = mapOf(
            "NFCE_QR" to stringResource(R.string.source_nfce),
            "AI_SCAN" to stringResource(R.string.source_ai),
            "MANUAL" to stringResource(R.string.source_manual),
        ),
    )
}

@Composable
private fun ReportSummary(r: Report, period: String) {
    val res = LocalContext.current.resources
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(Brand.gradient).padding(20.dp),
    ) {
        Text(period, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
        Spacer(Modifier.height(8.dp))
        Text(Br.money(r.totalCents), style = MaterialTheme.typography.displaySmall.merge(MoneyStyle), color = Color.White)
        Text(
            res.getQuantityString(R.plurals.receipts_count, r.count, r.count),
            style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(stringResource(R.string.report_average), Br.money(r.averageCents), Modifier.weight(1f))
            Stat(stringResource(R.string.report_items), r.itemsCount.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(stringResource(R.string.report_discounts), Br.money(r.discountCents), Modifier.weight(1f))
            Stat(stringResource(R.string.report_taxes), Br.money(r.taxesCents), Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(MaterialTheme.shapes.medium).background(Color.White.copy(alpha = 0.12f)).padding(12.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleMedium.merge(MoneyStyle), color = Color.White)
    }
}

@Composable
private fun UnverifiedNote(count: Int) {
    val res = LocalContext.current.resources
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(Brand.Yellow.copy(alpha = 0.10f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.WarningAmber, null, tint = Brand.Yellow)
        Spacer(Modifier.width(12.dp))
        Text(
            res.getQuantityString(R.plurals.report_unverified, count, count),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ChartPanel(r: Report) {
    val locale = appLocale()
    val fmt = remember(r.granularity, locale) {
        DateTimeFormatter.ofPattern(if (r.granularity == Granularity.DAY) "d MMM" else "MMM yy", locale)
    }
    var selected by remember(r) { mutableIntStateOf(r.buckets.indexOfLast { it.count > 0 }) }
    val sel = r.buckets.getOrNull(selected)

    Panel(Modifier.padding(horizontal = 16.dp)) {
        Text(
            stringResource(if (r.granularity == Granularity.DAY) R.string.report_by_day else R.string.report_by_month),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                sel?.let { Br.money(it.totalCents) } ?: "—",
                style = MaterialTheme.typography.headlineSmall.merge(MoneyStyle), color = Brand.Yellow,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                sel?.start?.let { fmt.format(it) } ?: "",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        BarChart(r.buckets, selected, onSelect = { selected = it }, modifier = Modifier.fillMaxWidth().height(160.dp))
        Spacer(Modifier.height(6.dp))
        if (r.buckets.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                Text(fmt.format(r.buckets.first().start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (r.buckets.size > 2) {
                    Text(fmt.format(r.buckets[r.buckets.size / 2].start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                }
                if (r.buckets.size > 1) {
                    Text(fmt.format(r.buckets.last().start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Simple bar chart; tap a bar to see its value. */
@Composable
private fun BarChart(buckets: List<Bucket>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val max = (buckets.maxOfOrNull { it.totalCents } ?: 0L).coerceAtLeast(1L)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val barBrush = Brush.verticalGradient(listOf(Brand.Mint, Brand.Blue))
    Canvas(
        modifier.pointerInput(buckets) {
            detectTapGestures { pos ->
                if (buckets.isNotEmpty()) {
                    val i = (pos.x / (size.width.toFloat() / buckets.size)).toInt().coerceIn(0, buckets.size - 1)
                    onSelect(i)
                }
            }
        }
    ) {
        if (buckets.isEmpty()) return@Canvas
        for (k in 1..3) {
            val y = size.height * k / 4f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        val slot = size.width / buckets.size
        val gap = (slot * 0.25f).coerceIn(1f, 8.dp.toPx())
        val w = (slot - gap).coerceAtLeast(1f)
        val radius = CornerRadius((w / 2).coerceAtMost(6.dp.toPx()))
        buckets.forEachIndexed { i, b ->
            val x = i * slot + gap / 2
            if (b.totalCents <= 0) {
                drawRoundRect(empty, Offset(x, size.height - 3.dp.toPx()), Size(w, 3.dp.toPx()), radius)
            } else {
                val h = (size.height * b.totalCents / max.toFloat()).coerceAtLeast(4.dp.toPx())
                if (i == selected) {
                    drawRoundRect(Brand.Yellow, Offset(x, size.height - h), Size(w, h), radius)
                } else {
                    drawRoundRect(barBrush, Offset(x, size.height - h), Size(w, h), radius)
                }
            }
        }
    }
}

@Composable
private fun GroupPanel(
    title: String,
    groups: List<GroupTotal>,
    unknown: String,
    color: Color,
    countPlural: Int = R.plurals.receipts_count,
    colorFor: (GroupTotal) -> Color = { color },
    onClick: ((GroupTotal) -> Unit)? = null,
) {
    val res = LocalContext.current.resources
    val max = (groups.maxOfOrNull { it.totalCents } ?: 0L).coerceAtLeast(1L)
    Panel(Modifier.padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        groups.forEachIndexed { i, g ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                Modifier.clip(MaterialTheme.shapes.small)
                    .then(if (onClick != null) Modifier.clickable { onClick(g) } else Modifier)
                    .padding(vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(g.name ?: unknown, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            res.getQuantityString(countPlural, g.count, g.count),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(Br.money(g.totalCents), style = MaterialTheme.typography.bodyLarge.merge(MoneyStyle))
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth((g.totalCents.toFloat() / max).coerceIn(0.02f, 1f))
                            .clip(RoundedCornerShape(50)).background(colorFor(g)),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopItemsPanel(items: List<ItemTotal>, onClick: (ItemTotal) -> Unit) {
    Panel(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.report_top_items), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        items.forEachIndexed { i, it ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onClick(it) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { Text((i + 1).toString(), style = MaterialTheme.typography.labelSmall) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(it.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.report_item_detail, Br.qty(it.quantity), it.times),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(Br.money(it.totalCents), style = MaterialTheme.typography.bodyMedium.merge(MoneyStyle))
            }
        }
    }
}

@Composable
private fun ExportOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    title: String,
    body: String,
    busy: Boolean,
    onShare: () -> Unit,
    onSave: () -> Unit,
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = color) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = onShare, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.IosShare, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_share))
            }
            OutlinedButton(onClick = onSave, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.SaveAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_save_to_phone))
            }
        }
    }
}

/** Key for "no group" in the donut selection. */
private const val NO_GROUP = "\u0000none"

private data class Slice(val key: String?, val label: String, val cents: Long, val color: Color)

/** Donut chart of spending by group, with the total in the middle and a legend. Tap a slice or row to drill in. */
@Composable
private fun DonutPanel(
    groups: List<GroupTotal>,
    colorOf: (String?) -> Color,
    selected: String?,
    onSelect: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val noGroup = stringResource(R.string.no_group)
    val rest = stringResource(R.string.donut_rest)
    val total = groups.sumOf { it.totalCents }.coerceAtLeast(1L)
    // Up to 6 slices; the rest are folded into one grey slice (not selectable).
    val slices = remember(groups, noGroup, rest) {
        val top = groups.filter { it.totalCents > 0 }.take(6)
        val others = groups.filter { it.totalCents > 0 }.drop(6)
        top.map { g -> Slice(g.name ?: NO_GROUP, g.name ?: noGroup, g.totalCents, colorOf(g.name)) } +
            (if (others.isNotEmpty()) listOf(Slice(null, rest, others.sumOf { it.totalCents }, Color(0xFF3A4A66))) else emptyList())
    }
    val sel = slices.firstOrNull { it.key != null && it.key == selected }

    Panel(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.report_groups), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.size(200.dp).pointerInput(slices) {
                    detectTapGestures { pos ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        val r = kotlin.math.sqrt(dx * dx + dy * dy)
                        if (r < size.width * 0.28f || r > size.width * 0.52f) return@detectTapGestures
                        // Angle from 12 o'clock, clockwise, 0..360
                        var a = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())) + 90.0
                        if (a < 0) a += 360.0
                        var start = 0.0
                        for (sl in slices) {
                            val sweep = 360.0 * sl.cents / total
                            if (a >= start && a < start + sweep) {
                                sl.key?.let(onSelect)
                                break
                            }
                            start += sweep
                        }
                    }
                }
            ) {
                val stroke = size.minDimension * 0.16f
                val inset = stroke / 2 + 6.dp.toPx()
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                var start = -90f
                for (sl in slices) {
                    val sweep = 360f * sl.cents / total
                    val isSel = sl.key != null && sl.key == selected
                    val gap = if (slices.size > 1) 1.5f else 0f
                    drawArc(
                        color = if (sel == null || isSel) sl.color else sl.color.copy(alpha = 0.35f),
                        startAngle = start + gap / 2,
                        sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (isSel) stroke * 1.25f else stroke),
                    )
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    sel?.label ?: stringResource(R.string.label_total),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Text(Br.money(sel?.cents ?: groups.sumOf { it.totalCents }), style = MaterialTheme.typography.titleMedium.merge(MoneyStyle))
                if (sel != null) {
                    Text(
                        percent(sel.cents, total), style = MaterialTheme.typography.labelMedium, color = sel.color,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        slices.forEach { sl ->
            val isSel = sl.key != null && sl.key == selected
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .background(if (isSel) sl.color.copy(alpha = 0.12f) else Color.Transparent)
                    .pointerInput(sl.key) { detectTapGestures { sl.key?.let(onSelect) } }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(sl.color))
                Spacer(Modifier.width(10.dp))
                Text(sl.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(percent(sl.cents, total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text(Br.money(sl.cents), style = MaterialTheme.typography.bodyMedium.merge(MoneyStyle))
            }
        }
        if (selected != null) {
            FilledTonalButton(onClick = { onOpen(selected) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(stringResource(R.string.donut_open_items, sel?.label ?: ""))
            }
            Text(
                stringResource(R.string.donut_hint_clear), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, start = 8.dp),
            )
        }
    }
}

private fun percent(part: Long, total: Long): String {
    val p = part * 100.0 / total
    return if (p < 10) String.format(java.util.Locale.ROOT, "%.1f%%", p).replace('.', ',') else "${Math.round(p)}%"
}

