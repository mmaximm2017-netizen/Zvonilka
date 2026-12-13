package ru.zvonilka.prototype

import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.io.InputStream
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.delay

internal data class VkFriend(val id: Long, val name: String, val url: String?, val localPhoto: ByteArray? = null)

internal fun vkName(value: String): String {
    val words = value.lowercase().replace('ё','е').trim().split(Regex("\\s+"))
    return if (words.size == 2 && words.all { w -> w.any { it.isLetter() } })
        words.sorted().joinToString(" ") else ""
}

internal fun vkPairs(friends: List<VkFriend>, people: List<PersonRecord>): Map<Long, PersonRecord> {
    val contacts = people.groupBy { vkName(it.name) }
    return friends.groupBy { vkName(it.name) }.mapNotNull { (key, rows) ->
        if (key.isEmpty()) return@mapNotNull null
        val person = contacts[key]?.singleOrNull() ?: return@mapNotNull null
        val friend = rows.singleOrNull() ?: return@mapNotNull null
        friend.id to person
    }.toMap()
}

internal fun vkPhotoUrl(value: String): Boolean = runCatching {
    val u = URL(value)
    u.protocol == "https" && u.port in listOf(-1,443) && u.userInfo == null &&
        listOf("userapi.com","vkuserphoto.ru","vkuser.net","vk-cdn.net","vk.com","vk.ru").any {
            u.host == it || u.host.endsWith(".$it")
        }
}.getOrDefault(false)

internal fun InputStream.vkBytes(): ByteArray = use { input ->
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(out.size() + n <= 8 * 1024 * 1024)
        out.write(buffer,0,n)
    }
    out.toByteArray()
}

internal class VkError(val hint: String): Exception()
internal object VkApi {
    private fun request(url: String, post: String? = null): ByteArray {
        val c = URL(url).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.instanceFollowRedirects = false
            c.useCaches = false
            if (post != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
                c.outputStream.use { it.write(post.toByteArray()) }
            }
            check(c.responseCode == 200)
            return c.inputStream.vkBytes()
        } finally { c.disconnect() }
    }

    fun photo(url: String): ByteArray {
        require(vkPhotoUrl(url))
        return request(url)
    }

    fun parse(bytes: ByteArray): Pair<Int,List<VkFriend>> {
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        root.optJSONObject("error")?.let {
            val code = it.optInt("error_code")
            throw VkError(when(code) {
                1051 -> "Для этого типа входа VK закрыл список друзей. Выберите скриншоты."
                5 -> "Сеанс VK истёк. Войдите заново."
                7,15,27,30 -> "VK ограничил доступ к друзьям. Код $code."
                else -> "Ошибка VK ($code). Попробуйте позже."
            })
        }
        val response = root.optJSONObject("response") ?: root
        val list = response.getJSONArray("items")
        val rows = (0 until list.length()).map { i ->
            val item = list.getJSONObject(i)
            val name = (item.optString("first_name") + " " + item.optString("last_name")).trim()
            val photo = if (item.optInt("has_photo",1) == 0 || item.has("deactivated")) null
                else listOf("photo_max_orig","photo_max","photo_400_orig","photo_200","photo_100")
                    .map { item.optString(it) }.firstOrNull(::vkPhotoUrl)
            VkFriend(item.getLong("id"), name.ifBlank { "Без имени" }, photo)
        }
        return response.optInt("count",rows.size) to rows
    }

    suspend fun load(token: String): List<VkFriend> {
        val rows = mutableListOf<VkFriend>()
        do {
            val body = "v=5.199&order=name&count=500&offset=${rows.size}" +
                "&fields=has_photo,photo_max_orig,photo_200&access_token=" + URLEncoder.encode(token,"UTF-8")
            val (count, page) = parse(request("https://api.vk.com/method/friends.get",body))
            rows.addAll(page)
            if (page.isEmpty() || rows.size >= count) break
            delay(400)
        } while (rows.size < 10000)
        return rows.distinctBy { it.id }
    }
}
