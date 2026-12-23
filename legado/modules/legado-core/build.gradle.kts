plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

dependencies {
    // Kotlin
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlinx.coroutines.core)

    // HTTP
    implementation(libs.okhttp)

    // HTML/XML parsing
    implementation(libs.jsoup)
    implementation(libs.jsoupxpath)

    // JSON
    implementation(libs.gson)
    implementation(libs.json.path)

    // JS engine
    implementation(libs.mozilla.rhino)

    // Crypto
    implementation(libs.hutool.crypto)

    // Text processing
    implementation(libs.commons.text)

    // Test
    testImplementation("org.jetbrains.kotlin:kotlin-test")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
