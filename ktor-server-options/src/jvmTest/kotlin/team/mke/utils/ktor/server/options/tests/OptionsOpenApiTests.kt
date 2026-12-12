package team.mke.utils.ktor.server.options.tests

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.OpenApiDoc
import io.ktor.openapi.OpenApiInfo
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.routing.openapi.OpenApiDocSource
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import ru.raysmith.exposedoption.getOrNull
import ru.raysmith.exposedoption.option
import team.mke.utils.crashinterceptor.impl.TestCrashInterceptor
import team.mke.utils.ktor.openapi.installOpenApiSchemaInference
import team.mke.utils.ktor.server.options.OptionMethodImpl
import team.mke.utils.ktor.server.options.configureOptions
import kotlin.time.Duration

private var docFoo by option<String?>("docFoo", Duration.INFINITE) { getOrNull() }

class OptionsOpenApiTests : StringSpec({

    val docs = object : OptionMethodImpl() {}.apply {
        generate<String?>("тестовую опцию", "example" to "val", "example" to "val")
        test<String?>("Проверка тестовой опции", "example" to "val")
    }

    "OpenAPI spec is generated for options routes in JSON and YAML" {
        testApplication {
            application {
                install(ContentNegotiation) {
                    json(team.mke.utils.json.json)
                }
                installOpenApiSchemaInference()

                routing {
                    swaggerUI("/swagger-json") {
                        remotePath = "openapi.json"
                        info = OpenApiInfo("Options API", "1.0.0")
                        source = OpenApiDocSource.Routing(ContentType.Application.Json)
                    }
                    swaggerUI("/swagger-yaml") {
                        remotePath = "openapi.yaml"
                        info = OpenApiInfo("Options API", "1.0.0")
                        source = OpenApiDocSource.Routing(ContentType.Application.Yaml)
                    }
                    configureOptions {
                        crashInterceptor = TestCrashInterceptor
                        routes {
                            setup<String?>(::docFoo, docs, test = { })
                        }
                    }
                }
            }

            val jsonRes = client.get("/swagger-json/openapi.json")
            jsonRes.status shouldBe HttpStatusCode.OK
            val jsonText = jsonRes.bodyAsText()
            jsonText shouldNotContain "Failed to resolve schema"
            val doc = Json.decodeFromString<OpenApiDoc>(jsonText)
            doc.paths shouldContainKey "/options"
            doc.paths shouldContainKey "/options/docFoo"
            doc.paths shouldContainKey "/options/docFoo/test"

            val yamlRes = client.get("/swagger-yaml/openapi.yaml")
            yamlRes.status shouldBe HttpStatusCode.OK
            yamlRes.bodyAsText() shouldNotContain "Failed to resolve schema"
        }
    }
})
