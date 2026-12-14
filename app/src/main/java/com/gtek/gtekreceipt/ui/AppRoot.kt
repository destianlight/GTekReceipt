package com.gtek.gtekreceipt.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R

@Composable
fun AppRoot(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val findingQr by vm.findingQr.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            val text = if (m.arg != null) context.getString(m.text, m.arg) else context.getString(m.text)
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = if (m.details != null) context.getString(R.string.action_copy_details) else null,
                withDismissAction = m.details == null,
                duration = if (m.details != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && m.details != null) {
                clipboard.setText(AnnotatedString(m.details))
            }
        }
    }

    BackHandler(enabled = vm.backStack.size > 1) { vm.back() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = vm.screen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { s ->
            when (s) {
                Screen.Home -> HomeScreen(vm)
                Screen.Scanner -> ScannerScreen(vm)
                is Screen.Reading -> ReadingScreen(vm, s.qrText)
                is Screen.Detail -> DetailScreen(vm, s.receiptId, s.justSaved)
                Screen.Reports -> ReportsScreen(vm)
                Screen.Categories -> CategoriesScreen(vm)
                Screen.AiSettings -> AiSettingsScreen(vm)
                Screen.AiLog -> AiLogScreen(vm)
                Screen.Chat -> ChatScreen(vm)
                is Screen.Items -> ItemsScreen(vm, s.query, s.filter)
                is Screen.ReceiptList -> ReceiptListScreen(vm, s.query, s.filter)
                Screen.Ledgers -> LedgersScreen(vm)
                Screen.Settings -> SettingsScreen(vm)
            }
        }

        if (findingQr) {
            Box(
                Modifier.fillMaxSize().background(Color(0xCC050A14)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(Modifier.size(48.dp), color = Brand.Yellow)
                    Text(stringResource(R.string.finding_qr), style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
    }
}
