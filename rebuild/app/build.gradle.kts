plugins {
    kotlin("multiplatform")
    id("com.android.application")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}
kotlin {
    jvmToolchain(17)
    androidTarget()
    jvm("desktop")
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            implementation(compose.material3)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        androidMain.dependencies { implementation("androidx.activity:activity-compose:1.10.1") }
        getByName("desktopMain").dependencies { implementation(compose.desktop.currentOs) }
        for (name in listOf("androidMain","desktopMain")) getByName(name).apply {
            kotlin.srcDir("src/jvmShared/kotlin")
            dependencies { implementation("com.google.code.gson:gson:2.11.0") }
        }
    }
}
android {
    namespace="yuedu.app"; compileSdk=35
    defaultConfig { applicationId="dev.personal.yuedu"; minSdk=26; targetSdk=35; versionCode=3; versionName="0.3" }
    compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
}
compose.desktop { application { mainClass="yuedu.app.MainKt" } }
