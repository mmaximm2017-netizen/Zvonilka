package ru.zvonilka.prototype

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal object VkBrowser {
    private const val client = BuildConfig.VK_CLIENT
    const val callback = "vk$client://vk.com/blank.html"
    private val random = SecureRandom()
    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun nonce() = encode(ByteArray(48).also { random.nextBytes(it) })
    internal fun challenge(value: String) = encode(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))
    private data class Attempt(val state: String, val verifier: String, val started: Long)
    private var pending: Attempt? = null
    internal data class Grant(val code: String, val device: String, val state: String, val verifier: String)
    private var approved: Grant? = null

    @Synchronized fun begin(extra: Boolean): Uri {
        val auth = Attempt(nonce(),nonce(),SystemClock.elapsedRealtime())
        pending = auth
        approved = null
        return Uri.parse("https://id.vk.ru/authorize").buildUpon()
            .appendQueryParameter("response_type","code")
            .appendQueryParameter("client_id",client)
            .appendQueryParameter("redirect_uri",callback)
            .appendQueryParameter("scope",if(extra) "vkid.personal_info friends" else "vkid.personal_info")
            .appendQueryParameter("code_challenge",challenge(auth.verifier))
            .appendQueryParameter("code_challenge_method","S256")
            .appendQueryParameter("state",auth.state).build()
    }

    @Synchronized fun accept(uri: Uri): String? {
        val a = pending ?: return null
        if (!uri.isHierarchical || uri.toString().substringBefore('?') != callback ||
            uri.fragment != null || uri.getQueryParameters("state") != listOf(a.state)) return null
        pending = null
        if (SystemClock.elapsedRealtime() - a.started !in 0L..600000L) return "expired"
        val error = uri.getQueryParameter("error")
        if (error != null) return when (error) {
            "invalid_scope","access_denied","invalid_request" -> error
            else -> "denied"
        }
        val code = uri.getQueryParameters("code").singleOrNull()
        val device = uri.getQueryParameters("device_id").singleOrNull()
        if (code.isNullOrBlank() || device.isNullOrBlank()) return "incomplete"
        approved = Grant(code,device,a.state,a.verifier)
        return "ok"
    }

    @Synchronized fun consume(): Grant? = approved.also { approved = null }

    fun exchange(grant: Grant): String {
        val params = mapOf("grant_type" to "authorization_code","client_id" to client,
            "redirect_uri" to callback,"code" to grant.code,"device_id" to grant.device,
            "state" to grant.state,"code_verifier" to grant.verifier)
        val body = params.entries.joinToString("&") { it.key + "=" + URLEncoder.encode(it.value,"UTF-8") }
        val connection = URL("https://id.vk.ru/oauth2/auth").openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.doOutput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode != 200) throw VkError("VK ID отклонил обмен кода (HTTP ${connection.responseCode}).")
            val obj = JSONObject(String(connection.inputStream.vkBytes(),Charsets.UTF_8))
            if (obj.has("state") && obj.optString("state") != grant.state) throw VkError("Ответ VK ID не прошёл проверку.")
            val token = obj.optString("access_token")
            if (obj.has("error") || token.isBlank() || obj.isNull("access_token")) throw VkError("VK ID не выдал токен. Повторите вход.")
            return token
        } finally { connection.disconnect() }
    }
}

class VkReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val outcome = if (intent.action == Intent.ACTION_VIEW) intent.data?.let { runCatching { VkBrowser.accept(it) }.getOrNull() } else null
        if (outcome != null) {
            startActivity(Intent(this,VkPhotosActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("vk_result",outcome))
        }
        finish()
    }
}
