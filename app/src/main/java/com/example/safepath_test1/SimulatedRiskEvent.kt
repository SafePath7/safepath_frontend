package com.example.safepath_test1

import com.google.gson.JsonParser

/** Parses an AI-shaped response for the debug simulation. No server request is made. */
internal data class SimulatedRiskEvent(
    val sessionId: String,
    val eventId: Long,
    val riskType: String,
    val riskScore: Double,
) {
    companion object {
        fun fromJson(json: String, activeSessionId: String): SimulatedRiskEvent? = runCatching {
            val body = JsonParser.parseString(json).asJsonObject
            val session = body.get("session_id").asString
            val eventId = body.get("event_id").asLong
            val type = body.get("risk_type").asString
            val score = body.get("risk_score").asDouble
            val status = body.get("event_status").asString
            if (session != activeSessionId || eventId <= 0 || type.isBlank() ||
                !score.isFinite() || score !in 0.0..1.0 ||
                !body.get("is_danger").asBoolean || status !in setOf("created", "grouped")
            ) return null
            SimulatedRiskEvent(session, eventId, type, score)
        }.getOrNull()
    }
}
