import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val vkAppId = 54962022
android {
    namespace = "ru.zvonilka.prototype"
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "ru.zvonilka.prototype"
        minSdk = 29
        targetSdk = 35
        manifestPlaceholders["vkScheme"] = "vk$vkAppId"
        buildConfigField("String", "VK_CLIENT", "\"$vkAppId\"")
        versionCode = 51
        versionName = "0.12.23"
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

val vkAssets = layout.buildDirectory.dir("generated/vkAssets")
val prepareVkOcr by tasks.registering {
    val rev = "87416418657359cb625c412a48b6e1d6d41c29bd"
    inputs.property("revision",rev)
    outputs.dir(vkAssets)
    doLast {
        val dir = vkAssets.get().asFile.apply { mkdirs() }
        for (name in listOf("rus.traineddata","LICENSE")) {
            val file = dir.resolve(if(name=="LICENSE") "tessdata-LICENSE.txt" else name)
            URI.create("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/$rev/$name").toURL().openStream().use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
        }
        check(dir.resolve("rus.traineddata").length() > 1000000)
    }
}
android.sourceSets["main"].assets.srcDir(vkAssets)
tasks.named("preBuild").configure { dependsOn(prepareVkOcr) }

dependencies {
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("io.github.kyant0:backdrop:1.0.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("junit:junit:4.13.2")
}
