package team.mke.utils.ktor.server.pagination

import io.ktor.server.application.ApplicationCall
import kotlinx.serialization.ContextualSerializer
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializerOrNull
import ru.raysmith.utils.letIf
import team.mke.utils.ktor.ext.json.get
import team.mke.utils.locale.I18n
import team.mke.utils.locale.i18n
import java.util.Locale

@OptIn(InternalSerializationApi::class)
inline fun <reified T : Comparable<T>> ApplicationCall.paginationData(
    min: Int = 1, max: Int = 100, default: Int = 20,
    locale: Locale = I18n.defaultLocale,
    parameterName: String = "p",
    json: Json = team.mke.utils.json.json,
    rangeError: () -> String = { i18n("error.pagination.count.range", locale, min, max) }
): PaginationData<T> {
    check(min <= max) { "Minimum value must be less than or equal to maximum value" }

    val data = run {
        parameters.get(
            parameterName, PaginationData.serializer(T::class.serializerOrNull() ?: ContextualSerializer(T::class)), json
        ) ?: run {
            val count = parameters["p_count"]?.toIntOrNull() ?: -1
            val lastEntity = parameters["p_lastEntity"]
                ?.let { json.decodeFromString(T::class.serializerOrNull() ?: ContextualSerializer(T::class), it) }
            val lastSortedValue = parameters["p_lastSortedValue"]
            val sortBy = parameters["p_sortBy"]
            val sort = parameters["p_sort"]?.let { Sort.valueOf(it.uppercase()) } ?: Sort.DESC

            PaginationData(count, lastEntity, lastSortedValue, sortBy, sort)
        }
    }.letIf({ it.count == -1 }) { it.copy(count = default) }

    require(data.count in min..max, rangeError)

    return data
}
