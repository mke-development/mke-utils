package team.mke.utils.ktor.server.pagination

import io.ktor.openapi.Operation

inline fun <reified T : Comparable<T>> Operation.Builder.pagination(
    filedName: String,
    entityFormat: String? = null,
    min: Int = 1,
    max: Int = 100,
    default: Int = 20,
    additionalDescription: String? = null,
    sortableFields: List<String>? = null,
) {
    parameters {
        query("p") {
            required = false
            schema = PaginationDataSchema<T>(
                filedName = filedName,
                entityFormat = entityFormat,
                min = min,
                max = max,
                default = default,
                schemaInference = this@pagination,
            )
            description = buildString {
                append("Пагинация по полю $filedName")
                if (sortableFields != null) {
                    append("</br></br>Доступные поля для сортировки:\n")
                    append(sortableFields.joinToString("\n") { "- `$it`" })
                }
                if (additionalDescription != null) {
                    append("</br></br>$additionalDescription")
                }
            }
        }
    }
}
