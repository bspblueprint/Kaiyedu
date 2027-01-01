package com.bspblueprint.kaiyedu.engine

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/** The web view that shows formatted documents. It runs no scripts and can't reach files or the internet. */
object OfficeWeb {
    fun create(context: Context): WebView = WebView(context).apply {
        settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = 100
        }
    }

    fun load(view: WebView, page: OfficePage, onLoaded: () -> Unit = {}) {
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onPageFinished(view: WebView, url: String?) = onLoaded()
        }
        view.loadDataWithBaseURL(null, page.html, "text/html", "utf-8", null)
    }
}
