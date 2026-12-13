package ru.zvonilka.prototype

import android.app.Application
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VkStartupTest {
    @Test fun coldStartOpensVkPhotos() {
        val controller = Robolectric.buildActivity(VkPhotosActivity::class.java).create()
        assertTrue(!controller.get().isFinishing)
        controller.destroy()
    }
    @Test fun loginUsesOneTimePkceAndRejectsOtherCallbacks() {
        val uri = VkBrowser.begin(false)
        assertTrue(uri.getQueryParameter("response_type") == "code")
        assertTrue(uri.getQueryParameter("code_verifier") == null)
        assertTrue(uri.getQueryParameter("scope") == "vkid.personal_info")
        val state = uri.getQueryParameter("state")!!
        val url = VkBrowser.callback + "?state=" + state + "&code=abc&device_id=xyz"
        assertTrue(VkBrowser.accept(android.net.Uri.parse(url.replace("vk.com","example.org"))) == null)
        assertTrue(VkBrowser.accept(android.net.Uri.parse(url.replace(state,"bad"))) == null)
        assertTrue(VkBrowser.accept(android.net.Uri.parse(url)) == "ok")
        assertTrue(VkBrowser.accept(android.net.Uri.parse(url)) == null)
        val grant = VkBrowser.consume()!!
        assertTrue(VkBrowser.challenge(grant.verifier) == uri.getQueryParameter("code_challenge"))
        assertTrue(VkBrowser.consume() == null)
    }
}
