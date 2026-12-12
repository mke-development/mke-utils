package team.mke.utils.model

import io.ktor.openapi.JsonSchema
import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// TODO move to ktor-server-options module
/**
 * Представляет значение опции
 *
 * @property value Значение
 * */
@JsonSchema.Title("OptionValue")
@JsonSchema.Description("Представляет значение опции")
@Serializable
@SerialName("OptionValue")
data class OptionValue<out T>(

    @JsonSchema.Description("Значение")
    @Contextual val value: T?
)
