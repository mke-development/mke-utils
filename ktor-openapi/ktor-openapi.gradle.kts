plugins {
    `convention-kmp`
    alias(libs.plugins.kotlinx.serialization)
}

kotlin {
    sourceSets {
        jvmMain {
            dependencies {
                api(libs.ktor.openapi.schema)
                api(libs.ktor.server.routing.openapi)

                implementation(projects.serialization)
                implementation(projects.json)

                implementation(libs.ktor.http)
                implementation(libs.ktor.server.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kotlin.reflect)
            }
        }

        jvmTest {
            dependencies {
                implementation(projects.model)
                implementation(libs.kotest)
                implementation(libs.ktor.server.test.host)
                implementation(libs.ktor.server.contentNegotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.ktor.server.swagger)
                implementation(libs.log4j.slf4j2.impl)
            }
        }
    }
}