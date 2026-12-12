package team.mke.utils.ktor.openapi

import io.ktor.http.HttpStatusCode
import io.ktor.openapi.Components
import io.ktor.openapi.ExampleObject
import io.ktor.openapi.GenericElement
import io.ktor.openapi.GenericElementSerializer
import io.ktor.openapi.GenericElementString
import io.ktor.openapi.GenericElementWrapper
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchemaInference
import io.ktor.openapi.JsonType
import io.ktor.openapi.MediaType
import io.ktor.openapi.OpenApiDocDsl
import io.ktor.openapi.Parameter
import io.ktor.openapi.RequestBody
import io.ktor.openapi.Response
import io.ktor.openapi.Responses
import io.ktor.openapi.jsonSchema
import io.ktor.server.routing.openapi.RouteOperationFunction
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.serializerOrNull
import kotlin.reflect.KCallable
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.starProjectedType
import kotlin.reflect.jvm.jvmName
import kotlin.reflect.typeOf

typealias OpenApiRouteBlock = RouteOperationFunction

fun Responses.Builder.ok(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.OK {
    description = "Успех"
    block()
}

fun Responses.Builder.created(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.Created {
    description = "Запись создана"
    block()
}

fun Responses.Builder.badRequest(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.BadRequest {
    description = "Неверные данные"
    block()
}

fun Responses.Builder.notFound(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.NotFound {
    description = "Сущность не найдена"
    block()
}

fun Responses.Builder.locked(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.Locked {
    description = "Изменение заблокировано другим запросом"
    block()
}

fun Responses.Builder.forbidden(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.Forbidden {
    description = "Отсутствуют необходимые права"
    block()
}

fun Responses.Builder.noContent(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.NoContent {
    description = "Нет данных для ответа"
    block()
}

fun Responses.Builder.unauthorized(block: Response.Builder.() -> Unit = {}) = HttpStatusCode.Unauthorized {
    description = "Авторизация не пройдена"
    block()
}

/**
 * Sets the media type [schema][MediaType.Builder.schema] inferred from [T].
 */
inline fun <reified T : Any> MediaType.Builder.schema() {
    schema = jsonSchema<T>()
}

/**
 * Configures default request body media types with schema inferred from [T].
 */
inline fun <reified T : Any> RequestBody.Builder.body(noinline block: MediaType.Builder.() -> Unit = {}) {
    content {
        schema = jsonSchema<T>()
        block()
    }
}

/**
 * Configures default response media types with schema inferred from [T].
 */
inline fun <reified T : Any> Response.Builder.body(noinline block: MediaType.Builder.() -> Unit = {}) {
    content {
        schema = jsonSchema<T>()
        block()
    }
}

/**
 * Sets the parameter [schema][Parameter.Builder.schema] inferred from [T].
 */
inline fun <reified T : Any> Parameter.Builder.schema() {
    schema = jsonSchema<T>()
}

/**
 * Adds a named [ExampleObject] encoded with [json] so that `@Contextual` types and YAML output are supported.
 */
inline fun <reified T> MediaType.Builder.example(
    name: String,
    value: T,
    summary: String? = null,
    description: String? = null,
    json: Json = team.mke.utils.json.json,
) {
    val element = toGenericElement(value, typeOf<T>(), json)
    example(name, ExampleObject(summary = summary, description = description, value = element))
}

/**
 * Registers a named schema in [OpenApiDocDsl.components].
 */
fun OpenApiDocDsl.schema(name: String, schema: JsonSchema) {
    val current = components ?: Components()
    components = current.copy(schemas = current.schemas.orEmpty() + (name to schema))
}

/**
 * Infers schema for [T] using [inference] and registers it in [OpenApiDocDsl.components].
 */
inline fun <reified T : Any> OpenApiDocDsl.schema(
    name: String = T::class.documentationName,
    inference: JsonSchemaInference = mkeJsonSchemaInference(),
) {
    schema(name, inference.jsonSchema<T>())
}

/**
 * Converts [value] of [type] to a format-agnostic [GenericElement] compatible with both JSON and YAML encoders.
 */
@Suppress("UNCHECKED_CAST")
fun toGenericElement(
    value: Any?,
    type: KType,
    json: Json = team.mke.utils.json.json,
): GenericElement? {
    if (value == null) return null
    if (value is GenericElement) return value
    if (value is String) return GenericElementString(value)

    val serializer = runCatching { json.serializersModule.serializerOrNull(type) }.getOrNull()
    if (serializer != null) {
        return json.encodeToJsonElement(serializer, value).toGenericElement()
    }

    return when (value) {
        is Boolean -> GenericElementWrapper(value, Boolean.serializer())
        is Int -> GenericElementWrapper(value, Int.serializer())
        is Long -> GenericElementWrapper(value, Long.serializer())
        is Double -> GenericElementWrapper(value, Double.serializer())
        is Float -> GenericElementWrapper(value, Float.serializer())
        is Short -> GenericElementWrapper(value, Short.serializer())
        is Byte -> GenericElementWrapper(value, Byte.serializer())
        is Enum<*> -> GenericElementString(value.name)
        is JsonElement -> value.toGenericElement()
        else -> null
    }
}

/**
 * Converts a [JsonElement] into a format-agnostic [GenericElement] that serializes cleanly to both JSON and YAML.
 */
fun JsonElement.toGenericElement(): GenericElement? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> when {
        isString -> GenericElementString(content)
        booleanOrNull != null -> GenericElementWrapper(boolean, Boolean.serializer())
        longOrNull != null -> GenericElementWrapper(long, Long.serializer())
        doubleOrNull != null -> GenericElementWrapper(double, Double.serializer())
        else -> GenericElementString(content)
    }
    is JsonArray -> GenericElementWrapper(
        map { it.toGenericElement() },
        ListSerializer(GenericElementSerializer().nullable),
    )
    is JsonObject -> GenericElementWrapper(
        mapValues { (_, v) -> v.toGenericElement() },
        MapSerializer(String.serializer(), GenericElementSerializer().nullable),
    )
}

val KClass<*>.documentationName: String
    get() = findAnnotation<JsonSchema.Title>()?.value
        ?: findAnnotation<SerialName>()?.value
        ?: serializerOrNull(starProjectedType)?.descriptor?.serialName
        ?: simpleName
        ?: jvmName

fun KCallable<*>.jsonType(): JsonType =
    findAnnotation<JsonSchema.Type>()?.value ?: when (val classifier = returnType.classifier as? KClass<*>) {
        String::class -> JsonType.STRING
        Int::class, Long::class, Short::class, Byte::class -> JsonType.INTEGER
        java.math.BigDecimal::class, Double::class, Float::class -> JsonType.NUMBER
        java.time.LocalDate::class, java.time.ZonedDateTime::class, java.time.LocalDateTime::class, java.time.LocalTime::class -> JsonType.STRING
        Boolean::class -> JsonType.BOOLEAN
        ByteArray::class -> JsonType.STRING
        List::class, Set::class -> JsonType.ARRAY
        else -> if (classifier?.java?.isEnum == true) JsonType.STRING else JsonType.OBJECT
    }
