package com.geoiphub.traffic.kmp

internal object Wire {

    fun options(o: GeoIPHubOptions): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        map["collection"] = o.collection.wire
        map["consentRequired"] = o.consentRequired
        map["childDirected"] = o.childDirected
        map["monitorOnly"] = o.monitorOnly
        map["blockScreen"] = o.blockScreen
        o.blockScreenText?.let { map["blockScreenText"] = mapOf("title" to it.title, "message" to it.message) }
        map["modules"] = modules(o.modules)
        o.inline?.let { map["inline"] = mapOf("hosts" to it.hosts.toList()) }
        map["checkTimeoutMs"] = o.checkTimeoutMs
        map["motionOnCheck"] = o.motionOnCheck.wire
        map["logLevel"] = o.logLevel.wire
        o.playCloudProjectNumber?.let { map["playCloudProjectNumber"] = it }
        o.endpoint?.let { map["endpoint"] = it }
        return map
    }

    fun location(l: HostLocation?): Map<String, Any?>? {
        if (l == null) return null
        val map = LinkedHashMap<String, Any?>()
        map["latitude"] = l.latitude
        map["longitude"] = l.longitude
        l.accuracy?.let { map["accuracy"] = it }
        l.timestampMs?.let { map["timestampMs"] = it }
        map["mock"] = l.mock
        return map
    }

    fun modules(m: Modules): Map<String, Any?> = linkedMapOf(
        Module.SCAM.wire to m.scam,
        Module.INPUT.wire to m.input,
        Module.MOTION.wire to m.motion,
        Module.NETWORK_PROBES.wire to m.networkProbes,
        Module.ATTESTATION.wire to m.attestation,
        Module.TOUCH_BEHAVIOUR.wire to m.touchBehaviour,
        Module.ACCESSIBILITY_SUMMARY.wire to m.accessibilitySummary,
        Module.REMOTE_ACCESS_QUERY.wire to m.remoteAccessQuery,
        Module.HOST_LOCATION.wire to m.hostLocation,
    )

    fun error(value: Any?): SdkError? {
        val m = value as? Map<*, *> ?: return null
        return SdkError(
            code = enumOf(m["code"], ErrorCode.entries, ErrorCode.INTERNAL) { it.wire },
            message = m["message"] as? String ?: "",
            retryable = m["retryable"] as? Boolean ?: false,
        )
    }

    fun decision(value: Any?): Decision {
        val m = value as? Map<*, *> ?: return FailOpen.decision(malformed())
        return Decision(
            state = enumOf(m["state"], DecisionState.entries, DecisionState.ALLOW) { it.wire },
            enforced = m["enforced"] as? Boolean ?: false,
            decided = enumOrNull(m["decided"], Action.entries) { it.wire },
            mode = enumOf(m["mode"], Mode.entries, Mode.MONITOR) { it.wire },
            verdict = enumOrNull(m["verdict"], Verdict.entries) { it.wire },
            failOpen = m["failOpen"] as? Boolean ?: false,
            error = error(m["error"]),
        )
    }

    fun checkResult(value: Any?): CheckResult {
        val m = value as? Map<*, *> ?: return FailOpen.checkResult(malformed())
        return CheckResult(
            action = enumOf(m["action"], Action.entries, Action.ALLOW) { it.wire },
            decided = enumOrNull(m["decided"], Action.entries) { it.wire },
            verdict = enumOrNull(m["verdict"], Verdict.entries) { it.wire },
            mode = enumOf(m["mode"], Mode.entries, Mode.MONITOR) { it.wire },
            score = (m["score"] as? Number)?.toInt(),
            scamRisk = enumOf(m["scamRisk"], ScamRisk.entries, ScamRisk.NONE) { it.wire },
            agent = m["agent"] as? String ?: "none",
            reasons = (m["reasons"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            token = m["token"] as? String,
            tokenExpiresAtMs = (m["tokenExpiresAtMs"] as? Number)?.toLong(),
            sessionId = m["sessionId"] as? String,
            failOpen = m["failOpen"] as? Boolean ?: false,
            error = error(m["error"]),
        )
    }

    fun dispatch(event: String, payload: Any?, listener: GeoIPHubListener) {
        when (event) {
            "sessionStarted" -> ((payload as? Map<*, *>)?.get("sessionId") as? String)?.let { listener.onSessionStarted(it) }
            "decision" -> listener.onDecision(decision(payload))
            "blocked" -> listener.onBlocked(decision(payload))
            "checkCompleted" -> listener.onCheckCompleted(checkResult(payload))
            "error" -> error(payload)?.let { listener.onError(it) }
        }
    }

    private fun malformed(): SdkError = SdkError(ErrorCode.INTERNAL, "Malformed value from the native SDK.", false)

    private inline fun <E> enumOf(value: Any?, entries: List<E>, default: E, wire: (E) -> String): E =
        enumOrNull(value, entries, wire) ?: default

    private inline fun <E> enumOrNull(value: Any?, entries: List<E>, wire: (E) -> String): E? {
        val s = value as? String ?: return null
        return entries.firstOrNull { wire(it) == s }
    }
}
