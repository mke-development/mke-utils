package team.mke.utils.ktor.openapi

import io.ktor.http.ContentType
import io.ktor.openapi.Encoding
import io.ktor.openapi.GenericElement
import io.ktor.openapi.GenericElementString
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchema.SchemaType
import io.ktor.openapi.JsonType
import io.ktor.openapi.ReferenceOr
import io.ktor.openapi.RequestBody
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import team.mke.utils.serialization.getSerialName
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation

/**
 * Configures a `multipart/form-data` [RequestBody] by reflecting over [T] properties annotated with
 * `@JsonSchema.Description` (excluding `@JsonSchema.Ignore` and `@Transient`).
 */
inline fun <reified T : Any> RequestBody.Builder.multipart(
    overwrites: List<TypeOverwrite> = TypeOverwrites.Default,
) = multipart(T::class, overwrites)

/**
 * Configures a `multipart/form-data` [RequestBody] by reflecting over [clazz] properties annotated with
 * `@JsonSchema.Description` (excluding `@JsonSchema.Ignore` and `@Transient`).
 */
@OptIn(ExperimentalStdlibApi::class)
fun RequestBody.Builder.multipart(
    clazz: KClass<*>,
    overwrites: List<TypeOverwrite> = TypeOverwrites.Default,
) {
    val classRequired = clazz.findAnnotation<JsonSchema.Required>()?.value?.toSet()
    val properties = linkedMapOf<String, ReferenceOr<JsonSchema>>()
    val requiredFields = mutableListOf<String>()
    val encodings = linkedMapOf<String, Encoding>()

    clazz.declaredMemberProperties
        .filter {
            it.hasAnnotation<JsonSchema.Description>() &&
                !it.hasAnnotation<JsonSchema.Ignore>() &&
                !it.hasAnnotation<Transient>()
        }
        .forEach { prop ->
            val serialName = prop.getSerialName()
            val propSchema = prop.toMultipartSchema(overwrites)
            properties[serialName] = ReferenceOr.Value(propSchema)

            val isRequired = if (classRequired != null && classRequired.isNotEmpty()) {
                serialName in classRequired
            } else {
                !prop.returnType.isMarkedNullable
            }
            if (isRequired) {
                requiredFields += serialName
            }

            encodings[serialName] = Encoding(contentType = prop.multipartContentType(propSchema.format))
        }

    ContentType.MultiPart.FormData {
        schema = JsonSchema(
            title = clazz.documentationName,
            type = JsonType.OBJECT,
            properties = properties,
            required = requiredFields.takeIf { it.isNotEmpty() },
        )
        encodings.forEach { (name, enc) -> encoding(name, enc) }
    }
}

@OptIn(ExperimentalStdlibApi::class)
private fun KProperty1<*, *>.toMultipartSchema(overwrites: List<TypeOverwrite>): JsonSchema {
    val classifierClass = returnType.classifier as? KClass<*>
    val isBinary = classifierClass == ByteArray::class
    val baseType = jsonType()
    val schemaType: SchemaType = if (returnType.isMarkedNullable) {
        SchemaType.AnyOf(listOf(baseType, JsonType.NULL))
    } else {
        baseType
    }

    val enumValues = findAnnotation<JsonSchema.Enum>()?.value
        ?.map(::parseJsonLiteralOrString)
        ?.takeIf { it.isNotEmpty() }
        ?: classifierClass?.java?.takeIf { it.isEnum }?.enumConstants?.map {
            val name = (it as Enum<*>).getSerialName()
            GenericElementString(name)
        }

    val exampleValues = findAnnotation<JsonSchema.Example>()?.value
        ?.mapNotNull(::parseJsonLiteralOrString)

    val raw = JsonSchema(
        type = schemaType,
        title = findAnnotation<JsonSchema.Title>()?.value
            ?: classifierClass?.findAnnotation<JsonSchema.Title>()?.value,
        description = findAnnotation<JsonSchema.Description>()?.value,
        format = findAnnotation<JsonSchema.Format>()?.value ?: if (isBinary) "binary" else null,
        deprecated = true.takeIf { hasAnnotation<Deprecated>() || hasAnnotation<JsonSchema.DeprecatedSchema>() },
        default = findAnnotation<JsonSchema.Default>()?.value?.let(::parseJsonLiteralOrString),
        example = exampleValues?.singleOrNull(),
        examples = exampleValues?.takeIf { it.size > 1 },
        enum = enumValues,
        minLength = findAnnotation<JsonSchema.MinLength>()?.value,
        maxLength = findAnnotation<JsonSchema.MaxLength>()?.value,
        pattern = findAnnotation<JsonSchema.Pattern>()?.value,
        minimum = findAnnotation<JsonSchema.Minimum>()?.takeIf { !it.exclusive }?.value,
        exclusiveMinimum = findAnnotation<JsonSchema.Minimum>()?.takeIf { it.exclusive }?.value,
        maximum = findAnnotation<JsonSchema.Maximum>()?.takeIf { !it.exclusive }?.value,
        exclusiveMaximum = findAnnotation<JsonSchema.Maximum>()?.takeIf { it.exclusive }?.value,
    )

    val overwrite = overwrites.firstOrNull { it.matches(classifierClass) }
    val withOverwrite = overwrite?.transform?.invoke(raw) ?: raw
    return findAnnotation<JsonSchema.Format>()?.value?.let { explicitFormat ->
        withOverwrite.copy(format = explicitFormat)
    } ?: withOverwrite
}

private fun KProperty1<*, *>.multipartContentType(format: String?): ContentType {
    val kClass = returnType.classifier as? KClass<*>
    return when {
        kClass == ByteArray::class || format == "binary" -> ContentType.Application.OctetStream
        kClass in PLAIN_TEXT_TYPES || kClass?.java?.isEnum == true -> ContentType.Text.Plain
        else -> ContentType.Application.Json
    }
}

private val PLAIN_TEXT_TYPES = setOf(
    String::class,
    Int::class,
    Long::class,
    Short::class,
    Byte::class,
    Double::class,
    Float::class,
    Boolean::class,
)

private fun parseJsonLiteralOrString(raw: String): GenericElement? =
    try {
        Json.parseToJsonElement(raw).toGenericElement()
    } catch (_: Exception) {
        GenericElementString(raw)
    }
