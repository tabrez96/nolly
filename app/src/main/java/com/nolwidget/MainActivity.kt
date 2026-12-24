package com.nolwidget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.UUID

class MainActivity : Activity() {
    private val store by lazy { CardStore(this) }

    private var resumedAt: Long? = null
    private var lastChecked: String? = null
    private var reordering = false
    private var tagField: EditText? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.add).setOnClickListener { edit(null) }
        findViewById<View>(R.id.reorder).setOnClickListener { reordering = !reordering; render() }
        findViewById<View>(R.id.refresh).setOnClickListener { startActivity(Intent(this, CheckActivity::class.java)) }
        val m = AppWidgetManager.getInstance(this)
        findViewById<View>(R.id.pin).apply {
            visibility = if (m.isRequestPinAppWidgetSupported) View.VISIBLE else View.GONE
            setOnClickListener { m.requestPinAppWidget(ComponentName(context, NolWidget::class.java), null, null) }
        }
    }

    override fun onResume() {
        super.onResume()
        resumedAt = SystemClock.elapsedRealtime()
        render()
        val nfc = NfcAdapter.getDefaultAdapter(this)
        findViewById<TextView>(R.id.nfc).apply {
            visibility = if (nfc == null) View.GONE else View.VISIBLE
            val on = nfc?.isEnabled == true
            setText(if (on) R.string.nfc_ready else R.string.nfc_off)
            setOnClickListener { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            isClickable = !on
        }
        startNfc(::onTap)
    }

    override fun onPause() {
        super.onPause()
        resumedAt = null
        stopNfc()
    }

    /** With the form open, a tap fills in the tag ID. Otherwise it checks a saved card or adds a new one. */
    internal fun onTap(tap: Tap) {
        val since = resumedAt ?: return
        val id = when (tap) {
            is Tap.Nol -> tap.tagId
            Tap.NotNol -> return Toast.makeText(this, R.string.nfc_not_nol, Toast.LENGTH_SHORT).show()
            Tap.Lost -> return Toast.makeText(this, R.string.nfc_lost, Toast.LENGTH_SHORT).show()
        }
        // A card still resting on the phone is seen again on return; don't reopen its check.
        if (id == lastChecked && SystemClock.elapsedRealtime() - since < 1500) return
        lastChecked = null
        val field = tagField
        val known = store.cards().find { it.tagId == id }
        when {
            field != null -> { field.setText(id); field.error = null }
            known != null -> {
                lastChecked = id
                startActivity(Intent(this, CheckActivity::class.java).putExtra(CheckActivity.CARD_ID, known.id))
            }
            else -> edit(null, id)
        }
    }

    private fun render() {
        val cards = store.cards()
        findViewById<View>(R.id.empty).visibility = if (cards.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.refresh).visibility = if (cards.isEmpty()) View.GONE else View.VISIBLE
        if (cards.size < 2) reordering = false
        findViewById<TextView>(R.id.reorder).apply {
            visibility = if (cards.size < 2) View.GONE else View.VISIBLE
            setText(if (reordering) R.string.reorder_done else R.string.reorder)
        }
        val box = findViewById<LinearLayout>(R.id.cards)
        box.removeAllViews()
        for (card in cards) {
            val row = LayoutInflater.from(this).inflate(R.layout.row_material, box, false)
            row.findViewById<TextView>(R.id.name).text = card.name
            row.findViewById<TextView>(R.id.status).text = statusText(this, card)
            val amount = formatFils(card.balanceFils)
            val value = row.findViewById<TextView>(if (card.isLow) R.id.value_low else R.id.value)
            row.findViewById<View>(R.id.value).visibility = View.GONE
            value.visibility = View.VISIBLE
            value.contentDescription = amount
            value.text = amount
            if (reordering) {
                row as LinearLayout
                row.addView(moveButton("↑", R.string.move_up, card, -1, card != cards.first()))
                row.addView(moveButton("↓", R.string.move_down, card, 1, card != cards.last()))
            } else row.setOnClickListener { edit(card) }
            box.addView(row)
        }
    }

    private fun moveButton(arrow: String, description: Int, card: Card, by: Int, enabled: Boolean) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = arrow
            textSize = 20f
            contentDescription = getString(description, card.name)
            isEnabled = enabled
            alpha = if (enabled) 1f else .3f
            minWidth = 0
            minimumWidth = 0
            val size = (48 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener { store.move(card.id, by); NolWidget.redraw(context); render() }
        }

    private fun edit(card: Card?, tappedId: String? = null) {
        val form = layoutInflater.inflate(R.layout.dialog_card, null)
        val name = form.findViewById<EditText>(R.id.name).apply { setText(card?.name) }
        val tag = form.findViewById<EditText>(R.id.tag).apply { setText(tappedId ?: card?.tagId) }
        val b = AlertDialog.Builder(this).setView(form)
            .setTitle(if (card == null) R.string.add_card else R.string.edit_card)
            .setPositiveButton(R.string.save, null).setNegativeButton(android.R.string.cancel, null)
        if (card != null) b.setNeutralButton(R.string.remove) { _, _ -> confirmRemove(card) }
        val dialog = b.create()
        dialog.setOnDismissListener { tagField = null }
        dialog.show()
        tagField = tag
        // Set after show() so a bad tag ID keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val id = normaliseTagId(tag.text.toString())
            if (id == null) { tag.error = getString(R.string.err_tag); return@setOnClickListener }
            if (store.cards().any { it.tagId == id && it.id != card?.id }) {
                tag.error = getString(R.string.err_duplicate); return@setOnClickListener
            }
            val label = name.text.toString().trim().ifEmpty { getString(R.string.default_name, id.takeLast(4)) }
            // A rename changes only the name: a check may have saved a newer balance since the form opened.
            if (card != null && card.tagId == id) store.update(card.id, id) { it.copy(name = label) }
            else store.put(Card(card?.id ?: UUID.randomUUID().toString(), label, id))
            NolWidget.redraw(this)
            render()
            dialog.dismiss()
        }
    }

    private fun confirmRemove(card: Card) {
        AlertDialog.Builder(this).setMessage(getString(R.string.remove_confirm, card.name))
            .setPositiveButton(R.string.remove) { _, _ -> store.remove(card.id); NolWidget.redraw(this); render() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
