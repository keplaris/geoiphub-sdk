package com.geoiphub.traffic.flutter

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.geoiphub.traffic.CheckCallback
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.GeoIPHub
import com.geoiphub.traffic.GeoIPHubInternal
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.LinkCallback
import com.geoiphub.traffic.SdkError
import com.geoiphub.traffic.Subscription
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

class GeoIPHubTrafficPlugin :
    FlutterPlugin,
    ActivityAware,
    MethodChannel.MethodCallHandler,
    EventChannel.StreamHandler {

    private val main = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var activity: Activity? = null
    private var methods: MethodChannel? = null
    private var events: EventChannel? = null
    private var sink: EventChannel.EventSink? = null
    private var subscription: Subscription? = null

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        context = binding.applicationContext
        methods = MethodChannel(binding.binaryMessenger, METHODS).also { it.setMethodCallHandler(this) }
        events = EventChannel(binding.binaryMessenger, EVENTS).also { it.setStreamHandler(this) }
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        methods?.setMethodCallHandler(null)
        events?.setStreamHandler(null)
        subscription?.remove()
        subscription = null
        sink = null
        methods = null
        events = null
        context = null
    }

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activity = binding.activity
    }

    override fun onDetachedFromActivityForConfigChanges() {
        activity = null
    }

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        activity = binding.activity
    }

    override fun onDetachedFromActivity() {
        activity = null
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        try {
            dispatch(call, result)
        } catch (t: Throwable) {
            result.error("internal", t.message ?: "Native call ${call.method} failed.", null)
        }
    }

    private fun dispatch(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "start" -> {
                val ctx = context ?: return result.error("not_started", "No application context.", null)
                GeoIPHubInternal.setWrapper(
                    call.argument<String>("wrapper") ?: WRAPPER,
                    call.argument<String>("wrapperVersion") ?: VERSION,
                )
                GeoIPHub.start(ctx, call.argument<String>("appKey") ?: "", Bridge.options(call.argument<Map<*, *>>("options")))
                result.success(null)
            }
            "stop" -> {
                GeoIPHub.stop()
                result.success(null)
            }
            "decision" -> result.success(Bridge.decision(GeoIPHub.decision))
            "sessionId" -> result.success(GeoIPHub.sessionId)
            "check" -> {
                val action = call.argument<String>("action") ?: ""
                val nonce = call.argument<String>("nonce")
                val timeoutMs = call.argument<Number>("timeoutMs")?.toLong() ?: 0L
                GeoIPHub.check(action, nonce, timeoutMs, CheckCallback { r ->
                    main.post { result.success(Bridge.checkResult(r)) }
                })
            }
            "identify" -> {
                GeoIPHub.identify(call.argument<String>("accountId"))
                result.success(null)
            }
            "setConsent" -> {
                GeoIPHub.setConsent(call.argument<Boolean>("granted") == true)
                result.success(null)
            }
            "setModuleEnabled" -> {
                val module = Bridge.module(call.argument<String>("module"))
                    ?: return result.error("invalid_argument", "Unknown module.", null)
                GeoIPHub.setModuleEnabled(module, call.argument<Boolean>("enabled") == true)
                result.success(null)
            }
            "setLocation" -> {
                GeoIPHub.setLocation(Bridge.location(call.argument<Map<*, *>>("location")))
                result.success(null)
            }
            "headers" -> result.success(
                HashMap(GeoIPHub.headers(call.argument<String>("url") ?: "", call.argument<String>("method") ?: "GET")),
            )
            "linkToken" -> GeoIPHub.linkToken(LinkCallback { token -> main.post { result.success(token) } })
            "showBlockScreen" -> {
                GeoIPHub.showBlockScreen(activity)
                result.success(null)
            }
            else -> result.notImplemented()
        }
    }

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        sink = events
        subscription?.remove()
        subscription = GeoIPHub.addListener(object : GeoIPHubListener {
            override fun onSessionStarted(sessionId: String) = emit("sessionStarted", mapOf("sessionId" to sessionId))
            override fun onDecision(decision: Decision) = emit("decision", Bridge.decision(decision))
            override fun onBlocked(decision: Decision) = emit("blocked", Bridge.decision(decision))
            override fun onCheckCompleted(result: CheckResult) = emit("checkCompleted", Bridge.checkResult(result))
            override fun onError(error: SdkError) = emit("error", Bridge.sdkError(error))
        })
    }

    override fun onCancel(arguments: Any?) {
        subscription?.remove()
        subscription = null
        sink = null
    }

    private fun emit(type: String, data: Map<String, Any?>) {
        main.post { sink?.success(hashMapOf("type" to type, "data" to data)) }
    }

    private companion object {
        const val METHODS = "com.geoiphub.traffic/methods"
        const val EVENTS = "com.geoiphub.traffic/events"
        const val WRAPPER = "flutter"
        const val VERSION = "0.9.0"
    }
}
