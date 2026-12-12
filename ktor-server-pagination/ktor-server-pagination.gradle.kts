plugins {
    `convention-kmp`
    alias(libs.plugins.kotlinx.serialization)
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlinx.serialization.core)
                api(libs.ktor.openapi.schema)
            }
        }

        jvmMain {
            dependencies {
                implementation(projects.locale)
                implementation(projects.json)
                implementation(projects.ktorExtensionsJson)

                implementation(libs.kotlinx.serialization.json)
                implementation(libs.ktor.server.core)
                api(libs.ktor.server.routing.openapi)
                implementation(libs.raysmith.utils)
            }
        }

        jvmTest {
            dependencies {
                implementation(projects.ktorOpenapi)
                implementation(libs.kotest)
                implementation(libs.ktor.server.test.host)
                implementation(libs.ktor.server.swagger)
                implementation(libs.log4j.slf4j2.impl)
            }
        }
    }
}