plugins {
    `convention-kmp`
    alias(libs.plugins.kotlinx.serialization)
}

kotlin {
    sourceSets {
        jvmMain {
            dependencies {
                api(libs.ktor.http)
                implementation(libs.raysmith.utils)
            }
        }
    }
}