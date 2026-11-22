package com.geoiphub.sample

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.GeoIPHub
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.SdkError
import com.geoiphub.traffic.Subscription
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class MainActivity : Activity() {

    private lateinit var log: TextView
    private var sub: Subscription? = null
    private val client by lazy { OkHttpClient.Builder().addInterceptor(GeoIPHub.interceptor()).build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        val amount = EditText(this).apply { hint = "Amount (marked sensitive)" }
        root.addView(amount)
        GeoIPHub.markSensitive(amount)
        root.addView(button("check(login)") { check("login") })
        root.addView(button("check(test_block)") { check("test_block") })
        root.addView(button("Inline headers for api.example.com") { inline() })
        root.addView(button("Link token") { GeoIPHub.linkToken { t -> append("link token: " + (t?.take(16) ?: "null")) } })
        root.addView(button("Protect this screen") {
            GeoIPHub.protect(this)
            append("protect(): overlays hidden on API 31+")
        })
        root.addView(button("Show block screen") { GeoIPHub.showBlockScreen(this) })
        log = TextView(this).apply { textSize = 12f }
        root.addView(log)
        setContentView(ScrollView(this).apply { addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        sub = GeoIPHub.addListener(object : GeoIPHubListener {
            override fun onSessionStarted(sessionId: String) = append("session " + sessionId.take(8))
            override fun onDecision(decision: Decision) = append("decision ${decision.state} mode=${decision.mode} failOpen=${decision.failOpen} ${decision.error?.code ?: ""}")
            override fun onError(error: SdkError) = append("error ${error.code}: ${error.message}")
        })
    }

    override fun onDestroy() {
        sub?.remove()
        super.onDestroy()
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    private fun check(action: String) {
        GeoIPHub.check(action, "sample-nonce-1") { r: CheckResult ->
            append("check $action -> ${r.action} verdict=${r.verdict} score=${r.score} scam=${r.scamRisk} token=${r.token?.take(24) ?: "none"} ${r.error?.code ?: ""}")
        }
    }

    private fun inline() {
        val h = GeoIPHub.headers("https://api.example.com/v1/orders", "POST")
        append("headers: " + if (h.isEmpty()) "none yet" else h.keys.joinToString())
        client.newCall(Request.Builder().url("https://api.example.com/v1/ping").build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = runOnUiThread { append("inline call failed: " + e.javaClass.simpleName) }
            override fun onResponse(call: Call, response: Response) {
                val sent = response.request.header("GeoIPHub-Token") != null
                response.close()
                runOnUiThread { append("inline call ${response.code}, token header sent=$sent") }
            }
        })
    }

    private fun append(s: String) = runOnUiThread { log.append(s + "\n") }
}
