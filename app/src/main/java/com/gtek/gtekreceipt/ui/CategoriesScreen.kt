@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.gtek.gtekreceipt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.data.Category
import com.gtek.gtekreceipt.data.CategoryGroup
import com.gtek.gtekreceipt.data.Db
import com.gtek.gtekreceipt.util.Br
import kotlinx.coroutines.launch

@Composable
fun CategoriesScreen(vm: AppViewModel) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    var editingGroup by remember { mutableStateOf<CategoryGroup?>(null) }
    var creatingGroup by remember { mutableStateOf(false) }
    val status by vm.categoryStatus.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val res = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Category?>(null) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshCategoryCount() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.categories_title)) },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    IconButton(onClick = { vm.go(Screen.AiSettings) }) { Icon(Icons.Rounded.Key, stringResource(R.string.ai_title)) }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(R.string.action_new_category)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // AI status
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(Brand.Yellow.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (status.running) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.Yellow)
                            else Icon(Icons.Rounded.AutoAwesome, null, tint = Brand.Yellow)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (status.running) stringResource(R.string.cat_running)
                                else res.getQuantityString(R.plurals.cat_uncategorised, status.uncategorised, status.uncategorised),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            status.lastProvider?.let {
                                Text(
                                    stringResource(R.string.cat_last_provider, it.title), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (status.noKeys) {
                        VSpace(10.dp)
                        Text(stringResource(R.string.cat_no_keys), style = MaterialTheme.typography.bodySmall, color = Brand.Yellow)
                    } else if (status.lastError != null) {
                        VSpace(10.dp)
                        Text(stringResource(R.string.cat_failed), style = MaterialTheme.typography.bodySmall, color = Brand.Danger)
                    }
                    VSpace(12.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = { vm.categorise() },
                            enabled = !status.running && status.uncategorised > 0,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.action_categorise_now)) }
                        if (status.noKeys) {
                            Button(onClick = { vm.go(Screen.AiSettings) }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.action_add_key))
                            }
                        } else if (status.lastError != null) {
                            TextButton(onClick = { clipboard.setText(AnnotatedString(status.lastError ?: "")) }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.action_copy_details))
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.categories_explain), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            // One section per group, then categories without a group.
            val sections = groups.map { g -> g to cats.filter { it.groupId == g.id } } +
                listOf<Pair<CategoryGroup?, List<Category>>>(null to cats.filter { c -> c.groupId == null || groups.none { it.id == c.groupId } })
            for ((g, list) in sections) {
                if (g == null && list.isEmpty()) continue
                item(key = "g${g?.id ?: "none"}") {
                    GroupHeader(
                        name = g?.name ?: stringResource(R.string.no_group),
                        color = g?.color,
                        totalCents = list.sumOf { it.totalCents },
                        onClick = g?.let { { editingGroup = it } },
                    )
                }
                items(list, key = { it.id }) { c -> CategoryRow(c) { editing = c } }
            }
            item {
                TextButton(onClick = { creatingGroup = true }) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_new_group))
                }
            }
        }
    }

    if (creating) {
        CategoryEditDialog(null, groups, onDismiss = { creating = false }, onDelete = null) { name, _, groupId ->
            scope.launch {
                val id = vm.addCategory(name)
                if (id != null && groupId != null) vm.setCategoryGroup(id, groupId)
            }
            creating = false
        }
    }
    editing?.let { c ->
        CategoryEditDialog(
            c, groups,
            onDismiss = { editing = null },
            onDelete = { vm.deleteCategory(c.id); editing = null },
        ) { name, color, groupId ->
            vm.updateCategory(c.id, name, color)
            if (groupId != c.groupId) vm.setCategoryGroup(c.id, groupId)
            editing = null
        }
    }
    if (creatingGroup) {
        GroupEditDialog(null, onDismiss = { creatingGroup = false }, onDelete = null) { name, _ ->
            vm.addGroup(name); creatingGroup = false
        }
    }
    editingGroup?.let { g ->
        GroupEditDialog(
            g,
            onDismiss = { editingGroup = null },
            onDelete = { vm.deleteGroup(g.id); editingGroup = null },
        ) { name, color -> vm.updateGroup(g.id, name, color); editingGroup = null }
    }
}

@Composable
private fun GroupHeader(name: String, color: Int?, totalCents: Long, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(Color(color)))
            Spacer(Modifier.width(8.dp))
        }
        Text(name.uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(Br.money(totalCents), style = MaterialTheme.typography.labelLarge.merge(MoneyStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Rounded.Edit, stringResource(R.string.action_edit), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CategoryRow(c: Category, onClick: () -> Unit) {
    val res = LocalContext.current.resources
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            LedgerDot(c.color, 14.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    res.getQuantityString(R.plurals.items_count, c.itemCount, c.itemCount),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(Br.money(c.totalCents), style = MaterialTheme.typography.bodyMedium.merge(MoneyStyle))
        }
    }
}

/** Create (group = null) or edit a group. Delete asks for a second tap. */
@Composable
private fun GroupEditDialog(group: CategoryGroup?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (String, Int) -> Unit) {
    var name by remember { mutableStateOf(group?.name ?: "") }
    var color by remember { mutableIntStateOf(group?.color ?: Db.GROUP_COLORS.first()) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (group == null) R.string.new_group_title else R.string.edit_group_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 30) name = it },
                    label = { Text(stringResource(R.string.ledger_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (group != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Db.GROUP_COLORS.forEach { c ->
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                                    .then(if (c == color) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                                    .clickable { color = c },
                            )
                        }
                    }
                }
                if (onDelete != null && group != null) {
                    if (!confirmDelete) {
                        TextButton(onClick = { confirmDelete = true }) {
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Text(stringResource(R.string.delete_group_body), style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onDelete) { Text(stringResource(R.string.action_delete_group)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), color) }) {
                Text(stringResource(if (group == null) R.string.action_create else R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

/** Create (category = null) or edit a category. Delete asks for a second tap. */
@Composable
fun CategoryEditDialog(
    category: Category?,
    groups: List<CategoryGroup>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (name: String, color: Int, groupId: Long?) -> Unit,
) {
    var name by remember { mutableStateOf(category?.name ?: "") }
    var groupId by remember { mutableStateOf(category?.groupId) }
    var color by remember { mutableIntStateOf(category?.color ?: Db.CATEGORY_COLORS.first()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val res = LocalContext.current.resources
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (category == null) R.string.new_category_title else R.string.edit_category_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 30) name = it },
                    label = { Text(stringResource(R.string.ledger_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.label_group), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    groups.forEach { g ->
                        FilterChip(
                            selected = groupId == g.id,
                            onClick = { groupId = if (groupId == g.id) null else g.id },
                            label = { Text(g.name) },
                            leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(Color(g.color))) },
                        )
                    }
                }
                Text(
                    stringResource(if (category == null) R.string.group_hint_new else R.string.group_hint_edit),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (category != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Db.CATEGORY_COLORS.forEach { c ->
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                                    .then(if (c == color) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                                    .clickable { color = c },
                            )
                        }
                    }
                }
                if (onDelete != null && category != null) {
                    if (!confirmDelete) {
                        TextButton(onClick = { confirmDelete = true }) {
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Text(
                            res.getQuantityString(R.plurals.delete_category_body, category.itemCount, category.itemCount),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = onDelete) { Text(stringResource(R.string.action_delete_category)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), color, groupId) }) {
                Text(stringResource(if (category == null) R.string.action_create else R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

/** Bottom sheet to choose (or create) an item's category. */
@Composable
fun CategoryPickerSheet(
    itemName: String,
    currentId: Long?,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
    onCreate: (String) -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.pick_category_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Text(
                itemName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            Text(
                stringResource(R.string.pick_category_rule), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp),
            )
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { if (it.length <= 30) newName = it },
                    placeholder = { Text(stringResource(R.string.new_category_title)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = { onCreate(newName.trim()) }, enabled = newName.isNotBlank()) {
                    Icon(Icons.Rounded.Add, null)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(categories, key = { it.id }) { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(c.id) }.padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LedgerDot(c.color, 14.dp)
                        Spacer(Modifier.width(16.dp))
                        Text(c.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (c.id == currentId) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/** Small coloured label with an item's category (or "No category"). */
@Composable
fun CategoryChip(category: Category?, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .background((category?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline).copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (category != null) {
            LedgerDot(category.color, 8.dp)
        } else {
            Icon(Icons.Rounded.Category, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(5.dp))
        Text(
            category?.name ?: stringResource(R.string.no_category),
            style = MaterialTheme.typography.labelSmall,
            color = if (category != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
