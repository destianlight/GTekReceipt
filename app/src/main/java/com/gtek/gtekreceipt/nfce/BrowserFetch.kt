package com.gtek.gtekreceipt.nfce

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BrowserLoadException(message: String, val steps: List<String>) : IOException(message)

/** Where the page load is, for the progress screen. */
enum class FetchStage { OPENING, SECURITY_CHECK, LOADING_RECEIPT }

data class FetchedPage(val html: String, val finalUrl: String, val ms: Long, val steps: List<String>)

/**
 * Opens the QR link in a real WebView, lets the page's scripts run (F5 bot check, auto-submit form),
 * and returns the final HTML once the receipt is in it. Proven on RJ: about 15 s.
 * The WebView must be attached to the screen (it can sit behind other content).
 */
object BrowserFetch {

    /** The page counts as "the receipt" once one of these is in it (not by a fixed wait). */
    private val RECEIPT_MARKERS = listOf(
        Regex("id=\"Item\\s*\\+", RegexOption.IGNORE_CASE),
        Regex("Valor a pagar", RegexOption.IGNORE_CASE),
        Regex("class=\"txtTopo", RegexOption.IGNORE_CASE),
    )

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetch(
        webView: WebView,
        url: String,
        timeoutMs: Long = 180_000,
        onStage: (FetchStage) -> Unit = {},
    ): FetchedPage = suspendCancellableCoroutine { cont ->
        val main = Handler(Looper.getMainLooper())
        val steps = mutableListOf<String>()
        val started = System.currentTimeMillis()
        var done = false
        var lastHtml = ""
        var lastUrl = url
        var pagesLoaded = 0

        fun elapsed() = "${System.currentTimeMillis() - started} ms"

        fun finish(block: () -> Unit) {
            if (done) return
            done = true
            main.removeCallbacksAndMessages(null)
            block()
        }

        fun fail(message: String) = finish {
            webView.stopLoading()
            steps += message
            if (cont.isActive) cont.resumeWithException(BrowserLoadException(message, steps.toList()))
        }

        fun grab(then: (String) -> Unit) {
            webView.evaluateJavascript("document.documentElement ? document.documentElement.outerHTML : ''") { json ->
                val html = try { JSONArray("[$json]").optString(0, "") } catch (_: Exception) { "" }
                if (html.isNotEmpty() && html != "null") lastHtml = "<!DOCTYPE html>\n$html"
                webView.url?.let { lastUrl = it }
                then(lastHtml)
            }
        }

        // Poll every 1.5 s once a page has finished, until the receipt markers show up.
        val poll = object : Runnable {
            override fun run() {
                if (done) return
                grab { html ->
                    if (RECEIPT_MARKERS.any { it.containsMatchIn(html) }) {
                        finish {
                            steps += "Receipt found after ${elapsed()} at $lastUrl"
                            if (cont.isActive) {
                                cont.resume(FetchedPage(lastHtml, lastUrl, System.currentTimeMillis() - started, steps.toList()))
                            }
                        }
                    } else if (!done) {
                        main.postDelayed(this, 1500)
                    }
                }
            }
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, pageUrl: String, favicon: Bitmap?) {
                steps += "Loading: $pageUrl (${elapsed()})"
                if (pageUrl.contains("resultado", ignoreCase = true)) onStage(FetchStage.LOADING_RECEIPT)
            }

            override fun onPageFinished(view: WebView, pageUrl: String) {
                pagesLoaded += 1
                lastUrl = pageUrl
                steps += "Page $pagesLoaded finished: $pageUrl (${elapsed()})"
                onStage(if (pageUrl.contains("resultado", ignoreCase = true)) FetchStage.LOADING_RECEIPT else FetchStage.SECURITY_CHECK)
                main.removeCallbacks(poll)
                main.postDelayed(poll, 800)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    fail("Could not load ${request.url}: error ${error.errorCode} ${error.description}")
                }
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                fail("SSL certificate error (code ${error.primaryError}) on ${error.url}")
            }
        }

        cont.invokeOnCancellation {
            main.post {
                done = true
                main.removeCallbacksAndMessages(null)
                webView.stopLoading()
            }
        }

        main.postDelayed({
            if (!done) fail("Gave up after ${timeoutMs / 1000} s: the receipt never appeared on the page.")
        }, timeoutMs)

        // Fresh cookies each time, like a new visit; then load.
        onStage(FetchStage.OPENING)
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
        cookies.removeAllCookies {
            steps += "Cookies cleared, opening $url"
            webView.loadUrl(url)
        }
    }
}
