package team.mke.utils.ktor.server.pagination

import io.ktor.openapi.GenericElementWrapper
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchema.SchemaType
import io.ktor.openapi.JsonSchemaInference
import io.ktor.openapi.JsonType
import io.ktor.openapi.KotlinxJsonSchemaInference
import io.ktor.openapi.ReferenceOr
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import ru.raysmith.utils.orNotNull
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import kotlin.reflect.typeOf

inline fun <reified T> PaginationDataSchema(
    filedName: String? = null,
    entityFormat: String? = null,
    min: Int? = null,
    max: Int? = null,
    default: Int? = null,
    schemaInference: JsonSchemaInference = KotlinxJsonSchemaInference,
): JsonSchema {
    val base = schemaInference.buildSchema(typeOf<PaginationData<String>>())
    val baseProps = base.properties.orEmpty().toMutableMap()

    val countSchema = (baseProps["count"] as? ReferenceOr.Value)?.value ?: JsonSchema(type = JsonType.INTEGER)
    baseProps["count"] = ReferenceOr.Value(
        countSchema.copy(
            description = if (min orNotNull max orNotNull default) {
                countSchema.description
            } else {
                "Количество элементов на странице"
            },
            minimum = min?.toDouble(),
            maximum = max?.toDouble(),
            default = default?.let { GenericElementWrapper(it, Int.serializer()) },
        )
    )

    val inferredEntity = if (T::class == Any::class) {
        null
    } else {
        try {
            schemaInference.buildSchema(typeOf<T>())
        } catch (_: SerializationException) {
            null
        }
    }

    val lastEntityType: SchemaType? = when {
        T::class == Any::class -> null
        inferredEntity?.type != null -> inferredEntity.type
        else -> when (T::class) {
            String::class -> JsonType.STRING
            Int::class, Short::class, Byte::class, Long::class -> JsonType.INTEGER
            Float::class, Double::class, BigDecimal::class -> JsonType.NUMBER
            Boolean::class -> JsonType.BOOLEAN
            LocalDate::class, LocalDateTime::class, ZonedDateTime::class -> JsonType.STRING
            else -> null
        }
    }
    val lastEntityFormat = entityFormat ?: when (T::class) {
        Int::class, Short::class, Byte::class -> "int32"
        Long::class -> "int64"
        LocalDate::class -> inferredEntity?.format ?: "dd.MM.yyyy"
        LocalDateTime::class -> inferredEntity?.format ?: "dd.MM.yyyyTHH:mm:ss"
        ZonedDateTime::class -> inferredEntity?.format ?: "dd.MM.yyyyTHH:mm:ss+hh:mm"
        else -> inferredEntity?.format
    }

    val baseLastEntity = (baseProps["lastEntity"] as? ReferenceOr.Value)?.value ?: JsonSchema()
    baseProps["lastEntity"] = ReferenceOr.Value(
        baseLastEntity.copy(
            type = lastEntityType,
            format = lastEntityFormat,
            description = filedName?.let {
                "Значение поля '$it' последнего элемента с предыдущей страницы"
            } ?: baseLastEntity.description,
        )
    )

    return base.copy(
        title = if (T::class == Any::class && filedName == null) "PaginationData" else null,
        properties = baseProps,
    )
}
