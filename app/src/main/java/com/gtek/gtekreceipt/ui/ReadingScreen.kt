package com.gtek.gtekreceipt.ui

import android.webkit.WebView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.nfce.BrowserFetch
import com.gtek.gtekreceipt.nfce.BrowserLoadException
import com.gtek.gtekreceipt.nfce.FetchStage
import com.gtek.gtekreceipt.nfce.QrCheck
import com.gtek.gtekreceipt.nfce.QrProblem
import com.gtek.gtekreceipt.nfce.RjParser
import com.gtek.gtekreceipt.nfce.StepError
import com.gtek.gtekreceipt.util.Br
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private sealed interface ReadState {
    data object Checking : ReadState
    data class Problem(val text: Int, val arg: String? = null) : ReadState
    data class Duplicate(val receipt: Receipt, val ledgerName: String) : ReadState
    data class Loading(val stage: FetchStage) : ReadState
    data class Failed(val text: Int, val details: String) : ReadState
}

@Composable
fun ReadingScreen(vm: AppViewModel, qrText: String) {
    var state by remember { mutableStateOf<ReadState>(ReadState.Checking) }
    var attempt by remember { mutableIntStateOf(0) }
    var showPage by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var startedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var seconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        state = ReadState.Checking
        val qr = QrCheck.of(qrText)
        val problem = qr.problem
        if (problem != null) {
            state = ReadState.Problem(problemText(problem), qr.state)
            return@LaunchedEffect
        }
        if (vm.home.value.current == null) {
            state = ReadState.Problem(R.string.problem_no_ledger)
            return@LaunchedEffect
        }
        val dup = qr.accessKey?.let { vm.findByAccessKey(it) }
        if (dup != null) {
            state = ReadState.Duplicate(dup.first, dup.second)
            return@LaunchedEffect
        }

        startedAt = System.currentTimeMillis()
        state = ReadState.Loading(FetchStage.OPENING)
        val wv = snapshotFlow { webView }.filterNotNull().first()
        val page = try {
            BrowserFetch.fetch(wv, qr.url!!) { stage -> state = ReadState.Loading(stage) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: BrowserLoadException) {
            state = ReadState.Failed(R.string.read_failed_load, StepError("Open SEFAZ page", e).full() + "\n\nSteps:\n" + e.steps.joinToString("\n"))
            return@LaunchedEffect
        } catch (e: Exception) {
            state = ReadState.Failed(R.string.read_failed_load, StepError("Open SEFAZ page", e).full())
            return@LaunchedEffect
        }
        try {
            val parsed = withContext(Dispatchers.Default) { RjParser.parse(page.html) }
            val id = vm.saveNfce(qr, parsed, page.html)
            if (vm.screen is Screen.Reading) vm.replace(Screen.Detail(id, justSaved = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = ReadState.Failed(
                R.string.read_failed_parse,
                StepError("Read receipt page", e).full() + "\n\nQR: $qrText\nPage: ${page.finalUrl}\n\nSteps:\n" +
                    page.steps.joinToString("\n") + "\n\nPage start:\n" + page.html.take(3000),
            )
        }
    }

    LaunchedEffect(state is ReadState.Loading) {
        while (state is ReadState.Loading) {
            seconds = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
            delay(500)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // The WebView must be on screen for the site's scripts to run. It sits behind the progress panel.
        if (state is ReadState.Loading) {
            AndroidView(
                factory = { ctx -> WebView(ctx).also { webView = it } },
                onRelease = { it.stopLoading(); it.destroy(); webView = null },
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
            )
        }
        if (!showPage || state !is ReadState.Loading) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            when (val s = state) {
                ReadState.Checking -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Brand.Yellow)
                }
                is ReadState.Loading -> LoadingPanel(s.stage, seconds)
                is ReadState.Problem -> MessagePanel(
                    icon = Icons.Rounded.ErrorOutline, iconTint = Brand.Yellow,
                    title = stringResource(R.string.problem_title),
                    body = if (s.arg != null) stringResource(s.text, s.arg) else stringResource(s.text),
                    details = null,
                    primary = stringResource(R.string.action_scan_again) to { vm.replace(Screen.Scanner) },
                    onBack = { vm.back() },
                )
                is ReadState.Duplicate -> DuplicatePanel(s, onOpen = { vm.replace(Screen.Detail(s.receipt.id)) }, onBack = { vm.back() })
                is ReadState.Failed -> MessagePanel(
                    icon = Icons.Rounded.ErrorOutline, iconTint = Brand.Danger,
                    title = stringResource(R.string.read_failed_title),
                    body = stringResource(s.text),
                    details = s.details,
                    primary = stringResource(R.string.action_try_again) to { attempt += 1 },
                    onBack = { vm.back() },
                )
            }
        }

        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Spacer(Modifier.weight(1f))
            if (state is ReadState.Loading) {
                TextButton(onClick = { showPage = !showPage }) {
                    Icon(if (showPage) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (showPage) R.string.action_hide_page else R.string.action_show_page))
                }
            }
        }
    }
}

private fun problemText(p: QrProblem) = when (p) {
    QrProblem.NOT_A_LINK -> R.string.problem_not_link
    QrProblem.NO_ACCESS_KEY -> R.string.problem_no_key
    QrProblem.BAD_CHECK_DIGIT -> R.string.problem_misread
    QrProblem.NOT_NFCE -> R.string.problem_not_nfce
    QrProblem.TEST_RECEIPT -> R.string.problem_test_receipt
    QrProblem.STATE_NOT_SUPPORTED -> R.string.problem_state
}

@Composable
private fun LoadingPanel(stage: FetchStage, seconds: Int) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.94f, targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p",
    )
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(132.dp), color = Brand.Yellow, strokeWidth = 4.dp)
            Box(Modifier.scale(pulse)) { Logo(88.dp) }
        }
        Spacer(Modifier.height(32.dp))
        Text(stringResource(R.string.reading_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.reading_seconds, seconds), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        Panel {
            Step(stringResource(R.string.step_qr), done = true, active = false)
            Step(stringResource(R.string.step_open), done = stage > FetchStage.OPENING, active = stage == FetchStage.OPENING)
            Step(stringResource(R.string.step_check), done = stage > FetchStage.SECURITY_CHECK, active = stage == FetchStage.SECURITY_CHECK)
            Step(stringResource(R.string.step_receipt), done = false, active = stage == FetchStage.LOADING_RECEIPT)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.reading_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Step(text: String, done: Boolean, active: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            when {
                done -> Icon(Icons.Rounded.CheckCircle, null, tint = Brand.Mint, modifier = Modifier.size(22.dp))
                active -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Brand.Yellow)
                else -> Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text, style = MaterialTheme.typography.bodyLarge,
            color = if (done || active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MessagePanel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    body: String,
    details: String?,
    primary: Pair<String, () -> Unit>,
    onBack: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(64.dp))
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = iconTint, modifier = Modifier.size(44.dp)) }
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = primary.second, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Rounded.Refresh, null)
            Spacer(Modifier.width(8.dp))
            Text(primary.first)
        }
        Spacer(Modifier.height(10.dp))
        if (details != null) {
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(details)) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Rounded.ContentCopy, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_copy_details))
            }
            Spacer(Modifier.height(10.dp))
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
    }
}

@Composable
private fun DuplicatePanel(s: ReadState.Duplicate, onOpen: () -> Unit, onBack: () -> Unit) {
    val locale = appLocale()
    Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(Brand.Sky.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Inventory2, null, tint = Brand.Sky, modifier = Modifier.size(44.dp)) }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.duplicate_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(
                R.string.duplicate_body,
                s.ledgerName,
                Br.dateTime(s.receipt.issuedAt, locale),
                Br.money(s.receipt.totalCents),
            ),
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.action_open_saved))
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
    }
}
