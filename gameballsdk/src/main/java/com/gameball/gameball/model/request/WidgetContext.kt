package com.gameball.gameball.model.request

import com.google.gson.GsonBuilder

/** Where the widget runs (e.g. brand, branch); the widget shows only the games and redemption options targeted at it. */
class WidgetContext private constructor(
    private val values: Map<String, String>
) {
    class Builder {
        private val values = mutableMapOf<String, String>()

        fun add(key: String, value: String) = apply { values[key] = value }

        fun build(): WidgetContext = WidgetContext(values.toMap())
    }

    /** The context as JSON; null when empty, so nothing is sent. */
    internal fun toJson(): String? = if (values.isEmpty()) null else GSON.toJson(values)

    companion object {
        // Plain JSON like the widget's JSON.stringify; default Gson would write & as &
        private val GSON = GsonBuilder().disableHtmlEscaping().create()

        @JvmStatic
        fun builder() = Builder()
    }
}
