package com.roktobondhu.app.network

import android.os.Handler
import android.os.Looper
import com.roktobondhu.app.model.AcceptResult
import com.roktobondhu.app.model.ApiException
import com.roktobondhu.app.model.BloodRequest
import com.roktobondhu.app.model.CommunityImpactReport
import com.roktobondhu.app.model.Donor
import com.roktobondhu.app.model.MyImpactReport
import com.roktobondhu.app.model.MatchState
import com.roktobondhu.app.model.VoiceToken
import com.roktobondhu.app.model.FacilitySuggestion
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Deliberately hand-rolled on top of [HttpURLConnection] + org.json instead
 * of Retrofit/OkHttp/Moshi/Gson. Those libraries only add ~100-200KB
 * combined, but every dependency here is one this codebase can't verify
 * compiles (no Android SDK/Gradle in the sandbox this was written in) --
 * fewer moving parts means fewer places for a hand-written mistake to
 * hide, and it keeps the "extreme APK size discipline" from the design
 * doc honest down to the network layer.
 */
class ApiClient(private val baseUrl: String) {

    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun <T> postResult(callback: (Result<T>) -> Unit, result: Result<T>) {
        mainHandler.post { callback(result) }
    }

    private fun <T> request(
        method: String,
        path: String,
        idToken: String?,
        body: JSONObject?,
        parse: (String) -> T,
        callback: (Result<T>) -> Unit
    ) {
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(baseUrl + path)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 15000
                    readTimeout = 15000
                    useCaches = false
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Cache-Control", "no-cache, no-store")
                    setRequestProperty("Pragma", "no-cache")
                    if (idToken != null) {
                        setRequestProperty("Authorization", "Bearer $idToken")
                    }
                }

                if (body != null) {
                    conn.doOutput = true
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                        writer.write(body.toString())
                    }
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

                if (code in 200..299) {
                    val parsed = parse(text)
                    postResult(callback, Result.success(parsed))
                } else {
                    val message = try {
                        JSONObject(text).optString("error", "Request failed (HTTP $code)")
                    } catch (e: Exception) {
                        "Request failed (HTTP $code)"
                    }
                    postResult(callback, Result.failure(ApiException(code, message)))
                }
            } catch (e: Exception) {
                postResult(callback, Result.failure(e))
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun register(
        idToken: String,
        fullName: String,
        bloodGroup: String,
        lat: Double,
        lng: Double,
        fcmToken: String,
        callback: (Result<Donor>) -> Unit
    ) {
        val body = JSONObject()
            .put("full_name", fullName)
            .put("blood_group", bloodGroup)
            .put("lat", lat)
            .put("lng", lng)
            .put("fcm_token", fcmToken)
        request("POST", "/api/v1/register", idToken, body, { Donor.fromJson(JSONObject(it)) }, callback)
    }

    fun searchFacilities(idToken: String, query: String, callback: (Result<List<FacilitySuggestion>>) -> Unit) {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        request("GET", "/api/v1/facilities/search?q=$encoded&limit=10", idToken, null, { body ->
            val array = JSONArray(body)
            buildList { for (index in 0 until array.length()) add(FacilitySuggestion.fromJson(array.getJSONObject(index))) }
        }, callback)
    }
    fun searchFacilityAreas(idToken: String, query: String, callback: (Result<List<com.roktobondhu.app.model.FacilityAreaSuggestion>>) -> Unit) {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        request("GET", "/api/v1/facilities/areas?q=$encoded", idToken, null, { body ->
            val array = JSONArray(body)
            buildList {
                for (index in 0 until array.length()) {
                    add(com.roktobondhu.app.model.FacilityAreaSuggestion.fromJson(array.getJSONObject(index)))
                }
            }
        }, callback)
    }
    fun searchExternalFacilities(idToken: String, query: String, area: String, callback: (Result<List<FacilitySuggestion>>) -> Unit) {
        val q = URLEncoder.encode(query, Charsets.UTF_8.name())
        val a = URLEncoder.encode(area, Charsets.UTF_8.name())
        request("GET", "/api/v1/facilities/external-search?q=$q&area=$a", idToken, null, { body ->
            val array = JSONArray(body)
            buildList { for (index in 0 until array.length()) add(FacilitySuggestion.fromJson(array.getJSONObject(index))) }
        }, callback)
    }

    fun getMe(idToken: String, callback: (Result<Donor>) -> Unit) {
        request("GET", "/api/v1/donor/me", idToken, null, { Donor.fromJson(JSONObject(it)) }, callback)
    }
    fun deleteAccount(idToken: String, callback: (Result<Boolean>) -> Unit) {
        request("DELETE", "/api/v1/donor/me", idToken, null, {
            JSONObject(it).optBoolean("deleted", false)
        }, callback)
    }

    fun setAvailability(
        idToken: String,
        isAvailable: Boolean,
        lat: Double,
        lng: Double,
        fcmToken: String,
        callback: (Result<Donor>) -> Unit
    ) {
        val body = JSONObject()
            .put("is_available", isAvailable)
            .put("lat", lat)
            .put("lng", lng)
            .put("fcm_token", fcmToken)
        request("PATCH", "/api/v1/donor/availability", idToken, body, { Donor.fromJson(JSONObject(it)) }, callback)
    }

    fun updateLocation(
        idToken: String,
        lat: Double,
        lng: Double,
        fcmToken: String,
        callback: (Result<Donor>) -> Unit
    ) {
        val body = JSONObject()
            .put("lat", lat)
            .put("lng", lng)
            .put("fcm_token", fcmToken)
        request("PATCH", "/api/v1/donor/location", idToken, body, { Donor.fromJson(JSONObject(it)) }, callback)
    }

    fun updateFcmToken(idToken: String, fcmToken: String, callback: (Result<Boolean>) -> Unit) {
        val body = JSONObject().put("fcm_token", fcmToken)
        request("PATCH", "/api/v1/donor/fcm-token", idToken, body, {
            JSONObject(it).optBoolean("updated", false)
        }, callback)
    }

    fun uploadRequestDocument(
        idToken: String,
        fileName: String,
        mimeType: String,
        streamProvider: () -> InputStream?,
        callback: (Result<String>) -> Unit
    ) {
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val boundary = "RoktoBoundary" + System.currentTimeMillis()
                conn = (URL(baseUrl + "/api/v1/request-documents").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $idToken")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                }
                val safeName = fileName.replace("\"", "").replace("\r", "").replace("\n", "")
                DataOutputStream(conn.outputStream).use { out ->
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"document\"; filename=\"$safeName\"\r\n")
                    out.writeBytes("Content-Type: $mimeType\r\n\r\n")
                    streamProvider()?.use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                    } ?: error("Could not open selected document")
                    out.writeBytes("\r\n--$boundary--\r\n")
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code in 200..299) {
                    postResult(callback, Result.success(JSONObject(text).getString("document_ref")))
                } else {
                    val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "Upload failed (HTTP $code)"
                    postResult(callback, Result.failure(ApiException(code, message)))
                }
            } catch (e: Exception) {
                postResult(callback, Result.failure(e))
            } finally {
                conn?.disconnect()
            }
        }
    }
    fun createRequest(
        idToken: String,
        forSelf: Boolean,
        patientName: String?,
        attendantPhone: String?,
        hospitalName: String,
        bloodGroup: String,
        bagsNeeded: Int,
        requisitionProofURL: String?,
        lat: Double,
        lng: Double,
        facilityId: String?, locationSource: String, locationPrecision: String, locationLabel: String,
        unlistedAddress: String = "", unlistedDivision: String = "", unlistedDistrict: String = "",
        unlistedUpazila: String = "", unlistedThana: String = "", locationProvider: String = "",
        providerReference: String = "",
        callback: (Result<BloodRequest>) -> Unit
    ) {
        val body = JSONObject()
            .put("for_self", forSelf)
            .put("hospital_name", hospitalName)
            .put("blood_group", bloodGroup)
            .put("bags_needed", bagsNeeded)
            .put("lat", lat)
            .put("lng", lng)
            .put("location_source", locationSource)
            .put("location_precision", locationPrecision)
            .put("location_label", locationLabel)
            .put("unlisted_address", unlistedAddress)
            .put("unlisted_division", unlistedDivision)
            .put("unlisted_district", unlistedDistrict)
            .put("unlisted_upazila", unlistedUpazila)
            .put("unlisted_thana", unlistedThana)
            .put("location_provider", locationProvider)
            .put("provider_reference", providerReference)
        if (facilityId != null) body.put("facility_id", facilityId)
                if (patientName != null) body.put("patient_name", patientName)
        if (attendantPhone != null) body.put("attendant_phone", attendantPhone)
        if (requisitionProofURL != null) body.put("requisition_proof_url", requisitionProofURL)
        request("POST", "/api/v1/requests", idToken, body, { BloodRequest.fromJson(JSONObject(it)) }, callback)
    }

    fun downloadRequestDocument(
        idToken: String,
        requestId: String,
        lat: Double,
        lng: Double,
        outputProvider: () -> OutputStream,
        callback: (Result<String>) -> Unit
    ) {
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(baseUrl + "/api/v1/requests/$requestId/document?lat=$lat&lng=$lng").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("Authorization", "Bearer $idToken")
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    outputProvider().use { output -> conn.inputStream.use { it.copyTo(output) } }
                    postResult(callback, Result.success(conn.contentType ?: "application/octet-stream"))
                } else {
                    val text = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "Could not open document (HTTP $code)"
                    postResult(callback, Result.failure(ApiException(code, message)))
                }
            } catch (e: Exception) {
                postResult(callback, Result.failure(e))
            } finally {
                conn?.disconnect()
            }
        }
    }
    fun listNearby(
        idToken: String,
        lat: Double,
        lng: Double,
        radiusKm: Double,
        callback: (Result<List<BloodRequest>>) -> Unit
    ) {
        val path = "/api/v1/requests/nearby?lat=$lat&lng=$lng&radius_km=$radiusKm"
        request("GET", path, idToken, null, { parseRequestArray(it) }, callback)
    }

    fun listMine(idToken: String, callback: (Result<List<BloodRequest>>) -> Unit) {
        request("GET", "/api/v1/requests/mine", idToken, null, { parseRequestArray(it) }, callback)
    }
    fun listActiveDonorMatches(idToken: String, callback: (Result<List<BloodRequest>>) -> Unit) {
        request("GET", "/api/v1/requests/active-matches", idToken, null, { parseRequestArray(it) }, callback)
    }

    fun revokeRequest(idToken: String, requestId: String, callback: (Result<Unit>) -> Unit) {
        request("DELETE", "/api/v1/requests/$requestId", idToken, null, { Unit }, callback)
    }
    fun acceptRequest(idToken: String, requestId: String, eligibilityConfirmed: Boolean, callback: (Result<AcceptResult>) -> Unit) {
		val body = JSONObject().put("eligibility_confirmed", eligibilityConfirmed)
		request("POST", "/api/v1/requests/$requestId/accept", idToken, body, { AcceptResult.fromJson(JSONObject(it)) }, callback)
	}

    fun getVoiceToken(idToken: String, requestId: String, callback: (Result<VoiceToken>) -> Unit) {
        request("GET", "/api/v1/requests/$requestId/voice-token", idToken, null, { VoiceToken.fromJson(JSONObject(it)) }, callback)
    }
    fun getMatchState(idToken: String, requestId: String, callback: (Result<MatchState>) -> Unit) {
        request("GET", "/api/v1/requests/$requestId/match-state", idToken, null, { MatchState.fromJson(JSONObject(it)) }, callback)
    }

    fun agreeToDonate(idToken: String, requestId: String, callback: (Result<MatchState>) -> Unit) {
        request("POST", "/api/v1/requests/$requestId/agree", idToken, JSONObject(), { MatchState.fromJson(JSONObject(it)) }, callback)
    }

    /** Entirely the donor's discretion -- message is one of "NEARBY",
     *  "ON_THE_WAY", "STILL_FAR"; etaMinutes is optional (0 = not given). */
    fun sendDonorStatus(
        idToken: String,
        requestId: String,
        message: String,
        etaMinutes: Int,
        callback: (Result<MatchState>) -> Unit
    ) {
        val body = JSONObject().put("message", message).put("eta_minutes", etaMinutes)
        request("POST", "/api/v1/requests/$requestId/donor-status", idToken, body, { MatchState.fromJson(JSONObject(it)) }, callback)
    }

    fun completeRequest(idToken: String, requestId: String, callback: (Result<MatchState>) -> Unit) {
        request("POST", "/api/v1/requests/$requestId/complete", idToken, JSONObject(), { MatchState.fromJson(JSONObject(it)) }, callback)
    }
    fun submitInteractionFeedback(
        idToken: String,
        requestId: String,
        respectful: Boolean,
        communicatedClearly: Boolean,
        reliable: Boolean,
        wouldInteractAgain: Boolean,
        privateSafetyConcern: Boolean,
        callback: (Result<MatchState>) -> Unit
    ) {
        val body = JSONObject()
            .put("respectful", respectful)
            .put("communicated_clearly", communicatedClearly)
            .put("reliable", reliable)
            .put("would_interact_again", wouldInteractAgain)
            .put("private_safety_concern", privateSafetyConcern)
        request("POST", "/api/v1/requests/$requestId/feedback", idToken, body, { MatchState.fromJson(JSONObject(it)) }, callback)
    }

    fun reopenRequest(idToken: String, requestId: String, callback: (Result<Unit>) -> Unit) {
        request("POST", "/api/v1/requests/$requestId/reopen", idToken, JSONObject(), { Unit }, callback)
    }
    private fun parseRequestArray(text: String): List<BloodRequest> {
        if (text.isBlank()) return emptyList()
        val arr = JSONArray(text)
        val out = ArrayList<BloodRequest>(arr.length())
        for (i in 0 until arr.length()) {
            out.add(BloodRequest.fromJson(arr.getJSONObject(i)))
        }
        return out
    }

    // --- Impact & Insights reporting ---------------------------------

    /** "My Impact": every metric is scoped server-side to the signed-in donor. */
    fun getMyImpactReport(idToken: String, callback: (Result<MyImpactReport>) -> Unit) {
        request("GET", "/api/v1/reports/me", idToken, null, { MyImpactReport.fromJson(JSONObject(it)) }, callback)
    }

    /**
     * "Community Impact". All filter params are optional -- pass null to
     * leave a filter off. [bloodGroup]/[status] are the raw values used
     * elsewhere in this app (e.g. "A+", "PENDING").
     */
    fun getCommunityImpactReport(
        idToken: String,
        bloodGroup: String? = null,
        available: Boolean? = null,
        status: String? = null,
        minDonations: Int? = null,
        maxDonations: Int? = null,
        callback: (Result<CommunityImpactReport>) -> Unit
    ) {
        val params = mutableListOf<String>()
        bloodGroup?.let { params.add("blood_group=" + java.net.URLEncoder.encode(it, "UTF-8")) }
        available?.let { params.add("available=$it") }
        status?.let { params.add("status=" + java.net.URLEncoder.encode(it, "UTF-8")) }
        minDonations?.let { params.add("min_donations=$it") }
        maxDonations?.let { params.add("max_donations=$it") }
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        request("GET", "/api/v1/reports/community$query", idToken, null, { CommunityImpactReport.fromJson(JSONObject(it)) }, callback)
    }
}
