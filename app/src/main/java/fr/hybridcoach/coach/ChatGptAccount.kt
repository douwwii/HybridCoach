package fr.hybridcoach.coach

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.withResumed
import java.io.BufferedReader
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.time.Instant
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

private const val issuer = "https://auth.openai.com"
private const val resource = "https://api.openai.com/v1"
private const val planScope = "chatgpt.tokens.use.direct"
private const val callbackPath = "/auth/callback"
private const val usageLimitCode = "subscription_sharing_usage_limit_exceeded"
internal const val chatGptUsageLimitMessage =
    "Limite d’utilisation de ChatGPT atteinte. Consultez votre utilisation avant de réessayer."
private val encoder = Base64.getUrlEncoder().withoutPadding()
private val decoder = Base64.getUrlDecoder()
private fun randomProof() = ByteArray(32).also(SecureRandom()::nextBytes).let(encoder::encodeToString)
private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.errorCode() = (get("error") as? JsonObject)?.string("code") ?: string("code")
private fun hashed(text: String) = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())

internal fun selectChatGptModel(catalog: JsonObject): String {
    val slugs = catalog["models"]?.jsonArray?.mapNotNull { item ->
        val model = item.jsonObject
        model.string("slug")?.takeIf { model.string("visibility") == "list" }
    } ?: catalog["data"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.string("id") }
    val selected = slugs.firstOrNull { it == "gpt-6.2-sol" }
        ?: slugs.firstOrNull { it.contains("sol") }
        ?: slugs.firstOrNull { it.startsWith("gpt-") && !it.contains("audio") && !it.contains("image") }
    return requireNotNull(selected) { "Aucun modèle ChatGPT compatible disponible." }
}

internal fun readChatGptResponse(reader: BufferedReader): String {
    val result = StringBuilder()
    var complete = false
    for (line in reader.lineSequence()) {
        if (!line.startsWith("data: ")) continue
        val data = line.removePrefix("data: ")
        if (data == "[DONE]") break
        val event = coachProtocol.parseToJsonElement(data).jsonObject
        when (event.string("type")) {
            "response.output_text.delta" -> {
                result.append(event.string("delta").orEmpty())
                require(result.length <= 350_000)
            }
            "response.completed" -> { complete = true; break }
            "response.failed", "response.incomplete", "error" -> {
                val code = (event["response"] as? JsonObject)?.errorCode() ?: event.errorCode()
                val message = if (code == usageLimitCode) chatGptUsageLimitMessage
                    else "La réponse de ChatGPT a été interrompue. Réessayez."
                throw IllegalArgumentException(message)
            }
        }
    }
    require(complete) { "La réponse ChatGPT est incomplète." }
    return result.toString().trim().removePrefix("```json").removeSuffix("```").trim()
}

internal class ChatGptAccount(
    val clientId: String,
    val label: String,
    var token: String,
    var refresh: String?,
    var expiry: Long,
)

internal class ChatGptSignIn(context: Context) {
    private val registrations = context.getSharedPreferences("chatgpt-registration", Context.MODE_PRIVATE)
    private val prompt by lazy {
        context.assets.open("coach_prompt.txt").bufferedReader().use { it.readText() }
    }

    suspend fun signIn(
        onCallbackFinished: () -> Unit = {},
        open: suspend (Uri) -> Unit,
    ): ChatGptAccount = withContext(Dispatchers.IO) {
        val storedClient = registrations.getString("client", null)
        val host = registrations.getString("host", null) ?: "urn:uuid:${fr.hybridcoach.domain.newId()}".also {
            registrations.edit().putString("host", it).apply()
        }
        val state = randomProof()
        val nonce = randomProof()
        val verifier = randomProof()
        val (callback, result) = ServerSocket().use { listener ->
            listener.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
            val origin = "http://127.0.0.1:${listener.localPort}"
            val callback = origin + callbackPath
            val authorize = Uri.parse("$issuer/api/accounts/authorize").buildUpon()
            mapOf(
                "client_id" to (storedClient ?: "dynamic_agent_client"), "agent_name_hint" to "HybridCoach",
                "ext_agent_host_id" to host, "response_type" to "code", "redirect_uri" to callback,
                "scope" to "openid profile email offline_access resource.invoke $planScope",
                "resource" to resource, "state" to state, "nonce" to nonce,
                "code_challenge_method" to "S256", "code_challenge" to encoder.encodeToString(hashed(verifier)),
            ).forEach { (key, value) -> authorize.appendQueryParameter(key, value) }
            try {
                open(authorize.build())
                callback to waitForCallback(listener, origin, state)
            } finally {
                onCallbackFinished()
            }
        }
        val code = requireNotNull(result.getQueryParameter("code")) { "Connexion ChatGPT refusée ou annulée." }
        val client = storedClient ?: requireNotNull(result.getQueryParameter("client_id")) { "Inscription ChatGPT indisponible." }
        require(client.startsWith("oaiapp_"))
        // Some devices restrict network access while the browser is in the foreground.
        val resumed = withTimeoutOrNull(120_000L) {
            ProcessLifecycleOwner.get().lifecycle.withResumed {}
        }
        checkNotNull(resumed) { "Revenez dans HybridCoach pour terminer la connexion." }
        val tokens = exchange(
            "grant_type" to "authorization_code", "client_id" to client, "code" to code,
            "code_verifier" to verifier, "redirect_uri" to callback, "resource" to resource,
        )
        val identity = verifyIdentity(requireNotNull(tokens.string("id_token")), client, nonce)
        val subject = requireNotNull(identity.string("sub"))
        require(registrations.getString("subject", subject) == subject) {
            "Ce compte diffère du compte enregistré. Oubliez la connexion avant de changer de compte."
        }
        require(planScope in tokens.string("scope").orEmpty().split(' ')) { "L’utilisation du forfait ChatGPT n’a pas été autorisée." }
        registrations.edit().putString("client", client).putString("subject", subject).apply()
        ChatGptAccount(
            client, identity.string("email") ?: "ChatGPT", requireNotNull(tokens.string("access_token")),
            tokens.string("refresh_token"), expires(tokens),
        )
    }

    private fun waitForCallback(listener: ServerSocket, origin: String, state: String): Uri {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
        while (true) {
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (remainingMs <= 0) throw SocketTimeoutException()
            listener.soTimeout = remainingMs.toInt()
            val result = listener.accept().use { socket ->
                // Browsers can open a connection before sending the actual callback.
                val requestTimeoutMs = minOf(remainingMs, 1_000L)
                socket.soTimeout = requestTimeoutMs.toInt()
                val requestDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(requestTimeoutMs)
                val path = try {
                    readRequestPath(socket, requestDeadline)
                } catch (_: IOException) {
                    return@use null
                }
                val callback = path?.takeIf { it.startsWith("$callbackPath?") }
                    ?.let { Uri.parse(origin + it) }
                    ?.takeIf { it.getQueryParameter("state") == state }
                try {
                    respondToCallback(socket, callback != null)
                } catch (_: IOException) {
                    // The browser may close the socket after sending the callback.
                }
                callback
            }
            if (result != null) return result
        }
    }

    private fun readRequestPath(socket: Socket, deadline: Long): String? {
        val stream = socket.getInputStream().buffered()
        val line = StringBuilder()
        var requestLine: String? = null
        repeat(16_384) {
            if (System.nanoTime() >= deadline) return null
            when (val ch = stream.read()) {
                -1 -> return null
                '\r'.code -> Unit
                '\n'.code -> {
                    val firstLine = requestLine
                    if (firstLine == null) {
                        requestLine = line.toString()
                    } else if (line.isEmpty()) {
                        return firstLine.split(' ', limit = 3)
                            .takeIf { it.size == 3 && it[0] == "GET" }?.get(1)
                    }
                    line.clear()
                }
                else -> line.append(ch.toChar())
            }
        }
        return null
    }

    private fun respondToCallback(socket: Socket, valid: Boolean) {
        val status = if (valid) "200 OK" else "400 Bad Request"
        val content = if (valid) "Retournez dans HybridCoach." else "Retour de connexion invalide."
        val bytes = content.encodeToByteArray()
        val headers = "HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(headers.encodeToByteArray())
            write(bytes)
            flush()
        }
    }

    fun forgetRegistration() {
        registrations.edit().remove("client").remove("subject").apply()
    }

    suspend fun revoke(account: ChatGptAccount) = withContext(Dispatchers.IO) {
        account.refresh?.let {
            val endpoint = discovery().string("revocation_endpoint")
            require(endpoint != null && URI(endpoint).host == "auth.openai.com")
            request(endpoint, body = form("token" to it, "token_type_hint" to "refresh_token",
                "client_id" to account.clientId), contentType = "application/x-www-form-urlencoded") { }
        }
        forgetRegistration()
    }

    suspend fun reply(account: ChatGptAccount, context: JsonObject, messages: List<CoachMessage>): CoachReply =
        withContext(Dispatchers.IO) {
            if (Instant.now().epochSecond + 60 >= account.expiry) {
                val refresh = requireNotNull(account.refresh) { "Reconnectez votre compte ChatGPT." }
                val tokens = exchange("grant_type" to "refresh_token", "client_id" to account.clientId,
                    "refresh_token" to refresh, "resource" to resource)
                tokens.string("scope")?.let { require(planScope in it.split(' ')) }
                account.token = requireNotNull(tokens.string("access_token"))
                account.refresh = tokens.string("refresh_token") ?: refresh
                account.expiry = expires(tokens)
            }
            val catalog = request("$resource/models", token = account.token, read = ::readObject)
            val model = selectChatGptModel(catalog)
            val body = buildJsonObject {
                put("model", model)
                put("stream", true)
                put("store", false)
                put("instructions", "$prompt\n\nDonnées de l’application (JSON) :\n$context")
                put("input", JsonArray(messages.map { message ->
                    buildJsonObject {
                        put("role", if (message.user) "user" else "assistant")
                        put("content", message.text)
                    }
                }))
            }
            val text = request("$resource/responses", token = account.token, body = body.toString(),
                read = ::readChatGptResponse)
            coachProtocol.decodeFromString<CoachReply>(text).also { require(it.answer.length in 1..16000) }
        }

    private fun expires(json: JsonObject) =
        Instant.now().epochSecond + (json["expires_in"]?.jsonPrimitive?.longOrNull ?: 900)

    private fun form(vararg fields: Pair<String, String>) = fields.joinToString("&") { (key, value) ->
        "$key=${java.net.URLEncoder.encode(value, "UTF-8")}"
    }

    private fun exchange(vararg fields: Pair<String, String>) =
        request("$issuer/api/accounts/oauth/token", body = form(*fields),
            contentType = "application/x-www-form-urlencoded", read = ::readObject)

    private fun discovery() = request("$issuer/.well-known/openid-configuration", read = ::readObject)

    private fun verifyIdentity(jwt: String, client: String, nonce: String): JsonObject {
        val (header, payload, signature) = jwt.split('.').also { require(it.size == 3) }
        val head = coachProtocol.parseToJsonElement(decoder.decode(header).decodeToString()).jsonObject
        require(head.string("alg") == "RS256")
        val keyId = requireNotNull(head.string("kid"))
        val metadata = discovery()
        val jwks = requireNotNull(metadata.string("jwks_uri"))
        require(URI(jwks).host == "auth.openai.com")
        val key = request(jwks, read = ::readObject).getValue("keys").jsonArray.map { it.jsonObject }
            .first { it.string("kty") == "RSA" && it.string("kid") == keyId }
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(
            BigInteger(1, decoder.decode(requireNotNull(key.string("n")))),
            BigInteger(1, decoder.decode(requireNotNull(key.string("e")))),
        ))
        require(Signature.getInstance("SHA256withRSA").run {
            initVerify(publicKey)
            update("$header.$payload".encodeToByteArray())
            verify(decoder.decode(signature))
        })
        val claims = coachProtocol.parseToJsonElement(decoder.decode(payload).decodeToString()).jsonObject
        val audience = claims["aud"]
        val eligible = when (audience) {
            is JsonArray -> audience.any { it.jsonPrimitive.content == client } &&
                (audience.size == 1 && claims.string("azp") == null || claims.string("azp") == client)
            is JsonPrimitive -> audience.content == client
            else -> false
        }
        require(eligible && claims.string("iss") == issuer && claims.string("nonce") == nonce)
        require(claims.getValue("exp").jsonPrimitive.long > Instant.now().epochSecond)
        return claims
    }

    private fun readObject(reader: java.io.BufferedReader): JsonObject =
        coachProtocol.parseToJsonElement(reader.readText()).jsonObject

    private fun <T> request(
        url: String,
        token: String? = null,
        body: String? = null,
        contentType: String = "application/json",
        read: (java.io.BufferedReader) -> T,
    ): T {
        val connection = URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 110_000
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            val status = connection.responseCode
            if (status == 429) {
                val code = runCatching {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use(::readObject)?.errorCode()
                }.getOrNull()
                require(code != usageLimitCode) { chatGptUsageLimitMessage }
            }
            require(status in 200..299) {
                when (status) {
                    401, 403 -> "Compte ChatGPT non autorisé. Vérifiez l’éligibilité ou reconnectez le compte."
                    429 -> "Limite ChatGPT atteinte."
                    else -> "Le service ChatGPT ne répond pas à cette demande."
                }
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use(read)
        } finally {
            connection.disconnect()
        }
    }
}
