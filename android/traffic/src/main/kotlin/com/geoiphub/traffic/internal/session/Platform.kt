package com.geoiphub.traffic.internal.session

import com.geoiphub.traffic.internal.config.RemoteConfig
import java.util.concurrent.Executor

internal data class AppInfo(
    val id: String,
    val ver: String,
    val build: String?,
    val cert: String?,
    val installer: String?,
    val debuggable: Boolean,
)

internal data class FactsRequest(
    val mods: Map<String, Boolean>,
    val child: Boolean,
    val firstInSession: Boolean,
)

internal data class LocationFix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float?,
    val ageS: Long?,
    val mock: Boolean?,
)

internal class NetProbeResult(
    val udp: List<Map<String, Any?>>,
    val dns: Map<String, Any?>?,
    val v4: Boolean?,
    val v6: Boolean?,
)

internal interface ProofKey {
    val jkt: String
    val publicJwk: Map<String, Any?>
    fun sign(input: ByteArray): ByteArray?
}

internal interface Platform {
    val background: Executor
    fun nowMs(): Long
    fun elapsedMs(): Long
    fun isOnline(): Boolean
    fun appInfo(): AppInfo
    fun integrityVersion(): String?
    fun buildFacts(req: FactsRequest): MutableMap<String, Any?>
    fun runIntegrity(set: String, params: Map<String, Any?>): Map<String, Any?>?
    fun sampleMotion(windowMs: Long, done: (Map<String, Any?>?) -> Unit)
    fun prepareAttestation()
    fun attest(binding: ByteArray, budgetMs: Long, done: (Map<String, Any?>) -> Unit)
    fun netProbes(sid: String, serverNonce: ByteArray, cfg: RemoteConfig, done: (NetProbeResult) -> Unit)
    fun proofKey(): ProofKey?
    fun fieldsSnapshot(): Map<String, Any?>?
    fun setCollecting(active: Boolean, mods: Map<String, Boolean>)
    fun showBlockScreen(title: String?, message: String?, reference: String?)
    fun hideBlockScreen()
}
