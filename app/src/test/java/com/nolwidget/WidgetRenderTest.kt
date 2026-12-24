package com.nolwidget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws both widget themes to build/widget-*.png and checks the stored-card behaviour. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetRenderTest {
    private val c: Context get() = RuntimeEnvironment.getApplication()

    @Before fun cards() {
        CardStore(c).run {
            put(Card("a", "My card", "0400000001", 8425, 1766480000000))
            put(Card("b", "Family card", "0400000002", 520, 1766480000000))
            put(Card("c", "Spare", "0400000003"))
        }
    }

    private fun render(nothing: Boolean, name: String) {
        val m = c.resources.displayMetrics
        val v = RemoteViews(c.packageName, if (nothing) R.layout.widget_nothing else R.layout.widget_material)
        if (nothing) v.setImageViewBitmap(R.id.title, dotMatrix(c, "nol", 2.4f))
        val root = v.apply(c, FrameLayout(c)) as LinearLayout
        root.removeView(root.findViewById(R.id.list)); root.removeView(root.findViewById(R.id.empty))
        val f = Robolectric.buildService(CardListService::class.java).create().get()
            .onGetViewFactory(Intent().putExtra("nothing", nothing))
        f.onDataSetChanged()
        assertEquals(3, f.count)
        repeat(f.count) { root.addView(f.getViewAt(it).apply(c, root)) }
        val low = root.getChildAt(2)
        assertEquals(View.VISIBLE, low.findViewById<View>(R.id.value_low).visibility)
        assertEquals("5.20 dirhams, low balance", low.findViewById<View>(R.id.value_low).contentDescription)
        val w = (340 * m.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        root.layout(0, 0, w, root.measuredHeight)
        val b = Bitmap.createBitmap(w, root.measuredHeight, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(b))
        File("build").mkdirs()
        File("build/widget-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun nothingLight() = render(true, "nothing-light")
    @Test @Config(qualifiers = "+night") fun nothingDark() = render(true, "nothing-dark")
    @Test fun defaultLight() = render(false, "default-light")
    @Test @Config(qualifiers = "+night") fun defaultDark() = render(false, "default-dark")

    @Test fun lateResultCannotUndoAnEdit() {
        val s = CardStore(c)
        s.put(s.cards()[0].copy(tagId = "0499999999", balanceFils = null))
        s.update("a", "0400000001") { it.copy(balanceFils = 1) }
        assertNull(s.cards()[0].balanceFils)
        s.remove("b")
        s.update("b", "0400000002") { it.copy(balanceFils = 1) }
        assertEquals(listOf("a", "c"), s.cards().map { it.id })
    }

    @Test fun mainScreenListsCards() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertEquals(3, a.findViewById<ViewGroup>(R.id.cards).childCount)
        a.findViewById<View>(R.id.add).performClick()
        assertNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
    }

    @Test fun checkScreenOpensForOneCard() {
        val i = Intent().putExtra(CheckActivity.CARD_ID, "b")
        val a = Robolectric.buildActivity(CheckActivity::class.java, i).setup().get()
        assertFalse(a.isFinishing)
        val url = org.robolectric.Shadows.shadowOf(a.findViewById<android.webkit.WebView>(R.id.web)).lastLoadedUrl
        assertTrue(url.startsWith("https://www.rta.ae/"))
        a.findViewById<View>(R.id.skip).performClick()
        assertTrue(a.isFinishing)
    }

    private fun main() = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    private fun started(a: MainActivity) = org.robolectric.Shadows.shadowOf(a).nextStartedActivity
    private fun dialogTag() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        ?.takeIf { it.isShowing }?.findViewById<android.widget.EditText>(R.id.tag)?.text?.toString()

    @Test fun tappingASavedCardOpensItsCheck() {
        val a = main()
        a.onTap(Tap.Nol("0400000002"))
        assertEquals("b", started(a).getStringExtra(CheckActivity.CARD_ID))
        a.onTap(Tap.Nol("0400000002")) // still resting on the phone
        assertNull(started(a))
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 5000)
        a.onTap(Tap.Nol("0400000002")) // a new tap later
        assertNotNull(started(a))
    }

    @Test fun tappingANewCardOffersToAddIt() {
        val a = main()
        a.onTap(Tap.Nol("0411111111"))
        assertNull(started(a))
        assertEquals("0411111111", dialogTag())
        a.onTap(Tap.Nol("0422222222")) // the form is open, so it is filled in
        assertEquals("0422222222", dialogTag())
    }

    @Test fun otherCardsAreIgnored() {
        val a = main()
        a.onTap(Tap.NotNol); a.onTap(Tap.Lost)
        assertNull(started(a)); assertNull(dialogTag())
        assertEquals(c.getString(R.string.nfc_lost), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun failedLoadExplainsAndRetries() {
        val a = Robolectric.buildActivity(CheckActivity::class.java, Intent().putExtra(CheckActivity.CARD_ID, "b")).setup().get()
        val message = a.findViewById<android.widget.TextView>(R.id.message)
        val retry = a.findViewById<View>(R.id.retry)
        a.onLoadFailed(android.webkit.WebViewClient.ERROR_HOST_LOOKUP)
        assertEquals(c.getString(R.string.check_no_host), message.text.toString())
        assertEquals(View.INVISIBLE, a.findViewById<View>(R.id.web).visibility)
        assertEquals(View.VISIBLE, retry.visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.enter).visibility)
        retry.performClick()
        assertEquals(View.GONE, retry.visibility)
        assertEquals(c.getString(R.string.check_loading), message.text.toString())
        a.onLoadFailed(android.webkit.WebViewClient.ERROR_CONNECT)
        assertEquals(c.getString(R.string.check_failed), message.text.toString())
    }

    @Test fun reorderingChangesTheWidgetOrder() {
        val a = main()
        a.findViewById<View>(R.id.reorder).performClick()
        val box = a.findViewById<ViewGroup>(R.id.cards)
        fun arrow(row: Int, up: Boolean) = (box.getChildAt(row) as ViewGroup).run { getChildAt(childCount - if (up) 2 else 1) }
        assertFalse(arrow(0, true).isEnabled); assertFalse(arrow(2, false).isEnabled)
        val root = a.findViewById<View>(android.R.id.content)
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        a.window.decorView.run {
            measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
            layout(0, 0, root.width, root.height)
            draw(Canvas(b))
        }
        assertTrue(arrow(0, false).height > 0)
        File("build/app-reorder.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        arrow(2, true).performClick() // Spare moves above Family card
        assertEquals(listOf("a", "c", "b"), CardStore(c).cards().map { it.id })
        val f = Robolectric.buildService(CardListService::class.java).create().get().onGetViewFactory(Intent())
        f.onDataSetChanged()
        val second = f.getViewAt(1).apply(c, FrameLayout(c))
        assertEquals("Spare", second.findViewById<android.widget.TextView>(R.id.name).text.toString())
        CardStore(c).move("a", -1); CardStore(c).move("b", 1); CardStore(c).move("gone", 1)
        assertEquals(listOf("a", "c", "b"), CardStore(c).cards().map { it.id })
    }

    private fun result(tag: String, text: String) = """{"tag":"$tag","text":"$text"}"""
    private fun pass(ms: Long) = org.robolectric.shadows.ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)

    @Test fun balanceSavesItselfAndMovesOn() {
        val a = Robolectric.buildActivity(CheckActivity::class.java, Intent()).setup().get()
        fun saved(i: Int) = CardStore(c).cards()[i].balanceFils
        a.onRead(result("0499999999", "AED 1.00")) // another tag: ignored
        assertEquals(8425L, saved(0))
        a.onRead(result("0400000001", "Card Balance AED 23.50"))
        a.onRead(result("0400000001", "Card Balance AED 99.00")) // a repeat read: ignored
        assertEquals(2350L, saved(0)); assertEquals(520L, saved(1))
        pass(1600)
        assertFalse(a.isFinishing)
        a.onRead(result("0400000002", "Card Balance AED 40.00"))
        a.findViewById<View>(R.id.skip).performClick() // skipping early must not skip two cards
        pass(1600)
        assertFalse(a.isFinishing)
        a.onRead(result("0400000003", "Something went wrong !!"))
        pass(5000)
        assertFalse(a.isFinishing); assertNull(saved(2)); assertEquals(4000L, saved(1))
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.enter).visibility)
        a.findViewById<View>(R.id.skip).performClick()
        assertTrue(a.isFinishing)
    }

    private fun check(id: String) =
        Robolectric.buildActivity(CheckActivity::class.java, Intent().putExtra(CheckActivity.CARD_ID, id)).setup()
    private fun latestDialog() = org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog
    private fun message(a: CheckActivity) = a.findViewById<android.widget.TextView>(R.id.message).text.toString()

    @Test fun balanceCanBeEnteredWithoutThePage() {
        val a = check("b").get()
        a.onLoadFailed(android.webkit.WebViewClient.ERROR_CONNECT)
        a.findViewById<View>(R.id.enter).performClick()
        a.onRead(result("0400000002", "AED 1.00")) // ignored while the form is open
        val d = latestDialog()
        fun input(v: View): android.widget.EditText? = v as? android.widget.EditText
            ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { input(g.getChildAt(it)) } }
        input(d.window!!.decorView)!!.setText("31.25")
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(3125L, CardStore(c).cards()[1].balanceFils)
        pass(1600)
        assertTrue(a.isFinishing)
    }

    @Test fun nothingHappensInTheBackground() {
        val ctl = check("b"); val a = ctl.get()
        ctl.pause()
        a.onRead(result("0400000002", "AED 40.00"))
        assertEquals(520L, CardStore(c).cards()[1].balanceFils)
        ctl.resume()
        a.onRead(result("0400000002", "AED 40.00"))
        ctl.pause(); pass(5000)
        assertFalse(a.isFinishing)
        ctl.resume(); pass(1600)
        assertTrue(a.isFinishing)
    }

    @Test fun removedCardIsNotReportedAsSaved() {
        val a = check("b").get()
        CardStore(c).remove("b")
        a.onRead(result("0400000002", "AED 40.00"))
        assertEquals(c.getString(R.string.check_gone, "Family card"), message(a))
    }

    @Test fun renamingKeepsANewerBalance() {
        val a = main()
        a.findViewById<ViewGroup>(R.id.cards).getChildAt(1).performClick()
        CardStore(c).update("b", "0400000002") { it.copy(balanceFils = 4000) } // a check while the form is open
        val d = latestDialog()
        d.findViewById<android.widget.EditText>(R.id.name).setText("Kids")
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals("Kids" to 4000L, CardStore(c).cards()[1].let { it.name to it.balanceFils })
    }

    @Test fun lateLoadErrorKeepsTheSavedMessage() {
        val a = check("b").get()
        a.onRead(result("0400000002", "AED 40.00"))
        val saved = message(a)
        a.onLoadFailed(android.webkit.WebViewClient.ERROR_CONNECT)
        assertEquals(saved, message(a))
        assertEquals(View.GONE, a.findViewById<View>(R.id.retry).visibility)
    }

    @Test fun changedCardsAreNotOfferedForSearch() {
        val a = Robolectric.buildActivity(CheckActivity::class.java, Intent()).setup().get()
        CardStore(c).remove("b")
        CardStore(c).put(CardStore(c).cards()[1].copy(tagId = "0499999999"))
        a.findViewById<View>(R.id.skip).performClick() // "b" is gone and "c" has a new tag ID
        assertTrue(a.isFinishing)
    }

    @Test fun returningToAnOldCheckStartsAFreshPage() {
        val ctl = check("b"); val a = ctl.get()
        val web = org.robolectric.Shadows.shadowOf(a.findViewById<android.webkit.WebView>(R.id.web))
        val first = web.lastLoadedUrl
        ctl.pause(); ctl.resume()
        a.findViewById<View>(R.id.web).visibility = View.VISIBLE
        ctl.pause(); ctl.resume() // nothing changed: the page stays
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.web).visibility)
        ctl.pause()
        CardStore(c).update("b", "0400000002") { it.copy(balanceFils = 4000, updatedAt = 1766490000000) }
        ctl.resume() // checked elsewhere: reloaded, so hidden again
        assertEquals(View.INVISIBLE, a.findViewById<View>(R.id.web).visibility)
        assertEquals(first, web.lastLoadedUrl)
    }
}
