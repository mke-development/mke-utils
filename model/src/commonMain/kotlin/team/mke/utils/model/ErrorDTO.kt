package team.mke.utils.model

import io.ktor.http.HttpMethod
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import kotlinx.serialization.Contextual
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import ru.raysmith.utils.nowZoned
import java.time.ZonedDateTime

/**
 * Объект ошибки API
 *
 * @property message *Human-readable* сообщение об ошибке. Можно отобразить пользователю.
 * @property description Дополнительное описание ошибки. Предназначено для разработчиков.
 * @property path Путь, по которому произошла ошибка
 * @property method HTTP-метод, использованный в запросе
 * @property timestamp Время возникновения ошибки
 * */
@Serializable
@JsonSchema.Title("ErrorDTO")
@JsonSchema.Description("Объект ошибки")
@JsonSchema.Required("message", "description", "path", "method", "timestamp")
data class ErrorDTO(

    @JsonSchema.Description("*Human-readable* сообщение об ошибке. Можно отобразить пользователю.")
    @EncodeDefault
    val message: String = "Ошибка",

    @JsonSchema.Description("Дополнительное описание ошибки. Предназначено для разработчиков.")
    @EncodeDefault
    val description: String? = null,

    @JsonSchema.Description("Путь, по которому произошла ошибка")
    val path: String,

    @JsonSchema.Description("HTTP-метод, использованный в запросе")
    @JsonSchema.Enum("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD", "TRACE", "CONNECT")
    @JsonSchema.Type(JsonType.STRING)
    @Serializable(HttpMethodSerializer::class)
    val method: HttpMethod,

    @JsonSchema.Description("Время возникновения ошибки")
    @EncodeDefault
    @Contextual
    val timestamp: ZonedDateTime = nowZoned(),
)
