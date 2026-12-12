package team.mke.utils.ktor.server.pagination

import io.ktor.openapi.JsonSchema
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@SerialName("PaginationData")
@JsonSchema.Description("Данные пагинации")
data class PaginationData<T : Comparable<T>>(
    @JsonSchema.Format("int32")
    @JsonSchema.Description(
        "Количество элементов на странице. Диапазон и значение по умолчанию могут отличаться в зависимости от метода."
    )
    val count: Int = -1,

    @JsonSchema.Description(
        "Значение последнего элемента на странице. Используется для получения следующей страницы, `null` для первой страницы. " +
            "Может быть любого типа в зависимости от модели (см. общую информацию о пагинации)"
    )
    val lastEntity: T? = null,

    @JsonSchema.Description(
        "Значение поля последнего элемента на странице, по которому происходит сортировка. " +
            "Используется для получения следующей страницы при использовании `sortBy`, `null` для первой страницы."
    )
    val lastSortedValue: String? = null,

    @JsonSchema.Description("Поле, по которому происходит сортировка")
    val sortBy: String? = null,

    @JsonSchema.Description("Направление сортировки")
    val sort: Sort? = null,
) {
    init {
        if (lastSortedValue != null) {
            if (lastEntity == null) {
                throw MissingFieldException("lastEntity", "PaginationData")
            }
        }
    }
}
