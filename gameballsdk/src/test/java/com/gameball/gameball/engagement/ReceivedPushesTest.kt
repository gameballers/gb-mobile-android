package com.gameball.gameball.engagement

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReceivedPushesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("gameball_received_pushes", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `saved pushes load back unchanged`() {
        val pushes = listOf(ReceivedPush("p1", "token", 5, 10), ReceivedPush("p2", null, 0, 20))

        ReceivedPushes(context).save(pushes)

        assertEquals(pushes, ReceivedPushes(context).load())
    }

    @Test
    fun `pushes saved by the org-json version still load`() {
        prefs.edit().putString("pushes", """[{"key":"p1","clickToken":"","sentAt":5,"receivedAt":10}]""").commit()

        assertEquals(listOf(ReceivedPush("p1", null, 5, 10)), ReceivedPushes(context).load())
    }

    @Test
    fun `unreadable data loads as nothing`() {
        prefs.edit().putString("pushes", "not json").commit()

        assertEquals(emptyList<ReceivedPush>(), ReceivedPushes(context).load())
    }

    @Test
    fun `a null entry is skipped`() {
        prefs.edit().putString("pushes", "[null]").commit()

        assertEquals(emptyList<ReceivedPush>(), ReceivedPushes(context).load())
    }

    @Test
    fun `an entry without a key is skipped`() {
        prefs.edit().putString("pushes", """[{"key":null,"clickToken":""}]""").commit()

        assertEquals(emptyList<ReceivedPush>(), ReceivedPushes(context).load())
    }

    @Test
    fun `a bad entry does not drop the good ones`() {
        prefs.edit().putString("pushes", """[null,{"key":"p1","clickToken":"t1","sentAt":5,"receivedAt":10}]""").commit()

        assertEquals(listOf(ReceivedPush("p1", "t1", 5, 10)), ReceivedPushes(context).load())
    }
}
