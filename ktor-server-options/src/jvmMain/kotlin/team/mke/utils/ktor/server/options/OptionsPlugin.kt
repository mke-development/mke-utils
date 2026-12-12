package team.mke.utils.ktor.server.options

import io.ktor.http.*
import io.ktor.openapi.AdditionalProperties
import io.ktor.openapi.ExampleObject
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import io.ktor.openapi.ReferenceOr
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.Logger
import ru.raysmith.utils.letIf
import team.mke.utils.crashinterceptor.CrashInterceptor
import team.mke.utils.ktor.openapi.OpenApiRouteBlock
import team.mke.utils.ktor.openapi.forbidden
import team.mke.utils.ktor.openapi.notFound
import team.mke.utils.ktor.openapi.ok
import team.mke.utils.ktor.openapi.schema
import team.mke.utils.ktor.openapi.toGenericElement
import team.mke.utils.ktor.server.ext.respondError
import team.mke.utils.model.ErrorDTO
import team.mke.utils.safe

class OptionsPluginConfiguration {
    var path = "/options"
    var json: Json = team.mke.utils.json.json
    var crashInterceptor: CrashInterceptor<*>? = null
    var logger: Logger? = null

    companion object {
        internal const val verificationKeysWhiteListKey = "verificationKeysWhiteList"

        private val anyOptionValueMapSchema = JsonSchema(
            type = JsonType.OBJECT,
            additionalProperties = AdditionalProperties.PSchema(
                ReferenceOr.Value(
                    JsonSchema(
                        title = "OptionValue",
                        description = "Представляет значение опции",
                        type = JsonType.OBJECT,
                        properties = mapOf(
                            "value" to ReferenceOr.Value(JsonSchema(description = "Значение")),
                        ),
                    )
                )
            ),
        )
    }

    var getDocsSetup: OpenApiRouteBlock = {}
    var getDocs: OpenApiRouteBlock = {
        description = "Возвращает запрошенные настройки"
        tag(OptionTag)

        parameters {
            query("keys") {
                required = true
                schema<List<String>>()
                toGenericElement(listOf("foo", "bar"), kotlin.reflect.typeOf<List<String>>(), json)?.let {
                    example("Список ключей", ExampleObject(value = it))
                }
            }
        }

        responses {
            ok {
                content {
                    schema = anyOptionValueMapSchema
                    val sample = JsonObject(
                        mapOf(
                            "foo" to JsonObject(mapOf("value" to JsonPrimitive(1))),
                            "bar" to JsonObject(mapOf("value" to JsonPrimitive(true))),
                        )
                    ).toGenericElement()
                    if (sample != null) {
                        example("Список настроек", ExampleObject(value = sample))
                    }
                }
            }
            notFound {
                description = "Ключ не найден"
            }
            forbidden {
                description = "Отсутствуют права доступа к одному или нескольким ключам"
            }
        }

        getDocsSetup()
    }

    var putDocsSetup: OpenApiRouteBlock = {}
    val putDocs: OpenApiRouteBlock = {
        description = "Устанавливает настройки."
        tag(OptionTag)

        requestBody {
            required = true
            description = """
                Список ключей и значений. Дополнительно можно передать:
                - `$verificationKeysWhiteListKey` - Список ключей по которым будет выполнен триггер на валидацию. По умолчанию — все ключи.
                Пример: в настройке интеграции, когда есть ключи login и password и идентичные триггеры с валидацией подключения, 
                при обновлении данных, сначала будет произведена попытка авторизации с новым логином и старым паролем, что приведет к ошибке.
                При указании `$verificationKeysWhiteListKey=password`, триггер будет вызван только один раз после сохранения нового логина. 
            """.trimIndent()

            content {
                schema = JsonSchema(
                    type = JsonType.OBJECT,
                    additionalProperties = AdditionalProperties.Allowed(true),
                )

                val sample = JsonObject(
                    mapOf(
                        "foo" to JsonPrimitive(2),
                        "bar" to JsonPrimitive(false),
                    )
                ).toGenericElement()
                example("Список ключей", ExampleObject(value = sample))
            }
        }

        responses {
            ok {
                content {
                    schema = anyOptionValueMapSchema
                    val sample = JsonObject(
                        mapOf(
                            "foo" to JsonObject(mapOf("value" to JsonPrimitive(1))),
                            "bar" to JsonObject(mapOf("value" to JsonPrimitive(true))),
                        )
                    ).toGenericElement()
                    if (sample != null) {
                        example("Список измененных настроек", ExampleObject(value = sample))
                    }
                }
            }
            notFound {
                description = "Ключ не найден"
            }
            forbidden {
                description = "Отсутствуют права доступа к одному или нескольким ключам"
            }
        }

        putDocsSetup()
    }

    internal var configuration: context(OptionsPluginConfiguration, Route) OptionsRoutingContext.() -> Unit = {}

    fun routes(block: context(OptionsPluginConfiguration, Route) OptionsRoutingContext.() -> Unit) {
        configuration = block
    }
}

@OptIn(ExperimentalKtorApi::class)
fun Route.configureOptions(configuration: OptionsPluginConfiguration.() -> Unit = {}) {
    val config = OptionsPluginConfiguration().apply(configuration)
    check(config.crashInterceptor != null) { "CrashInterceptor should be provided" }

    route(config.path) {
        fun RoutingContext.errorDTO(key: String, method: HttpMethod) = ErrorDTO(
            description = "Key '$key' not found in options",
            path = call.request.path() + config.path.letIf({ !it.startsWith("/") }) { "/$it" },
            method = method
        )

        val context = OptionsRoutingContext()
        config.configuration.invoke(config, this, context)

        get {
            val keys = call.parameters.getAll("keys") ?: emptyList()

            val result = mutableMapOf<String, JsonElement>()
            for (key in keys) {
                val handler = OptionHandler.registered[key] ?: run {
                    call.respond(HttpStatusCode.NotFound, errorDTO(key, HttpMethod.Get))
                    return@get
                }
                if (handler.checkAccess != null && !handler.checkAccess.invoke(call)) {
                    call.respondError(
                        message = "Доступ запрещен",
                        description = "Access denied for option '$key'",
                        status = HttpStatusCode.Forbidden
                    )
                    return@get
                }
                result[key] = handler.encodeToJsonElement()
            }

            call.respond(JsonObject(result))
        }.describe(config.getDocs)

        put {
            val text = call.receiveText()
            val verificationKeysWhiteList = mutableListOf<String>()
            val options = config.json.decodeFromString<JsonObject>(text).map { (key, value) ->
                when (key) {
                    OptionsPluginConfiguration.verificationKeysWhiteListKey -> {
                        check(value is JsonArray) { "$key should be json array" }
                        verificationKeysWhiteList.addAll(value.map {
                            check(it is JsonPrimitive) { "${key}'s entries should be primitive" }
                            it.content
                        })
                        null
                    }
                    else -> {
                        OptionHandler.registered[key]?.let { handler ->
                            key to if (value is JsonNull) null else handler.decodeFromJsonElement(value)
                        } ?: run {
                            call.respond(HttpStatusCode.NotFound, errorDTO(key, HttpMethod.Put))
                            return@put
                        }
                    }
                }
            }.filterNotNull().toMap()

            for ((key, _) in options) {
                val handler = OptionHandler.registered[key]!!
                if (handler.checkAccess != null && !handler.checkAccess.invoke(call)) {
                    call.respondError(
                        message = "Доступ запрещен",
                        description = "Access denied for option '$key'",
                        status = HttpStatusCode.Forbidden
                    )
                    return@put
                }
            }

            val rollbackData = options.map { (key, _) ->
                key to OptionHandler.registered[key]!!.get().value
            }.toMap()

            try {
                val updated = mutableMapOf<String, Any?>()

                val result = JsonObject(
                    options.map { (key, newValue) ->
                        OptionHandler.registered[key]!!.let { handler ->
                            val shouldBeVerified = verificationKeysWhiteList.isEmpty() || verificationKeysWhiteList.contains(key)
                            if (handler.setValue(newValue, shouldBeVerified = shouldBeVerified)) {
                                updated[key] = newValue
                            }
                            key to handler.encodeToJsonElement()
                        }
                    }.toMap()
                )

                safe(config.crashInterceptor!!, config.logger ?: environment.log) {
                    val updates = mutableListOf<suspend (newValue: Any?) -> Unit>()
                    updated.forEach { (key, newValue) ->
                        OptionHandler.registered[key]?.let { handler ->
                            if (handler.onUpdate !in updates) {
                                updates.add(handler.onUpdate)
                                handler.onUpdate(newValue)
                            }
                        }
                    }
                }

                call.respond(result)
            } catch (e: Exception) {
                safe(config.crashInterceptor!!, config.logger ?: environment.log) {
                    rollbackData.forEach { (key, value) ->
                        OptionHandler.registered[key]?.setValue(value, shouldBeVerified = false)
                    }
                }
                throw e
            }
        }.describe(config.putDocs)
    }
}
