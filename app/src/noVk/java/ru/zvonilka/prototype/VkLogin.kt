package ru.zvonilka.prototype

import androidx.activity.ComponentActivity

internal val vkConfigured = false
@Suppress("UNUSED_PARAMETER")
internal fun setupVk(activity: ComponentActivity, result: (String?) -> Unit): () -> Unit = {}
