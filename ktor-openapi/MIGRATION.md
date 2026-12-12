# Инструкция по миграции на `mke-utils` (Ktor OpenAPI, v4.0.0-rc10+)

Эта инструкция описывает полный перевод Ktor-сервисов и общих моделей с `smiley4/ktor-openapi` + `swagger-annotations` на нативный Ktor OpenAPI (`ktor-openapi-schema`, `ktor-server-routing-openapi`, `ktor-server-swagger`) и обновлённые модули `mke-utils` (`ktor-openapi`, `ktor-server-pagination`, `ktor-server-options`).

---

## 1. Обновление зависимостей и Gradle

1. **Удалите устаревшие зависимости** из `gradle/libs.versions.toml` и `*.gradle.kts`:
   - `io.github.smiley4:ktor-openapi`, `io.github.smiley4:ktor-swagger-ui`, `schema-kenerator-*`
   - `io.swagger.core.v3:swagger-annotations` / `swagger-core`
2. **Добавьте нативный стек Ktor OpenAPI (`3.6.2`) и `kaml`**:
   - В модуль моделей (`model`):
     - `io.ktor:ktor-openapi-schema`
   - В серверный модуль (`server`):
     - `mke.ktor.openapi`, `mke.ktor.server.pagination`, `mke.ktor.server.options`
     - `io.ktor:ktor-openapi-schema`
     - `io.ktor:ktor-server-routing-openapi`
     - `io.ktor:ktor-server-swagger` (для Redoc при необходимости — `io.ktor:ktor-server-openapi`)
     - `com.charleskorn.kaml:kaml` (нужен для кастомного YAML-форматтера без багов Swagger UI)
   - В `server.gradle.kts` добавьте opt-in для экспериментального OpenAPI API Ktor (или используйте `@OptIn(ExperimentalKtorApi::class)`):
     ```kotlin
     optIn.add("io.ktor.utils.io.ExperimentalKtorApi")
     ```

---

## 2. Миграция моделей (`model` / DTO / Enum / Sealed)

Замените все аннотации Swagger (`@Schema`) и `smiley4` (`@Name`, `@Example`, `@Title` и т.д.) на `io.ktor.openapi.JsonSchema.*`:

| Было (`swagger` / `smiley4`) | Стало (`io.ktor.openapi.JsonSchema`) |
|---|---|
| `@Schema(description = "...")` | `@JsonSchema.Description("...")` |
| `@Schema(title = "...")` / `@Name("...")` | `@JsonSchema.Title("...")` |
| `@Schema(format = "...")` | `@JsonSchema.Format("...")` |
| `@Schema(example = "...")` | `@JsonSchema.Example("...")` |
| `@Schema(defaultValue = "...")` | `@JsonSchema.Default("...")` |
| `@Schema(hidden = true)` | `@JsonSchema.Ignore` |
| `@Schema(deprecated = true)` | `@JsonSchema.DeprecatedSchema` (или `@Deprecated`) |
| `@Schema(accessMode = READ_ONLY)` | `@JsonSchema.ReadOnly` |
| `@Schema(accessMode = WRITE_ONLY)` | `@JsonSchema.WriteOnly` |
| `@Schema(minLength = a, maxLength = b)` | `@JsonSchema.MinLength(a)` `@JsonSchema.MaxLength(b)` |
| `@Schema(minimum = "x", maximum = "y")` | `@JsonSchema.Minimum(x.0)` `@JsonSchema.Maximum(y.0)` |
| `@Schema(pattern = "...")` | `@JsonSchema.Pattern("...")` |
| `@Schema(allowableValues = [...])` | `@JsonSchema.Enum(...)` |
| `@Schema(requiredProperties = [...])` | `@JsonSchema.Required(...)` на классе |

### Обязательные правила для моделей

1. **Явный `@JsonSchema.Title` на вложенных DTO и `enum`**:
   Ktor по умолчанию берёт имя компонента из `SerialDescriptor.serialName`, который для вложенных классов без `@SerialName` или `@JsonSchema.Title` может содержать полный package/FQN. Задавайте короткий `@JsonSchema.Title("OuterDTOs.Inner")` (и при необходимости `@SerialName`).
2. **Удалите `@Transient`-подсказки дискриминатора в `sealed`-моделях**:
   Если для старого генератора схем в `sealed`-иерархии с `@JsonClassDiscriminator("_type")` добавлялись:
   - вспомогательный `enum class ...Types`,
   - `val _type: ...` в базовом `sealed` классе/интерфейсе,
   - `@Transient @Schema(...) override val _type = ...` в подклассах,
   **удалите их**. Оставьте только `@JsonClassDiscriminator("_type")` на `sealed` типе и `@SerialName("...")` на ветках — Ktor сам построит `discriminator` и синтезирует свойство `_type` с `enum: ["<serialName>"]`.
   > Важно: `@Transient` на реальных не-JSON полях (заглушках для multipart, свойствах интерфейсов вроде `Validatable`) удалять **не нужно**.

---

## 3. Миграция маршрутов (Routing `.describe {}`)

1. Замените `smiley4` обёртки (`get({ ... }) { ... }`) на стандартные маршруты Ktor с `.describe { ... }`:
   ```kotlin
   get("/items/{id}") {
       // ...
   }.describe {
       summary = "..."
       tag("Items")
       responses {
           ok { body<ItemDTO>() }
           notFound { body<ErrorDTO>() }
       }
   }
   ```
2. Используйте хелперы из `team.mke.utils.ktor.openapi`:
   - Алиас `OpenApiRouteBlock` (`RouteOperationFunction`) и интерфейс `Method` для вынесения описаний маршрутов.
   - `Responses.Builder`: `ok {}`, `created {}`, `noContent {}`, `badRequest {}`, `unauthorized {}`, `forbidden {}`, `notFound {}`, `locked {}`.
   - `RequestBody.Builder.body<T> {}`, `Response.Builder.body<T> {}`, `MediaType.Builder.schema<T>()`, `Parameter.Builder.schema<T>()`.
   - `MediaType.Builder.example(name, value, summary, description, json)` — кодирует объект через `team.mke.utils.json.json` в `GenericElement`, корректно работает с `@Contextual`-типами (`LocalDate`, `ZonedDateTime`, `BigDecimal`) и в JSON, и в YAML.
   - `RequestBody.Builder.multipart<T>()` — строит `multipart/form-data` и `Encoding.contentType` по свойствам `T` с `@JsonSchema.Description` (игнорируя `@Transient` и `@JsonSchema.Ignore`).
   - `OpenApiDocDsl.schema<T>(name, inference)` — ручная регистрация схем в `components.schemas`.
3. **Пагинация (`ktor-server-pagination`)**:
   - Функция `applyPaginationDataSchema()` **удалена** — `PaginationData` и `Sort` теперь аннотированы `@JsonSchema.*` прямо в модуле.
   - В `.describe {}` используйте `pagination<T>(filedName = ..., min = ..., max = ..., default = ...)`.
   - При необходимости зарегистрируйте общую схему `PaginationData` в `OpenApiDocDsl`:
     ```kotlin
     schema("PaginationData", PaginationDataSchema<Any?>(schemaInference = appJsonSchemaInference))
     ```
4. **Опции (`ktor-server-options`)**:
   - Проверьте кастомные обработчики/доки опций на совместимость с обновлёнными `OptionMethodImpl` (использует `OpenApiRouteBlock` и `bodyFromSchemaOrType`) и `OptionsPluginConfiguration` (`getDocs`, `putDocs`, `getDocsSetup`, `putDocsSetup`).
5. **Служебные маршруты**:
   - Вместо `pathFilter` скрывайте `/api.yaml`, статику и внутренние эндпоинты через `.hide()` (`io.ktor.server.routing.openapi.hide`).
6. **Security Schemes**:
   - Регистрируйте схемы авторизации через `registerBearerAuthSecurityScheme(...)`, `registerBasicAuthSecurityScheme(...)`, `registerApiKeySecurityScheme(...)`.

---

## 4. Настройка `JsonSchemaInference` и фиксы типовых багов Ktor OpenAPI

Обязательно вызовите `installOpenApiSchemaInference(inference)` и передайте тот же `inference` в `OpenApiDocSource.Routing(..., schemaInference = inference)`. Базовый `KotlinxSerializerJsonSchemaInference.Default` имеет пустой `SerializersModule` (ломает `@Contextual`) и не ставит `format` не-строковым примитивам (`BigDecimal`), поэтому используйте `mkeJsonSchemaInference(...)` из `mke-utils` и при необходимости оберните его:

1. **Сохранение кастомного `@JsonSchema.Format` на `BigDecimal`**:
   `TypeOverwrites.BigDecimal()` в `mke-utils` безусловно перезаписывает `format = "#.########"`. Если на полях моделей есть свои `@JsonSchema.Format`, передайте свой `TypeOverwrite`:
   ```kotlin
   TypeOverwrite(
       kClass = BigDecimal::class,
       serialNames = TypeOverwrites.BigDecimal().serialNames,
       transform = { copy(type = JsonType.NUMBER, format = format ?: "#.########") },
   )
   ```
2. **Файловые типы (`java.io.File`, `ByteArray`)**:
   - Добавьте в `overwrites` маппинг `File` и `ByteArray` в `JsonType.STRING` с `format = "binary"` (`items = null` для `ByteArray`).
   - Если `java.io.File` не `@Serializable`, обрабатывайте `type.classifier == File::class` в обёртке `JsonSchemaInference` до вызова `delegate.buildSchema(type)`, чтобы не падать с `SerializationException`.
3. **Защита от дубликатов схем (`Profile2`, `FileType2`, `OptionValue2`, ...)**:
   `CollectSchemaReferences` в Ktor сравнивает изменённые схемы свойств (если на поле стоит свой `description`, `nullable`, `deprecated` и т.п.) с канонической схемой компонента и плодит дубликаты в `components.schemas` с числовыми суффиксами.
   - Для generic-обёрток с фиксированным `@JsonSchema.Title` (например, `OptionValue<T>`) формируйте уникальный `title` по параметру типа: `"OptionValue.${argSimpleName}"`.
   - Для свойств с компонентными типами (у которых есть `title`) изолируйте метаданные поля (`description`, `deprecated`, `readOnly`, `writeOnly`, `default`, `example`, `examples`) и nullability в безымянную обёртку `allOf: [canonical]` (для non-null с переопределениями) или `oneOf: [canonical, null]` (для nullable).
4. **Обёртки для PATCH/Edit (если в проекте есть `OptionalField<T>` и аналоги)**:
   В кастомном `JsonSchemaInference` разворачивайте `OptionalField<T>` во внутреннюю схему `T` и исключайте такие поля из списка `required` родительской схемы.
5. **Полиморфные `sealed`-схемы (`oneOf` и `discriminator`)**:
   - Ktor ставит на корень `sealed` `oneOf`-схемы `type: object`, из-за чего Swagger UI отображает лишний вариант `object | (object | object)`. Если у `sealed` схемы `oneOf != null && properties == null`, сбрасывайте верхнеуровневый `type = null`.
   - Сверяйте `discriminator.mapping` и приводите ссылки к коротким `@JsonSchema.Title` веток (`#/components/schemas/<ShortTitle>`).
   - Для синтезированного Ktor поля дискриминатора в ветках `oneOf` (где `enum` состоит из одного значения `discValue`) автоматически подставляйте `default = GenericElement(discValue)`, если `default == null`.

---

## 5. YAML-сериализация, порядок инициализации и Swagger UI

1. **Фикс `Parser error: bad indentation of a mapping entry` в Swagger UI**:
   Ktor `YamlSupport` по умолчанию использует `multiLineStringStyle = Plain` и `breakScalarsAt = 80`. Из-за этого многострочные Markdown-описания с `:`, `- ` и переносами ломают парсер Swagger UI (`js-yaml`).
   - Передайте в `OpenApiDocSource.Routing(..., serializeModel = ...)` собственный `com.charleskorn.kaml.Yaml`:
     ```kotlin
     private val openApiYamlFormat by lazy {
         Yaml(
             configuration = YamlConfiguration(
                 encodeDefaults = false,
                 singleLineStringStyle = SingleLineStringStyle.PlainExceptAmbiguous,
                 multiLineStringStyle = MultiLineStringStyle.DoubleQuoted,
                 breakScalarsAt = Int.MAX_VALUE,
             )
         )
     }
     ```
   - При загрузке Markdown-описаний из ресурсов (`.md`) на Windows нормализуйте переводы строк: `.replace("\r\n", "\n")`.
2. **Порядок инициализации роутинга и OpenAPI**:
   Если `configureRouting()` вызывается раньше `configureOpenApi()`, откладывайте построение `OpenApiDoc` (например, через `CoroutineStart.LAZY` в атрибутах приложения) до первого обращения к `/api.yaml` / `/swagger`, иначе маршруты или security schemes могут не попасть в спецификацию. В `swaggerUI("/swagger")` передавайте общий `source` и `remotePath = "api.yaml"`.
3. **Фикс наложения inline-кода (`` `...` ``) друг на друга в Swagger UI**:
   Встроенные стили Swagger UI задают `.markdown code` / `.renderedMarkdown code` большой `padding: 5px 7px` при малом `line-height` у `p` и `li` внутри `.model`.
   Подключите свой CSS через `swaggerUI("/swagger") { customStyle("/docs/static/swagger-custom.css") }`:
   ```css
   .swagger-ui .markdown p,
   .swagger-ui .markdown li,
   .swagger-ui .renderedMarkdown p,
   .swagger-ui .renderedMarkdown li {
       line-height: 1.65;
   }

   .swagger-ui .markdown code,
   .swagger-ui .renderedMarkdown code,
   .swagger-ui .model .markdown code,
   .swagger-ui .model .renderedMarkdown code {
       padding: 1px 5px;
       line-height: 1.25;
       vertical-align: baseline;
       -webkit-box-decoration-break: clone;
       box-decoration-break: clone;
   }
   ```

---

## 6. Чеклист обязательных автотестов после миграции

Добавьте в интеграционный/unit тест проверку сгенерированной спецификации и Swagger UI:
- `GET /api.yaml` и `GET /swagger/api.yaml` возвращают `200 OK` и без ошибок парсятся через `Yaml.default.parseToYamlNode(...)`.
- `GET /swagger` возвращает `200 OK` и содержит ссылку на `swagger-custom.css`, а сам CSS возвращает `200 OK`.
- В `components.schemas` отсутствуют дубликаты с числовыми суффиксами (`schemas.filter { it.lastOrNull()?.isDigit() == true }` пуст).
- Схема `PaginationData` присутствует и содержит ожидаемые поля (`count`, `lastEntity`, `lastSortedValue`, `sortBy`, `sort`).
- У `sealed`-схем с `oneOf` отсутствует верхнеуровневое поле `type`, `discriminator.mapping` указывает на корректные короткие имена схем, а в ветках у поля дискриминатора заданы `enum` и `default`.
- В схемах моделей присутствуют `@Contextual`-поля с корректными `type`/`format` (даты, `BigDecimal`, `Duration` и т.д.).
