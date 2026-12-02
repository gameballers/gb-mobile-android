package com.gameball.gameball.views

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.gameball.gameball.GameballApp
import com.gameball.gameball.R
import com.gameball.gameball.local.SharedPreferencesUtils
import com.gameball.gameball.model.request.GameballConfig
import com.gameball.gameball.model.request.ShowProfileRequest
import com.gameball.gameball.model.request.WidgetContext
import com.google.gson.Gson
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class GameballWidgetActivityTest {

    private lateinit var server: MockWebServer
    private lateinit var app: GameballApp
    private var widget: ActivityController<GameballWidgetActivity>? = null

    @Before
    fun setUp() {
        // init and showProfile call the backend (bot settings, logs); answer here, not the real API
        server = MockWebServer().also { it.start() }
        repeat(3) { server.enqueue(MockResponse().setResponseCode(200).setBody("{}")) }

        val context = ApplicationProvider.getApplicationContext<Application>()
        SharedPreferencesUtils.init(context, Gson())
        SharedPreferencesUtils.getInstance().clearData()

        app = GameballApp.getInstance(context)
        app.init(
            GameballConfig.builder()
                .apiKey("test-key")
                .lang("en")
                .apiPrefix(server.url("/").toString())
                .build()
        )
    }

    @After
    fun tearDown() {
        // Finished then destroyed, so the static open flag in-app messaging reads is reset
        widget?.get()?.finish()
        widget?.pause()?.stop()?.destroy()
        server.shutdown()
    }

    @Test
    fun `the widget context on the request reaches the profile url`() {
        val url = openProfile(WidgetContext.builder().add("branch", "B2").build())

        assertEquals("""{"branch":"B2"}""", url.getQueryParameter("context"))
    }

    @Test
    fun `no widget context leaves the parameter out`() {
        assertNull(openProfile(null).getQueryParameter("context"))
    }

    @Test
    fun `special characters are percent-encoded and survive`() {
        val url = openProfile(
            WidgetContext.builder().add("branch", "Café Zamalek & Co").add("city", "القاهرة").build()
        )
        val json = """{"branch":"Café Zamalek & Co","city":"القاهرة"}"""

        assertEquals(json, url.getQueryParameter("context"))
        // Pinned to Uri.encode, so a space is %20 and never +
        assertTrue(url.encodedQuery!!.contains("context=" + Uri.encode(json)))
    }

    @Test
    fun `the context is used once, so a later profile does not inherit it`() {
        openProfile(WidgetContext.builder().add("branch", "B2").build())

        assertNull(SharedPreferencesUtils.getInstance().getWidgetContextPreference())
    }

    // Through showProfile, so the request, the stored value and the activity are all covered
    private fun openProfile(widgetContext: WidgetContext?): Uri {
        val host = Robolectric.buildActivity(Activity::class.java).setup().get()
        app.showProfile(host, ShowProfileRequest.builder().customerId("alice").widgetContext(widgetContext).build())

        val controller = Robolectric.buildActivity(GameballWidgetActivity::class.java, shadowOf(host).nextStartedActivity).setup()
        widget = controller
        val webView = controller.get().findViewById<WebView>(R.id.gb_profile_webview)
        return Uri.parse(shadowOf(webView).lastLoadedUrl)
    }
}
