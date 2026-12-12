package team.mke.utils.ktor.server.pagination

import io.ktor.openapi.JsonSchema
import kotlinx.serialization.Serializable

@Serializable
@JsonSchema.Description("Направление сортировки")
enum class Sort {
    ASC,
    DESC
}
