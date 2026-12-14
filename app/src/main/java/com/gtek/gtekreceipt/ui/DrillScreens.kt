@file:OptIn(ExperimentalMaterial3Api::class)

package com.gtek.gtekreceipt.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.ai.Categorize
import com.gtek.gtekreceipt.data.ItemKind
import com.gtek.gtekreceipt.data.ItemQuery
import com.gtek.gtekreceipt.data.ItemRow
import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.data.ReceiptItem
import com.gtek.gtekreceipt.data.ReceiptKind
import com.gtek.gtekreceipt.data.ReceiptQuery
import com.gtek.gtekreceipt.util.Br
import com.gtek.gtekreceipt.util.DateFilter
import kotlinx.coroutines.launch
import java.time.Instant

/** Items of a category / group / product / uncategorised, for a period. Opened from Reports and the chat. */
@Composable
fun ItemsScreen(vm: AppViewModel, query: ItemQuery, initial: DateFilter) {
    var filter by remember { mutableStateOf(initial) }
    var rows by remember { mutableStateOf<List<ItemRow>?>(null) }
    var byAmount by remember { mutableStateOf(false) }
    var combine by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<ReceiptItem?>(null) }
    val changes by vm.changes.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val catStatus by vm.categoryStatus.collectAsStateWithLifecycle()
    val catById = remember(categories) { categories.associateBy { it.id } }
    val scope = rememberCoroutineScope()
    val res = LocalContext.current.resources
    val locale = appLocale()

    LaunchedEffect(query, filter, changes) { rows = vm.itemRows(query, filter) }

    DrillScaffold(vm, query.title, filterLabel(filter)) { padding ->
        val list = rows
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { DateFilterBar(filter, onChange = { filter = it }) }
            if (list == null) {
                item { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                return@LazyColumn
            }
            item {
                DrillSummary(
                    Br.money(list.sumOf { it.item.totalCents ?: 0L }),
                    res.getQuantityString(R.plurals.items_count, list.size, list.size),
                )
            }
            item { StillSortingNote(vm, Modifier.padding(horizontal = 20.dp)) }
            if (list.isEmpty()) {
                item { EmptyState(Icons.Rounded.Inventory2, stringResource(R.string.drill_empty_title), stringResource(R.string.drill_empty_body)) }
                return@LazyColumn
            }
            // Price over time for one product.
            if (query.kind == ItemKind.PRODUCT) {
                val pts = list.filter { it.item.unitPrice != null }.sortedBy { it.issuedAt }
                if (pts.size >= 2) {
                    item {
                        Panel(Modifier.padding(horizontal = 16.dp)) {
                            Text(stringResource(R.string.drill_price_history), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            MiniLine(
                                pts.map { Br.shortDate(Instant.ofEpochMilli(it.issuedAt).atZone(Br.ZONE).toLocalDate(), locale) },
                                pts.map { it.item.unitPrice!! },
                                format = { Br.unitPrice(it) },
                            )
                        }
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = !byAmount, onClick = { byAmount = false }, label = { Text(stringResource(R.string.sort_recent)) })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(selected = byAmount, onClick = { byAmount = true }, label = { Text(stringResource(R.string.sort_amount)) })
                    Spacer(Modifier.weight(1f))
                    if (query.kind != ItemKind.PRODUCT) {
                        Text(stringResource(R.string.drill_combine), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = combine, onCheckedChange = { combine = it })
                    }
                }
            }
            if (combine && query.kind != ItemKind.PRODUCT) {
                val groups = list.groupBy { Categorize.productKey(it.item.name.orEmpty()) }
                    .map { (key, g) -> Triple(key, g, g.sumOf { it.item.totalCents ?: 0L }) }
                    .let { all -> if (byAmount) all.sortedByDescending { it.third } else all.sortedByDescending { t -> t.second.maxOf { it.issuedAt } } }
                items(groups, key = { "k" + it.first }) { (key, g, total) ->
                    val first = g.first().item
                    val qty = g.sumOf { it.item.quantity ?: 0.0 }
                    DrillRow(
                        title = first.name ?: stringResource(R.string.unnamed_item),
                        line1 = stringResource(R.string.drill_times, g.size) + " · " + Br.qty(qty) + " " + (first.unit ?: ""),
                        line2 = null,
                        amount = Br.money(total),
                        onClick = {
                            vm.go(Screen.Items(ItemQuery(ItemKind.PRODUCT, first.name ?: key, key = key), filter))
                        },
                    )
                }
            } else {
                val sorted = if (byAmount) list.sortedByDescending { it.item.totalCents ?: 0L } else list
                items(sorted, key = { it.item.id }) { r ->
                    val it = r.item
                    DrillRow(
                        title = it.name ?: stringResource(R.string.unnamed_item),
                        line1 = (r.storeName ?: stringResource(R.string.unknown_store)) + " · " + Br.date(r.issuedAt, locale),
                        line2 = "${Br.qty(it.quantity)} ${it.unit ?: ""}".trim() + " × " + Br.unitPrice(it.unitPrice),
                        amount = Br.money(it.totalCents),
                        chip = {
                            if (it.categoryId == null && catStatus.running) PendingCategoryChip()
                            else CategoryChip(it.categoryId?.let { id -> catById[id] }, onClick = { picking = it })
                        },
                        onClick = { vm.go(Screen.Detail(r.receiptId)) },
                    )
                }
            }
        }
    }

    picking?.let { item ->
        CategoryPickerSheet(
            itemName = item.name ?: "",
            currentId = item.categoryId,
            categories = categories,
            onDismiss = { picking = null },
            onPick = { id -> picking = null; scope.launch { vm.setItemCategory(item.id, id) } },
            onCreate = { name -> picking = null; scope.launch { vm.addCategory(name)?.let { vm.setItemCategory(item.id, it) } } },
        )
    }
}

/** Receipts of a store / payment method (for a period), or a fixed set from the chat. */
@Composable
fun ReceiptListScreen(vm: AppViewModel, query: ReceiptQuery, initial: DateFilter) {
    var filter by remember { mutableStateOf(initial) }
    var receipts by remember { mutableStateOf<List<Receipt>?>(null) }
    val changes by vm.changes.collectAsStateWithLifecycle()
    val res = LocalContext.current.resources
    LaunchedEffect(query, filter, changes) { receipts = vm.receiptsWhere(query, filter) }

    DrillScaffold(vm, query.title, if (query.kind == ReceiptKind.IDS) null else filterLabel(filter)) { padding ->
        val list = receipts
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        ) {
            if (query.kind != ReceiptKind.IDS) item { DateFilterBar(filter, onChange = { filter = it }) }
            if (list == null) {
                item { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                return@LazyColumn
            }
            item {
                DrillSummary(
                    Br.money(list.sumOf { it.totalCents ?: 0L }),
                    res.getQuantityString(R.plurals.receipts_count, list.size, list.size),
                )
            }
            if (list.isEmpty()) {
                item { EmptyState(Icons.Rounded.Receipt, stringResource(R.string.drill_empty_title), stringResource(R.string.drill_empty_body)) }
            }
            items(list, key = { it.id }) { r -> ReceiptRow(r, onClick = { vm.go(Screen.Detail(r.id)) }) }
        }
    }
}

@Composable
private fun DrillScaffold(vm: AppViewModel, title: String, subtitle: String?, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        content = content,
    )
}

@Composable
private fun DrillSummary(total: String, count: String) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .background(Brand.gradient).padding(18.dp),
    ) {
        Text(total, style = MaterialTheme.typography.headlineMedium.merge(MoneyStyle), color = Color.White)
        Text(count, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
    }
}

@Composable
private fun DrillRow(
    title: String,
    line1: String,
    line2: String?,
    amount: String,
    chip: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(line1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                line2?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (chip != null) {
                    Spacer(Modifier.height(6.dp))
                    chip()
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(amount, style = MaterialTheme.typography.titleSmall.merge(MoneyStyle))
        }
    }
}
