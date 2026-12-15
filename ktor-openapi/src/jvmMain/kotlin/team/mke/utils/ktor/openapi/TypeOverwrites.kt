package team.mke.utils.ktor.openapi

import io.ktor.openapi.AdditionalProperties
import io.ktor.openapi.GenericElement
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchema.SchemaType
import io.ktor.openapi.JsonSchemaInference
import io.ktor.openapi.JsonType
import io.ktor.openapi.KotlinxSerializerDefaultFormats
import io.ktor.openapi.KotlinxSerializerJsonSchemaInference
import io.ktor.server.application.Application
import io.ktor.server.routing.Route
import io.ktor.server.routing.openapi.JsonSchemaAttributeKey
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.internal.GeneratedSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.KTypeParameter
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.withNullability

/**
 * Describes a custom [JsonSchema] transformation applied to types matching [kClass] or [serialNames].
 */
data class TypeOverwrite(
    val kClass: KClass<*>? = null,
    val serialNames: Set<String> = emptySet(),
    val transform: JsonSchema.() -> JsonSchema,
) {
    internal fun matches(descriptor: SerialDescriptor): Boolean {
        val name = descriptor.serialName.trimEnd('?')
        return name in serialNames || (kClass != null && name == kClass.qualifiedName)
    }

    internal fun matches(kClass: KClass<*>?): Boolean =
        kClass != null && (kClass == this.kClass || kClass.qualifiedName in serialNames)
}

/**
 * Predefined [TypeOverwrite] rules matching MKE serialization formats.
 */
object TypeOverwrites {

    fun LocalDate(block: JsonSchema.() -> JsonSchema = { this }) = TypeOverwrite(
        kClass = java.time.LocalDate::class,
        serialNames = setOf("LocalDate", java.time.LocalDate::class.qualifiedName!!, "kotlinx.datetime.LocalDate"),
        transform = { withTypeAndFormat(JsonType.STRING, "yyyy-MM-dd", block) },
    )

    fun ZonedDateTime(block: JsonSchema.() -> JsonSchema = { this }) = TypeOverwrite(
        kClass = java.time.ZonedDateTime::class,
        serialNames = setOf("ZonedDateTime", java.time.ZonedDateTime::class.qualifiedName!!),
        transform = { withTypeAndFormat(JsonType.STRING, "yyyy-MM-ddTHH:mm:ss+hh:mm", block) },
    )

    fun LocalTime(block: JsonSchema.() -> JsonSchema = { this }) = TypeOverwrite(
        kClass = java.time.LocalTime::class,
        serialNames = setOf("LocalTime", java.time.LocalTime::class.qualifiedName!!),
        transform = { withTypeAndFormat(JsonType.STRING, "HH:mm:ss", block) },
    )

    fun BigDecimal(block: JsonSchema.() -> JsonSchema = { this }) = TypeOverwrite(
        kClass = java.math.BigDecimal::class,
        serialNames = setOf("BigDecimal", java.math.BigDecimal::class.qualifiedName!!),
        transform = { withTypeAndFormat(JsonType.NUMBER, "#.########", block) },
    )

    fun Duration(block: JsonSchema.() -> JsonSchema = { this }) = TypeOverwrite(
        kClass = kotlin.time.Duration::class,
        serialNames = setOf("kotlin.time.Duration", "DurationAsLongInMillis"),
        transform = { withTypeAndFormat(JsonType.STRING, "Duration ISO-8601", block) },
    )

    val Default: List<TypeOverwrite> by lazy {
        listOf(LocalDate(), ZonedDateTime(), LocalTime(), BigDecimal(), Duration())
    }
}

private fun JsonSchema.withTypeAndFormat(
    baseType: JsonType,
    defaultFormat: String,
    block: JsonSchema.() -> JsonSchema,
): JsonSchema {
    val isNullable = when (val currentType = type) {
        is SchemaType.AnyOf -> JsonType.NULL in currentType.types
        else -> currentType == JsonType.NULL
    }
    val resolvedType: SchemaType = if (isNullable) {
        SchemaType.AnyOf(listOf(baseType, JsonType.NULL))
    } else {
        baseType
    }
    return copy(type = resolvedType, format = defaultFormat).block()
}

/**
 * [JsonSchemaInference] backed by [KotlinxSerializerJsonSchemaInference] with support for [SerializersModule]
 * (`@Contextual` types), [TypeOverwrite] transformations across nested properties and generic wrappers,
 * and YAML-safe normalization of annotation literals.
 */
class MkeJsonSchemaInference(
    private val serializersModule: SerializersModule = team.mke.utils.json.json.serializersModule,
    private val overwrites: List<TypeOverwrite> = TypeOverwrites.Default,
    formats: (SerialDescriptor) -> String? = KotlinxSerializerDefaultFormats,
) : JsonSchemaInference {

    private val delegate = KotlinxSerializerJsonSchemaInference(serializersModule, formats)

    override fun buildSchema(type: KType): JsonSchema =
        buildSchemaInternal(type, visiting = mutableSetOf())

    private fun buildSchemaInternal(type: KType, visiting: MutableSet<String>): JsonSchema {
        val base = delegate.buildSchema(type)
        val serializer = serializersModule.serializer(type)
        return postProcess(base, serializer.descriptor, serializer, type, visiting)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun postProcess(
        schema: JsonSchema,
        descriptor: SerialDescriptor,
        serializer: KSerializer<*>?,
        kType: KType?,
        visiting: MutableSet<String>,
    ): JsonSchema {
        if (descriptor.isInline) {
            return postProcess(
                schema = schema,
                descriptor = descriptor.getElementDescriptor(0),
                serializer = childSerializerAt(serializer, 0),
                kType = kType,
                visiting = visiting,
            )
        }

        val (actualDescriptor, actualSerializer) = resolveDescriptorAndSerializer(descriptor, serializer)

        if (actualDescriptor.kind == SerialKind.CONTEXTUAL && actualDescriptor.capturedKClass == Any::class && kType != null) {
            val kClass = kType.classifier as? KClass<*>
            if (kClass != null && kClass != Any::class) {
                val reifiedSchema = buildSchemaInternal(kType, visiting)
                return reifiedSchema.copy(
                    description = schema.description ?: reifiedSchema.description,
                    deprecated = schema.deprecated ?: reifiedSchema.deprecated,
                )
            }
        }

        val normalized = schema.normalizeGenericElements()

        overwrites.firstOrNull { it.matches(actualDescriptor) || it.matches(kType?.classifier as? KClass<*>) }
            ?.let { overwrite ->
                return overwrite.transform(normalized)
            }

        return when (actualDescriptor.kind) {
            StructureKind.CLASS, StructureKind.OBJECT -> {
                val visitingName = actualDescriptor.serialName.trimEnd('?')
                if (!visiting.add(visitingName)) return normalized
                try {
                    val existingProps = normalized.properties ?: return normalized
                    val typeArgMap = buildTypeArgMap(kType)
                    val kClass = kType?.classifier as? KClass<*>
                    val propKTypes = kClass?.memberProperties?.associate { it.name to it.returnType }.orEmpty()

                    val updatedProps = existingProps.mapValues { (propName, propRef) ->
                        val index = actualDescriptor.getElementIndex(propName)
                        if (index < 0) return@mapValues propRef
                        val childDescriptor = actualDescriptor.getElementDescriptor(index)
                        val childSerializer = childSerializerAt(actualSerializer, index)
                        val childKType = propKTypes[propName]?.substituteTypeArgs(typeArgMap)
                        propRef.mapValue { childSchema ->
                            postProcess(childSchema, childDescriptor, childSerializer, childKType, visiting)
                        }
                    }
                    normalized.copy(properties = updatedProps)
                } finally {
                    visiting.remove(visitingName)
                }
            }

            StructureKind.LIST -> {
                val itemDescriptor = actualDescriptor.getElementDescriptor(0)
                val itemSerializer = childSerializerAt(actualSerializer, 0)
                val itemKType = kType?.arguments?.firstOrNull()?.type
                normalized.copy(
                    items = normalized.items?.mapValue { itemSchema ->
                        postProcess(itemSchema, itemDescriptor, itemSerializer, itemKType, visiting)
                    }
                )
            }

            StructureKind.MAP -> {
                if (actualDescriptor.elementsCount <= 1) return normalized
                val valueDescriptor = actualDescriptor.getElementDescriptor(1)
                val valueSerializer = childSerializerAt(actualSerializer, 1)
                val valueKType = kType?.arguments?.getOrNull(1)?.type
                val updatedAdditional = when (val ap = normalized.additionalProperties) {
                    is AdditionalProperties.PSchema -> AdditionalProperties.PSchema(
                        ap.value.mapValue { valueSchema ->
                            postProcess(valueSchema, valueDescriptor, valueSerializer, valueKType, visiting)
                        }
                    )
                    else -> ap
                }
                normalized.copy(additionalProperties = updatedAdditional)
            }

            else -> normalized
        }
    }

    private fun buildTypeArgMap(kType: KType?): Map<KTypeParameter, KType> {
        val kClass = kType?.classifier as? KClass<*> ?: return emptyMap()
        return kClass.typeParameters.zip(kType.arguments).mapNotNull { (param, proj) ->
            proj.type?.let { param to it }
        }.toMap()
    }

    private fun KType.substituteTypeArgs(typeArgMap: Map<KTypeParameter, KType>): KType {
        val param = classifier as? KTypeParameter ?: return this
        val substituted = typeArgMap[param] ?: return this
        return if (isMarkedNullable && !substituted.isMarkedNullable) {
            substituted.withNullability(true)
        } else {
            substituted
        }
    }

    /**
     * Converts internal `JsonGenericElement` wrappers created by Ktor's annotation parser into format-agnostic
     * [GenericElement] instances so that YAML serialization (`kaml`) succeeds alongside JSON.
     */
    private fun JsonSchema.normalizeGenericElements(recurseChildren: Boolean = false): JsonSchema = copy(
        default = default?.normalizeElement(),
        example = example?.normalizeElement(),
        examples = examples?.mapNotNull { it.normalizeElement() },
        const = const?.normalizeElement(),
        enum = enum?.map { it?.normalizeElement() },
        properties = if (recurseChildren) {
            properties?.mapValues { (_, ref) -> ref.mapValue { it.normalizeGenericElements(recurseChildren = true) } }
        } else {
            properties
        },
        items = if (recurseChildren) {
            items?.mapValue { it.normalizeGenericElements(recurseChildren = true) }
        } else {
            items
        },
        additionalProperties = if (recurseChildren) {
            when (val ap = additionalProperties) {
                is AdditionalProperties.PSchema -> AdditionalProperties.PSchema(
                    ap.value.mapValue { it.normalizeGenericElements(recurseChildren = true) }
                )
                else -> ap
            }
        } else {
            additionalProperties
        },
        oneOf = oneOf?.map { ref -> ref.mapValue { it.normalizeGenericElements(recurseChildren = true) } },
        anyOf = anyOf?.map { ref -> ref.mapValue { it.normalizeGenericElements(recurseChildren = true) } },
        allOf = allOf?.map { ref -> ref.mapValue { it.normalizeGenericElements(recurseChildren = true) } },
        not = not?.mapValue { it.normalizeGenericElements(recurseChildren = true) },
        prefixItems = prefixItems?.map { ref -> ref.mapValue { it.normalizeGenericElements(recurseChildren = true) } },
    )

    private fun GenericElement.normalizeElement(): GenericElement? =
        if (element is JsonElement) {
            (element as JsonElement).toGenericElement()
        } else {
            this
        }

    @OptIn(ExperimentalSerializationApi::class)
    private fun resolveDescriptorAndSerializer(
        descriptor: SerialDescriptor,
        serializer: KSerializer<*>?,
    ): Pair<SerialDescriptor, KSerializer<*>?> {
        if (serializer != null && serializer.descriptor.kind != SerialKind.CONTEXTUAL) {
            return serializer.descriptor to serializer
        }
        val targetDescriptor = serializer?.descriptor ?: descriptor
        if (targetDescriptor.kind == SerialKind.CONTEXTUAL) {
            val contextual = targetDescriptor.capturedKClass?.let { serializersModule.getContextual(it) }
            if (contextual != null) {
                return contextual.descriptor to contextual
            }
        }
        return targetDescriptor to serializer
    }

    @OptIn(InternalSerializationApi::class)
    private fun childSerializerAt(serializer: KSerializer<*>?, index: Int): KSerializer<*>? {
        if (serializer == null) return null
        if (serializer.descriptor.isNullable) {
            val inner = findFieldValue<KSerializer<*>>(serializer, "serializer") ?: return null
            return childSerializerAt(inner, index)
        }
        if (serializer is GeneratedSerializer<*>) {
            return serializer.childSerializers().getOrNull(index)
        }
        val fieldNames = when {
            serializer.descriptor.kind == StructureKind.LIST -> listOf("elementSerializer")
            serializer.descriptor.kind == StructureKind.MAP && index == 0 -> listOf("keySerializer")
            serializer.descriptor.kind == StructureKind.MAP && index == 1 -> listOf("valueSerializer")
            else -> emptyList()
        }
        return fieldNames.firstNotNullOfOrNull { findFieldValue<KSerializer<*>>(serializer, it) }
    }

    private fun <T> findFieldValue(target: Any, name: String): T? {
        var current: Class<*>? = target.javaClass
        while (current != null) {
            current.declaredFields.firstOrNull { it.name == name }?.let { field ->
                field.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                return field.get(target) as? T
            }
            current = current.superclass
        }
        return null
    }
}

/**
 * Creates a [JsonSchemaInference] configured with [serializersModule] and [overwrites].
 */
fun mkeJsonSchemaInference(
    serializersModule: SerializersModule = team.mke.utils.json.json.serializersModule,
    overwrites: List<TypeOverwrite> = TypeOverwrites.Default,
): JsonSchemaInference = MkeJsonSchemaInference(serializersModule, overwrites)

/**
 * Installs [inference] on the [Application] so all Ktor OpenAPI routes use it by default.
 */
fun Application.installOpenApiSchemaInference(
    inference: JsonSchemaInference = mkeJsonSchemaInference(),
) {
    attributes.put(JsonSchemaAttributeKey, inference)
}

/**
 * Installs [inference] on this [Route] subtree.
 */
fun Route.installOpenApiSchemaInference(
    inference: JsonSchemaInference = mkeJsonSchemaInference(),
) {
    attributes.put(JsonSchemaAttributeKey, inference)
}
