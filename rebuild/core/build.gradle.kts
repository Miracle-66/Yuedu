plugins { kotlin("multiplatform"); id("com.android.library"); id("app.cash.sqldelight") version "2.1.0" }
kotlin {
    jvmToolchain(17)
    androidTarget()
    jvm("desktop")
    for (name in listOf("androidMain","desktopMain")) {
        sourceSets.getByName(name).apply {
            kotlin.srcDir("src/jvmShared/kotlin")
            kotlin.srcDir("src/jvmStore/kotlin")
            dependencies {
                implementation("com.google.code.gson:gson:2.11.0")
                implementation("com.google.re2j:re2j:1.8")
            }
        }
    }
    sourceSets.getByName("androidMain").dependencies {
        implementation("app.cash.sqldelight:android-driver:2.1.0")
    }
    sourceSets.getByName("desktopMain").dependencies {
        implementation("app.cash.sqldelight:sqlite-driver:2.1.0")
    }
    sourceSets.getByName("desktopTest").dependencies {
        implementation(kotlin("test"))
        implementation("app.cash.sqldelight:sqlite-driver:2.1.0")
    }
}
sqldelight {
    databases {
        create("LibraryDatabase") { packageName.set("yuedu.db") }
    }
}
android {
    namespace="yuedu.core"; compileSdk=35
    defaultConfig { minSdk=26 }
    compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
}
tasks.withType<Test>().configureEach { jvmArgs("-Dfile.encoding=UTF-8") }
