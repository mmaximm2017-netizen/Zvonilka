package ru.zvonilka.prototype

import androidx.activity.ComponentActivity
import com.vk.api.sdk.VK
import com.vk.api.sdk.VKApiConfig
import com.vk.api.sdk.auth.VKAuthenticationResult
import com.vk.api.sdk.auth.VKScope

internal val vkConfigured = true
internal fun setupVk(activity: ComponentActivity, result: (String?) -> Unit): () -> Unit {
    // The SDK provider may be disabled or may have failed before Application.onCreate.
    val app = activity.applicationContext
    try {
        VK.isLoggedIn() // Checks that the auth manager is available, even when signed out.
    } catch (_: UninitializedPropertyAccessException) {
        try {
            VK.initialize(app)
        } catch (e: Exception) {
            CallDiagnostics.record(app, "vk_initialize", e)
            VK.setConfig(VKApiConfig(context = app, appId = app.resources.getInteger(R.integer.com_vk_sdk_AppId)))
        }
    }
    val login = VK.login(activity) { response ->
        result((response as? VKAuthenticationResult.Success)?.token?.accessToken)
    }
    return {
        try { login.launch(arrayListOf(VKScope.FRIENDS)) }
        catch (e: Exception) { CallDiagnostics.record(app,"vk_launch",e); result(null) }
    }
}
