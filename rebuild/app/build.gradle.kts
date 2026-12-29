import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
            implementation(compose.components.resources)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.10.1")
            implementation("androidx.camera:camera-core:1.4.2")
            implementation("androidx.camera:camera-camera2:1.4.2")
            implementation("androidx.camera:camera-lifecycle:1.4.2")
            implementation("androidx.camera:camera-view:1.4.2")
        }
        getByName("desktopMain").dependencies { implementation(compose.desktop.currentOs) }
        getByName("desktopTest").dependencies { implementation(kotlin("test")) }
        for (name in listOf("androidMain","desktopMain")) getByName(name).apply {
            kotlin.srcDir("src/jvmShared/kotlin")
            dependencies {
                implementation("com.google.code.gson:gson:2.11.0")
                implementation("com.google.zxing:core:3.5.3")
            }
        }
    }
}
android {
    namespace="yuedu.app"; compileSdk=35
    defaultConfig { applicationId="dev.personal.yuedu"; minSdk=26; targetSdk=35; versionCode=10; versionName="0.10" }
    compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
}
compose.desktop { application {
    mainClass="yuedu.app.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Msi)
        packageName="Yuedu"
        packageVersion="0.10.0"
        includeAllModules=true
        windows { shortcut=true; menuGroup="Yuedu"; dirChooser=true; perUserInstall=true }
    }
    buildTypes.release.proguard { isEnabled=false }
} }
compose.resources { packageOfResClass = "yuedu.assets" }
