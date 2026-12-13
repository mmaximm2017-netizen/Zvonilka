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
    @Test fun coldStartRegistersLoginBeforeStart() {
        val controller = Robolectric.buildActivity(VkPhotosActivity::class.java).create()
        val events = controller.get().getSharedPreferences("call_diagnostics", 0).getString("events","")
        assertTrue("VK launcher missing: $events", controller.get().loginReady)
        controller.destroy()
    }
}
