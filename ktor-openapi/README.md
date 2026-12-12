# Ktor OpenAPI (`ktor-openapi`)

Модуль вспомогательных расширений поверх нативного OpenAPI в Ktor (`ktor-openapi-schema`, `ktor-server-routing-openapi`).

## Подключение и базовая настройка

В приложении достаточно подключить `installOpenApiSchemaInference()` (чтобы корректно обрабатывались `@Contextual`-типы и кастомные форматы из `team.mke.utils.json.json`) и зарегистрировать `swaggerUI` из `io.ktor:ktor-server-swagger`:

```kotlin
import io.ktor.http.ContentType
import io.ktor.openapi.OpenApiInfo
import io.ktor.server.application.Application
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.OpenApiDocSource
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.routing
import io.ktor.utils.io.ExperimentalKtorApi
import team.mke.utils.ktor.openapi.body
import team.mke.utils.ktor.openapi.installOpenApiSchemaInference
import team.mke.utils.ktor.openapi.mkeJsonSchemaInference
import team.mke.utils.ktor.openapi.notFound
import team.mke.utils.ktor.openapi.ok
import team.mke.utils.model.ErrorDTO

@OptIn(ExperimentalKtorApi::class)
fun Application.configureOpenApi() {
    installOpenApiSchemaInference()

    routing {
        swaggerUI("/swagger") {
            info = OpenApiInfo("My Service API", "1.0.0")
            source = OpenApiDocSource.Routing(
                contentType = ContentType.Application.Json, // или ContentType.Application.Yaml
                schemaInference = mkeJsonSchemaInference(),
            )
        }

        get("/items/{id}") {
            // ...
        }.describe {
            summary = "Получить элемент"
            tag("Items")
            responses {
                ok { body<ItemDTO>() }
                notFound { body<ErrorDTO>() }
            }
        }
    }
}
```

## Основной API

### `OpenApiRouteBlock` и `Method`

`typealias OpenApiRouteBlock = RouteOperationFunction` (`Operation.Builder.() -> Unit`) позволяет выносить описания маршрутов в отдельные свойства/интерфейсы и переиспользовать их в `.describe(...)`.

Интерфейс `Method` описывает стандартный набор операций для ресурсов (например, в `ktor-server-options`):
- `Get: OpenApiRouteBlock`
- `Put: OpenApiRouteBlock`
- `Test: OpenApiRouteBlock?`

### Хелперы ответов (`Responses.Builder`)

Набор расширений с типовыми русскоязычными описаниями для кодов ответа:
- `ok {}` — `200 OK` («Успех»)
- `created {}` — `201 Created` («Запись создана»)
- `noContent {}` — `204 No Content` («Нет данных для ответа»)
- `badRequest {}` — `400 Bad Request` («Неверные данные»)
- `unauthorized {}` — `401 Unauthorized` («Авторизация не пройдена»)
- `forbidden {}` — `403 Forbidden` («Отсутствуют необходимые права»)
- `notFound {}` — `404 Not Found` («Сущность не найдена»)
- `locked {}` — `423 Locked` («Изменение заблокировано другим запросом»)

```kotlin
responses {
    ok {
        body<UserDTO>()
    }
    badRequest {
        description = "Некорректный идентификатор"
        body<ErrorDTO>()
    }
}
```

### Схемы тела и параметров (`body`, `schema`, `example`)

- `RequestBody.Builder.body<T> { ... }` — добавляет схему запроса для `T` в `content`.
- `Response.Builder.body<T> { ... }` — добавляет схему ответа для `T` в `content`.
- `MediaType.Builder.schema<T>()` / `Parameter.Builder.schema<T>()` — устанавливает `schema = jsonSchema<T>()`.
- `MediaType.Builder.example(name, value, summary, description, json)` — кодирует пример с помощью `team.mke.utils.json.json` в format-agnostic `GenericElement`, благодаря чему работают `@Contextual`-типы (`LocalDate`, `ZonedDateTime`, `BigDecimal` и др.) и сериализация как в JSON, так и в YAML.
- `OpenApiDocDsl.schema<T>(name, inference)` — регистрирует именованную схему вручную в `components.schemas`.

```kotlin
post("/orders") {
    // ...
}.describe {
    requestBody {
        required = true
        body<CreateOrderDTO> {
            example("Пример заказа", CreateOrderDTO(date = LocalDate.of(2026, 12, 12)))
        }
    }
    responses {
        created { body<OrderDTO>() }
    }
}
```

### Переопределение типов и `@Contextual` (`TypeOverwrites`, `MkeJsonSchemaInference`)

Встроенный `KotlinxSerializerJsonSchemaInference.Default` использует пустой `SerializersModule` (из-за чего `@Contextual`-поля становятся пустым `object`), а `formats` в Ktor вызывается только для строковых примитивов (`BigDecimal` с `PrimitiveKind.DOUBLE` формат не получает).

`MkeJsonSchemaInference` (создаётся через `mkeJsonSchemaInference(...)`) решает обе задачи:
1. Использует `team.mke.utils.json.json.serializersModule` для разрешения `@Contextual`-типов.
2. Проходит по дереву схемы и применяет `TypeOverwrite` даже к вложенным полям, массивам, map-значениям и generic-обёрткам.

В `TypeOverwrites.Default` включены правила для:
- `java.time.LocalDate` / `kotlinx.datetime.LocalDate` -> `string`, `format = "yyyy-MM-dd"`
- `java.time.ZonedDateTime` -> `string`, `format = "yyyy-MM-ddTHH:mm:ss+hh:mm"`
- `java.time.LocalTime` -> `string`, `format = "HH:mm:ss"`
- `java.math.BigDecimal` -> `number`, `format = "#.########"`
- `kotlin.time.Duration` -> `string`, `format = "Duration ISO-8601"`

Можно добавить свои правила:

```kotlin
val customInference = mkeJsonSchemaInference(
    overwrites = TypeOverwrites.Default + TypeOverwrite(
        kClass = Phone::class,
        serialNames = setOf("Phone"),
        transform = { copy(type = JsonType.STRING, format = "phone", pattern = "^\\+?[0-9]{10,15}$") },
    )
)
```

### Генерация `multipart/form-data` (`RequestBody.Builder.multipart`)

В Ktor нет встроенной рефлексивной генерации `multipart/form-data` из Kotlin-класса. Расширение `RequestBody.Builder.multipart<T>()` строит `JsonSchema` и `Encoding` для каждой части формы по свойствам класса:

- Учитываются свойства с аннотацией `@JsonSchema.Description` (исключая `@JsonSchema.Ignore` и `@Transient`).
- Имя поля берётся из `@SerialName` или имени свойства.
- Поддерживаются аннотации `@JsonSchema.Title`, `@JsonSchema.Type`, `@JsonSchema.Format`, `@JsonSchema.Default`, `@JsonSchema.Example`, `@JsonSchema.Enum`, `@JsonSchema.MinLength`, `@JsonSchema.MaxLength`, `@JsonSchema.Pattern`, `@JsonSchema.Minimum`, `@JsonSchema.Maximum`, `@JsonSchema.Required` (на классе) и `@Deprecated`.
- Для `enum class` возможные значения подставляются автоматически (с учётом `@SerialName`).
- `Encoding.contentType` выставляется автоматически:
  - `ByteArray` или `format == "binary"` -> `application/octet-stream` (`format = "binary"`)
  - примитивы и `enum` -> `text/plain`
  - сложные объекты и коллекции -> `application/json`

```kotlin
data class UploadAvatarForm(
    @JsonSchema.Description("Идентификатор пользователя")
    val userId: Long,

    @JsonSchema.Description("Файл аватара")
    @JsonSchema.Format("binary")
    val file: ByteArray,

    @JsonSchema.Description("Метаданные")
    val meta: UploadMeta? = null,
)

post("/avatar") {
    // ...
}.describe {
    requestBody {
        required = true
        multipart<UploadAvatarForm>()
    }
    responses { ok() }
}
```

### Использование с `ktor-server-pagination`

В модуле `ktor-server-pagination` доступно расширение `Operation.Builder.pagination<T>(...)`, добавляющее query-параметр `p` со схемой `PaginationDataSchema<T>`:

```kotlin
get("/users") {
    val page = call.paginationData<Long>()
    // ...
}.describe {
    pagination<Long>(filedName = "id", min = 1, max = 100, default = 20)
    responses { ok { body<List<UserDTO>>() } }
}
```
