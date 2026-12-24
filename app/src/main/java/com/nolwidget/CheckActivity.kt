package com.nolwidget

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import org.json.JSONObject

/**
 * Shows RTA's own balance page with the tag ID filled in. RTA protects the search with reCAPTCHA,
 * so the person taps Search; the app only reads the result on screen. Nothing runs in the background.
 */
class CheckActivity : Activity() {
    private val store by lazy { CardStore(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val web by lazy { findViewById<WebView>(R.id.web) }
    private val message by lazy { findViewById<TextView>(R.id.message) }
    private val action by lazy { findViewById<Button>(R.id.action) }
    private var queue = emptyList<Card>()
    private var index = 0
    private var failed = false
    private var read = false // this card's result has been handled
    private val advance = Runnable { next() }
    private val card get() = queue[index]

    private val poll = object : Runnable {
        override fun run() {
            if (onRta()) web.evaluateJavascript(script("read.js")) { onRead(it) }
            handler.postDelayed(this, 500)
        }
    }

    @SuppressLint("SetJavaScriptEnabled") // RTA's page needs it; navigation is limited to RTA below.
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.activity_check)
        val only = intent.getStringExtra(CARD_ID)
        queue = store.cards().filter { only == null || it.id == only }
        index = state?.getInt("index") ?: 0
        if (index >= queue.size) return finish()
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                r.isForMainFrame && !(r.url.scheme == "https" && r.url.host == HOST)

            override fun onPageFinished(v: WebView, url: String) { if (!failed && onRta()) prepare() }

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) onLoadFailed(e.errorCode)
            }

            override fun onPageCommitVisible(v: WebView, url: String) { if (!failed) web.visibility = View.VISIBLE }
        }
        findViewById<View>(R.id.skip).setOnClickListener { next() }
        load()
    }

    // Taps do nothing here, but holding NFC stops a card still on the phone from opening another app.
    override fun onResume() { super.onResume(); startNfc {} }
    override fun onPause() { super.onPause(); stopNfc() }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("index", index) }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); if (queue.isNotEmpty()) web.destroy(); super.onDestroy() }

    private fun onRta() = web.url?.startsWith("https://$HOST/") == true
    private fun script(name: String) = assets.open(name).bufferedReader().use { it.readText() }.trim().removeSuffix(";")

    private fun show(text: String, label: Int?, onClick: () -> Unit = {}) {
        if (message.text.toString() != text) message.text = text
        action.visibility = if (label == null) View.GONE else View.VISIBLE
        label?.let(action::setText)
        action.setOnClickListener { onClick() }
    }

    /** A fresh page per card, so one card's result can never be read as another's. */
    private fun load() {
        failed = false
        read = false
        handler.removeCallbacks(poll)
        show(getString(R.string.check_loading), null)
        web.visibility = View.INVISIBLE // hides the previous card's page or an error page
        web.loadUrl(PAGE)
    }

    internal fun onLoadFailed(code: Int) {
        failed = true
        handler.removeCallbacks(poll)
        web.visibility = View.INVISIBLE
        val text = if (code == WebViewClient.ERROR_HOST_LOOKUP) R.string.check_no_host else R.string.check_failed
        show(getString(text), R.string.retry) { load() }
    }

    private fun prepare() {
        web.visibility = View.VISIBLE
        // The tag ID is digits only, so it is safe to place in the script.
        web.evaluateJavascript("${script("prepare.js")}('${card.tagId}')") { ok ->
            if (isDestroyed) return@evaluateJavascript
            if (ok == "true") {
                show(getString(R.string.check_search, card.name, index + 1, queue.size), null)
                handler.removeCallbacks(poll)
                handler.post(poll)
            } else show(getString(R.string.check_changed), R.string.enter) { enter() }
        }
    }

    internal fun onRead(json: String?) {
        if (isDestroyed || failed || read || json == null || json == "null") return
        val o = JSONObject(json)
        if (o.getString("tag") != card.tagId) return
        handler.removeCallbacks(poll)
        read = true
        val fils = findBalance(o.getString("text"))
        if (fils != null) {
            store(fils)
            show(getString(R.string.check_saved, card.name, formatFils(fils)), null)
            handler.postDelayed(advance, 1500) // long enough to see what was saved
        } else show(getString(R.string.check_unread, card.name), R.string.enter) { enter() }
    }

    private fun enter() {
        val input = EditText(this).apply {
            setHint(R.string.hint_amount)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val d = AlertDialog.Builder(this).setTitle(card.name).setView(input)
            .setPositiveButton(R.string.save, null).setNegativeButton(android.R.string.cancel, null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val fils = parseFils(input.text.toString())
            if (fils == null) input.error = getString(R.string.err_amount) else { d.dismiss(); store(fils); next() }
        }
    }

    private fun store(fils: Long) {
        store.update(card.id, card.tagId) { it.copy(balanceFils = fils, updatedAt = System.currentTimeMillis()) }
        NolWidget.redraw(this)
    }

    private fun next() {
        handler.removeCallbacks(poll)
        handler.removeCallbacks(advance)
        if (index + 1 >= queue.size) finish() else { index++; load() }
    }

    companion object {
        const val CARD_ID = "card"
        private const val HOST = "www.rta.ae"
        private const val PAGE = "https://$HOST/wps/portal/rta/ae/home/quickservices/checknolcardbalance"
    }
}
