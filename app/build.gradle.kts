plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val vkAppId: Int? = ( providers.gradleProperty("VK_APP_ID").orElse(providers.environmentVariable("VK_APP_ID")).orNull?.ifBlank { null }?.toIntOrNull() ?: 54962022).takeIf { it > 0 }
android {
    sourceSets["main"].java.srcDir(if (vkAppId == null) "src/noVk/java" else "src/vk/java")
    namespace = "ru.zvonilka.prototype"
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "ru.zvonilka.prototype"
        minSdk = 29
        targetSdk = 35
        if (vkAppId != null) resValue("integer", "com_vk_sdk_AppId", vkAppId.toString())
        versionCode = 49
        versionName = "0.12.21"
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildTypes {
        getByName("release") { applicationIdSuffix = ".stable" }
        getByName("debug") { applicationIdSuffix = ".contacttest" }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    if (vkAppId != null) implementation("com.vk:android-sdk-core:4.0.1")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("io.github.kyant0:backdrop:1.0.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("junit:junit:4.13.2")
}
