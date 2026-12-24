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
    private val retry by lazy { findViewById<View>(R.id.retry) }
    private val enter by lazy { findViewById<View>(R.id.enter) }
    private var queue = emptyList<Card>()
    private var index = 0
    private var failed = false
    private var prepared = false // RTA's form is filled in and waiting for Search
    private var entering = false // the manual entry form is open
    private var read = false // this card's result has been handled
    private var resumed = false
    private var lastChecked: Long? = null // when this card was last checked as its page was opened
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
        retry.setOnClickListener { load() }
        enter.setOnClickListener { enter() }
        load()
    }

    // Taps do nothing here, but holding NFC stops a card still on the phone from opening another app.
    override fun onResume() {
        super.onResume()
        resumed = true
        startNfc {}
        when {
            read -> handler.postDelayed(advance, 1500)
            // Changed or checked elsewhere meanwhile: a result still on this page would be out of date.
            stored()?.updatedAt != lastChecked || stored() == null -> load()
            else -> startPolling()
        }
    }

    /** Nothing is read, saved or moved on while the screen isn't in front. */
    override fun onPause() {
        super.onPause()
        resumed = false
        stopNfc()
        handler.removeCallbacks(poll)
        handler.removeCallbacks(advance)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("index", index) }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); if (queue.isNotEmpty()) web.destroy(); super.onDestroy() }

    private fun onRta() = web.url?.startsWith("https://$HOST/") == true
    private fun script(name: String) = assets.open(name).bufferedReader().use { it.readText() }.trim().removeSuffix(";")

    private fun show(text: String, failed: Boolean = false) {
        message.text = text
        retry.visibility = if (failed) View.VISIBLE else View.GONE
        enter.visibility = if (read) View.GONE else View.VISIBLE
    }

    private fun startPolling() {
        handler.removeCallbacks(poll)
        if (resumed && prepared && !entering && !read && !failed) handler.post(poll)
    }

    /** The card as saved now, or null if it was removed or its tag ID changed. */
    private fun stored() = store.cards().find { it.id == card.id && it.tagId == card.tagId }

    /** A fresh page per card, so one card's result can never be read as another's. */
    private fun load() {
        lastChecked = (stored() ?: return next()).updatedAt
        failed = false
        read = false
        prepared = false
        handler.removeCallbacks(poll)
        show(getString(R.string.check_loading))
        web.visibility = View.INVISIBLE // hides the previous card's page or an error page
        web.loadUrl(PAGE)
    }

    internal fun onLoadFailed(code: Int) {
        if (read) return
        failed = true
        handler.removeCallbacks(poll)
        web.visibility = View.INVISIBLE
        val text = if (code == WebViewClient.ERROR_HOST_LOOKUP) R.string.check_no_host else R.string.check_failed
        show(getString(text), failed = true)
    }

    private fun prepare() {
        web.visibility = View.VISIBLE
        // The tag ID is digits only, so it is safe to place in the script.
        web.evaluateJavascript("${script("prepare.js")}('${card.tagId}')") { ok ->
            if (isDestroyed || failed || read) return@evaluateJavascript
            if (ok == "true") {
                prepared = true
                show(getString(R.string.check_search, card.name, index + 1, queue.size))
                startPolling()
            } else show(getString(R.string.check_changed))
        }
    }

    internal fun onRead(json: String?) {
        if (isDestroyed || !resumed || entering || failed || read || json == null || json == "null") return
        val o = JSONObject(json)
        if (o.getString("tag") != card.tagId) return
        val fils = findBalance(o.getString("text"))
        if (fils != null) return finishCard(fils)
        handler.removeCallbacks(poll)
        prepared = false // don't read the same unclear result again
        show(getString(R.string.check_unread, card.name))
    }

    /** Always available, so a known balance can be saved even if RTA's page fails or changes. */
    private fun enter() {
        entering = true
        handler.removeCallbacks(poll)
        val input = EditText(this).apply {
            setHint(R.string.hint_amount)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val d = AlertDialog.Builder(this).setTitle(card.name).setView(input)
            .setPositiveButton(R.string.save, null).setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { entering = false; startPolling() }.show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val fils = parseFils(input.text.toString())
            if (fils == null) input.error = getString(R.string.err_amount) else { finishCard(fils); d.dismiss() }
        }
    }

    private fun finishCard(fils: Long) {
        read = true
        handler.removeCallbacks(poll)
        val saved = store.update(card.id, card.tagId) { it.copy(balanceFils = fils, updatedAt = System.currentTimeMillis()) }
        NolWidget.redraw(this)
        show(if (saved) getString(R.string.check_saved, card.name, formatFils(fils)) else getString(R.string.check_gone, card.name))
        handler.postDelayed(advance, 1500) // long enough to see what was saved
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
