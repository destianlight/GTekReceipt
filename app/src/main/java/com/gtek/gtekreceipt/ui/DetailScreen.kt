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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.data.ReceiptItem
import com.gtek.gtekreceipt.data.ReceiptSource
import com.gtek.gtekreceipt.data.TrustStatus
import com.gtek.gtekreceipt.util.Br

@Composable
fun DetailScreen(vm: AppViewModel, receiptId: Long, justSaved: Boolean) {
    var receipt by remember { mutableStateOf<Receipt?>(null) }
    var items by remember { mutableStateOf<List<ReceiptItem>>(emptyList()) }
    var ledgerName by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<ReceiptItem?>(null) }
    val clipboard = LocalClipboardManager.current
    val locale = appLocale()
    val scope = rememberCoroutineScope()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val catById = remember(categories) { categories.associateBy { it.id } }
    // Reload when anything changes, e.g. the AI finished categorising this receipt's items.
    val changes by vm.changes.collectAsStateWithLifecycle()
    val catStatus by vm.categoryStatus.collectAsStateWithLifecycle()

    LaunchedEffect(receiptId, changes) {
        val r = vm.receipt(receiptId)
        receipt = r
        items = vm.items(receiptId)
        ledgerName = r?.let { vm.ledgerName(it.ledgerId) }
        loaded = true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(receipt?.displayId ?: "", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    if (receipt != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete))
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val r = receipt
        if (!loaded) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        if (r == null) {
            EmptyState(Icons.Rounded.Storefront, stringResource(R.string.receipt_gone_title), "", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (justSaved) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .background(Brand.Mint.copy(alpha = 0.14f)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = Brand.Mint)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.saved_to, ledgerName ?: ""), color = Brand.Mint, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            // Header: store, total, date, trust
            item {
                Box(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(Brand.gradient).padding(20.dp),
                ) {
                    Column {
                        Text(
                            r.storeName ?: stringResource(R.string.unknown_store),
                            style = MaterialTheme.typography.titleLarge, color = Color.White,
                        )
                        r.cnpj?.let {
                            Text("CNPJ ${Br.cnpj(it)}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                        }
                        r.address?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(Br.money(r.totalCents), style = MaterialTheme.typography.displaySmall.merge(MoneyStyle), color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Schedule, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                Br.dateTime(r.issuedAt, locale) +
                                    if (r.dateEstimated) " · " + stringResource(R.string.date_estimated) else "",
                                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            item { TrustPanel(r, items) }

            // Items
            item {
                Text(
                    stringResource(R.string.section_items), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
            item {
                Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    if (items.isEmpty()) {
                        Text(
                            stringResource(R.string.no_items), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    items.forEachIndexed { i, item ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ItemRow(
                            item, item.categoryId?.let { catById[it] },
                            sorting = item.categoryId == null && catStatus.running,
                            onCategory = { picking = item },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp))
                    if (r.subtotalCents != null) InfoRow(stringResource(R.string.label_subtotal), Br.money(r.subtotalCents))
                    if (r.discountCents != null) InfoRow(stringResource(R.string.label_discount), "− " + Br.money(r.discountCents))
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.label_total), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(Br.money(r.totalCents), style = MaterialTheme.typography.titleLarge.merge(MoneyStyle), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // Payment & taxes
            if (r.paymentMethod != null || r.taxesCents != null) {
                item {
                    Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        r.paymentMethod?.let { InfoRow(stringResource(R.string.label_payment), it) }
                        r.paidCents?.let { InfoRow(stringResource(R.string.label_paid), Br.money(it)) }
                        r.taxesCents?.let { InfoRow(stringResource(R.string.label_taxes), Br.money(it)) }
                    }
                }
            }

            // Receipt info
            item {
                Text(
                    stringResource(R.string.section_info), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
            item {
                Panel(padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    InfoRow(stringResource(R.string.label_app_id), r.displayId)
                    ledgerName?.let { InfoRow(stringResource(R.string.label_ledger), it) }
                    InfoRow(stringResource(R.string.label_source), stringResource(sourceText(r.source)))
                    if (r.noteNumber != null) {
                        InfoRow(stringResource(R.string.label_number_series), "${r.noteNumber} / ${r.series ?: "—"}")
                    }
                    r.state?.let { InfoRow(stringResource(R.string.label_state), it) }
                    r.protocol?.let { InfoRow(stringResource(R.string.label_protocol), it) }
                    InfoRow(stringResource(R.string.label_captured), Br.dateTime(r.capturedAt, locale))
                    r.accessKey?.let { key ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.label_access_key), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Br.accessKey(key) ?: key, style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = {
                                clipboard.setText(AnnotatedString(key))
                                vm.message(UiMessage(R.string.msg_copied))
                            }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy)) }
                        }
                    }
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
            onPick = { id ->
                picking = null
                scope.launch { vm.setItemCategory(item.id, id) }
            },
            onCreate = { name ->
                picking = null
                scope.launch { vm.addCategory(name)?.let { vm.setItemCategory(item.id, it) } }
            },
        )
    }

    val r = receipt
    if (confirmDelete && r != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text(stringResource(R.string.delete_receipt_title)) },
            text = { Text(stringResource(R.string.delete_receipt_body, r.storeName ?: stringResource(R.string.unknown_store), Br.money(r.totalCents))) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteReceipt(r.id) }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

private fun sourceText(s: ReceiptSource) = when (s) {
    ReceiptSource.NFCE_QR -> R.string.source_nfce
    ReceiptSource.AI_SCAN -> R.string.source_ai
    ReceiptSource.MANUAL -> R.string.source_manual
}

@Composable
private fun TrustPanel(r: Receipt, items: List<ReceiptItem>) {
    val look = statusLook(r.status)
    val sum = items.sumOf { it.totalCents ?: 0L }
    val body = when (r.status) {
        TrustStatus.VERIFIED -> stringResource(R.string.trust_verified_body)
        TrustStatus.CHECKED -> stringResource(R.string.trust_checked_body)
        TrustStatus.UNVERIFIED -> stringResource(R.string.trust_unverified_body, Br.money(sum))
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(look.color.copy(alpha = 0.10f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(look.icon, null, tint = look.color)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(stringResource(look.label), style = MaterialTheme.typography.titleSmall, color = look.color)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ItemRow(item: ReceiptItem, category: com.gtek.gtekreceipt.data.Category?, sorting: Boolean, onCategory: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(item.position.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name ?: stringResource(R.string.unnamed_item), style = MaterialTheme.typography.bodyMedium)
            val parts = buildList {
                add("${Br.qty(item.quantity)} ${item.unit ?: ""}".trim() + " × " + Br.unitPrice(item.unitPrice))
                item.code?.let { add(stringResource(R.string.item_code, it)) }
            }
            Text(
                parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            if (sorting) PendingCategoryChip() else CategoryChip(category, onClick = onCategory)
        }
        Spacer(Modifier.width(8.dp))
        Text(Br.money(item.totalCents), style = MaterialTheme.typography.bodyMedium.merge(MoneyStyle))
    }
}
