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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.ai.AiChain
import com.gtek.gtekreceipt.ai.AiFailure
import com.gtek.gtekreceipt.ai.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AiSettingsScreen(vm: AppViewModel) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.ai_title)) },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.ai_explain), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp),
                )
            }
            items(Provider.entries, key = { it.name }) { p -> ProviderCard(vm, p) }
        }
    }
}

@Composable
private fun ProviderCard(vm: AppViewModel, p: Provider) {
    val prefs = vm.aiPrefs
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(prefs.key(p).orEmpty()) }
    var model by remember { mutableStateOf(prefs.userModel(p).orEmpty()) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var version by remember { mutableIntStateOf(0) }
    val saved = remember(version) { prefs.key(p).orEmpty() to prefs.userModel(p).orEmpty() }
    val dirty = key.trim() != saved.first || model.trim() != saved.second
    val effective = remember(version) { prefs.effectiveModel(p) }
    val usage = remember(version) { prefs.usage(p) }
    val okText = stringResource(R.string.ai_test_ok)

    fun save() {
        prefs.setKey(p, key)
        prefs.setUserModel(p, model)
        version++
        result = null
        if (key.isNotBlank()) vm.categorise()
    }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { Text((p.ordinal + 1).toString(), style = MaterialTheme.typography.labelLarge) }
            Spacer(Modifier.width(12.dp))
            Text(p.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Tag(stringResource(if (p.paid) R.string.ai_paid else R.string.ai_free), if (p.paid) Brand.Yellow else Brand.Mint)
            if (p.images) {
                Spacer(Modifier.width(6.dp))
                Tag(stringResource(R.string.ai_images), Brand.Sky)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = key,
            onValueChange = { key = it.trim(); result = null },
            label = { Text(stringResource(R.string.ai_key)) },
            placeholder = { Text(p.keyHint) },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null)
                }
            },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it; result = null },
            label = { Text(stringResource(R.string.ai_model)) },
            placeholder = { Text(effective ?: stringResource(R.string.ai_model_auto)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.ai_get_key, p.keyPage) + " · " + stringResource(R.string.ai_usage, usage),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { save() }, enabled = dirty, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_save))
            }
            OutlinedButton(
                onClick = {
                    if (dirty) save()
                    testing = true
                    result = null
                    scope.launch {
                        result = try {
                            val (m, cat) = withContext(Dispatchers.IO) { AiChain(prefs).test(p, key.trim()) }
                            true to okText.format(m, cat)
                        } catch (f: AiFailure) {
                            false to (f.message ?: f.javaClass.simpleName)
                        } catch (t: Throwable) {
                            false to "${t.javaClass.simpleName}: ${t.message}"
                        } finally {
                            testing = false
                            version++
                        }
                    }
                },
                enabled = key.isNotBlank() && !testing,
                modifier = Modifier.weight(1f),
            ) {
                if (testing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.action_test))
            }
        }
        result?.let { (ok, text) ->
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background((if (ok) Brand.Mint else Brand.Danger).copy(alpha = 0.12f)).padding(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null,
                    tint = if (ok) Brand.Mint else Brand.Danger, modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 6)
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
