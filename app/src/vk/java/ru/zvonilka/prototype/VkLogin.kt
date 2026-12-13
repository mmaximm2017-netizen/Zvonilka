package ru.zvonilka.prototype

import androidx.activity.ComponentActivity
import com.vk.api.sdk.VK
import com.vk.api.sdk.auth.VKAuthenticationResult
import com.vk.api.sdk.auth.VKScope

internal val vkConfigured = true
internal fun setupVk(activity: ComponentActivity, result: (String?) -> Unit): () -> Unit {
    val login = VK.login(activity) { response ->
        result((response as? VKAuthenticationResult.Success)?.token?.accessToken)
    }
    return {
        try { login.launch(arrayListOf(VKScope.FRIENDS)) }
        catch (_: Exception) { result(null) }
    }
}
