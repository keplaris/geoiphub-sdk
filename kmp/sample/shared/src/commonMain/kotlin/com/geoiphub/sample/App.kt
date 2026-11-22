package com.geoiphub.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.geoiphub.traffic.kmp.Action
import com.geoiphub.traffic.kmp.Decision
import com.geoiphub.traffic.kmp.GeoIPHub
import com.geoiphub.traffic.kmp.GeoIPHubListener
import com.geoiphub.traffic.kmp.GeoIPHubOptions
import com.geoiphub.traffic.kmp.InlineOptions
import kotlinx.coroutines.launch

const val APP_KEY: String = "ak_test_xxxxxxxxxxxxxxxxxxxxxxxx"

fun startTraffic() {
    GeoIPHub.start(APP_KEY, GeoIPHubOptions(inline = InlineOptions(listOf("api.example.com"))))
}

@Composable
fun App() {
    var status by remember { mutableStateOf("Not checked") }
    var session by remember { mutableStateOf(GeoIPHub.decision.state.wire) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val sub = GeoIPHub.addListener(object : GeoIPHubListener {
            override fun onDecision(decision: Decision) {
                session = decision.state.wire
            }
        })
        onDispose { sub.remove() }
    }

    MaterialTheme {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Session: $session")
            listOf("test_allow", "test_challenge", "test_block", "login").forEach { action ->
                Button(onClick = {
                    scope.launch {
                        val r = GeoIPHub.check(action)
                        status = if (r.action == Action.BLOCK) "Blocked" else
                            "${r.action.wire} / ${r.verdict?.wire ?: "none"} / token ${if (r.token != null) "yes" else "no"}" +
                                (r.error?.let { " / ${it.code.wire}" } ?: "")
                    }
                }) { Text("Check $action") }
            }
            Text(status)
        }
    }
}
