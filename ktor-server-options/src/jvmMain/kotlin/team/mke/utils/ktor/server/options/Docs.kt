package team.mke.utils.ktor.server.options

import io.ktor.http.HttpMethod
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import io.ktor.openapi.MediaType
import io.ktor.openapi.ReferenceOr
import io.ktor.openapi.RequestBody
import io.ktor.openapi.Response
import io.ktor.openapi.Responses
import kotlinx.serialization.SerializationException
import team.mke.utils.ktor.openapi.Method
import team.mke.utils.ktor.openapi.OpenApiRouteBlock
import team.mke.utils.ktor.openapi.example
import team.mke.utils.ktor.openapi.ok
import team.mke.utils.model.OptionValue
import kotlin.reflect.typeOf

abstract class OptionMethodImpl : Method {
    var generator: Pair<OpenApiRouteBlock, OpenApiRouteBlock>? = null

    @get:JvmName("t")
    @set:JvmName("t")
    var test: OpenApiRouteBlock? = null

    var tags = setOf(OptionTag)
    var setupGet: OpenApiRouteBlock = {}
    var setupPut: OpenApiRouteBlock = {}
    var setupTest: OpenApiRouteBlock = {}

    inline fun <reified T : Any?> Response.Builder.bodyFromSchemaOrType(
        schema: JsonSchema?,
        noinline block: MediaType.Builder.() -> Unit = {},
    ) {
        val resolvedSchema = if (schema != null) {
            JsonSchema(
                title = schema.title?.let { "OptionValue<$it>" } ?: "OptionValue",
                description = "Представляет значение опции",
                type = JsonType.OBJECT,
                properties = mapOf("value" to ReferenceOr.Value(schema)),
            )
        } else {
            try {
                buildSchema(typeOf<OptionValue<T>>())
            } catch (_: SerializationException) {
                JsonSchema(
                    title = "OptionValue",
                    description = "Представляет значение опции",
                    type = JsonType.OBJECT,
                    properties = mapOf("value" to ReferenceOr.Value(JsonSchema(description = "Значение опции"))),
                )
            }
        }
        content {
            this.schema = resolvedSchema
            block()
        }
    }

    inline fun <reified T : Any?> RequestBody.Builder.bodyFromSchemaOrType(
        schema: JsonSchema?,
        noinline block: MediaType.Builder.() -> Unit = {},
    ) {
        val resolvedSchema = schema ?: try {
            buildSchema(typeOf<T>())
        } catch (_: SerializationException) {
            JsonSchema(description = "Значение опции")
        }
        content {
            this.schema = resolvedSchema
            block()
        }
    }

    @JvmName("generateF")
    inline fun <reified T : Any?> generate(
        name: String,
        responseExample: Pair<String, T>,
        requestExample: Pair<String, T>,
        summary: String? = null,
        crossinline setupGet: OpenApiRouteBlock = { this@OptionMethodImpl.setupGet(this) },
        crossinline setupPut: OpenApiRouteBlock = { this@OptionMethodImpl.setupPut(this) },
        tags: Set<String> = this.tags,
        schema: JsonSchema? = null,
        crossinline response: Responses.Builder.(method: HttpMethod) -> Unit = {},
    ) {
        val getBlock: OpenApiRouteBlock = {
            description = "Возвращает $name"
            this.summary = summary
            tags.forEach { tag(it) }

            responses {
                ok {
                    bodyFromSchemaOrType<T>(schema) {
                        example(responseExample.first, OptionValue(responseExample.second))
                    }
                }
                response(HttpMethod.Get)
            }

            setupGet()
        }

        val putBlock: OpenApiRouteBlock = {
            description = "Устанавливает $name"
            this.summary = summary
            tags.forEach { tag(it) }

            requestBody {
                required = true
                bodyFromSchemaOrType<T>(schema) {
                    example(requestExample.first, requestExample.second)
                }
            }

            responses {
                ok()
                response(HttpMethod.Put)
            }

            setupPut()
        }

        generator = getBlock to putBlock
    }

    @JvmName("testF")
    inline fun <reified T : Any?> test(
        description: String,
        requestExample: Pair<String, T>,
        crossinline setup: OpenApiRouteBlock = { this@OptionMethodImpl.setupTest(this) },
        tags: Set<String> = this.tags,
        schema: JsonSchema? = null,
        crossinline response: Responses.Builder.(method: HttpMethod) -> Unit = {},
    ) {
        test = {
            this.description = description
            tags.forEach { tag(it) }

            requestBody {
                required = true
                bodyFromSchemaOrType<T>(schema) {
                    example(requestExample.first, requestExample.second)
                }
            }

            responses {
                ok()
                response(HttpMethod.Post)
            }

            setup()
        }
    }

    override val Get get() = generator!!.first
    override val Put get() = generator!!.second

    override val Test get() = test
}
