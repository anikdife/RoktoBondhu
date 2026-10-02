package com.roktobondhu.app.model

import org.json.JSONObject

/** Returns null instead of throwing when [key] is absent or JSON null. */
fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return getString(key)
}

data class Donor(
    val id: String,
    val fullName: String,
    val phoneNumber: String,
    val bloodGroup: String,
    val isAvailable: Boolean,
    val lat: Double,
    val lng: Double,
    val donationCount: Int,
    val cooldownDaysRemaining: Int
) {
    companion object {
        fun fromJson(o: JSONObject): Donor = Donor(
            id = o.getString("id"),
            fullName = o.getString("full_name"),
            phoneNumber = o.getString("phone_number"),
            bloodGroup = o.getString("blood_group"),
            isAvailable = o.optBoolean("is_available", false),
            lat = o.optDouble("lat", 0.0),
            lng = o.optDouble("lng", 0.0),
            donationCount = o.optInt("donation_count", 0),
            cooldownDaysRemaining = o.optInt("cooldown_days_remaining", 0)
        )
    }
}

data class BloodRequest(
    val id: String,
    val isProxyRequest: Boolean,
    val patientName: String?,
    val hospitalAttendantPhone: String?,
    val hospitalName: String,
    val bloodGroup: String,
    val bagsNeeded: Int,
    val hasRequisitionProof: Boolean,
    val lat: Double,
    val lng: Double,
    val status: String,
    val source: String,
    val distanceMeters: Double?,
    val createdAt: String,
	val expiresAt: String
) {
    companion object {
        fun fromJson(o: JSONObject): BloodRequest = BloodRequest(
            id = o.getString("id"),
            isProxyRequest = o.optBoolean("is_proxy_request", false),
            patientName = o.optStringOrNull("patient_name"),
            hospitalAttendantPhone = o.optStringOrNull("hospital_attendant_phone"),
            hospitalName = o.optString("hospital_name", ""),
            bloodGroup = o.optString("blood_group", ""),
            bagsNeeded = o.optInt("bags_needed", 1),
            hasRequisitionProof = o.optBoolean("has_requisition_proof", false),
            lat = o.optDouble("lat", 0.0),
            lng = o.optDouble("lng", 0.0),
            status = o.optString("status", "PENDING"),
            source = o.optString("source", "APP"),
            distanceMeters = if (o.has("distance_meters") && !o.isNull("distance_meters")) o.optDouble("distance_meters") else null,
            createdAt = o.optString("created_at", ""),
			expiresAt = o.optString("expires_at", "")
		)
    }
}

data class MatchContact(
    val requestId: String,
    val proxySessionId: String,
    val maskedProxyNumber: String?,
    val instructions: String
) {
    companion object {
        fun fromJson(o: JSONObject): MatchContact = MatchContact(
            requestId = o.optString("request_id", ""),
            proxySessionId = o.optString("proxy_session_id", ""),
            maskedProxyNumber = o.optStringOrNull("masked_proxy_number"),
            instructions = o.optString("instructions", "")
        )
    }
}

data class AcceptResult(
    val request: BloodRequest,
    val contact: MatchContact?
) {
    companion object {
        fun fromJson(o: JSONObject): AcceptResult {
            val request = BloodRequest.fromJson(o.getJSONObject("request"))
            val contact = if (o.has("contact") && !o.isNull("contact")) {
                MatchContact.fromJson(o.getJSONObject("contact"))
            } else null
            return AcceptResult(request, contact)
        }
    }
}

class ApiException(val httpStatus: Int, message: String) : Exception(message)

data class MatchState(
    val status: String,
    val role: String,
    val donorAgreed: Boolean,
    val donorCompleted: Boolean,
    val receiverCompleted: Boolean,
    val finalized: Boolean,
    /** Entirely donor's discretion -- "NEARBY" / "ON_THE_WAY" / "STILL_FAR",
     *  or blank if the donor hasn't chosen to share anything yet. */
    val donorStatusMessage: String,
    val donorStatusEtaMinutes: Int,
    val feedbackSubmitted: Boolean,
    val peerCompletedInteractions: Int,
    val peerRatingsReceived: Int,
    val peerTrustLabel: String,
    val revision: Long
) {
    companion object {
        fun fromJson(o: JSONObject) = MatchState(
            status = o.optString("status", "MATCHED"),
            role = o.optString("role", ""),
            donorAgreed = o.optBoolean("donor_agreed", false),
            donorCompleted = o.optBoolean("donor_completed", false),
            receiverCompleted = o.optBoolean("receiver_completed", false),
            finalized = o.optBoolean("finalized", false),
            donorStatusMessage = o.optString("donor_status_message", ""),
            donorStatusEtaMinutes = o.optInt("donor_status_eta_minutes", 0),
            feedbackSubmitted = o.optBoolean("feedback_submitted", false),
            peerCompletedInteractions = o.optInt("peer_completed_interactions", 0),
            peerRatingsReceived = o.optInt("peer_ratings_received", 0),
            peerTrustLabel = o.optString("peer_trust_label", "Limited feedback"),
            revision = o.optLong("revision", 0L)
        )
    }
}
data class VoiceToken(val accessToken: String, val requestId: String) {
    companion object {
        fun fromJson(o: JSONObject) = VoiceToken(o.getString("access_token"), o.getString("request_id"))
    }
}
data class FacilitySuggestion(
    val id: String, val displayName: String, val address: String?, val district: String?,
    val upazila: String?, val thana: String?, val latitude: Double?, val longitude: Double?
) {
    val locationLabel: String get() = listOfNotNull(address, thana, upazila, district).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { "Address unavailable" }
    val selectionLabel: String get() = "$displayName — $locationLabel"
    companion object {
        fun fromJson(o: JSONObject) = FacilitySuggestion(
            o.getString("id"), o.getString("display_name"), o.optStringOrNull("address"),
            o.optStringOrNull("district"), o.optStringOrNull("upazila"), o.optStringOrNull("thana"),
            if (o.has("latitude") && !o.isNull("latitude")) o.getDouble("latitude") else null,
            if (o.has("longitude") && !o.isNull("longitude")) o.getDouble("longitude") else null
        )
    }
}

data class FacilityAreaSuggestion(
    val label: String,
    val district: String,
    val upazila: String,
    val thana: String,
    val representativeFacilityId: String,
    val representativeHospital: String,
    val latitude: Double,
    val longitude: Double
) {
    companion object {
        fun fromJson(o: JSONObject) = FacilityAreaSuggestion(
            label = o.getString("label"),
            district = o.optString("district", ""),
            upazila = o.optString("upazila", ""),
            thana = o.optString("thana", ""),
            representativeFacilityId = o.getString("representative_facility_id"),
            representativeHospital = o.getString("representative_hospital"),
            latitude = o.getDouble("latitude"),
            longitude = o.getDouble("longitude")
        )
    }
}
