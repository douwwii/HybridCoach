package fr.hybridcoach.coach

import fr.hybridcoach.data.CoachState
import fr.hybridcoach.domain.*
import java.net.URI
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

@Serializable
internal enum class CoachProvider(val label: String) {
    OpenAI("OpenAI API"), Claude("Claude API"), ClaudeConsole("Claude Console")
}

internal data class CoachConnection(val endpoint: String, val token: String, val provider: CoachProvider) {
    fun url(): URI = URI(endpoint.trim().trimEnd('/')).also {
        require(it.scheme == "https" && it.host != null && it.userInfo == null &&
            it.query == null && it.fragment == null && it.path.isEmpty()) {
            "Saisissez l’adresse HTTPS de la passerelle, sans chemin."
        }
        require(token.length in 24..256 && token.all { ch -> ch.isLetterOrDigit() || ch in "-_." }) {
            "Le jeton de la passerelle est invalide."
        }
    }
}

internal fun coachContext(
    today: LocalDate,
    state: CoachState,
    profile: AthleteProfile,
    memories: List<CoachMemory>,
    preferredDay: String?,
): JsonObject = buildJsonObject {
    val recent = today.minusDays(28)
    val horizon = today.plusDays(coachHorizonDays - 1)
    put("today", today.toString())
    put("lastAllowedDate", horizon.toString())
    put("profile", codec.encodeToJsonElement(profile))
    put("memory", codec.encodeToJsonElement(memories.filter { it.active(today) }.takeLast(30)))
    preferredDay?.let { put("preferredLongRunDay", it) }
    putJsonArray("goals") {
        state.goals.filter { it.raceDate.asDate() >= today }.take(12).forEach {
            add(buildJsonObject {
                put("name", it.name.take(120))
                put("raceDate", it.raceDate)
                it.distanceKm?.let { km -> put("km", km) }
                it.targetSeconds?.let { seconds -> put("targetSeconds", seconds) }
            })
        }
    }
    putJsonArray("calendar") {
        state.workouts.filter { it.date.asDate() in recent..horizon }.take(450).forEach { w ->
            add(buildJsonObject {
                put("id", w.id)
                put("date", w.date)
                put("sport", w.sport.name)
                put("name", w.name.take(120))
                put("status", w.status.name)
                val result = state.results[w.id]
                put("editable", w.date.asDate() >= today && w.status in setOf(Status.PLANNED, Status.POSTPONED) && result == null)
                val steps = parsePlan(w.planJson).running
                SportMath.plannedSeconds(steps).takeIf { it > 0 }?.let { put("knownPlannedSeconds", it) }
                SportMath.plannedMeters(steps).takeIf { it > 0 }?.let { put("knownPlannedMeters", it) }
                if (w.status.isResult && result != null) {
                    result.durationSeconds.decimal()?.let { put("actualSeconds", it) }
                    result.distanceKm.decimal()?.let { put("actualKm", it) }
                    result.rpe.decimal()?.let { put("rpe", it) }
                    result.fatigue.decimal()?.let { put("fatigue", it) }
                }
            })
        }
    }
    putJsonArray("exercises") {
        state.exercises.take(100).forEach {
            add(buildJsonObject {
                put("id", it.id)
                put("name", it.name.take(100))
                put("equipment", it.equipment.take(100))
            })
        }
    }
}

internal suspend fun requestCoach(
    connection: CoachConnection,
    context: JsonObject,
    messages: List<CoachMessage>,
): CoachReply = withContext(Dispatchers.IO) {
    val url = connection.url().resolve("/v1/coach").toURL()
    val payload = buildJsonObject {
        put("provider", connection.provider.name)
        put("context", context)
        put("messages", coachProtocol.encodeToJsonElement(messages.takeLast(12)))
    }
    val request = url.openConnection() as HttpsURLConnection
    try {
        request.instanceFollowRedirects = false
        request.requestMethod = "POST"
        request.connectTimeout = 12_000
        request.readTimeout = 115_000
        request.doOutput = true
        request.setRequestProperty("Authorization", "Bearer ${connection.token}")
        request.setRequestProperty("Content-Type", "application/json")
        request.outputStream.use { it.write(coachProtocol.encodeToString(payload).encodeToByteArray()) }
        val http = request.responseCode
        require(http == 200) {
            when (http) {
                401, 403 -> "La passerelle refuse la connexion. Vérifiez le jeton et le fournisseur."
                429 -> "Quota atteint. Réessayez plus tard."
                503 -> "Ce fournisseur est indisponible sur la passerelle."
                else -> "La génération a échoué. Réessayez ou précisez votre demande."
            }
        }
        val max = 350_000
        val raw = request.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4096)
            buildString {
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    require(length + count <= max) { "La réponse est trop volumineuse." }
                    append(buffer, 0, count)
                }
            }
        }
        coachProtocol.decodeFromString<CoachReply>(raw).also { require(it.answer.length in 1..16000) }
    } finally {
        request.disconnect()
    }
}


internal suspend fun claudeBillingRequest(connection: CoachConnection, action: String): JsonObject =
    withContext(Dispatchers.IO) {
        require(action in listOf("start", "status", "forget"))
        val url = connection.url().resolve("/v1/claude/$action").toURL()
        val request = url.openConnection() as HttpsURLConnection
        try {
            request.instanceFollowRedirects = false
            request.requestMethod = "POST"
            request.connectTimeout = 12_000
            request.readTimeout = 25_000
            request.setRequestProperty("Authorization", "Bearer ${connection.token}")
            require(request.responseCode == 200) { "La liaison Claude Console est indisponible sur cette passerelle." }
            request.inputStream.bufferedReader(Charsets.UTF_8).use {
                val raw = it.readText()
                require(raw.length in 1..16384)
                coachProtocol.parseToJsonElement(raw).jsonObject
            }
        } finally {
            request.disconnect()
        }
    }
