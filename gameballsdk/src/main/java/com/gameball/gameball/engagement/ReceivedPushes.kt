package com.gameball.gameball.engagement

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.annotations.SerializedName

/**
 * Received pushes on disk, in their own SharedPreferences file. The app is usually killed
 * between a push arriving and the next open, so memory isn't enough.
 */
internal class ReceivedPushes(context: Context) : ReceivedPushStore {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun load(): List<ReceivedPush> = try {
        val json = prefs.getString(KEY, null) ?: return emptyList()
        GSON.fromJson(json, Array<StoredPush?>::class.java).orEmpty().mapNotNull { it?.toReceivedPush() }
    } catch (e: JsonParseException) {
        Log.e("GameballApp", "could not read received pushes", e)
        emptyList()
    }

    override fun save(pushes: List<ReceivedPush>) {
        val editor = prefs.edit()
        if (pushes.isEmpty()) editor.remove(KEY) else editor.putString(KEY, GSON.toJson(pushes.map { StoredPush(it) }))
        // commit, not apply: a push often arrives in a process that's killed right after
        editor.commit()
    }

    // What's on disk. Gson can put null in any field, so the fields are nullable; fixed names survive minification
    private class StoredPush(
        @SerializedName("key") val key: String? = null,
        @SerializedName("clickToken") val clickToken: String? = null,
        @SerializedName("sentAt") val sentAt: Long = 0,
        @SerializedName("receivedAt") val receivedAt: Long = 0
    ) {
        constructor(push: ReceivedPush) : this(push.key, push.clickToken, push.sentAt, push.receivedAt)

        // No key means nothing usable; the org.json version saved a missing click token as ""
        fun toReceivedPush(): ReceivedPush? =
            key?.let { ReceivedPush(it, clickToken?.takeIf { token -> token.isNotEmpty() }, sentAt, receivedAt) }
    }

    private companion object {
        const val FILE = "gameball_received_pushes"
        const val KEY = "pushes"
        val GSON = Gson()
    }
}
