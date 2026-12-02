package com.gameball.gameball.model.request

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetContextTest {

    @Test
    fun `values are sent as strings, in order`() {
        val json = WidgetContext.builder()
            .add("brand", "app_x")
            .add("version", "3")
            .add("is_checkout", "true")
            .build()
            .toJson()

        assertEquals("""{"brand":"app_x","version":"3","is_checkout":"true"}""", json)
    }

    @Test
    fun `adding a key again replaces its value`() {
        val json = WidgetContext.builder().add("branch", "B1").add("branch", "B2").build().toJson()

        assertEquals("""{"branch":"B2"}""", json)
    }

    @Test
    fun `an empty context has no JSON`() {
        assertNull(WidgetContext.builder().build().toJson())
    }

    @Test
    fun `special characters are written like the widget writes them`() {
        val json = WidgetContext.builder()
            .add("branch", "Café Zamalek & Co")
            .add("path", "a/b")
            .add("note", "it's x=1 <y>")
            .add("city", "القاهرة")
            .build()
            .toJson()

        // The widget's JSON.stringify output for the same values
        assertEquals("""{"branch":"Café Zamalek & Co","path":"a/b","note":"it's x=1 <y>","city":"القاهرة"}""", json)
    }
}
