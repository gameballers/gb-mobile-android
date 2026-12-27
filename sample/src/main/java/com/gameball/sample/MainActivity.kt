package com.gameball.sample

import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.gameball.gameball.GameballApp
import com.gameball.gameball.inappmessaging.InAppMessagingOptions
import com.gameball.gameball.model.request.GameballConfig
import com.gameball.gameball.model.request.InitializeCustomerRequest
import com.gameball.gameball.model.request.ShowProfileRequest
import com.gameball.gameball.model.request.WidgetContext
import com.gameball.gameball.model.response.InitializeCustomerResponse
import com.gameball.gameball.network.Callback
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tries the 4.2.0 widget context: showProfile, startInAppMessaging and setInAppMessagingWidgetContext. */
class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("sample", MODE_PRIVATE) }
    private val gameball by lazy { GameballApp.getInstance(this) }

    private lateinit var apiKey: EditText
    private lateinit var apiPrefix: EditText
    private lateinit var widgetUrlPrefix: EditText
    private lateinit var customerId: EditText
    private lateinit var pairs: LinearLayout
    private lateinit var preview: TextView
    private lateinit var log: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GameballApp.inAppMessagingLogging = true

        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(heading("Setup"))
        apiKey = field(root, "API key", "apiKey")
        apiPrefix = field(root, "API prefix (blank = production)", "apiPrefix")
        widgetUrlPrefix = field(root, "Widget URL prefix (blank = production)", "widgetUrlPrefix")
        customerId = field(root, "Customer ID", "customerId", "widget-context-test")
        root.addView(button("Init and initialize customer") { initialize() })

        root.addView(heading("Widget context"))
        pairs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(pairs)
        val saved = prefs.getString("pairs", null)
        if (saved == null) addPair("branch", "cairo") else restorePairs(saved)
        root.addView(button("Add a pair") { addPair("", "") })
        preview = TextView(this).apply { setTextIsSelectable(true); setPadding(0, dp(8), 0, dp(8)) }
        root.addView(preview)

        root.addView(heading("Calls"))
        root.addView(button("showProfile with this context") { showProfile() })
        root.addView(button("startInAppMessaging with this context") { startMessaging() })
        root.addView(button("setInAppMessagingWidgetContext(this context)") { setContext(widgetContext()) })
        root.addView(button("setInAppMessagingWidgetContext(null)") { setContext(null) })
        root.addView(button("stopInAppMessaging") {
            gameball.stopInAppMessaging()
            log("stopInAppMessaging")
        })

        root.addView(heading("Log"))
        log = TextView(this).apply { setTextIsSelectable(true) }
        root.addView(log)

        setContentView(ScrollView(this).apply { addView(root) })
        updatePreview()
    }

    private fun initialize() {
        val key = apiKey.text.toString().trim()
        val id = customerId.text.toString().trim()
        if (key.isEmpty() || id.isEmpty()) {
            log("Enter an API key and a customer ID first")
            return
        }
        try {
            gameball.init(
                GameballConfig.builder()
                    .apiKey(key)
                    .lang("en")
                    .apiPrefix(apiPrefix.text.toString().trim().ifEmpty { null })
                    .widgetUrlPrefix(widgetUrlPrefix.text.toString().trim().ifEmpty { null })
                    .build()
            )
            log("init done")
            gameball.initializeCustomer(
                InitializeCustomerRequest.builder().customerId(id).build(),
                object : Callback<InitializeCustomerResponse> {
                    override fun onSuccess(t: InitializeCustomerResponse) = runOnUiThread { log("initializeCustomer($id) succeeded") }
                    override fun onError(e: Throwable) = runOnUiThread { log("initializeCustomer($id) failed: ${e.message}") }
                }
            )
        } catch (t: Throwable) {
            log("init failed: ${t.message}")
        }
    }

    private fun showProfile() {
        val context = widgetContext()
        gameball.showProfile(
            this,
            ShowProfileRequest.builder()
                .customerId(customerId.text.toString().trim())
                .showCloseButton(true)
                .widgetContext(context)
                .build()
        )
        log("showProfile with ${describe(context)}")
    }

    private fun startMessaging() {
        val context = widgetContext()
        gameball.startInAppMessaging(
            customerId.text.toString().trim(),
            InAppMessagingOptions.builder().widgetContext(context).build()
        )
        log("startInAppMessaging with ${describe(context)}; started=${gameball.isInAppMessagingStarted()}")
    }

    private fun setContext(context: WidgetContext?) {
        gameball.setInAppMessagingWidgetContext(context)
        log("setInAppMessagingWidgetContext(${describe(context)})")
    }

    /** The pairs on screen as a WidgetContext; null when every row is blank. */
    private fun widgetContext(): WidgetContext? {
        val entries = readPairs()
        if (entries.isEmpty()) return null
        val builder = WidgetContext.builder()
        entries.forEach { (k, v) -> builder.add(k, v) }
        return builder.build()
    }

    private fun readPairs(): List<Pair<String, String>> = (0 until pairs.childCount).mapNotNull { i ->
        val row = pairs.getChildAt(i) as LinearLayout
        val k = (row.getChildAt(0) as EditText).text.toString().trim()
        val v = (row.getChildAt(1) as EditText).text.toString().trim()
        if (k.isEmpty()) null else k to v
    }

    private fun describe(context: WidgetContext?): String =
        if (context == null) "no context" else JSONObject(readPairs().toMap()).toString()

    private fun addPair(key: String, value: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val k = EditText(this).apply { hint = "key"; setText(key); setSingleLine() }
        val v = EditText(this).apply { hint = "value"; setText(value); setSingleLine() }
        val remove = Button(this).apply {
            text = "Remove"
            setOnClickListener { pairs.removeView(row); updatePreview() }
        }
        row.addView(k, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(remove, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        listOf(k, v).forEach { it.addTextChangedListener(watcher { updatePreview() }) }
        pairs.addView(row)
        updatePreview()
    }

    private fun restorePairs(json: String) {
        val o = JSONObject(json)
        o.keys().forEach { addPair(it, o.getString(it)) }
        if (o.length() == 0) addPair("", "")
    }

    private fun updatePreview() {
        if (!::preview.isInitialized) return
        val json = JSONObject(readPairs().toMap()).toString()
        prefs.edit().putString("pairs", json).apply()
        preview.text = if (readPairs().isEmpty()) "Sends no context" else "Sends $json"
    }

    private fun log(line: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        log.text = "$time  $line\n${log.text}"
    }

    private fun field(parent: LinearLayout, hint: String, pref: String, default: String = ""): EditText {
        val e = EditText(this).apply {
            this.hint = hint
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(prefs.getString(pref, default))
            addTextChangedListener(watcher { prefs.edit().putString(pref, text.toString()).apply() })
        }
        parent.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return e
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 18f
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun watcher(onChange: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onChange()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
