package team.mke.utils.ktor.server.pagination

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.OpenApiDoc
import io.ktor.openapi.OpenApiInfo
import io.ktor.openapi.ReferenceOr
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.OpenApiDocSource
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.json.Json
import team.mke.utils.ktor.openapi.schema

@OptIn(ExperimentalKtorApi::class)
class PaginationOpenApiTests : StringSpec({

    "pagination DSL attaches query parameter p and PaginationDataSchema builds from annotations" {
        testApplication {
            application {
                routing {
                    swaggerUI("/swagger") {
                        remotePath = "openapi.json"
                        info = OpenApiInfo("Pagination API", "1.0.0")
                        source = OpenApiDocSource.Routing(ContentType.Application.Json)
                        schema("PaginationData", PaginationDataSchema<Any?>())
                    }
                    get("/items") {
                        call.respond(HttpStatusCode.OK)
                    }.describe {
                        pagination<Long>(
                            filedName = "id",
                            min = 5,
                            max = 50,
                            default = 10,
                            sortableFields = listOf("id", "createdAt"),
                        )
                    }
                }
            }

            val res = client.get("/swagger/openapi.json")
            res.status shouldBe HttpStatusCode.OK
            val text = res.bodyAsText()
            val doc = Json.decodeFromString<OpenApiDoc>(text)
            val componentSchema = doc.components!!.schemas!!["PaginationData"]!!
            componentSchema.properties!!.keys shouldBe setOf(
                "count",
                "lastEntity",
                "lastSortedValue",
                "sortBy",
                "sort",
            )
            (componentSchema.properties!!["lastEntity"] as ReferenceOr.Value).value.type shouldBe null

            val getOp = (doc.paths["/items"] as ReferenceOr.Value).value.get!!
            val pParam = (getOp.parameters!!.single() as ReferenceOr.Value).value
            pParam.name shouldBe "p"
            text shouldContain "Доступные поля для сортировки"
        }
    }
})
