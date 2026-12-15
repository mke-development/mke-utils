package team.mke.utils.ktor.openapi

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchema.SchemaType
import io.ktor.openapi.JsonType
import io.ktor.openapi.OpenApiDoc
import io.ktor.openapi.OpenApiInfo
import io.ktor.openapi.ReferenceOr
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.OpenApiDocSource
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import team.mke.utils.model.ErrorDTO
import team.mke.utils.model.OptionValue
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.reflect.typeOf
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Serializable
@SerialName("SampleTypesDTO")
data class SampleTypesDTO(
    @Contextual val date: LocalDate,
    @Contextual val time: LocalTime,
    @Contextual val createdAt: ZonedDateTime,
    @Contextual val amount: BigDecimal,
    val ttl: Duration,
    @Contextual val nullableDate: LocalDate? = null,
    @JsonSchema.Default("null")
    val optionalNote: String? = null,
)

@Serializable
enum class UploadKind {
    @SerialName("avatar")
    AVATAR,
    @SerialName("document")
    DOCUMENT,
}

@Serializable
data class UploadMeta(val comment: String)

data class UploadForm(
    @JsonSchema.Description("Название файла")
    @SerialName("file_name")
    val fileName: String,

    @JsonSchema.Description("Тип файла")
    val kind: UploadKind,

    @JsonSchema.Description("Содержимое")
    val content: ByteArray,

    @JsonSchema.Description("Доп. метаданные")
    val meta: UploadMeta? = null,

    @JsonSchema.Description("Скрытое поле")
    @JsonSchema.Ignore
    val ignored: String = "",

    @JsonSchema.Description("Транзиентное поле")
    @Transient
    val internalFlag: Boolean = false,
)

@OptIn(ExperimentalKtorApi::class)
class OpenApiTests : StringSpec({

    "MkeJsonSchemaInference resolves @Contextual types, BigDecimal format and ErrorDTO" {
        val inference = mkeJsonSchemaInference()

        val sampleSchema = inference.buildSchema(typeOf<SampleTypesDTO>())
        val props = sampleSchema.properties!!

        (props["date"] as ReferenceOr.Value).value.let {
            it.type shouldBe JsonType.STRING
            it.format shouldBe "yyyy-MM-dd"
        }
        (props["time"] as ReferenceOr.Value).value.let {
            it.type shouldBe JsonType.STRING
            it.format shouldBe "HH:mm:ss"
        }
        (props["createdAt"] as ReferenceOr.Value).value.let {
            it.type shouldBe JsonType.STRING
            it.format shouldBe "yyyy-MM-ddTHH:mm:ss+hh:mm"
        }
        (props["amount"] as ReferenceOr.Value).value.let {
            it.type shouldBe JsonType.NUMBER
            it.format shouldBe "#.########"
        }
        (props["ttl"] as ReferenceOr.Value).value.let {
            it.type shouldBe JsonType.STRING
            it.format shouldBe "Duration ISO-8601"
        }
        (props["nullableDate"] as ReferenceOr.Value).value.let {
            it.type shouldBe SchemaType.AnyOf(listOf(JsonType.STRING, JsonType.NULL))
            it.format shouldBe "yyyy-MM-dd"
        }

        val optionSchema = inference.buildSchema(typeOf<OptionValue<BigDecimal>>())
        (optionSchema.properties!!["value"] as ReferenceOr.Value).value.let {
            it.type shouldBe SchemaType.AnyOf(listOf(JsonType.NUMBER, JsonType.NULL))
            it.format shouldBe "#.########"
        }

        val errorSchema = inference.buildSchema(typeOf<ErrorDTO>())
        errorSchema.required!! shouldContainAll listOf("message", "description", "path", "method", "timestamp")
        (errorSchema.properties!!["timestamp"] as ReferenceOr.Value).value.let {
            it.type shouldBe JsonType.STRING
            it.format shouldBe "yyyy-MM-ddTHH:mm:ss+hh:mm"
        }
    }

    "multipart generates schema and encodings from KClass" {
        val operation = io.ktor.openapi.Operation.build(mkeJsonSchemaInference()) {
            requestBody {
                required = true
                multipart<UploadForm>()
            }
        }
        val body = (operation.requestBody as ReferenceOr.Value).value
        val media = body.content!![ContentType.MultiPart.FormData]!!
        val schema = (media.schema as ReferenceOr.Value).value

        schema.type shouldBe JsonType.OBJECT
        schema.required!! shouldContainAll listOf("file_name", "kind", "content")
        schema.properties!!.keys shouldBe setOf("file_name", "kind", "content", "meta")

        (schema.properties!!["content"] as ReferenceOr.Value).value.format shouldBe "binary"
        media.encoding!!["file_name"]!!.contentType shouldBe ContentType.Text.Plain
        media.encoding!!["kind"]!!.contentType shouldBe ContentType.Text.Plain
        media.encoding!!["content"]!!.contentType shouldBe ContentType.Application.OctetStream
        media.encoding!!["meta"]!!.contentType shouldBe ContentType.Application.Json
    }

    "swaggerUI serves generated OpenAPI 3.1.1 in both JSON and YAML including examples with @Contextual types" {
        val sampleDto = SampleTypesDTO(
            date = LocalDate.of(2026, 12, 12),
            time = LocalTime.of(10, 20, 30),
            createdAt = ZonedDateTime.parse("2026-12-12T10:20:30+03:00"),
            amount = BigDecimal("12.34"),
            ttl = 5.seconds,
        )

        testApplication {
            application {
                installOpenApiSchemaInference()
                routing {
                    swaggerUI("/swagger-json") {
                        remotePath = "openapi.json"
                        info = OpenApiInfo("Test API", "1.0.0")
                        source = OpenApiDocSource.Routing(ContentType.Application.Json)
                    }
                    swaggerUI("/swagger-yaml") {
                        remotePath = "openapi.yaml"
                        info = OpenApiInfo("Test API", "1.0.0")
                        source = OpenApiDocSource.Routing(ContentType.Application.Yaml)
                    }
                    get("/sample") {
                        call.respond(HttpStatusCode.OK)
                    }.describe {
                        responses {
                            ok {
                                body<SampleTypesDTO> {
                                    example("sample", sampleDto)
                                }
                            }
                            notFound {
                                body<ErrorDTO>()
                            }
                        }
                    }
                    post("/upload") {
                        call.respond(HttpStatusCode.Created)
                    }.describe {
                        requestBody {
                            multipart<UploadForm>()
                        }
                        responses { created() }
                    }
                }
            }

            val jsonResponse = client.get("/swagger-json/openapi.json")
            jsonResponse.status shouldBe HttpStatusCode.OK
            val jsonText = jsonResponse.bodyAsText()
            val doc = Json.decodeFromString<OpenApiDoc>(jsonText)
            doc.paths shouldContainKey "/sample"
            doc.paths shouldContainKey "/upload"
            doc.components!!.schemas!! shouldContainKey "SampleTypesDTO"
            doc.components!!.schemas!! shouldContainKey "ErrorDTO"
            jsonText shouldContain "12.34"

            val yamlResponse = client.get("/swagger-yaml/openapi.yaml")
            yamlResponse.status shouldBe HttpStatusCode.OK
            val yamlText = yamlResponse.bodyAsText()
            yamlText shouldContain "/sample:"
            yamlText shouldContain "SampleTypesDTO"
            yamlText shouldNotContain "Failed to resolve schema"
        }
    }
})
