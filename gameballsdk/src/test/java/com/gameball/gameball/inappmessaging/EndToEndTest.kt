package com.gameball.gameball.inappmessaging

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.gameball.gameball.GameballApp
import com.gameball.gameball.inappmessaging.artwork.ArtworkPrefetcher
import com.gameball.gameball.inappmessaging.data.IamEvent
import com.gameball.gameball.inappmessaging.data.IamEventType
import com.gameball.gameball.inappmessaging.data.MessageAnalytics
import com.gameball.gameball.inappmessaging.data.MessageParser
import com.gameball.gameball.inappmessaging.data.MessageSource
import com.gameball.gameball.inappmessaging.data.SyncOutcome
import com.gameball.gameball.inappmessaging.data.VariableSource
import com.gameball.gameball.inappmessaging.model.DisplayDecision
import com.gameball.gameball.inappmessaging.model.InAppMessage
import com.gameball.gameball.inappmessaging.runtime.IamLog
import com.gameball.gameball.local.SharedPreferencesUtils
import com.gameball.gameball.model.request.Event
import com.gameball.gameball.model.request.GameballConfig
import com.gameball.gameball.model.request.WidgetContext
import com.gameball.gameball.network.Callback
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog

/**
 * Drives the whole module through the public API only, against a stubbed source.
 *
 * This is the test that catches wiring mistakes every unit test passes. In Flutter, metadata
 * filters were fully unit-tested and completely unreachable because the event hook passed only
 * the event name and never its metadata - which is exactly what the filter case below covers.
 */
@RunWith(RobolectricTestRunner::class)
class EndToEndTest {

    private class StubSource(var raw: String) : MessageSource {
        var fetches = 0
        override suspend fun fetch(customerId: String): SyncOutcome {
            fetches++
            return SyncOutcome.Success(raw, MessageParser.parse(raw))
        }
    }

    private class RecordingAnalytics : MessageAnalytics {
        val events = mutableListOf<IamEvent>()
        override fun start() = Unit
        override fun record(event: IamEvent) { events.add(event) }
        override suspend fun flush() = Unit
        override fun dispose() = Unit
        fun types() = events.map { it.type }
    }

    private class ReadyArtwork : ArtworkPrefetcher {
        override suspend fun warm(urls: Set<String>) = Unit
        override fun isReady(url: String?) = true
        override fun retryFailedIfDue(nowMillis: Long) = Unit
        override fun reset() = Unit
    }

    private class FixedVariables(private val values: Map<String, String>) : VariableSource {
        override suspend fun values(customerId: String, needed: Set<String>) = values
        override fun invalidate() = Unit
        override fun clear() = Unit
    }

    private lateinit var app: GameballApp
    private lateinit var activity: Activity
    private lateinit var controller: org.robolectric.android.controller.ActivityController<Activity>
    private lateinit var analytics: RecordingAnalytics
    private lateinit var messaging: GameballInAppMessaging

    private val noop = object : Callback<Boolean> {
        override fun onSuccess(t: Boolean?) = Unit
        override fun onError(e: Throwable?) = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        SharedPreferencesUtils.init(context, Gson())
        SharedPreferencesUtils.getInstance().clearData()
        controller = Robolectric.buildActivity(Activity::class.java)
        activity = controller.get()
        analytics = RecordingAnalytics()

        app = GameballApp.getInstance(context)
        app.init(GameballConfig.builder().apiKey("k").lang("en").build())
        messaging = GameballInAppMessaging(context)
        // Noon on 2026-08-27 on this machine's own clock. Pinned because the live payload
        // carries an enabled 22:00-08:00 quiet-hours window, read on the device's clock, and a
        // wall-clock test would suppress every message for ten hours of every day.
        val localNoon = java.util.Calendar.getInstance().apply {
            clear()
            set(2026, java.util.Calendar.AUGUST, 27, 12, 0, 0)
        }.timeInMillis
        messaging.clockOverride = com.gameball.gameball.inappmessaging.runtime.Clock { localNoon }
    }

    private fun start(
        raw: String,
        values: Map<String, String> = emptyMap(),
        options: InAppMessagingOptions = InAppMessagingOptions.builder().build(),
        widgetUrlBuilder: ((openDetail: String, customerId: String, widgetContext: WidgetContext?) -> String)? = null
    ): StubSource {
        val source = StubSource(raw)
        messaging.sourceOverride = source
        messaging.analyticsOverride = analytics
        messaging.artworkOverride = ReadyArtwork()
        messaging.variablesOverride = FixedVariables(values)
        messaging.start(
            "alice", options, apiPrefix = null, sdkVersion = "3.3.0",
            widgetUrlBuilder = widgetUrlBuilder
        )
        return source
    }

    private fun contentRoot(): ViewGroup = activity.findViewById(android.R.id.content)

    private fun paint() {
        val root = contentRoot()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 1080, 1920)
        root.viewTreeObserver.dispatchOnPreDraw()
    }

    private fun sessionStartPayload(header: String = "Hello", body: String = "Body") = """
        { "cooldownSeconds": 0, "messages": [ {
            "campaignId": 2057, "messageType": 2, "priority": 4,
            "trigger": { "type": "session_start" },
            "content": { "action": { "type": "dismiss" } },
            "locale": { "header": "$header", "message": "$body" } } ] }
    """.trimIndent()

    @Test
    fun `a session-start campaign renders and reports an impression when it paints`() {
        start(sessionStartPayload())
        activityResumed()
        paint()

        assertTrue("a message should be on screen", contentRoot().childCount > 0)
        assertEquals(listOf(IamEventType.IMPRESSION), analytics.types())
        assertEquals(2057, analytics.events.first().campaignId)
    }

    @Test
    fun `a tap reports a click and removes the message`() {
        start(sessionStartPayload())
        activityResumed()
        paint()
        val before = contentRoot().childCount

        val card = contentRoot().getChildAt(before - 1)
            .findViewById<View>(com.gameball.gameball.R.id.gb_iam_modal_card)
        assertNotNull("the modal card should be on screen", card)
        card.performClick()

        assertTrue(
            "tapping the card reports a click; the scrim would have dismissed instead",
            analytics.types().contains(IamEventType.CLICK)
        )
        assertEquals("the message is dismissed before the action runs",
            before - 1, contentRoot().childCount)
    }

    /**
     * Tracker C5 on Android, end to end: rotating recreated the Activity, the message went with it,
     * and the SDK went on believing it was on screen, so nothing could open again until a restart.
     * The tracker, the presenter and the module are wired together here exactly as they ship.
     */
    @Test
    fun `a message comes back on the new screen after a rotation, counted once`() {
        start(sessionStartPayload())
        activityResumed()
        paint()
        assertEquals(listOf(IamEventType.IMPRESSION), analytics.types())

        controller.recreate()
        activity = controller.get()
        paint()

        assertTrue("the message is on the new screen", drawnCount() > 0)
        assertEquals("one view, one impression", listOf(IamEventType.IMPRESSION), analytics.types())
    }

    /**
     * The defect-7 catcher, end to end: a filtered campaign is only reachable if sendEvent
     * passes the metadata map and not just the event name.
     */
    @Test
    fun `an event with metadata selects a filtered campaign`() {
        val filtered = """
            { "cooldownSeconds": 0, "messages": [ {
                "campaignId": 3001, "messageType": 2,
                "trigger": { "type": "event", "name": "purchase",
                    "metadataLogicalOperator": "And",
                    "metadataFilters": [
                        { "name": "price", "operator": "greaterThan", "value": 100 } ] },
                "content": {}, "locale": { "header": "Big spender" } } ] }
        """.trimIndent()
        start(filtered)
        activityResumed()

        messaging.onEvent("purchase", mapOf("price" to 50))
        assertEquals("below the threshold, nothing shows", 0, drawnCount())

        messaging.onEvent("purchase", mapOf("price" to 150))
        paint()
        assertTrue("above it, the campaign shows", drawnCount() > 0)
        assertEquals(3001, analytics.events.first().campaignId)
    }

    @Test
    fun `a personalised campaign renders substituted copy and never a raw brace`() {
        start(
            sessionStartPayload(header = "Hi {player_name}", body = "You have {unknown} left"),
            values = mapOf("player_name" to "Ahmed")
        )
        activityResumed()
        paint()

        val text = allText(contentRoot())
        assertTrue("expected the substituted name in: $text", text.contains("Hi Ahmed"))
        assertFalse("a raw brace must never reach the screen: $text", text.contains("{"))
    }

    @Test
    fun `an isTest campaign displays and reports nothing`() {
        val isTest = """
            { "cooldownSeconds": 0, "messages": [ { "campaignId": 9, "messageType": 2,
                "isTest": true, "trigger": { "type": "session_start" },
                "content": {}, "locale": { "header": "QA only" } } ] }
        """.trimIndent()
        start(isTest)
        activityResumed()
        paint()

        assertTrue(drawnCount() > 0)
        assertTrue("test telemetry must never reach statistics", analytics.events.isEmpty())
    }

    @Test
    fun `a host hook can discard a message, and still observes it`() {
        val seen = mutableListOf<InAppMessage>()
        start(
            sessionStartPayload(),
            options = InAppMessagingOptions.builder()
                .beforeDisplay { DisplayDecision.DISCARD }
                .observer { seen.add(it) }
                .build()
        )
        activityResumed()

        assertEquals("the observer sees every selection", 1, seen.size)
        assertEquals(2057, seen.first().campaignId)
        assertEquals("but nothing is drawn", 0, drawnCount())
    }

    @Test
    fun `the live payload drives the module end to end`() {
        val live = javaClass.classLoader!!.getResourceAsStream("live_sync_payload.json")!!
            .bufferedReader().use { it.readText() }
        start(live)
        activityResumed()
        paint()

        // The live account has session-start campaigns, so something must render.
        assertTrue("the live payload should produce a message", drawnCount() > 0)
    }

    @Test
    fun `stop dismisses what is showing`() {
        start(sessionStartPayload())
        activityResumed()
        paint()
        assertTrue(drawnCount() > 0)

        messaging.stop()
        assertEquals(0, drawnCount())
        assertFalse(messaging.isStarted)
    }

    // --- the game's url ---

    private val gamePayload = """
        { "cooldownSeconds": 0, "messages": [ {
            "campaignType": 2, "campaignId": 0, "messageType": 2, "priority": 0,
            "trigger": { "type": "session_start", "repeatable": true },
            "content": null, "locale": null,
            "gameCampaignId": 9645, "gameCampaignType": "wheel" } ] }
    """.trimIndent()

    /**
     * The stored customer is whoever initializeCustomer saw last, which need not be the one the
     * host started messaging for — and a game opened for the wrong customer plays for them.
     */
    @Test
    fun `a game opens for the customer messaging runs for`() {
        val opened = mutableListOf<Pair<String, String>>()
        SharedPreferencesUtils.getInstance().putCustomerId("someone-stored-earlier")
        start(gamePayload, widgetUrlBuilder = { openDetail, customerId, _ ->
            opened.add(openDetail to customerId)
            "https://m.gameball.app/?openDetail=$openDetail"
        })
        activityResumed()
        assertEquals(listOf("details_wheel_9645" to "alice"), opened)

        // A customer change keeps the host's options and moves the game with the customer.
        messaging.onCustomerChanged("carol", apiPrefix = null, sdkVersion = "3.3.0")
        assertEquals("details_wheel_9645" to "carol", opened.last())
    }

    @Test
    fun `the game url names the customer it is given and is logged without credentials`() {
        app.init(GameballConfig.builder().apiKey("key-1").lang("en").sessionToken("token-1").build())
        SharedPreferencesUtils.getInstance().putCustomerId("someone-stored-earlier")
        IamLog.enabled = true
        try {
            val url = app.buildInAppWidgetUrl("details_wheel_9645", "alice")

            assertTrue(url, url.contains("customerId=alice"))
            assertFalse(url, url.contains("someone-stored-earlier"))
            assertTrue("the widget itself still needs the key: $url", url.contains("apiKey=key-1"))

            val logged = ShadowLog.getLogsForTag("GameballIAM").joinToString("\n") { it.msg }
            assertTrue(logged, logged.contains("details_wheel_9645"))
            assertFalse(logged, logged.contains("key-1"))
            assertFalse(logged, logged.contains("token-1"))
        } finally {
            IamLog.enabled = false
        }
    }

    @Test
    fun `a game opens with the widget context from the messaging options`() {
        val contexts = mutableListOf<String?>()
        start(
            gamePayload,
            options = InAppMessagingOptions.builder()
                .widgetContext(WidgetContext.builder().add("branch", "B2").build())
                .build(),
            widgetUrlBuilder = { openDetail, _, widgetContext ->
                contexts.add(widgetContext?.toJson())
                "https://m.gameball.app/?openDetail=$openDetail"
            }
        )
        activityResumed()

        assertEquals(listOf("""{"branch":"B2"}"""), contexts)
    }

    @Test
    fun `a new widget context syncs again, reaches the next game and survives a customer change`() {
        val gameOnSpin = """
            { "cooldownSeconds": 0, "messages": [ {
                "campaignType": 2, "campaignId": 0, "messageType": 2, "priority": 0,
                "trigger": { "type": "event", "name": "spin", "repeatable": true },
                "content": null, "locale": null,
                "gameCampaignId": 9645, "gameCampaignType": "wheel" } ] }
        """.trimIndent()
        val contexts = mutableListOf<String?>()
        val source = start(
            gameOnSpin,
            options = InAppMessagingOptions.builder()
                .widgetContext(WidgetContext.builder().add("branch", "B1").build())
                .build(),
            widgetUrlBuilder = { openDetail, _, widgetContext ->
                contexts.add(widgetContext?.toJson())
                "https://m.gameball.app/?openDetail=$openDetail"
            }
        )
        activityResumed()

        messaging.setWidgetContext(WidgetContext.builder().add("branch", "B2").build())
        assertEquals(2, source.fetches)
        messaging.onEvent("spin", emptyMap())
        assertEquals(listOf("""{"branch":"B2"}"""), contexts)

        messaging.onCustomerChanged("carol", apiPrefix = null, sdkVersion = "3.3.0")
        messaging.onEvent("spin", emptyMap())
        assertEquals("""{"branch":"B2"}""", contexts.last())
    }

    @Test
    fun `the same widget context again does not sync`() {
        val source = start(
            sessionStartPayload(),
            options = InAppMessagingOptions.builder()
                .widgetContext(WidgetContext.builder().add("branch", "B1").build())
                .build()
        )
        messaging.setWidgetContext(WidgetContext.builder().add("branch", "B1").build())
        assertEquals(1, source.fetches)
    }

    @Test
    fun `starting again for the same customer syncs again only when the widget context changed`() {
        fun options(branch: String) = InAppMessagingOptions.builder()
            .widgetContext(WidgetContext.builder().add("branch", branch).build())
            .build()
        val source = start(sessionStartPayload(), options = options("B1"))

        messaging.start("alice", options("B2"), apiPrefix = null, sdkVersion = "3.3.0")
        assertEquals(2, source.fetches)

        messaging.start("alice", options("B2"), apiPrefix = null, sdkVersion = "3.3.0")
        assertEquals(2, source.fetches)
    }

    @Test
    fun `the game url carries the widget context it is given`() {
        fun context(widgetContext: WidgetContext?) =
            Uri.parse(app.buildInAppWidgetUrl("details_wheel_9645", "alice", widgetContext)).getQueryParameter("context")

        assertEquals("""{"branch":"B2"}""", context(WidgetContext.builder().add("branch", "B2").build()))
        assertNull(context(null))
    }

    // --- helpers ---

    /**
     * The module registers its Activity tracker during start, so the Activity has to be
     * brought to the foreground afterwards for the tracker to see it - which is also the real
     * ordering in a host app that opts in from Application.onCreate.
     */
    private fun activityResumed() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        activity = controller.get()
    }

    private fun drawnCount(): Int = contentRoot().childCount

    private fun allText(view: View): String = when (view) {
        is android.widget.TextView -> view.text?.toString().orEmpty()
        is ViewGroup -> (0 until view.childCount).joinToString(" ") { allText(view.getChildAt(it)) }
        else -> ""
    }
}
