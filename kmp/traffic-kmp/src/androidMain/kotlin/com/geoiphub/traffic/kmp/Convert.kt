package com.geoiphub.traffic.kmp

import com.geoiphub.traffic.BlockScreenText as NBlockScreenText
import com.geoiphub.traffic.CheckResult as NCheckResult
import com.geoiphub.traffic.Collection as NCollection
import com.geoiphub.traffic.Decision as NDecision
import com.geoiphub.traffic.GeoIPHubListener as NListener
import com.geoiphub.traffic.GeoIPHubOptions as NOptions
import com.geoiphub.traffic.InlineOptions as NInlineOptions
import com.geoiphub.traffic.LogLevel as NLogLevel
import com.geoiphub.traffic.Module as NModule
import com.geoiphub.traffic.Modules as NModules
import com.geoiphub.traffic.MotionOnCheck as NMotionOnCheck
import com.geoiphub.traffic.SdkError as NSdkError

internal object Convert {

    fun toNative(o: GeoIPHubOptions): NOptions = NOptions(
        collection = NCollection.valueOf(o.collection.name),
        consentRequired = o.consentRequired,
        childDirected = o.childDirected,
        monitorOnly = o.monitorOnly,
        blockScreen = o.blockScreen,
        blockScreenText = o.blockScreenText?.let { NBlockScreenText(it.title, it.message) },
        modules = NModules(
            scam = o.modules.scam,
            input = o.modules.input,
            motion = o.modules.motion,
            networkProbes = o.modules.networkProbes,
            attestation = o.modules.attestation,
            touchBehaviour = o.modules.touchBehaviour,
            accessibilitySummary = o.modules.accessibilitySummary,
            remoteAccessQuery = o.modules.remoteAccessQuery,
            hostLocation = o.modules.hostLocation,
        ),
        inline = o.inline?.let { NInlineOptions(it.hosts.toList()) },
        checkTimeoutMs = o.checkTimeoutMs,
        motionOnCheck = NMotionOnCheck.valueOf(o.motionOnCheck.name),
        logLevel = NLogLevel.valueOf(o.logLevel.name),
        playCloudProjectNumber = o.playCloudProjectNumber,
        endpoint = o.endpoint,
    )

    fun toNative(m: Module): NModule = NModule.valueOf(m.name)

    fun toCommon(e: NSdkError): SdkError = SdkError(ErrorCode.valueOf(e.code.name), e.message, e.retryable)

    fun toCommon(d: NDecision): Decision = Decision(
        state = DecisionState.valueOf(d.state.name),
        enforced = d.enforced,
        decided = d.decided?.let { Action.valueOf(it.name) },
        mode = Mode.valueOf(d.mode.name),
        verdict = d.verdict?.let { Verdict.valueOf(it.name) },
        failOpen = d.failOpen,
        error = d.error?.let { toCommon(it) },
    )

    fun toCommon(r: NCheckResult): CheckResult = CheckResult(
        action = Action.valueOf(r.action.name),
        decided = r.decided?.let { Action.valueOf(it.name) },
        verdict = r.verdict?.let { Verdict.valueOf(it.name) },
        mode = Mode.valueOf(r.mode.name),
        score = r.score,
        scamRisk = ScamRisk.valueOf(r.scamRisk.name),
        agent = r.agent,
        reasons = r.reasons.toList(),
        token = r.token,
        tokenExpiresAtMs = r.tokenExpiresAtMs,
        sessionId = r.sessionId,
        failOpen = r.failOpen,
        error = r.error?.let { toCommon(it) },
    )

    fun toNative(listener: GeoIPHubListener): NListener = object : NListener {
        override fun onSessionStarted(sessionId: String) = listener.onSessionStarted(sessionId)
        override fun onDecision(decision: NDecision) = listener.onDecision(toCommon(decision))
        override fun onBlocked(decision: NDecision) = listener.onBlocked(toCommon(decision))
        override fun onCheckCompleted(result: NCheckResult) = listener.onCheckCompleted(toCommon(result))
        override fun onError(error: NSdkError) = listener.onError(toCommon(error))
    }
}
