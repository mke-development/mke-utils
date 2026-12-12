plugins {
    `convention-kmp`
    alias(libs.plugins.kotlinx.serialization)
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlinx.serialization.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.raysmith.utils)
                api(libs.ktor.openapi.schema)
                api(libs.ktor.http)
            }
        }

        jvmMain {
            dependencies {
                implementation(libs.kotlin.reflect)
            }
        }
    }
}
