# RobustYaml

Плагин для Rider, добавляющий поддержку YAML-прототипов Robust Toolbox (Space Station 14):
подсветка, автокомплит, навигация в `**/Prototypes/**/*.yml`.

## Стек

| Что | Версия | Примечание |
|---|---|---|
| Rider | 2026.3.2 (RD-263.9005) | `ProductVersion` и `SdkVersion` (`2026.3.2`) поднимаются вместе; бинарно проверено и на 2026.3.0 |
| Gradle | 9.6.1 | 8.x не парсит Java 25 |
| JDK | 25.0.3 | задаётся блоком `jvmWrapper` в `build.gradle.kts` |
| Kotlin | 2.4.10 | обязан совпадать с метаданными платформы (2.4.0 и в 263) |
| IntelliJ Platform Gradle Plugin | 2.18.1 | |

Сборка и запуск: `./gradlew :runIde` без `-x`. Пропуск `compileKotlin`/`compileDotNet` приводит
к тому, что правки не попадают в песочницу, и кажется, что код не работает.

## Раскладка

Фронтенд разложен по роли в платформе — пакет отвечает на вопрос «что это за расширение IDE»,
а не «про что оно». Найдя EP в `plugin.xml`, сразу знаешь папку.

| Пакет | Что там |
|---|---|
| `index` | `FileBasedIndex` — единственный источник фактов о чекауте |
| `lookup` | фасады над индексами с кэшем: `RobustPrototypeIndex`, `RobustDataFields`, `RobustDictionaryKeys`, `RobustLocalization`, `RobustResources`, `RobustMigrations`, `RobustGuidebook`, `RobustEntityLoc` |
| `highlighting` | аннотаторы, цвета, страница схемы, гуттер-пикер |
| `inspection` | `RobustValidation` и инспекции поверх неё |
| `quickfix` | `Change*Fix`, `AddRequiredFieldsFix` |
| `completion` | автокомплит и char filter |
| `reference` | контрибьюторы ссылок (YAML и гайдбук) |
| `navigation` | Find Usages, rename, target evaluator, переходы, Goto Symbol |
| `documentation` | ховеры, превью спрайтов, XML-doc, разметка |
| `editor` | обработчики Enter и дефиса, code style |
| `project` | корни, дерево, настройки, доступ к записи, проблемные файлы |
| `backend` | `RobustBackend` — клиент rd |

В корне пакета остаются двое. `RobustYamlContext` — общий словарь PSI, которым пользуются все
пакеты, и ссылка на него из любого места читается без указания папки. `RobustYamlModel.Generated.kt`
двигать нельзя вовсе: путь задан `ktOutput` в `protocol/build.gradle.kts`, и `:protocol:rdgen`
перезапишет файл там же — плюс пакет у него свой, `com.jetbrains.rd.ide.model`.

Тесты остались одним пакетом: их 32, каждый назван по тому, что проверяет, и раскладывать их
по тем же папкам значило бы держать структуру в двух местах.

**`grep` по `RobustDataFieldIndex.kt` молча ничего не находит.** Страж конца текста в `classScopes`
(`val next = … else <U+0000>`) записан сырым нулевым байтом вместо `' '`, и по одному этому
байту grep объявляет файл бинарным: он не говорит «совпадений нет», он вообще не печатает строки.
Полчаса уходит на выяснение, куда делся код, которого в файле полно. Ищи по нему `grep -a` или
python. Сам файл валиден, Kotlin такой литерал принимает. И, что важнее, писать этот байт в текст
руками нельзя: сюда он уже один раз попал при описании этой же истории — и в бинарный превратился
уже дневник, вместе со всеми своими диффами.

Помни про три вещи при переносе файлов. В `plugin.xml` классы записаны полным именем — там их 48,
и опечатка не ловится компиляцией, только запуском; проверять надо существованием `.class` в
`build/classes/kotlin/main`. Замеры зовут код рефлексией по имени, поэтому имя пакета в них не
зашито: `MeasureReferences.pluginClass(simpleName)` перебирает пакеты сам. А вот категорию логов
(`-Didea.log.debug.categories=#com.jetbrains.rider.plugins.robustyaml`) трогать не пришлось, и это
проверено по байткоду, а не по памяти: `LogLevelConfigurationManager` берёт по строке категории
обычный `java.util.logging.Logger` и зовёт `setLevel`, а JUL наследует уровень по точкам — уровень,
выставленный на корневом пакете, действует на все подпакеты.

## Классы

| Файл | Назначение |
|---|---|
| `RobustYamlAnnotator` | подсветка: вид прототипа, имена компонентов, пути к ресурсам |
| `RobustYamlColors` | `TextAttributesKey`, наследуются от ролей темы |
| `RobustYamlColorSettingsPage` | страница Settings → Editor → Color Scheme |
| `RobustYamlContext` | общие проверки PSI-контекста, используются аннотатором и автокомплитом |
| `RobustComponentNameIndex` | `FileBasedIndex` по `.cs`: имена компонентов (`[RegisterComponent]`, `[ComponentProtoName]`) |
| `RobustComponentIndex` | фасад запросов к индексу компонентов, кэш до изменения структуры VFS |
| `RobustPrototypeKindIndex` | `FileBasedIndex` по `.cs`: виды прототипов из `[Prototype]` |
| `RobustPrototypeIdIndex` | `FileBasedIndex` по `.yml`: id прототипов, значение — offset объявления |
| `RobustPrototypeIdsByKindIndex` | `FileBasedIndex` по `.yml`: вид → id этого вида |
| `RobustPrototypeIndex` | фасад для обоих индексов прототипов |
| `RobustDataFieldIndex` | `FileBasedIndex` по `.cs`: датафилды классов, базовые классы, алиасы |
| `RobustDataFields` | поля компонента/прототипа со склейкой по цепочке наследования |
| `RobustDictionaryKeys` | какой вид прототипа называют ключи словаря: тип ключа из индекса либо согласие соседей |
| `RobustPrototypeSymbolContributor` | прототипы в Goto Symbol (`Ctrl+Alt+Shift+N`) |
| `RobustResources` | корни `Resources`, резолв путей вида `/Audio/...` и `Objects/....rsi` |
| `RobustSpritePreview` | кадр спрайта для тултипа: `meta.json`, обрезка, увеличение |
| `RobustSpriteDocumentationProvider` | ховер с картинкой спрайта и составом `.rsi` |
| `RobustSpriteLinkHandler` | клик по имени состояния кладёт его в буфер обмена |
| `RobustYamlReferenceContributor` | ссылки: компонент, вид прототипа, id прототипа, путь, состояние |
| `RobustValidation` | общая логика проверок для аннотатора и инспекций |
| `RobustUnknownFieldInspection` | weak warning на ключ, которого нет в датафилдах типа |
| `RobustUnknownPrototypeIdInspection` | ошибка на `parent`/`proto`/`prototype`/`entity` с неизвестным id |
| `RobustDuplicatePrototypeIdInspection` | ошибка на повторный id в пределах одного вида |
| `RobustInvalidEnumValueInspection` | ошибка на значение, которого нет среди членов enum |
| `RobustInvalidScalarValueInspection` | ошибка на значение, которое не парсится в число или bool |
| `RobustMissingRequiredFieldInspection` | ошибка на компонент без обязательного датафилда |
| `RobustRequiredFields` | обязательные поля с учётом наследования прототипов |
| `ChangeComponentNameFix` | quick fix с ближайшим именем компонента |
| `ChangeFieldNameFix` | quick fix с ближайшим именем датафилда |
| `ChangePrototypeIdFix` | quick fix с ближайшим id нужного вида |
| `ChangeEnumValueFix` | quick fix с ближайшим членом enum |
| `ChangeLocalizationIdFix` | quick fix с ближайшим ключом `.ftl` |
| `ChangeTypeTagFix` | quick fix с ближайшим типом для `!type:` |
| `AddRequiredFieldsFix` | quick fix: дописать недостающие обязательные ключи |
| `RankedFix` | ранг подсказки, видимый платформе: `Comparable` для тултипа, `PriorityAction` для попапа |
| `RewriteContent` | правка значения манипулятором и каретка за ней — сама платформа её не двигает |
| `RobustComponentCompletionContributor` | автокомплит компонентов, видов прототипов, id и значений enum |
| `RobustColorGutter` / `RobustColors` | свотч и пикер для hex-цветов Robust (`#RGB`…`#RRGGBBAA`); альфа — только если она в значении |
| `RobustXmlDoc` | `///`-блок над объявлением или атрибутом в `.cs` → HTML |
| `RobustTypeDocumentationProvider` | ховер с summary компонента, вида прототипа и датафилда |
| `RobustPrototypeRootsProvider` | делает каталоги прототипов частью проекта |
| `RobustPrototypeTreeRoot` | корень «Robust Prototypes» в Solution Explorer |
| `RobustYamlReferenceIndex` | `FileBasedIndex` по `.yml`: ссылки файла — компоненты, `parent`, id |
| `RobustYamlValueIndex` | `FileBasedIndex` по `.yml`, гайдбуку и `.cs`: значения-кандидаты для Find Usages |
| `RobustCodeLinks` | что литерал `.cs` называет в контенте: путь, id прототипа, состояние спрайта |
| `RobustCodeUsages` | ссылка на id в файле без парсера, обход таких ссылок и вид по `ProtoId<X>` |
| `RobustCodeDeclarationHandler` | Ctrl+клик с литерала `.cs`, когда ссылки на нём нет |
| `RobustCodeReferenceContributor` | ссылки на `CSharpStringLiteralExpression`: путь, состояние, id |
| `RobustCodeCompletionContributor` | подрезает `DUMMY_IDENTIFIER` внутри литерала `.cs` |
| `RobustCodeDocumentationProvider` | ховер по литералу `.cs`: спрайт, `.rsi`, сущность, сообщение |
| `RobustFindUsagesHandlerFactory` | Alt+F7 по id прототипа и ключу локализации поверх индекса значений |
| `RobustRenameProcessor` | Shift+F6 по id прототипа: правит значение объявления и все ссылки |
| `RobustTargetElementEvaluator` | делает объявление id и ссылку целью для Alt+F7 и Shift+F6 |
| `RobustElementDescription` | имя и тип объявления id в UI поиска и рефакторинга |
| `RobustFileWritingAccess` | разрешает запись в прототипы, `Locale` и гайдбук вне content root |
| `RobustGuidebook` | что в `ServerInfo/**/*.xml` считается ссылкой на прототип |
| `RobustGuidebookReferenceContributor` | ссылка на id прототипа в атрибуте embed'а гайдбука |
| `RobustGuidebookAnnotator` | ошибка на embed, чей прототип не объявлен или другого вида |
| `RobustDeclarationTarget` | переход в `.cs` на строку объявления типа, а не в начало файла |
| `RobustLocaleIndex` | `FileBasedIndex` по `.ftl`: id сообщений, значение — offset объявления |
| `RobustLocaleUsageIndex` | `FileBasedIndex` по `.cs`, `.ftl`, `.xaml`, `.xml`: где ключ используется |
| `RobustLocaleAffixIndex` | `FileBasedIndex`: начала и концы ключей, которые собираются в коде |
| `RobustUnusedLocalizationAnnotator` | серое предупреждение на сообщение `.ftl`, которого никто не просит |
| `RobustLocaleUsages` | ссылка на ключ в файле без парсера и обход таких ссылок |
| `RobustLocaleRenameProcessor` | Shift+F6 по ключу локализации: объявления всех культур, `.cs`, `.ftl`, YAML |
| `RobustLocaleRenameHandler` | Shift+F6 по ключу в `.ftl` и гайдбуке: цель берётся по offset каретки |
| `RobustLocaleNameValidator` | какое имя считается ключом в диалоге переименования |
| `RobustLocaleNavigation` | Ctrl+клик по ключу в `.ftl` и `.cs`, Alt+F7 внутри `.ftl` |
| `RobustLocalization` | фасад к индексу локализации, цель перехода по ключу |
| `RobustUnknownLocalizationIdInspection` | предупреждение на `LocId`, которого нет в `.ftl` |
| `RobustLocalizationDocumentationProvider` | ховер по ключу: текст сообщения по всем культурам |
| `RobustPrototypeDocumentationProvider` | ховер по id прототипа: сущность, категория и общий случай |
| `RobustEntityLoc` | имя, описание и суффикс сущности так, как их увидит игрок |
| `RobustMarkup` | разметка Robust (`[color]`, `[bold]`, …) в HTML попапа |
| `RobustMigrations` | словарь переименований из `Resources/migration.yml` |
| `RobustProblemFiles` | фоновый расчёт проблемных файлов и каталогов, цвет волны |
| `RobustSolutionExplorerProblems` | подчёркивание проблемных узлов в Solution Explorer |
| `RobustLookupCharFilter` | пробел закрывает автокомплит, а не выбирает элемент — как в C# |
| `RobustSequenceIndentHandler` | `-` на свежей строке возвращается к отступу своего ключа |
| `RobustSequenceEnterHandler` | Enter под ключом-последовательностью сразу даёт `- ` на её уровне |
| `RobustCodeStyleModifier` | отступ последовательностей в прототипах — на уровне ключа |
| `RobustSpriteGutter` | кадр спрайта в гуттере рядом со строкой, которая его называет |
| `RobustInlayHints` | инлеи: имя сущности после id, текст сообщения после ключа локализации |
| `RobustPrototypeFolding` | сворачивание объявления в `вид id` и компонента — в его имя |
| `RobustPrototypeStructureView` | Structure View: объявления файла и компоненты под ними |
| `RobustTemplateContext` | где раскрываются шаблоны плагина: `.yml` под корнями прототипов |
| `RobustSequenceDashMacro` | `- ` в шаблоне пишется, только если строка его ещё не несёт |
| `RobustSprites` | какой `.rsi` управляет `state:` и что этот `.rsi` объявляет |
| `RobustSpriteLayerIndex` | `FileBasedIndex` по `.yml`: имена слоёв спрайта из `map:` (без `enum.`) |
| `RobustInvalidSpriteStateInspection` | ошибка на состояние, которого нет в спрайте |
| `RobustEntityComponents` | компоненты сущности с учётом всех родителей — то, что видит валидатор `EntProtoId<T>` |
| `RobustSpriteStateUsages` | где записано состояние спрайта: YAML и литералы `.cs`, с разбором по `.rsi` |
| `RobustSpriteStateRenameProcessor` | Shift+F6 по состоянию: `.png`, `"name"` в `meta.json` и все значения разом |
| `RobustEnumIndex` | `FileBasedIndex` по `.cs`: имя enum → его члены |
| `RobustEnums` | разбор `enum.Type.Member` по правилу движка и выборка из индекса enum'ов |
| `ChangeEnumReferenceFix` | quick fix: ближайший тип или член в `enum.Type.Member` |
| `RobustPrototypeHierarchy` (lookup) | предки и потомки прототипа; вниз — через индекс ссылок |
| `RobustPrototypeHierarchyProvider` | Ctrl+H по id прототипа: дерево наследования в обе стороны |
| `RobustYamlSettings` / `RobustYamlConfigurable` | настройки: автопоиск + список каталогов |
| `protocol/.../RobustYamlModel.kt` | rd-модель: `componentFields(string) -> RobustDataField[]` |
| `RobustYamlHost.cs` | бэкенд: датафилды типа через symbol cache ReSharper |
| `RobustBackend` | project-сервис: rd-вызов с фронтенда и кэш ответов |

## Неочевидные решения

**`AdditionalLibraryRootsProvider` обязателен.** Без него демон подсветки не запускается на файлах
вне content root: `TextEditorHighlightingPassRegistrarImpl.instantiatePasses` не создаёт проходы
для файла без валидного `CodeInsightContext`. Проявляется при открытии SS14 солюшеном, когда
`Resources` не входит в проект. Не работают и потому были отброшены: `DefaultHighlightingSettingProvider`
с `FORCE_HIGHLIGHTING`, `HighlightingSettingsPerFile.setHighlightingSettingForRoot`, свой
`ProblemHighlightFilter` (фильтры комбинируются по И).

**`equals`/`hashCode` у `SyntheticLibrary` обязаны учитывать корни.** По ним платформа считает
дельту при `fireAdditionalLibraryChanged`; иначе изменение настроек не применится до перезапуска.

**Имена компонентов берутся из имён файлов, а не из PSI.** Весь анализ .NET живёт в бэкенде за
rd-протоколом: у фронтенда нет ни резолва, ни типов, ни атрибутов. Эвристика `SpriteComponent.cs` →
`Sprite` промахивается на `[ComponentProtoName]` (17 файлов из 2414 в ss14-wega).

Формулировка «парсера нет вовсе» при этом устарела. В 2026.2 объявлен
`lang.parserDefinition language="C#" → CSharpKotoParserDefinition`, и дерево строится настоящее:
у строкового литерала есть свой класс `CSharpStringLiteralExpression` с `getContentRange()` и
`getLiteralType()` (все восемь форм, включая raw и интерполированные), к нему зарегистрирован
`lang.elementManipulator`, а сам Rider вешает на него ссылки —
`psi.referenceContributor language="C#"` с `CSharpWebReferenceContributor`. Синтаксис фронтенду
доступен, семантика нет; на выводы про имена компонентов это не влияет, а вот ссылки, автокомплит
и ховер внутри литерала на этом и построены.

**Корней ресурсов два и они вне content root.** `Resources` рядом с прототипами и
`RobustToolbox/Resources` (там `error.rsi`, `EngineFonts`). Путь с ведущим `/` считается от корня
ресурсов, без него — от `Resources/Textures` (405 из 11690 `sprite:` в ss14-wega абсолютные).
Индекс по `.yml` опрашивается в `ProjectScope.getAllScope`, а не `getContentScope`: прототипы
подключены как `SyntheticLibrary` и в content scope не попадают.

**Ключ `icon:` не является путём.** Из 112 значений 74 — id прототипов статус-иконок
(`JobIconPilot`). В списке путевых ключей только `sprite`, `rsiPath`, `path`, `sound`, `texturePath`:
на них 16273 значения и 1 реальный промах (`empty.rsi` в `vending_machines.yml`).

**Индекс id читает строку целиком, а не «до конца значения».** `id: BaseMappingSpawnAction # not
abstract` — 660 таких строк (423 уникальных id), и все они выпадали из индекса, потому что regex
требовал конец строки сразу за значением. Ещё три вида — `id : X` с пробелом перед двоеточием
(YAML это допускает) и один в кавычках. Из-за одного такого объявления 12 ссылок `parent:`
выглядели битыми; после фикса на ss14-wega не резолвится 0 ссылок из 18824.

**Для `state:` ошибки не подсвечиваются.** 6818 из 18479 объявлены в прототипах, где спрайт
унаследован через `parent:`, — статически такой `state` не проверить. Только ссылка и автокомплит.

**Аргументы атрибута нельзя матчить как `\(([^)]*)\)`.** В
`[DataField("graph", required:true, customTypeSerializer:typeof(PrototypeIdSerializer<...>))]`
вложенный `typeof(...)` рвёт захват, и атрибут не распознаётся вовсе. Матчится только
необязательный первый строковый литерал: `\[DataField(?:Attribute)?\s*(?:\(\s*"([^"]+)")?`.
Эта ошибка стоила 4% покрытия полей компонентов.

**Аргументы того же атрибута нельзя читать от конца совпадения.** Регекс выше съедает `("graph"`
вместе с именем, поэтому `argumentsOf(text, match.range.last)` упирается в запятую, не находит
открывающей скобки и возвращает пустую строку: у любого `[DataField("x", required: true)]` флаг
`required` не виден вовсе. Заметить это было нечем — флаг читается только как «да», а его
отсутствие ничего не ломает. Разбор начинается от конца **имени** атрибута, с пропуском
необязательного суффикса `Attribute`; после фикса компонентов с обязательными полями стало 358
вместо 271, и нарушений на ss14-wega по-прежнему 0.

**Сериализатор прототипа опознаётся по `PrototypeId` в имени, а не по суффиксу `Serializer`.**
Бэкенд матчит суффикс и не ошибается, потому что следом требует `[Prototype]` у найденного типа
(`KindOf`); индекс такого вопроса задать не может — это другой файл. Без более строгого имени
`ConstantSerializer<DrawDepthTag>` и `FlagSerializer<CollisionLayer>` проходят за виды прототипов,
и одни только `drawdepth:` (398 значений), `mask:` (594) и `airBlockedDirection:` (29) попадают
под rename, которому там делать нечего. Все семь настоящих сериализаторов несут в имени
`PrototypeId`, а 250 применений `TimeOffsetSerializer`, `ResPathSerializer` и прочих — нет.

**Датафилды: имя из поля, плюс `[IdDataField]`/`[ParentDataField]`/`[AbstractDataField]`**
(они дают `id`, `parent`, `abstract` — без них покрытие полей прототипов 57%).
Поля собираются по цепочке наследования: класс → базовые по именам из `class X : Y`.

**Атрибут не обязан быть первым в списке.** `[ViewVariables(VVAccess.ReadWrite), DataField("fixtures")]`
и `[NetworkedComponent, RegisterComponent]` — обычное дело, поэтому все атрибутные регексы
начинаются с `[\[,]\s*`, а не с `\[`. Только `Fixtures.fixtures` — 568 ключей.

**Класс без датафилдов всё равно нужен в индексе.** `[RegisterComponent] public sealed partial class
PointLightComponent : SharedPointLightComponent` не содержит ни одного `DataField`, а
`BasePowerNetComponent : BaseNetConnectorComponent<IPowerNet>` — ни `DataField`, ни
`RegisterComponent`: любой отбор файлов по маркеру рвёт цепочку наследования на таком звене
(1581 ключ на одном `PointLight`). Индексируются все `.cs` с объявлением класса — 12374 файла,
14500 записей, полный прогон вне IDE 3 секунды. Запись `class:` пишется для каждого класса,
у которого есть базы или поля.

**Поле после вложенного класса принадлежит внешнему.** В `AccessOverriderComponent` между
`DenialSound` и `AccessLevels` объявлен вложенный `WriteToTargetAccessReaderIdMessage`, поэтому
«последний класс перед offset» врёт. Владелец ищется по диапазонам фигурных скобок
(`classScopes` — посимвольный автомат со строками, символьными литералами, `@""` и комментариями),
самый узкий диапазон, содержащий offset. Без этого — 46 потерянных ключей и мусорные поля
в автокомплите вложенных типов.

**`class` нельзя искать без модификаторов.** `\bclass\s+(\w+)` попадает в текст `/// Use Cost
property on derived class instead.` — дальше все датафилды файла приписываются классу `instead`
(так терялся весь `ListingPrototype`). Объявлению обязан предшествовать хотя бы один модификатор,
и ловить надо `class|record|struct`.

**`class X : Y;` (C# 12) обрывает список баз.** У `public sealed partial class
EmitSoundOnLandComponent : BaseEmitSoundComponent;` тела нет, поэтому `[^\{]+` съедал базу вместе
со следующими объявлениями — и класс, шедший следом, вообще не находился. База читается до `{`,
`;` или конца строки.

**`[IncludeDataField]` — это тоже база.** `[IncludeDataField] public SpriteSpecifier.Rsi Icon`
подмешивает поля `Rsi` (`sprite`, `state`) прямо в ключи компонента: 878 ключей на одном `Icon`.
Тип поля кладётся в список базовых классов по последнему сегменту имени.

Покрытие на ss14-wega (62251 ключ компонентов, 129387 ключей прототипов), замерено прогоном
самого индекса: **99.93%** для компонентов (45 непокрытых) и **99.999%** для прототипов
(1 непокрытый). Каждый из 46 проверен вручную — этих ключей в C# нет: у `PointingArrow` есть
`offset`, `rogue`, `startPosition`, `endTime`, но не `duration`/`step`/`speed`; у `PointLight`
есть `lightMask` и `autoRot`, но не `mask`. Это мёртвый текст в самих прототипах, и его же
можно подсвечивать как ошибку.

**Инспекция полей обязана кэшировать.** Аннотатор и автокомплит спрашивают поля раз на файл или
раз на вызов, а `LocalInspectionTool` — на каждый ключ, то есть тысячи запросов к индексу на файл
при каждом нажатии клавиши. `RobustDataFields` держит `ConcurrentHashMap` в
`CachedValuesManager.getCachedValue(project)` с зависимостью от `PsiModificationTracker.MODIFICATION_COUNT`.
Проверяются только прямые ключи объявления (`declaration.mapping === keyValue.parentMapping`):
ключи вложенных структур принадлежат своим классам, и знать их индекс не обязан.

**Инспекции не работают вне content root — валидация живёт в аннотаторе.**
`HighlightingSettingsPerFile.shouldInspect` содержит
`if (ProjectScope.getLibrariesScope(project).contains(file) && !fileIndex.isInContent(file)) return false`,
а прототипы подключены как `SyntheticLibrary`. Поэтому `LocalInspectionTool` на них не запускается
вообще: аннотатор красит `type: Sprit`, а инспекция на соседний `parent:` молчит. Проверки вынесены
в `RobustValidation` и вызываются из аннотатора, когда
`HighlightingLevelManager.shouldInspect(element)` вернул `false`; инспекции остаются для случая,
когда прототипы всё же в content (и для Inspect Code), дублей не будет.

**Подсветку файла в дереве одним `problemFileHighlightFilter` не включить.**
`GeneralHighlightingPass` сообщает в `WolfTheProblemSolver` только после проверки
`PsiManager.isInProject(file)`, которая сводится к `FileIndexFacade.isInContent`. То есть
для файлов вне content платформа не отдаёт проблемы в Wolf в принципе, независимо от фильтра.
Чтобы дерево красилось, придётся звать `WolfTheProblemSolver.weHaveGotProblems` самим — по данным
индексов, без открытия файлов.

**Ключ `id` валидировать нельзя, а `parent`/`proto`/`prototype`/`entity` — можно.** Вложенных
`id:` 7774, и 3% из них — имена анимаций и состояний (`radiating`, `blinking`, `fade_out`),
а не прототипы. По остальным четырём ключам на ss14-wega 21387 ссылок и ровно одно срабатывание —
настоящая ошибка контента (`MachineBoard.prototype: WeaponEnergyTurretStation`). Не считаются
ссылками: `null` (14 штук), YAML-теги `!type:BoardNodeEntity { ... }` (3), булевы и числа.

**Дубли id считаются в пределах вида, и по файлу их не поймать.** Один и тот же id у разных видов
легален (`Syndicate` — 4 раза: антаг, департамент и прочее), поэтому индекс хранит значение как
`kind@offset` со списком через `;`: два объявления в одном файле иначе схлопнулись бы в одно
значение. На ss14-wega 26984 id, 204 вида, дублей в пределах вида 0.

**BOM ломает построчные regex.** 284 файла прототипов начинаются с `EF BB BF`, из-за чего первая
строка `- type: constructionGraph` не матчилась и 249 id уезжали с пустым видом. В IDE
`FileContent.contentAsText` BOM снимает, но в регексе он всё равно допущен явно.

**Ключ картинки в тултипе — не произвольная строка, а `URL.toExternalForm()`.**
`DocumentationEditorPane` оборачивает `DocumentationImageResolver` в `JBHtmlPaneImageResolver`,
и тот спрашивает мапу внешней формой URL, построенного Swing из атрибута `src`
(`JBHtmlPaneImageResolver.getImage`). Со строкой-меткой (`src='robust-sprite'`) URL не строится,
резолвер не зовётся и поповер вечно крутит спиннер. `isUrlSafe` режет `vbscript`, `smb`,
`javascript`; `file` на Linux проходит. Формы `file:///x` и `file:/x` дают одинаковый
`toExternalForm`, поэтому ключ берётся как `png.toNioPath().toUri().toURL().toExternalForm()`
и подставляется и в `src`, и в мапу.

**У `<img>` обязаны быть `width`/`height`.** `ImageView.updateImageSize` берёт размер из атрибутов,
а без них спрашивает `image.getWidth(imageObserver)`; для не догруженной картинки это `-1`,
и подставляется `DEFAULT_WIDTH = 38` (`bipush 38` в байткоде). Пересчёта после догрузки в уже
показанном поповере не происходит, поэтому спрайт вечно рисуется 38×38 независимо от увеличения.

**Ховер по пути `.rsi` показывает состав, а не случайный кадр.** Раньше без соседнего `state:`
бралась `icon.png`, а при её отсутствии — первый PNG по порядку детей, то есть по сути случайный
спрайт (`cleave` у `abilities_heretic.rsi`). Теперь для пути на каталог `.rsi` рисуется сетка
миниатюр состояний из `meta.json`; когда рядом есть `state:`, поведение прежнее — один кадр.
Имена состояний берутся регексом `"name"\s*:\s*"([^"]+)"` от подстроки после `"states"`: в 400
проверенных `meta.json` ключ `name` вне `states` не встречается ни разу. Каждое состояние — это
отдельный `<state>.png`, поэтому у каждой миниатюры свой файловый URL и трюки с фрагментами не
нужны. Сетка сделана таблицей: `JBHtmlPane` — это Swing HTML, flex в нём не работает. Картинки и
подписи лежат в разных `<tr>`: пока имя было внутри той же ячейки, длинное состояние
(`gazer_beam_charge`) переносилось на вторую строку и `valign='bottom'` сдвигал соседние картинки
по вертикали. Подпись помечена `nowrap`, поэтому ширину колонки диктует самое длинное имя —
из-за этого колонок три, а не четыре: на `equipped-INNERCLOTHING` четвёртая уезжала бы в
горизонтальный скролл. Обрезать имена многоточием нельзя: `equipped-INNERCLOTHING` и
`equipped-INNERCLOTHING-monkey` стали бы неразличимы. Чтение и масштабирование десятков PNG
вынесено в `asyncDocumentation`.

**Отрисованные кадры кэшируются, иначе поповер каждый раз собирается заново.** На
`abilities_heretic.rsi` это 45 чтений PNG с обрезкой и масштабированием на каждое наведение —
видно как перезагрузку картинок. Кэш — `CollectionFactory.createConcurrentSoftValueMap`, ключ
`url@timeStamp@target`: `timeStamp` инвалидирует запись при изменении файла, `target` разделяет
крупное превью (256) и миниатюру сетки (64), мягкие ссылки отдают память под давлением GC.

**Оформление попапов — платформенное, а не самодельные `padding`.** Все четыре таргета собраны из
`DocumentationMarkup`: `DEFINITION_START/END` (шапка с сигнатурой), `CONTENT_START/END` (тело),
`SECTIONS_START` + `SECTION_HEADER_START`/`SECTION_SEPARATOR`/`SECTION_END` (пары ключ-значение),
`GRAYED_START/END` (приглушённое). Отступы и типографика тогда совпадают с C#-документацией.
Цвета берутся из текущей схемы редактора через
`HtmlSyntaxInfoUtil.appendStyledSpan(sb, TextAttributesKey, text, 1.0f)`, причём теми же ключами
`RobustYamlColors`, что и подсветка в редакторе, — имя компонента и путь к ресурсу в попапе того же
цвета, что в YAML. Экранировать текст нужно самому: `appendStyledSpan` этого не делает.

**Кликабельные имена состояний пробовали и откатили.** Имена оборачивались в
`<a href='robust-state:<urlencoded>'>`, а `DocumentationLinkHandler` (EP
`com.intellij.platform.backend.documentation.linkHandler`) по клику клал имя в
`CopyPasteManager.copyTextToClipboard`. Не прижилось: в `LinkResolveResult` есть только
`resolvedTarget`, варианта «обработал, не перерисовывай» нет, поэтому каждый клик перестраивал
поповер — он рос на пару пикселей и переставал закрываться по уходу мыши. Вернуть из handler'а
`null` тоже нельзя: `LinksKt.handleLink` отдаёт необработанную ссылку в `browseAbsolute`, а
`BrowserUtil.isAbsoluteURL` — это `^[\w+.\-]{2,}:`, под который `robust-state:` подходит, и
платформа попыталась бы открыть её внешним приложением. Имена оставлены обычным текстом.

**`computeDocumentation` зовётся в отменяемом read action.** Стек (снимался через
`Throwable().stackTrace`): `ImplKt$computeDocumentation$2 <- InternalReadAction.insideReadAction <-
InternalReadAction.tryReadCancellable <- ApplicationImpl.tryRunReadAction`. Любой запрос write lock
(демон, индексация, ввод) отменяет такой read action, и он стартует заново, поэтому сборка обязана
быть дешёвой: готовый `DocumentationResult.Documentation` мемоизируется в статическом
`createConcurrentSoftValueMap` по ключу `url@timeStamp(meta.json)@цвет`, и повторный вызов
становится O(1). Мигание картинок, из-за которого всё это копалось, на деле возникало только при
клике по ссылке (перестроение попапа) и ушло вместе с отказом от кликабельных имён;
перетаскивание попапа тоже оказалось ложной тревогой — `EditorMouseHoverPopupManager.createHint`
не зовёт `setMovable`, и hover-попап не движим ни для нас, ни для C#. Диагностику по вердикту
`HoverPopupContext.compareTo` (`SAME`/`SIMILAR`/`DIFFERENT`) см. выше: наши таргеты приходили с
одним и тем же `PsiElement`, то есть `SAME`.

**Документация строится синхронно, если кадры уже в кэше.** `asyncDocumentation` показывает
промежуточное состояние, и на каждое наведение картинки мигали заново. Теперь сначала пробуется
сборка только из кэша (`cachedThumbnail`, при первом же промахе — отказ), и лишь при промахе
уходит в асинхронную ветку. Тип возврата у лямбды `asyncDocumentation` — не `DocumentationResult`,
а `DocumentationResult.Documentation`.
Само собой закрытие поповеров плагином не управляется: это хинт платформы, и на тайловых WM он
может висеть до клика.

**PNG внутри `.rsi` — лента кадров.** Первый кадр вырезается по `size` из `meta.json`
(234 из 300 проверенных PNG крупнее кадра), увеличивается nearest-neighbor, иначе пиксель-арт мылится.

**Цвета наследуются от ролей платформы** (`INSTANCE_FIELD`, `METADATA`, `STRING`), как это делает
стоковый YAML. Галочка «Inherit attributes from» стирает пользовательский цвет — это поведение
платформы (`SchemeTextAttributesDescription.apply` пишет `INHERITED_ATTRS_MARKER` вместо значений),
из плагина не чинится.

**Цвет пишется через `updateText`, а не в `textRange`.** `scalar.textRange` у `YAMLQuotedTextImpl`
включает кавычки, и запись `#FF0000` по этому диапазону даёт `color: #FF0000` — в YAML это
комментарий, значение становится пустым. `YAMLScalarImpl.updateText` идёт через
`ElementManipulators.handleContentChange`, а `YAMLScalarElementManipulator.getRangeInElement`
построен по `getContentRanges()`, то есть меняется только содержимое внутри кавычек. В ss14-wega
3656 hex-значений в двойных кавычках, 63 в одинарных и ровно 2 без кавычек — оба в
`Recipes/Construction/Graphs/utilities/lighting.yml`, и оба в игре не работают.

**XML-doc не индексируется, а читается при ховере.** Файл уже известен из
`findComponentFile`/`findKindFile`, а поповер открывается редко, поэтому один `VfsUtilCore.loadText`
дешевле лишнего индекса. Блок собирается снизу вверх от объявления класса: строки `///` копятся,
пустые строки, атрибуты (`[RegisterComponent]`, многострочные `[Access(...)]`) и директивы
препроцессора пропускаются, любая другая строка обрывает поиск — иначе к классу приклеится
документация предыдущего объявления. Прогон самого кода по ss14-wega: summary найден у 1562 из
2414 файлов `*Component.cs` (64%). Из 852 остальных 355 содержат `<summary>` где-то в файле, но
проверенные вручную (`DamageVisualsComponent`, `MapTextComponent`) документируют поля, а не класс.
`<inheritdoc/>` (2226 штук) отдельной ветки не требует: тег стоит вместо `<summary>`, поэтому
summary просто нет и включается тот же подъём к базовому классу.

**Подъём к базе окупается плохо, а обход партиалов обязателен.** Прогон кода индекса и парсера
по ss14-wega: 1555 summary у самого класса, 27 у базы, итого 1582 из 2414 (65%). Прирост дают
почти одни `BaseAccentComponent` — недокументированные компоненты наследуют напрямую `Component`,
а он в стоп-листе, иначе одно и то же описание базового класса движка висело бы на половине
компонентов. Одновременно убран fallback «взять первый класс файла»: он давал 7 попаданий, и все
семь — документация случайного соседнего типа. Файлы класса перебираются все, а не
`getContainingFiles(...).firstOrNull()`: 1013 имён классов объявлены больше чем в одном файле
(у `Clyde` 45 партиалов, у `AtmosphereSystem` 19), документация лежит в одном из них, а порядок
файлов индекс не гарантирует — с ранним выходом поповер появлялся бы через раз и по-разному
после каждой переиндексации.

**Документация датафилда ищется в два шага: индекс, потом текст.** Класс-владелец находится
обходом цепочки наследования по значениям `class:` (`parseFields`), без единого чтения файла;
только потом файлы этого класса открываются и `RobustDataFieldIndex.findField` даёт offset
атрибута, а `RobustXmlDoc.summaryAt` — блок над ним. `findField` обязан сверять владельца через
`ownerAt`, а не довольствоваться тем, что файл взят по нужному классу: в файле обычно несколько
типов (соседние, партиалы, вложенные — как `WriteToTargetAccessReaderIdMessage` внутри
`AccessOverriderComponent`), и одноимённый `[DataField]` вложенного типа подсунул бы чужое
описание молча. Прогон по ss14-wega: 10823 поля в индексе, `findField` находит обратно все 10823,
summary есть у 6713 (62%), полный проход 6.8 секунды.

**Таргет документации обязан переживать write action.** `computeDocumentation` считается
асинхронно, и между ним и `documentationTargets` пользователь успевает печатать. `VirtualFile` и
строки это переживают, поэтому `Pointer.hardPointer(this)` здесь корректен; таргет с `PsiElement`
внутри требовал бы `SmartPsiElementPointer`, иначе элемент станет невалидным и утащит за собой всё
PSI-дерево.

**Свотч цвета — свой `lineMarkerProvider`, а не `colorProvider`.** Через `ElementColorProvider`
иконку рисует платформа, и `ColorLineMarkerProvider$MyInfo` открывает пикер как
`showPopup(project, color, listener, point, true)` — альфа включена всегда, а флаг через провайдер
не передать. С альфой `ColorValuePanel.updateTextField` дописывает к полю Hex `%02X` альфы, и
`"#eb943d"` читается там `EB943DFF` в поле на шесть цифр — видно `943DFF`. Значение в файле при этом
не трогалось, но выглядело так, будто пикер выдумал канал и обрезал цвет. Теперь `RobustColorGutter`
открывает пикер с альфой ровно тогда, когда она есть в значении (`#RGBA`, `#RRGGBBAA`) — это же
единственный случай, когда её читает движок. Ветка старого диалога (`ide.new.color.picker` выключен)
повторена, как у платформы; запись идёт `WriteCommandAction` с одной группой, чтобы Ctrl+Z откатывал
выбор целиком, а не каждый шаг мыши по квадрату. Формы hex у Robust ровно четыре
(`Color.TryFromHex`): длина строки 4, 5, 7, 9, альфа последняя, короткая форма дублирует нибл.
Регистр и наличие альфы сохраняются от исходного значения: в контенте 2185 значений строчными
против 943 прописными.

**Каркас rd-бэкенда: что оказалось не так, как в шаблоне.** `ktOutput` в `protocol/build.gradle.kts`
задваивал путь (`.../plugins/com/jetbrains/rider/plugins/robustyaml`), потому что `RiderPluginId`
уже содержит весь пакет — базовый путь должен быть просто `src/rider/main/kotlin/`.
`[SolutionComponent(Instantiation.DemandAnyThreadSafe)]` для протокольного хоста не годится:
`Demand` означает создание по требованию, а хост никто не запрашивает — endpoint не
зарегистрируется. Нужен `ContainerAsyncAnyThreadSafe`, он создаётся при композиции контейнера
солюшена. Хост обязан быть под `#if RIDER`: `JetBrains.RdBackend`/`Rider.Model` есть только в
`ReSharperPlugin.RobustYaml.Rider.csproj`, а ReSharper-вариант собирается тем же исходником.
Фронтенду нужен `bundledModule("intellij.rider.rdclient.dotnet")` — `project.solution`
(`SolutionHostExtensionsKt`) лежит именно там и без этой зависимости не резолвится.

**Аргумент атрибута нельзя вычислять как константу.** `CSharpAttributeInstance.PositionParameters()`
падает с `Cannot get runtime features with Universal`
(`ModuleReferenceResolveContextExtensions.GetRuntimeFeatures` → `IsCSharpSimplePredefined`):
вычисление константы требует конкретного модуля, а перегрузки `GetSymbolScope` с явным
`IModuleReferenceResolveContext` нет — перезапрос типа через `GetSymbolScope(candidate.Module,
true, true)` ассерт не снимает. Имя берётся из синтаксиса: `member.GetDeclarations()` →
`IAttributesOwnerDeclaration.Attributes` → `Arguments[0].Value as ICSharpLiteralExpression` →
`Literal.GetText().Trim('"')`. Резолв не нужен вовсе.

**Значение по умолчанию — тоже синтаксис, и по той же причине.** Инициализатор читается
`member.GetDeclarations()` → `IFieldDeclaration.Initial` либо `IPropertyDeclaration.Initial`
(общего интерфейса с `Initial` нет: `IInitializerOwnerDeclaration` отдаёт `ITreeNode Initializer`,
про который неизвестно, тот ли это узел) → `IExpressionInitializer.Value.GetText()`. Вычислять
константу нельзя ровно так же, как у аргумента атрибута, — нужен конкретный модуль.

Показывается не всё. `default!` приезжает завёрнутым в `ISuppressNullableWarningExpression`
(`.Operand` снимает обёртку), а `default` и `default(T)` — это `IDefaultExpression`; и то и другое
означает «автор ничего не положил», таких датафилдов в ss14-wega 763. Бесскобочный `new()` значит
«пусто», что уже сказано типом, — ещё 683. Зато `IObjectCreationExpression` с аргументами или
с телом инициализатора остаётся: это 491 объявление вида `new SoundPathSpecifier("/Audio/…")`,
где значение и есть ответ. Остальное — 1812 чисел, 1028 строк, 824 булевых и 751 `Color.Orange` —
как раз то, ради чего ховер открывают. Отбор сделан по типам узлов, а не по тексту: `default!`
и `new()` строками ловятся, но `new (0)` с пробелом или `default (int)` — уже нет.

**Имя атрибута в синтаксисе — без суффикса `Attribute`.** `GetAttributeShortName()` из метаданных
даёт `DataFieldAttribute`, а `IAttribute.Name.ShortName` для `[DataField("spawned")]` — `DataField`.
Из-за несовпадения бэкенд молча возвращал 0 полей. Сравнение идёт по имени со снятым суффиксом.

**Песочница живёт в `.intellijPlatform/sandbox/`.** Каталог `build/idea-sandbox/` остался от старой
версии Gradle-плагина и не обновлялся — логи и подложенная dll бэкенда там протухшие, диагностика
по ним врёт. Актуальный `idea.log` и `plugins/ReSharperPlugin.RobustYaml/dotnet/*.dll` — в первом.
Протухшие 306 МБ удалены; если каталог появится снова, значит его создала не текущая сборка.

**Предел обхода и брошенное исключение — это два способа соврать «я всё знаю».** `Collect`
останавливался на `MaxTypes` и отдавал собранное через `Resolved`, то есть с флагом, по которому
фронтенд кладёт ответ в `ready` до ближайшей правки `.cs`: недосчитанные поля становились бы
«неизвестными ключами» на всю сессию, причём молча и без переспроса. Теперь полнота обхода едет
наружу (`out bool complete`), и неполный ответ уходит как `Unbuilt` — ровно то же правило, что уже
действовало для `InheritorLimit`. Замер: самая широкая иерархия ss14-wega — 10 типов из 32, то есть
предел сегодня не достигается, но перестал быть тихим. Вторым тем же самым была голая граница
эндпоинта: `owner.Type` в неявном универсальном контексте роняет NRE, фронтенд ловит сбой,
убирает ключ из кэша — и тип спрашивается заново на каждом проходе демона, каждый раз с полным
поиском по символам. `try/catch` возвращает `Unbuilt`, отмена (`OperationCanceledException`)
пробрасывается, потому что она не ответ. Заодно: список наследников стал множеством
(`EntityPrototype` объявлен четырежды, автокомплит показывал дубли) и сортируется, а `PrototypeKinds`
снимает `Unlift()` как все соседи.

**ReSharper-пакет собирался пустым и всё равно публиковался.** В RESHARPER-сборку попадают только
маркер зоны и сгенерированная rd-модель — весь `RobustYamlHost` под `#if RIDER`, — то есть в
Visual Studio ставился плагин, который не делает ничего, а `pushNuGet` висел на
`finalizedBy(publishPlugin)`, то есть отправлял его **после** уже отгруженного zip: упади токен, и
релиз оказывался опубликован наполовину. Теперь `IsPackable=False`, `packDotNet` снят с
`finalizedBy(buildPlugin)`, `pushNuGet` — с публикации; обе задачи остались зарегистрированными,
вернуть — одна строка. Проект при этом **продолжает собираться**, и это не инерция: он сторожит
границу `#if RIDER`, потому что Rider SDK там не подключён и любое Rider-only обращение мимо
директивы падает именно здесь.

**Версии платформы держались в двух файлах и синхронизировались комментарием.** Фронтенд берёт
`ProductVersion` из `gradle.properties`, бэкенд — `SdkVersion` из `src/dotnet/Plugin.props`, и
формы у них разные (`2026.2` против `2026.2.0.1`), поэтому одна из другой не выводится. Передавать
значение из Gradle отвергнуто: `Plugin.props` читается и при сборке солюшена прямо в IDE, а без
Gradle свойство пустое и восстановление пакетов ломается. Вместо этого сверка при конфигурации по
ведущей паре `<год>.<минор>`. Цена расхождения именно в том, что его не видно: `WaveVersion`
режется из `SdkVersion` строкой в `Directory.Build.props`, бэкенд со старым SDK объявляет старую
волну, хост его не грузит — и ховеры с автокомплитом молчат ровно так же, как молчат на непрогретом
бэкенде. Сторож проверен обломом: подменённый `2026.3.0.1` роняет конфигурацию с текстом про оба
файла, возврат — снова тишина.

**`FindInheritors` помечен `[Obsolete]`, и это нашёл компилятор, а не ревью.** Текст причины —
«base type substitution applied to a derived class has no sense»; нам она не мешает, потому что
подстановка у результата не читается, берётся только `GetTypeElement().ShortName`. Неустаревшую
перегрузку офлайн найти не удалось: ни XML-доков, ни самой `JetBrains.ReSharper.Psi.Search.dll`
в кэше NuGet и в дистрибутиве фронтенда нет. Пока живём с предупреждением.

**Раздача идёт своим репозиторием плагинов, а маркет — необязательная ветка.** `updatePlugins.xml`
на ветке `gh-pages`, zip — ассетом GitHub Release; пользователь вставляет URL в Manage Plugin
Repositories и дальше обновляется штатно. Файл собирается **из `plugin.xml`, приехавшего в zip**,
а не из исходников: версия и `since-build` там уже пропатчены `patchPluginXml`, и репозиторий,
обещающий не то, что лежит в архиве, хуже отсутствующего. `until-build` с 1.1.0
проставляется в самом дескрипторе (`patchPluginXml.untilBuild`, ветка выводится из `ProductVersion`:
2026.3 → `263.*`), и генератор берёт его оттуда же: плагин стоит на внутренних API, проверенных на одной
сборке Rider, и следующий мажор надо собрать и попробовать, а не разрешить. До 1.1.0 ограничение
стояло только в `updatePlugins.xml`, а IDE читает дескриптор установленного плагина — поэтому 1.0.1
под 2026.2 молча загрузился в 2026.3 и повесил Solution Explorer. Заметки релиза и `<change-notes>` берутся из
одного места — первого блока `CHANGELOG.md`, — иначе диалог обновления и страница релиза говорили
бы разное. Публикация в маркет пропускается, когда секрета `PUBLISH_TOKEN` нет, а не роняет прогон.
Коммит в `gh-pages` помечен `[skip ci]`: CI объявлен на `push` без фильтра веток и иначе собирал бы
плагин на каждую публикацию xml.

**`plugin.xml` лежит в zip не сам по себе, а внутри jar — и проверка на подделанном архиве этого
показать не могла.** Первый релиз 1.0.0 собрался, тесты прошли, GitHub Release опубликовался, а
следующий шаг упал голым `StopIteration`: `next(n for n in zf.namelist() if
n.endswith('META-INF/plugin.xml'))` не нашёл ничего. `buildPlugin` кладёт в архив
`<плагин>/lib/*.jar`, дескриптор внутри jar, то есть zip надо открывать дважды —
`zipfile.ZipFile(io.BytesIO(zf.read(jar)))`. Перебираются оба jar: у `-searchableOptions`
дескриптора нет вовсе. Цена ошибки в том, **как** она была «проверена»: генератор гонялся до релиза,
но по архиву, который я собрал сам из настоящего `plugin.xml`, — то есть проверялась ветка разбора
XML и не проверялась единственная неизвестная, раскладка архива. Теперь тело шага вынимается из
самого workflow регексом и запускается по **опубликованному** ассету (`gh release download`), так
что проверяется то, что поедет.

**Каталоги-гиганты в репозиторий не попадают, а семимегабайтный `nuget.exe` попадал.**
`.gradle/` (1.6 ГБ), `.intellijPlatform/` (5.4 ГБ) и `build/` — это локальные кэши, они в
`.gitignore` с самого начала, и в истории их нет ни одного коммита (`git log --diff-filter=A`
по этим путям пуст). Клон — 170 файлов и 2.79 МиБ, из которых 7.4 МБ занимали два виндовых
бинарника из шаблона. `tools/nuget.exe` звали только `runVisualStudio.ps1` и `publishPlugin.ps1`,
а сама цепочка `.ps1` давно не работает: `settings.ps1` указывает на
`ReSharperPlugin.RobustYaml.sln`, тогда как в репозитории `.slnx`. Публикацию при этом делает
Gradle своим `pushNuGet` (`dotnet nuget push`), то есть терять нечего — удалены четыре `.ps1`,
`nuget.exe` и run-конфигурация `VisualStudio.xml`, которая их запускала. `tools/vswhere.exe`
остаётся: его зовёт `build.gradle.kts` на Windows, чтобы найти MSBuild от Visual Studio, и без
него сборка .NET-стороны в CI ушла бы на `dotnet msbuild` — другое поведение, а не чистка.

**CI гонял только `:buildPlugin` и `:testDotNet`.** 220 случаев фронтенда — тех самых, которыми
закрыто всё структурное (носитель тега, сегмент пути, отступ дефиса), — не запускались нигде, кроме
рабочей машины. Теперь `:test` стоит отдельным шагом рядом с `:testDotNet`: падение каждого из них
означает разное, и в одной строке они бы слиплись. В `Deploy.yml` обе сюиты добавлены **перед**
`:publishPlugin`, а не оставлены на CI: тег можно поставить на коммит, которого push-сборка не
видела, а публикация версии необратима.

Проверенные компиляцией сигнатуры 262: `solution.GetProtocolSolution()` из
`JetBrains.ReSharper.Feature.Services.Protocol`, `ReadLockCookie` из
`JetBrains.ReSharper.Resources.Shell`, `services.Symbols.GetSymbolScope(LibrarySymbolScope.FULL,
caseSensitive: true).GetElementsByShortName(...)`, `member.GetAttributeInstances(false)` +
`GetAttributeShortName()` + `PositionParameters()[0].ConstantValue.StringValue`,
`member.GetXMLDoc(true)?.Value`. Endpoint ставится через `SetSync`, а не `Set` (последний помечен
internal/obsolete). Клиент — `IRdCall.sync(request, RpcTimeouts.default)`, звать только из
фонового потока.

**Бэкенд принимает имя класса, а не имя компонента.** Фронтенд уже резолвит `Sprite` →
`SpriteComponent` и `entity` → `EntityPrototype` своими индексами, поэтому склейка `+ "Component"`
на стороне хоста была лишней и заодно отрезала прототипы: одним `typeFields(className)` работают
оба случая.

**`GetAllSuperTypeElements` для сбора датафилдов непригоден.** Внутри `TypeElementUtil` результат
копится в `HashSet<ITypeElement>`, поэтому предки приходят в порядке хэшей: при одноимённом
`[DataField]` в наследнике и базе победитель случайный и меняется между запусками. Хуже другое —
наружу выходят голые `ITypeElement[]`, без `ISubstitution`, и поле `T NetType` из
`BaseNetConnectorComponent<IPowerNet>` так и уедет во фронтенд буквой `T`. Поэтому обход свой,
в ширину, очередью пар `(ITypeElement, ISubstitution)`: подстановка копится как
`outer.Apply(super.GetSubstitution())` (`SubstitutionImpl.Apply` прогоняет значения аргумента
через себя), стартовое значение — `EmptySubstitution.INSTANCE`, чей `Apply` возвращает аргумент
как есть. Первое встреченное имя выигрывает, то есть поле берётся у ближайшего класса.

**Короткое имя класса неоднозначно — `FirstOrDefault` по нему врёт.** `EntityPrototype` объявлен
в ss14-wega четырежды: настоящий прототип в `Robust.Shared/Prototypes/`, вложенный
`SpriteSpecifier.EntityPrototype` в `Robust.Shared/Utility/SpriteSpecifier.cs` (три члена, ни
одного `[DataField]`) и два в тестах анализаторов. Порядок `GetElementsByShortName` не определён,
и бэкенд молча отдавал 0 полей, взяв вложенный класс. Кандидаты сортируются
(`(it as ITypeMember)?.GetContainingType() == null` — верхнеуровневые первыми: сам `ITypeElement`
интерфейс `ITypeMember` не наследует, им становятся только вложенные) и перебираются до первого
с непустым результатом.

**Вид прототипа для валидации берётся из типа поля и из сериализатора.** В контенте 909 полей
`ProtoId<T>`/`EntProtoId` и 235 `customTypeSerializer: typeof(...)`, тогда как enum-датафилдов
единицы — поэтому первая проверка значений строится вокруг id прототипов, а не enum. Порядок
разбора: сначала `customTypeSerializer` (у `[DataField("graph", customTypeSerializer:
typeof(PrototypeIdSerializer<ConstructionGraphPrototype>))] public string Graph` тип поля — просто
`string`, вид записан только в сериализаторе), иначе тип поля после раскрытия коллекций
(`List<ProtoId<X>>` и `ProtoId<X>[]` встречаются наравне с голым `ProtoId<X>`). Сериализатор
опознаётся по суффиксу `Serializer`, а не по точному имени: их семь штук
(`PrototypeIdSerializer` 149, `AbstractPrototypeIdArraySerializer` 33, `PrototypeIdDictionarySerializer`
24, `PrototypeIdHashSetSerializer` 20, `PrototypeIdListSerializer` 6, `PrototypeIdValueDictionarySerializer`
2, `AbstractPrototypeIdSerializer` 1), и точное сравнение потеряло бы 86 полей из 235.
`EntProtoId` в обеих формах (с параметром и без) — всегда `entity`: параметр там ограничивает
компонент, а не вид. Сам вид читается из `[Prototype("entity")]` на классе прототипа; вывод из
имени класса (`XPrototype` → `x`) применяется только когда атрибут есть, но без литерала —
класс без атрибута прототипом не считается.

**Первый аргумент атрибута — не обязательно тег.** `[DataField(required: true)]` даёт первым
аргументом `required: true`, и «взять первый литерал» называет поле `true`. На ss14-wega таких
объявлений 883 (664 из них `required:`) против 2454 со строковым первым аргументом. Нужны две
проверки: `ICSharpArgument.NameIdentifier == null` (аргумент позиционный) и кавычки по краям
текста литерала. `Trim('"')` тоже неверен — снимать надо ровно одну пару. Регексная версия
(`\(\s*"`) этой ошибки не делает, поэтому промах выглядел как «у части полей бэкенд не знает
типа»: имя `true` просто не совпадало с ключом, тип не печатался, а описание приходило из индекса
и поповер оставался на месте. Спуск по пути на том же промахе обрывается целиком и отдаёт пустой
список — тихая деградация стала явной только там.

**Без `CompilationContextCookie` тип поля не строится.** `CSharpField.get_Type()` в неявном
универсальном контексте роняет NRE внутри `CSharpTypeFactory.CreateType`, а
`GetTypeElementByCLRName` пишет в лог `Implicit UniversalModuleReferenceContext detected` через
`Logger.Fail` — те самые сотни WARN в `idea.log` были наши. Проявлялось как «вложенные ключи
молчат»: на прямых ключах часть типов всё же строилась, а спуск по пути требует `get_Type()` для
каждого поля вложенного типа. Контекст берётся у модуля найденного типа:
`mySolution.GetComponent<PsiModuleResolveContextManager>().GetOrCreateModuleResolveContext(
module.ContainingProjectModule, module, module.TargetFrameworkId)` →
`CompilationContextCookie.GetOrCreate(...)`. `IModuleReferenceResolveContext` лежит в
`JetBrains.Metadata.Reader.API`, а не в `...Psi.Modules`.

**`GetExplicitUniversalContextIfNotSet` ничего не чинит.** Он кладёт в thread-local тот же
`UniversalModuleReferenceContext.Instance`, меняя только `IsContextExplicit()`: ассерт ругается не
на universal, а на то, что контекст никто не выбирал. Поэтому им закрыт лишь поиск по короткому
имени (модуль до поиска неизвестен, курица-яйцо) и fallback для модулей без
`ContainingProjectModule` — типы там по-прежнему могут не строиться, зато лог не засоряется.

**Вложенные ключи резолвит бэкенд, а не фронтенд.** `sprite:` внутри `data:` у `VisualOrgan`
принадлежит не компоненту, а `PrototypeLayerData`, поэтому ховер молчал на всём, что глубже
прямого ключа объявления, — и выглядело это как «работает через раз». Запрос стал парой
`(className, path)`: фронтенд поднимается от ключа до `declaration.mapping`, собирая имена ключей
(нестрого через `YAMLSequence` — элемент списка своего сегмента не даёт), а бэкенд идёт по пути,
раскрывая тип каждого сегмента. У вложенных ключей есть тип, но нет XML-doc: summary всё ещё
достаётся регексным `findField` от класса-владельца, а он вложенных структур не знает.

**Раскрытие словаря обязано идти до раскрытия `IEnumerable`.** `Dictionary<K,V>` — это
`IEnumerable<KeyValuePair<K,V>>`, поэтому `GetElementTypesForGenericEnumerable` даёт
`KeyValuePair<Sex, PrototypeLayerData>`, у которого нет ни одного `[DataField]`, и вложенные ключи
не находятся вовсе. В YAML имя ключа — это `K`, а вложенные ключи принадлежат `V`, значит нужен
`GetElementTypesForGenericType(type, predefined.GenericIDictionary, 1)`. Раскрытие останавливается
на `string`: он тоже `IEnumerable<char>`.

`GetElementTypesForGenericType` помечен `[CanBeNull]` и отдаёт `null` штатно — в частности когда
тип не наследник запрошенного generic-типа (`if (!typeElement.IsDescendantOf(genericTypeElement))
return null;`). То есть на любом не-словаре без проверки на null получается NRE. Соседний
`GetElementTypesForGenericEnumerable` этим не страдает только потому, что внутри делает
`?? EmptyList<IType>.InstanceList`.

**`[IncludeDataField]` на бэкенде — ребро графа, а не поле.** `[IncludeDataField] public
SpriteSpecifier.Rsi Icon` ключа `icon` не даёт, он подмешивает `sprite`/`state` из `Rsi`, поэтому
тип поля уезжает в ту же очередь обхода, что и базы, а сам член в результат не попадает.

**Кэш бэкенда держит `Deferred`, а не готовые списки.** Пока вызов был блокирующим (`sync`),
`computeIfAbsent` не годился: `ConcurrentHashMap` держит лок бина всё время работы лямбды, а внутри
сидело ожидание до `RpcTimeouts.default` — любой другой ключ с тем же хэшем бина ждал вместе с ним,
и `clear()` из VFS-листенера тоже; плюс JDK запрещает мутировать мапу изнутри лямбды
(`IllegalStateException: Recursive update`). С `scope.async { }` лямбда возвращается мгновенно —
под локом создаётся только `Deferred`, ожидание вынесено в `await()` снаружи, а `cache.remove(key)`
при неудаче исполняется уже в корутине. Поэтому пара мап с `locks` больше не нужна: роль защиты от
дублей играет сам `Deferred`. Неудачный ответ по-прежнему не кэшируется, иначе один таймаут при
холодном старте бэкенда навсегда пометил бы тип как «полей нет».

**Отсутствие summary больше не означает отсутствие поповера.** У 852 компонентов из 2414
над классом нет ни одной строки `///` (`SpriteComponent` — как раз такой), база `Component`
в стоп-листе, и раньше ховер по `type: Sprite` молчал вовсе. Теперь при пустом summary печатается
`class <Owner> : <Base>`, а имя класса берётся через `RobustXmlDoc.extract(source, candidates)`,
а не `candidates.first()`: candidates — это гипотезы, построенные из имени в YAML
(`X`, `SharedX`, `XComponent`), и у компонентов с `[ComponentProtoName]` первая из них
не существует.

**«Полей нет» и «бэкенд не смог» — разные ответы, иначе тип спрашивается вечно.** Пока ответом был
просто список, пустота означала и то и другое, а раз пустое не кэшируется, `LatheRecipePrototype/
materials` (`Dictionary<ProtoId<MaterialPrototype>, int>` — значение `int`, полей у него правда нет)
запрашивался заново на каждом проходе демона: в логе четыре одинаковых запроса за 3 мс. Ответ стал
структурой `RobustFieldsReply { resolved, fields }`: `resolved=false` — тип не найден среди
кандидатов или у поля не построился тип (`???`), такое не кэшируется; `resolved=true` с пустым
списком — стабильный факт, кэшируется. Обрыв спуска по пути (нет такого сегмента) считается
`resolved=true`, потому что непостроенные типы отлавливаются отдельной проверкой на каждом шаге.

**Ответ с непостроенными типами кэшировать нельзя — он выглядит успешным.** Один и тот же
`LatheRecipePrototype` в соседних запусках дал `[parent=latheRecipe, result=entity, materials=material,
categories=latheCategory]` и `[parent=latheRecipe]`: 12 полей пришло в обоих случаях, но во втором
типы не построились, и в ховере вместо `EntProtoId?` стояло `???`, а секция `Prototype` исчезала.
Пустой ответ мы не кэшируем, а такой — кэшировали, и `???` залипал до правки `.cs`. Признак взят
из декомпиляции: `UnknownType.GetPresentableName` возвращает буквально `"???"`, поэтому хост
проверяет presentable name (подстрокой — бывает `List<???>`) и на первом же неизвестном типе
отдаёт пустой список, чтобы фронтенд переспросил позже.

**Путь считается от произвольного элемента, а не от маппинга.** У пустого элемента списка (`- `
под `layers:`) своего маппинга ещё нет, поэтому `getParentOfType(position, YAMLMapping)` находил
маппинг компонента, путь получался пустым и автокомплит предлагал поля `Sprite` вместо полей
`PrototypeLayerData`. `pathAt` поднимается по родителям и добавляет сегмент только когда пройденный
узел был **значением** ключа (`current.value === child`): так набираемый ключ в путь не попадает,
а `YAMLSequence` его прозрачно пропускает. `taken` (уже занятые ключи) берётся только если путь
самого маппинга совпал с путём позиции — иначе в элементе списка отфильтровались бы ключи внешнего
компонента.

**Словарь во фронтенде виден по флагу в модели, а не по догадке.** На уровне `reactants:` ключи —
это id реагентов, а поля `ReactantInfo` начинаются уровнем ниже, внутри `Oil:`. Фронтенд отличить
это сам не может (бэкенд съедает словарный сегмент и на оба уровня отвечает полями значения),
поэтому в `RobustDataField` добавлено поле `dictionary`: если владелец последнего сегмента —
словарь, автокомплит полей молчит, а id предлагает `keyKindAt` по `keyPrototypeKind`. Проверка
на `Dictionary<string, X>` при этом не нужна: вид там просто `null`, и списка id не будет.

**Сегмент пути после словаря — это ключ YAML, а не поле.** У `amount:` внутри `Oil:` путь
получается `reactants/Oil`, и бэкенд честно искал в `ReactantInfo` поле с именем `Oil` — отдавал
0 полей на всём, что глубже словаря. Фронтенд про словари не знает (он просто собирает имена
ключей), поэтому сегмент съедается на стороне хоста: после поля, чей тип — `IDictionary<,>`,
следующий сегмент пропускается. Элемент списка своего сегмента не даёт изначально, поэтому
`layers` такой пары не требует.

**Автокомплит полей до бэкенда не доходил и всегда предлагал ключи корня.** Внутри `Oil:` он
показывал `conserveEnergy`, `maxTemp`, `name` — поля самого `ReactionPrototype`, потому что брал
`RobustDataFields.forPrototype` от объявления, не глядя на глубину: регексный индекс знает только
прямые ключи. Теперь путь считается от объявления до маппинга под курсором
(`pathToMapping` — тот же обход, что и `pathTo`, но от маппинга, потому что при автокомплите
`YAMLKeyValue` ещё не существует), и при непустом пути список приходит из `cachedFields(root, path)`.
Индексная ветка остаётся для прямых ключей: она работает без солюшена и без прогретого бэкенда.

**У `[DataRecord]` датафилды — сами члены, атрибута на них нет.** `[DataRecord] public partial record
struct ReactantInfo(FixedPoint2 Amount, bool Catalyst)` не содержит ни одного `[DataField]`, поэтому
`Collect` отдавал по такому типу 0 полей: `reactants:` в каждой реакции знал вид ключа
(`reagent`), но внутри `Oil:` не было ни автокомплита `amount`/`catalyst`, ни описаний. Таких
объявлений 30 в 15 файлах. Требование атрибута снимается только для типа с `[DataRecord]`, но
взамен нужен фильтр мусора, который раньше давал сам атрибут: `!IsStatic` убирает константы и
`static readonly` (у `[DataRecord]`-классов вроде `GridSpawnGroup` они есть), а
`GetAccessRights() == PUBLIC` — приватные backing fields позиционных параметров
(`<Amount>k__BackingField` иначе приехал бы во фронтенд ключом `<amount>k__BackingField`) и
сгенерированное `protected virtual Type EqualityContract` у record-классов. Методы (`Deconstruct`,
`Equals`, `PrintMembers`, операторы) фильтра не требуют: `IMethod` наследует `IFunction`, но не
`ITypeOwner`, а тип возврата лежит в `IFunction.ReturnType`. Атрибут ищется тем же способом, что и
`[Prototype]` — по всем декларациям плюс метаданные: `record struct` частично генерируется
компилятором.

**`EntProtoId?` — это `Nullable<EntProtoId>`, а не аннотация.** `ProtoId<T>` и `EntProtoId` —
`readonly record struct`, поэтому вопросительный знак у них порождает настоящую обёртку, и
`ShortName` у типа поля — `Nullable`. Сравнение по имени промахивалось молча: у
`[DataField] public EntProtoId? Result` в поповере есть и тип, и summary, но нет секции `Prototype`,
а автокомплит и валидация по виду не работают. В контенте таких объявлений 326 (`EntProtoId?` —
129, остальное — `ProtoId<X>?`). Снимается `TypesUtil.Unlift()`: у nullable value type отдаёт
underlying, у остальных — сам тип, так что вызов безопасен без предварительной проверки. У
`HashSet<ProtoId<X>>?` обёртки нет — там `?` относится к ссылочному типу, поэтому `categories`
работал и до фикса.

**Стоковый автокомплит YAML глушится `stopHere`, и для этого нужен `order="first"`.** Ключи, уже
встречающиеся в документе, предлагает `org.jetbrains.yaml.completion.YamlStructuralKeysCompletionContributor`
(`intellij.yaml.jar`) с типом значения вместо вида: рядом с нашим `Oil | reagent` вставали
`{} Chlorine | object` и `Silver | number`. `CompletionResultSet.stopHere()` останавливает только
тех, кто идёт **после** нас, а стоковый contributor зарегистрирован без `order`, то есть порядок
между ним и нами не определён — поэтому наш EP объявлен `order="first"`. Глушим не всегда, а лишь
когда список непустой: иначе там, где мы ничего не знаем, пользователь остался бы вообще без
автокомплита.

**Элемент списка — не позиция ключа, а двоеточие об этом не знает.** Ключ от значения отличался
одним вопросом «есть ли двоеточие слева от каретки», и у элемента блочного списка его нет никогда:
пустой `- ` под `visMask:` считался позицией ключа, значения enum брались из `keyValues` (у не-словаря
он пуст), и автокомплит отвечал «No suggestions». Набранная буква положения не меняет — двоеточия
по-прежнему нет, — так что выглядело это как «работает через раз». Теперь подъём по родителям решает
прямо: что встретилось первым, маппинг или элемент списка. Пустой `- ` под `components:` при этом
остаётся позицией ключа, потому что текстом он неотличим (автокомплит подставляет свой идентификатор,
и элемент в обоих случаях скаляр), а отвечает на него ветка ключей — у поля-словаря значений нет.
Проверять `atKeyPosition` в одиночку осталось только ей.

**`taken` без маппинга под курсором отключался молча.** На пустой строке внутри объявления PSI не
даёт `YAMLMapping` (позиция ещё принадлежит документу), и фильтр занятых ключей выключался —
автокомплит предлагал `id`, `result`, `completetime`, уже написанные строкой выше. Ищется ближайший
маппинг, чей путь совпал с путём позиции, а при пустом пути запасной вариант — `declaration.mapping`.

**Автокомплит id фильтруется обратным индексом, а не перебором `sites`.** Имён ключей, за которыми
стоит вид прототипа, 163 (в контенте ~15600 значений), тогда как старая эвристика знала четыре —
на `graph:`, `board:`, `spawn:`, `reagent:` автокомплита не было вовсе, а на `parent:` предлагались
все 30620 id вперемешку. Вид ключа даёт `RobustValidation.expectedKind` (та же пара
`prototypeKind`/`keyPrototypeKind`, что и в валидации: у ключа маппинга берётся ключевой вид, у
значения и элемента списка — обычный). Обратная выборка «вид → id» сделана отдельным индексом:
фильтровать готовый `ids(project)` через `sites(id)` нельзя, это 30620 обращений к `processValues`
под read action на каждый Ctrl+Space, и первое же нажатие клавиши выбрасывает всю работу через
`ProcessCanceledException`. Индексер переиспользует разбор `RobustPrototypeIdIndex.prototypeIds`,
поэтому regex один на оба индекса. Замер прогоном самого индекса: 3105 файлов, 205 видов,
30620 id, полный проход 184 мс. Сужение списка: `parent:` — 14083 вместо 30620, `graph:` — 96,
`categories:` — 8. Кэш выборки — `ConcurrentHashMap` в `CachedValuesManager` по виду, потому что
у `entity` за одним ключом стоят тысячи файлов.

**`XmlNode.Value` у элемента — всегда `null`.** `member.GetXMLDoc(true)?.Value` компилируется,
не бросает исключений и честно везёт `null` через rd, поэтому поле `summary` в модели было
заполнено у нуля полей и выглядело это как «бэкенд не отдаёт документацию». Контракт BCL:
текст отдают только узлы `Text`, `CDATA`, `Comment` и `Attribute`, у `Element` и `Document`
свойство равно `null`; содержимое берётся через `InnerXml`/`InnerText`. Нужен `InnerXml`, а не
`InnerText`: внутри summary живут `<see cref>`, `<c>`, `<para>`, и `RobustXmlDoc.toHtml` их
превращает в `<code>`/`<p>`. Сам узел берётся из `GetXMLDescriptionSummary(true)`, запасной путь —
`GetXMLDoc(true)?.SelectSingleNode("descendant-or-self::summary")` (неизвестно, отдаёт ли
`GetXMLDoc` корень `<member>` или сразу `<summary>`). Флаг `expand: true` по документации сборки
наследует doc от базы, когда у члена его нет, и раскрывает `<inheritdoc/>` и `<include/>` — те
самые 2226 тегов, ради которых регексный фронтенд лезет по цепочке наследования руками.

**Ховер асинхронный: `DocumentationResult.asyncDocumentation`.** Kotlin-перегрузка принимает
suspend-лямбду и допускает `null` (проверено компилятором — метаданные читаются плохо), поэтому
внутри зовётся `IRdCall.startSuspending(request)` (scheduler имеет дефолт) вместо `sync`. Чтение
индексов внутри лямбды обязано идти через `smartReadAction(project) { }`: нужен read action, и
дожидаться конца индексации тоже приходится.

**`Wrong thread RdCall` асинхронностью не лечится — нужен шедулер протокола.** Предупреждение
печатает `com.jetbrains.rdclient.protocol.RdDispatcher` (класс лежит в `lib/intellij.rd.client.base.jar`,
в нём же строки «Must be executed on UI thread or background threads with special permissions» и
поля `allowedOnThisThread`/`allowedOnAnyThread`). Протокол Rider разрешает обращения с UI-потока
либо с фонового, которому выдано разрешение через `allowBackgroundThreadAndSuppressPumping`;
корутина на `Dispatchers.Default` не подходит, и переход с `sync` на `startSuspending` сам по себе
ничего не изменил. Вызов оборачивается в
`withContext(model.protocol?.scheduler?.asCoroutineDispatcher)` — `RdBindableBase.protocol`
nullable, у непривязанной модели вызывать нечего.

**Инвалидация кэша типов — по `.cs` в VFS, а не по `PsiModificationTracker`.** Трекер тикает на
любое изменение PSI, включая набор текста в самом YAML, — кэш C#-типов сбрасывался бы на каждое
нажатие клавиши. Цена: правка открытого `.cs` не видна до сохранения. `IRdCall` умеет
`startSuspending(lifetime, req, scheduler)`, но корутины не нужны — все вызывающие
(`computeDocumentation`, автокомплит) и так на фоновом потоке, а лишний вызов снимает кэш.
`MessageBus.connect(CoroutineScope)` избавляет сервис от отдельного `Disposable`.

**Аннотатор бэкенд не ждёт вообще, даже с таймаутом.** `runBlocking` в `annotate` блокирует поток
демона, держащий read lock, а rd-вызов исполняется на шедулере протокола, привязанном к UI-потоку:
взаимная блокировка. Плюс демон отменяется `ProcessCanceledException` на каждое нажатие клавиши,
а `runBlocking` про отмену read action не знает и висит до конца таймаута. Даже успешный таймаут
даёт недетерминированную подсветку: успел ответ — ошибка есть, не успел — нет. Поэтому у
`RobustBackend` две точки входа: `typeFields`/`field` (suspend, для ховера и автокомплита) и
`cachedFields`/`cachedField` — синхронные, читают только готовую мапу `ready`, при промахе тихо
запускают загрузку и возвращают `null`. Когда ответ пришёл, зовётся `DaemonCodeAnalyzer.restart()`
— по байткоду это `markAllFilesDirty` + `synchronized stopProcess`, никаких threading-ассертов,
звать можно из корутины. Перезапуск отложен на 300 мс и склеен `AtomicBoolean`: каждый `restart()`
отменяет текущий проход демона, и без склейки на файле с десятками типов проход никогда не дойдёт
до конца — не тормоза, а livelock, в котором вся посчитанная работа выбрасывается.

**У словаря вид прототипа берётся с ключа, а `UnwrapType` раскрывает его по значению.** В
`Dictionary<ProtoId<X>, Y>` id стоит ключом YAML-маппинга, поэтому `PrototypeKinds` возвращает
пару: `Key` считается через `GetElementTypesForGenericType(..., GenericIDictionary, 0)`, `Value` —
через прежний `UnwrapType` (индекс 1 плюс `IEnumerable`), и обе едут во фронтенд отдельными полями
`keyPrototypeKind`/`prototypeKind`. Тем же расколом отличаются сериализаторы:
`PrototypeIdDictionarySerializer<TValue, TPrototype>` проверяет ключи, а
`PrototypeIdValueDictionarySerializer<TValue, TPrototype>` — значения, различаются только суффиксом
имени. У обоих прототип идёт **вторым** параметром, поэтому `FirstTypeArgument` заменён на
`LastTypeArgument`: у всех семи сериализаторов и у `ProtoId<T>` прототип последний, так что одна
ветка покрывает все случаи (первым аргументом молча забирались 26 полей).

**Один id может принадлежать нескольким видам, поэтому сравнение идёт по множеству.** `Syndicate`
объявлен четырежды (антаг, департамент и прочее), а порядок обхода индекса не гарантирован —
`sites(...).first().kind` дал бы ложную ошибку через раз и по-разному после каждой переиндексации.
Проверка звучит как `kind in kinds`, а сообщение печатает все найденные виды.

**Типизированная проверка id глушит старую эвристику, а не дополняет её.** `unknownPrototypeId`
(четыре имени ключей, существование id без учёта вида) остаётся для проектов без солюшена, но
выходит молча, если `cachedField` по этому же ключу вернул непустой `prototypeKind`, — иначе на
`parent:` висели бы две ошибки сразу. Пока данных от бэкенда нет, `typedField` возвращает `null`,
то есть новая проверка молчит и по неготовности, и по незнанию типа: ошибок по догадке не бывает.

**Хост обязан знать спец-имена датафилдов, иначе `parent` не находится.**
`[ParentDataFieldAttribute(typeof(AbstractPrototypeIdArraySerializer<EntityPrototype>))] public
string[]? Parents` даёт по имени члена ключ `parents`, тогда как в YAML он `parent`. Регексный
индекс на фронтенде спец-имена знал изначально (`[IdDataField]`/`[ParentDataField]`/
`[AbstractDataField]` — 253 атрибута в ss14-wega), хост — нет, поэтому `cachedField(EntityPrototype,
[], "parent")` не находил ничего: типизированная проверка молчала, ошибку выдавала старая эвристика
(у неё quick fix нет), а в ховере не было ни типа, ни секции `Prototype` — summary приходил из
регексного индекса и создавал впечатление, что бэкенд ответил. Там же вторая половина промаха:
сериализатор у `[ParentDataField]` передан **позиционным** `typeof(...)`, а `SerializerArgument`
искал только именованный `customTypeSerializer:` — все 32 объявления в контенте позиционные.
Теперь берётся первый аргумент-`typeof` независимо от имени; посторонний сериализатор вида не даст,
потому что `KindOf` требует `[Prototype]` на классе, а `LastTypeArgument` отсекает типы без
параметров.

**Атрибут ищется по всем декларациям и с запасным путём через метаданные.** Прототипы —
`partial`-классы, и Robust генерирует для них вторую декларацию исходным генератором;
`GetDeclarations().FirstOrDefault()` попадал то в неё, то в настоящую, поэтому вид получал то
`parent`, то `categories` — при неизменном коде между запусками. Перебираются все декларации
(`FindAttribute`), а если деклараций нет вовсе (тип пришёл из скомпилированной сборки), атрибут
берётся через `GetAttributeInstances(AttributesSource.Self)`, и литерал — из `PositionParameters()`.
Литерал обязателен: `[Prototype("tile")] ContentTileDefinition` и `[Prototype("Tag")] TagPrototype`
по имени класса не выводятся, а на этих двух видах 54 поля. Всего в контенте 17 объявлений с
литералом против 172 без. Разбор литерала из метаданных обёрнут в `try`: вычисление константы
требует конкретного модуля и в универсальном контексте падает с `Cannot get runtime features with
Universal`. Вывод `[Prototype(-1)]` (приоритет загрузки, а не имя) обрабатывается тем же
требованием кавычек в `ExplicitName`.

**Виды приходят не сразу: результат зависит от прогретости символьных кэшей ReSharper.** Один и
тот же запрос `EntityPrototype` в соседних запусках дал сначала `categories` без вида, потом с
видом — при неизменном коде. Пустой ответ бэкенда поэтому не кэшируется вовсе (`cache.remove(key)`),
иначе холодный старт навсегда помечает тип как «полей нет»: в логе это видно парой
`0 fields for 'SpriteComponent/layers'` → `14 fields` по одному ключу.

**Корни прототипов ищутся от корней ресурсов, а не как `<верхний уровень>/Prototypes`.** Движковые
прототипы лежат в `RobustToolbox/Resources/EnginePrototypes` — уровнем глубже и с другим именем,
поэтому 128 id (113 `audioPreset`, 5 `shader`, 5 `entity`, 4 `entityCategory`, 1 `uiTheme`) в индекс
не попадали вовсе, а ссылки на них есть в сотнях файлов (`HideSpawnMenu` в 209, `unshaded` в 237).
`autoDetect` берёт каталоги с суффиксом `Prototypes` у base, его детей и корней ресурсов;
`RobustResources.resourceRoots(base)` выделена чистой функцией от каталога, чтобы не возникло цикла
с `collectRoots`. `findPrototypeRoots` обязан кэшироваться на `VFS_STRUCTURE_MODIFICATIONS` плюс
`RobustYamlSettings.state` (`BaseState` — это `ModificationTracker`): платформа спрашивает
`getAdditionalProjectLibraries`/`getRootsToWatch` при каждом построении области индексирования, а
цена вызова выросла с пары `findChild` до обхода десятков каталогов с `containsYaml` на каждого
кандидата.

**`:compileDotNet` не зависит от `:protocol:rdgen`.** После правки `structdef` C#-сторона собирается
против старого сгенерированного конструктора и падает на `CS1729: does not contain a constructor
that takes N arguments`. Модель перегенерируется отдельной задачей `./gradlew :protocol:rdgen`
(`:runIde` делает это сам).

**Отступ после Enter даёт форматтер, и `INDENT_SEQUENCE_VALUE` тут ни при чём.** После
`components:` платформа ставит следующую строку на +2 от ключа, тогда как SS14 пишет элементы
списка на уровне самого ключа. Настройка `YAMLCodeStyleSettings.INDENT_SEQUENCE_VALUE` (рядом
`SEQUENCE_ON_NEW_LINE`, `AUTOINSERT_SEQUENCE_MARKER`) относится к форматированию уже существующей
последовательности; в ss14-wega она и так выключена через `.editorconfig`
(`ij_yaml_indent_sequence_value = false`), а отступ всё равно +2. Пока дефис не набран, позиция
после `components:` текстом неотличима от вложенного маппинга, поэтому обработчиков два.

`RobustSequenceEnterHandler` — это **не** `EnterHandlerDelegate`, а обработчик самого действия
(EP `com.intellij.editorActionHandler`, `action="EditorEnter"`, `order="last"` — последний
зарегистрированный оказывается верхним в цепочке, поэтому сначала зовётся `original.execute`,
а правка делается после него). Делегатом эту точку не взять: `YAMLEnterAtIndentHandler` объявлен
с `order="first"` и, когда сам вставляет `- ` (`shouldInsertAutomaticHyphen`), возвращает из
`preprocessEnter` результат `Stop`, а по байткоду `EnterHandler` это `return` из всей обработки —
ни `postProcessEnter` у остальных, ни стандартная ветка не выполняются. Диагностика этого выглядела
парадоксально: под `reactiveEffects:` наш делегат отрабатывал и честно молчал (`sequence=false`,
там словарь), а под `components:` и `tileReactions:` не вызывался вовсе — ровно там, где YAML
вставляет дефис сам.

Последовательность опознаётся в три шага: `value is YAMLSequence` (список уже непустой — тип
спрашивать не надо), иначе `components` у прототипа, иначе флаг `RobustDataField.sequence`, который
хост считает как «`IEnumerable`, но не строка и не словарь». Средний шаг обязателен:
`ComponentRegistry : Dictionary<string, ComponentRegistryEntry>` — по типу словарь, а в YAML список
маппингов.

**Каретку приходится ставить дважды.** Сразу после `document.replaceString` строка содержит `- `,
но платформа по возвращении из `executeWriteAction` возвращает каретку на свою вычисленную позицию —
перед дефисом, и выглядит это как «дефис не вставился, курсор на пустой строке» (лог показывал
`line is now '  - ', caret at column 4`, а отложенный — `caret at column 2` при том же тексте).
Поэтому позиция повторно выставляется в `invokeLater`, с проверкой, что строка всё ещё ровно
`<отступ>- `: иначе перезапись сдвинула бы каретку у пользователя, успевшего начать печатать.

**Отступ тоже приходится ставить дважды, и строгая проверка это скрывала.** На списке, написанном
с отступом платформы, лог показал пару `Enter under sequence key 'vertices', indent 12` →
`After enter line 18 is '          - ', expected '            - '`: мы пишем 12, а к моменту
`invokeLater` строка уже переиндентирована code style на уровень ключа (10). Сравнение с ожидаемой
строкой не совпадало, страховка молча выходила, и наружу это выглядело как «дефис не туда, каретка
перед ним» — тот же симптом, что и у потерянной каретки, но причина другая. Теперь при расхождении
строка переписывается заново через `WriteCommandAction.runWriteCommandAction` (`invokeLater` идёт
уже вне write action), а условие остаётся узким — `settled.trim() == "-"`, то есть правим только
собственную вставку, к которой никто не успел притронуться.

`RobustSequenceIndentHandler` (EP `com.intellij.typedHandler`, `charTyped`, `order="last"`) остаётся
для дефиса, набранного руками: на строке из одних пробелов плюс `-` он смотрит выше первую непустую
строку и, если она кончается двоеточием, срезает лишние пробелы до её отступа. Здесь тип не нужен
вовсе — дефис уже объявил последовательность. `order="last"` нужен из-за стокового
`YAMLHyphenTypedHandler`: тот реагирует не на дефис, а на **пробел** после него (`c == ' '`, символ
`-` на `caret-2`) и зовёт `CodeStyleManager.adjustLineIndent`, то есть переиндентирует строку по
code style уже после нас. Впрочем, на существующих списках он бесполезен: внутри стоит условие
`sequence.getItems().size() == 1`, поэтому у `components:` с четырьмя элементами стоковая коррекция
не срабатывает вовсе.

**`RobustCodeStyleModifier` (EP `com.intellij.codeStyleSettingsModifier`) — тот же механизм, которым
свои настройки применяет EditorConfig.** Для YAML внутри каталога `Prototypes` он выставляет
`INDENT_SEQUENCE_VALUE = false`, чтобы стоковая переиндентация и Ctrl+Alt+L считали так же, как мы.
На ss14-wega он молчит: `.editorconfig` там уже задаёт `ij_yaml_indent_sequence_value = false`,
и менять нечего — но именно поэтому стало понятно, что отступ после Enter эта настройка не лечит. Проверка «слева одни пробелы» отсекает `useDelay: -0.5`
и второй дефис в `- -5`, а требование двоеточия у строки-владельца — `---` и продолжение уже
начатого списка (там отступ и так верный).

**Живые шаблоны попадают в автокомплит сами, но контекст надо спрашивать у оригинального файла.**
`LiveTemplateCompletionContributor` (`language="any"`, `order="first"`, `id="liveTemplates"`) кладёт
применимые шаблоны в тот же список, что и все остальные, — `shouldShowAllTemplates()` читается как
`!isUnitTestMode() || TestModeFlags.is(...)`, то есть в проде он истинен (легко прочесть наоборот:
там `ifeq`, а не `ifne`). Контекст он строит от `parameters.getPosition().getContainingFile()` —
от **копии**, которую автокомплит создаёт с `DUMMY_IDENTIFIER` внутри, а `virtualFile` у копии
лёгкий и не лежит ни под одним корнем. Пока `RobustTemplateContext` спрашивал `context.file`,
шаблоны молча выпадали из списка, и на `ent` всплывали только стоковые ключи, инфиксом которых
он является (`parent`, `placement`, `components`); при открытом попапе Tab принадлежит попапу,
поэтому скелет не раскрывался. Раскрытие с закрытым попапом при этом работало всегда — там файл
настоящий. Спрашивается `originalFile`.

**Наш контрибьютор объявлен `order="first, after liveTemplates"`, и вторая половина не менее важна,
чем первая.** `first` глушит стоковый YAML-контрибьютор, а `after liveTemplates` спасает шаблоны от
нашего же `stopHere()` (он стоит в восьми ветках и останавливает всех, кто **после**). Оба
контрибьютора без id объявлены `first`, то есть порядок между ними не определён, и `comp` внутри
`components:` появлялся бы через раз — ровно там, где мы отвечаем своими ключами. Встать за
шаблонами ничего не стоит: `LiveTemplateCompletionContributor` сам прогоняет остаток цепочки через
`runRemainingContributors` и добавляет шаблоны уже после её возврата. Тем же приёмом Rider
регистрирует свой `commands`.

**Ctrl+Space шаблонов не показывает никогда, и это не наша поломка.**
`ListTemplatesHandler.filterTemplatesByPrefix` берёт шаблон, только если текст документа перед
кареткой `endsWith(template.getKey())`. На пустом префиксе не заканчивается ничем. Полный список
применимых шаблонов даёт Ctrl+J — то самое действие, из которого фильтр и позаимствован.

**Дефис в шаблоне — переменная, а не литерал.** Enter под `components:` уже оставляет `- `
(`RobustSequenceEnterHandler`), и шаблон `comp`, начинавшийся с `- type:`, давал `- - type:` —
поломка, которую устроили две фичи плагина, согласившись друг с другом. Живой шаблон не умеет
говорить «эта часть иногда», поэтому дефис вычисляет макрос (EP `liveTemplateMacro`,
`RobustSequenceDashMacro`): он читает **текст** строки слева от `templateStartOffset` и идёт назад
через пробелы — нашёл дефис, значит элемент уже открыт. PSI там спрашивать нечего: на момент
раскрытия аббревиатура удалена, а текст ещё не вставлен. Та же мина была у `ent` и `proto`.

**`hasBackground = false` у декларативного инлея — это не «без фона», а «красить как текст».**
Перегрузка с `boolean` — обёртка над настоящим методом: `true` даёт `HintFormat.default`, `false` —
`HintFormat.default.withColorKind(TextWithoutBackground)`. Отсюда подсказка читалась продолжением
значения, а не аннотацией над ним. Формат задан явно: `HintColorKind.Default` (единственный вид,
который не исключение — `hasBackground()` в байткоде это «всё, кроме `TextWithoutBackground`»),
шрифт `ABitSmallerThanInEditor` и `OnlyPadding`. Внешний отступ (`MarginAndSmallerPadding`) пробовали
и убрали: он читается как зазор между значением и подсказкой, то есть как раз то, чего у подсказки
быть не должно. Цвет при этом остаётся схемным — мы говорим «это подсказка», красит тема.

**Якорь инлея — конец диапазона скаляра, и никаких обходов пробелов.** Хвостовые пробелы в
`textRange` плоского скаляра не входят (`RobustInlayAnchorTest` это и закрепляет: у `id: X `
последний символ диапазона — `X`), поэтому обход вперёд «до конца строки» ставит чип **за** пробелом
и делает ровно ту дырку, которую был призван убрать: на `station_beacon.yml:3`, где пробел
авторский, подсказка уезжала на колонку. Симптом лечения оказался неотличим от симптома болезни.
`relatedToPrevious = true` сохраняется: он уходит в `addInlineElement(offset, relatesToPrecedingText,
…)`, а тот кладёт маркер со `stickingToRight`, то есть при дописывании id буквы появляются слева от
подсказки, а не справа. Ценой остаётся один кадр дёрганья при наборе **хвостового** пробела, когда
маркер уехал, а пересчёт вернул его назад.

**`EndOfLinePosition` этот кадр убирает, и всё равно отвергнута.** Позиций во фреймворке три
(`InlineInlayPosition`, `EndOfLinePosition`, `AboveLineIndentedPosition`), и вторая привязана к
**номеру строки**, то есть к сдвигам внутри строки невосприимчива. Но точку вставки она берёт как
`Plan$Eol.getLineEndOffset()` → `addAfterLineEndElement`, то есть после всей строки — включая
хвостовой комментарий. Замер: строк с id-подобным ключом в прототипах 47376, с хвостовым
комментарием 805 (1.70%), и комментарии там длинные (`id: AirAlarmElectronics # ConstructionGraph:
AirAlarm`) — подсказка уезжала бы на десятки символов от значения. Меняем артефакт длиной в кадр,
возникающий при вводе бессмысленного в YAML символа, на постоянно неверное положение в 805 строках.

**Гибрид «где нет комментария — end-of-line» не работает по построению.** Конец строки считается
**после** хвостовых пробелов, поэтому на `id: X ` без комментария гибрид вернул бы ту же дырку.
Третье условие («и нет хвостовых пробелов») выключает гибрид ровно в тот момент, когда пробел
набирают, — то есть в единственном сценарии, ради которого он затевался; вдобавок смена вида позиции
— это уничтожение одного инлея и создание другого, то есть мигание вместо сдвига на колонку.

**Гуттер рисует только тот кадр, который назван, — это не то же, что берёт ховер.**
`findImage` при промахе падает на `icon.png`, а потом на **первый PNG по порядку детей**; у
`hierophant.rsi` `icon.png` нет, поэтому в гуттер приезжал первый кадр `full.png` (лист 96×128) —
угловой тайл стены, который в 16 px выглядит обломком. Тот же случайный кадр журнал уже отверг
однажды для ховера. `gutterFrame` рисует состояние, одиночный `.png` либо `icon.png`, а каталог без
него не получает иконки вовсе — ховер по такому пути и так показывает сетку всех состояний. Замер:
путей на `.rsi` 11563, из них 4212 с соседним `state:` (не затронуты), каталогов 4515, `icon.png`
есть у 60.8%.

**Structure View берётся точкой YAML, а фолдинг — обычной.** `LanguageFolding.forLanguage`
собирает все зарегистрированные билдеры в `CompositeFoldingBuilder`, то есть вклад аддитивен и
стоковые сворачивания остаются. А `lang.psiStructureViewFactory` резолвится в **один** инстанс на
язык: взяв его, плагин овладел бы структурой всех YAML в IDE. Поэтому вход через
`com.intellij.yaml.customStructureViewFactory` (`intellij.yaml.backend.jar`) — точку, которую YAML
держит ровно для этого: `null` в ответ оставляет стоковый вид, и это же возвращается в файле без
объявлений. `PsiTreeElementBase` при этом лежит в отдельном модуле `intellij.platform.structureView`,
его надо добавить в `bundledModule`.

**Сырых нулевых байтов в исходниках больше нет.** Их было три, и все осмысленные: страж «спрошено,
ответа нет» в `RobustInlayHints`, разделитель ключа кэша `"$kind\0$id"` в `ChangePrototypeIdFix` и
страж конца текста в `classScopes` (`RobustDataFieldIndex`, единственный известный журналу). Каждый
из них делал свой файл бинарным для `grep` — тот не говорит «совпадений нет», он вообще ничего не
печатает. Все три записаны escape-последовательностью `\u0000`: значение то же байт в байт, файлы
снова текстовые (`grep` по `RobustDataFieldIndex.kt` теперь даёт 13 совпадений вместо нуля строк).
Правило простое: символ нужен — пиши escape, а не байт. Четвёртый (`ABSENT` в `RobustSprites`) пролез уже после чистки и был найден
тем же способом — `grep -r` молча пропустил файл; проверка: `grep -rlaP '\x00' --include=*.kt src`.

Оба правила висят на одной галочке `alignSequenceDash` и требуют, чтобы позиция была внутри
объявления прототипа (`declarationAround`), — а не чтобы файл лежал в корнях прототипов: при
`autoDetect = false` корней нет вовсе, и правило молчало бы там, где всё остальное работает.
Перед PSI-запросом нужен `PsiDocumentManager.commitDocument`: оба обработчика зовутся, когда
документ уже изменён, а дерево ещё нет. Code style намеренно не читается: включённая галочка
и есть явное намерение писать в стиле SS14. На строке без `-`, стоящей на уровне ключей
прототипа, автокомплит обязан предлагать ключи прототипа (`abstract`, `suffix`), а не `type`:
`type` там — синтаксическая ошибка, элемент списка начинается с дефиса.

**Solution Explorer расширяется двумя EP Rider, а не платформенными.** Корень «Robust Prototypes»
даёт `solutionExplorerRootProvider` (`RiderExtensionPoints.xml`, area `IDEA_PROJECT`, namespace
`com.intellij`; те же EP используют `SolutionRootProvider`, `FoldersRootProvider` для attached
folders и `ScratchRootProvider`), покраску узлов — `solutionExplorerCustomization`
(`SolutionExplorerFileNode.update` в конце проходит по всем расширениям и зовёт
`updateNode(presentation, virtualFile)`). Своих файловых узлов писать не нужно: дети строятся
готовым `SolutionExplorerFileNode(project, file, nested, settings, isRoot, isAttachedFolder)`,
у которого `calculateChildren` берёт детей через `SolutionViewUtilsKt.getChildrenForSolutionView`
— это `VfsUtil.getChildren` минус `.DS_Store`/`obj`/`.idea`, без единого вопроса о принадлежности
проекту. Поэтому прототипы видны при выключенном Show All Files: отбор «чужих» файлов делает
`SolutionExplorerModelNode`, а он к файловым узлам отношения не имеет. Флаг `isAttachedFolder`
у нас `false` — иначе на узле появилось бы меню «Detach».

**Значение узла — список корней, а не константа.** `AbstractTreeNode.equals` — это «класс тот же»
плюс `Comparing.equal(myValue, other.myValue)`, а `hashCode` — хэш значения; по ним
`StructureTreeModel$Node.canReuse(that, element)` решает, оставить ли существующий `Node`
(`allowsChildren` и `hashCode` совпали, `matches(element)` истинно → `this.userObject =
that.userObject`, кэш детей `children: Reference` при этом не инвалидируется). С константой корень
навсегда «тот же самый», и появление нового каталога прототипов (подтянули сабмодуль
`RobustToolbox` — возник `EnginePrototypes`) не показывалось бы до перезапуска IDE, потому что
`findPrototypeRoots` пересчитывается по `VFS_STRUCTURE_MODIFICATIONS`, а дерево про это не знает.

**Расчёт проблемных файлов обязан сравнивать снимок перед `refresh()`.** `updateNode` зовёт
`schedule()`, а `ProjectView.refresh()` заставляет дерево заново звать `update()` на каждом узле,
то есть снова попадает в `updateNode`. Без проверки `if (computed == snapshot) return` это
бесконечный цикл: дерево перестраивается каждые полторы секунды, теряя раскрытые узлы и выделение.
`AtomicBoolean pending` не спасает — он схлопывает заявки внутри одного окна ожидания, а новый круг
начинается после его сброса.

**Уровень проблемы взят из поведения движка, а не придуман.** `ComponentRegistrySerializer.Read`
на неизвестное имя пишет `Log.Error("Unknown component '{compType}' in prototype!")` и делает
`continue` — прототип грузится без компонента; `PrototypeManager.cs:220` на неразрешимого предка
пишет `Sawmill.Error("Encountered invalid prototype while enumerating parents")` и тоже продолжает.
Значит компонент и `parent` — ошибка. Битый id в поле (`EntProtoId`, `ProtoId<T>`, ключи `proto`,
`prototype`, `entity`) при загрузке не проверяется вовсе и падает только при использовании —
это предупреждение. Поэтому индекс ссылок различает три префикса (`c:`, `p:`, `r:`), а не два.
Замер прогоном самих индексов по ss14-wega: 3100 файлов прототипов, 16975 ссылок на компоненты,
8151 на id, полный проход 126 мс, ошибок 0, предупреждение 1 — `WeaponEnergyTurretStation`
в `turrets.yml`.

**`ComponentAvailability.Ignore` ложных срабатываний не даёт.** Сервер регистрирует
`_factory.RegisterIgnore(IgnoredComponents.List)`, движок — `Input`, `AnimationPlayer`,
`GenericVisualizer`, `Sprite`; все эти компоненты объявлены классами в репозитории, поэтому индекс
имён их видит и «неизвестными» они не становятся.

**`migration.yml` даёт точную подсказку, но не делает id валидным.** Ключи словаря в множество
известных id не добавляются: миграция применяется только к картам, поэтому ссылка в прототипе
остаётся мёртвой — засчитай мы её, и настоящие поломки уходили бы молча. Зато это лучший источник
quick fix: не «похожее по Левенштейну», а буквально то, на что автор переименовал. Замер прогоном
`RobustMigrations.parse` по ss14-wega: строк-словарей в файле 617 (487 переименований,
130 удалений со значением `null` или пустым), regex не отвергает ни одной, дублей ключей нет;
единственная мёртвая ссылка контента чинится миграцией, мёртвых ссылок без записи 0, целей
миграции, которых нет среди прототипов, тоже 0 — фикс не может предложить несуществующий id.
Ещё 12 ссылок ведут на id, который миграция переименовывает, но который всё ещё объявлен —
это рабочие ссылки, и их не трогаем.

**`migration.yml` к прототипам не применяется.** `MapMigrationSystem` подписан на
`BeforeEntityReadEvent` от `MapLoaderSystem`, то есть переименовывает сущности только при чтении
карт; поля прототипов через миграции не резолвятся. Из-за этого `MachineBoard.prototype:
WeaponEnergyTurretStation` — настоящая мёртвая ссылка (в `migration.yml` она указана как
`WeaponEnergyTurretStation: WeaponEnergyTurretSecurity`), хотя турели в игре работают: значение
объявлено в `abstract: true` прототипе и перекрыто во всех трёх наследниках.

**Rename не трогает `migration.yml`, и это решение, а не недоделка.** Переименование id, на который
указывает правая часть какой-нибудь из 487 записей, оставляет запись смотрящей в пустоту. Дописать
туда новое имя технически несложно, но словарь — это контракт совместимости, по которому читаются
карты и на который смотрят снаружи; правкой чужого контракта рефакторинг не занимается, а решать за
автора, чем стала миграция после переименования, тем более. Что рефакторинг обязан не делать —
подсовывать эту мёртвую цель в quick fix: подсказка «переименовано в X» брала цель из словаря
не глядя, и после локального rename один битый id менялся бы на другой. Теперь цель предлагается,
только если она объявлена (и нужного вида, когда вид известен). На чекауте это ничего не меняет —
`MeasureMigrations` показывает 0 недостижимых целей, — и срабатывает только после правки у себя.

**`parent:` бывает блочным списком, и это ломало всю цепочку наследования.** Форм три:
скаляр (13305), инлайн-список (2469) и блочный список под ключом (60) — последний построчный regex
не брал вовсе, поэтому `MobVulpkanin` с родителями `BaseMobSpeciesOrganic` и `MobBloodstream`
выглядел как прототип без предков. Замер обязательных полей из-за этого показывал 137 нарушений
вместо нуля. Блочная форма читается **только** для `parent`: под `proto`/`prototype`/`entity` таких
списков в контенте ровно три, и все три — `SexToyComponent.Prototype` типа `List<string>`, то есть
не ссылки вовсе. Элемент списка обязан начинаться со строки (`(?m)^[ \t]*-`): без якоря regex
поймал `-TTS` внутри комментария `- TTS_speaker # Corvax-TTS` и объявил несуществующего предка.

**Обязательные поля считаются на смерженном наследовании, иначе шум в сотни срабатываний.**
`required: true` объявлен у 950 датафилдов, а `RequiredFieldNotMappedException` бросает
сгенерированный код десериализации — уже после того, как `ComponentRegistrySerializer`
(`ITypeInheritanceHandler`) смержил компоненты родителей, и никогда для `abstract: true`
прототипов: те не инстанцируются вовсе (`PrototypeManager.cs:135,175` — «Abstract parent?»).
Из 30493 объявлений 15823 имеют `parent`, 1310 абстрактны, так что проверка ключей только своего
объявления бессмысленна. Подъём по цепочке обязан быть накопительным и идти до конца: у наушников
`Clothing` объявлен трижды — `sprite` в `ClothingHeadsetAltCargo`, `equippedPrefix` в
`ClothingHeadsetAlt` и `slots` только в `ClothingHeadset`; остановка на первом предке с этим же
компонентом дала бы 10 ложных ошибок. Источник `required` — regex-индекс, а не бэкенд: так проверка
работает без солюшена и, главное, замер можно прогнать офлайн. Аргументы атрибута разбираются
балансировкой скобок (`argumentsOf`), потому что `[DataField("graph", required: true,
customTypeSerializer: typeof(PrototypeIdSerializer<X>))]` рвёт любой `\(([^)]*)\)`.
Замер `MeasureRequired` по ss14-wega: 271 компонент с обязательными полями, 12940 проверенных
неабстрактных `entity`, нарушений 0.

**Числа и bool проверяются только по типу от бэкенда — по имени ключа нельзя.** Имён датафилдов,
у которых в одном классе `bool`, а в другом что-то ещё, 26; худший — `state`: одновременно `bool`,
`string` и дюжина enum (`DoorState`, `MobState`, `SignalState`…), а в YAML это ещё и кадр внутри
`.rsi`, то есть 18479 значений, на каждом из которых проверка по имени ругалась бы «not a boolean».
Всего у 378 имён из 6620 тип неоднозначен. Правила парсинга взяты у движка: `BooleanSerializer` —
`bool.Parse`, то есть регистр не важен (иначе 145 ложных на `anchored: True`); целые — `Parse.Int32`
с `NumberStyles.Integer` и `InvariantCulture`, без `AllowThousands`; `FloatSerializer` —
`float.TryParse(..., NumberStyles.Float | NumberStyles.AllowThousands, InvariantCulture)`, поэтому
`drawRate: 3,6` не падает, а тихо читается как `36` — это отдельное сообщение, а не ошибка парсинга.
Ругаться на запятую вообще нельзя: в контенте 907 значений вида `1,0`, и почти все — `Vector2`
и `Vector2i` (`uiWindowPos`, `textOffset`), где запятая разделяет координаты. Уровень ошибки, а не
предупреждения, потому что `float.Parse` при загрузке бросает исключение — в отличие от битого id.

**`TimeSpan` — третий по частоте тип датафилда, и правила у него свои.** Объявлений 694 (после
`float` 1722 и `bool` 1438), плюс `FixedPoint2` 145, так что без них проверка чисел молчала на
`useDelay: fast`. `TimeSpanExt.TryTimeSpan` отвергает строку с запятой, пробелом или двоеточием
(в коде прямо сказано: запятая как десятичный разделитель дала бы величину на порядки больше),
затем принимает число секунд либо число с суффиксом `s`/`m`/`h` — `1.5h` можно, `1h30m` нельзя.
`Validate` у сериализатора мягче `Read` (там есть запасной `double.TryParse` с `NumberStyles.Any`),
ориентироваться надо на `Read`, иначе пропустим значение, на котором движок бросит `FormatException`.
`FixedPoint2` читается через `Parse.Double(value, NumberStyles.Float)` — без `AllowThousands`,
то есть запятая для него ошибка, в отличие от `float`; плюс отдельно принимается `MaxValue`.
Проверка значений идёт своим regex, а не `toDoubleOrNull`: Java принимает `5f`, `NaN` и `0x1p3`,
которых .NET не примет. Прогон по контенту: 792 значения `TimeSpan` и 208 `FixedPoint2`, ноль
несоответствий.

**Пробел не должен выбирать элемент автокомплита — в C# он этого и не делает.** Дефолт платформы
для пробела — `SELECT_ITEM_AND_FINISH_LOOKUP`, после чего символ печатается обычным путём
(`TypedHandler.execute` → `TypedCharImpl.typeChar`; стек снят `DocumentListener`, повешенным на время
вставки), — отсюда `type: Sprite ` с пробелом в конце строки. В Rider на C# пробел лишь закрывает
попап и печатается как есть, выбор оставлен Enter и Tab; у ReSharper это даже отдельная настройка
`CompleteOnSpace` (`JetBrains.ReSharper.Feature.Services.dll`, своя для C#). Поэтому решение — не
подавлять символ через `setAddCompletionChar(false)`, а вернуть `HIDE_LOOKUP` из `CharFilter`
(EP `com.intellij.lookup.charFilter`) внутри объявлений прототипов. Две тупиковые гипотезы стоит
помнить: `DUMMY_IDENTIFIER` тут ни при чём (он кончается пробелом, но в документ не попадает),
а обрезка хвоста бесполезна и в `handleInsert` (строка ещё чистая), и в `invokeLater` (каретка уже
стоит **за** пробелом, и хвост от неё пустой).

**Quick fix по ключу локализации не может считать Левенштейна в лоб.** Ключей 56280, а фикс строится
аннотатором на каждую ошибку и на каждом проходе демона. Поэтому сначала идут дешёвые фильтры —
разница длин не больше правки и общий префикс от 4 символов, — и только потом расстояние. Проверка
префикса написана циклом: `commonPrefixWith` аллоцирует новую строку на каждый из 56280 ключей и
одна эта аллокация давала десятки миллисекунд. Замер: 113 ключей с намеренной опечаткой, 112
подсказаны обратно, среднее 7 мс на вызов. На единственной настоящей мёртвой ссылке контента
подсказки нет — похожего ключа в локализации просто не существует, и выдумывать его фикс не должен;
поэтому сторож и проверяет себя опечатками, а не этой ссылкой.

**Порядок подсказок платформа выбрасывает, если фикс о нём не сообщил.** На `layer: WallLaye`
первым предлагался `AllMask`, а `WallLayer` — в одной правке — прятался под `More actions`. Причина
не в ранжировании: наш список приходит верным, а тултип берёт из него первое по алфавиту. Путь
такой: `DaemonTooltipActionProvider.extractMostPriorityFixFromHighlightInfo` →
`CachedIntentions.createAndUpdateActions` → `getAllActions`, а множества там упорядочены
`IntentionActionWithTextCaching.compareTo`, у которого в байткоде две ветки — `compareTo` самого
действия, если оно `Comparable`, иначе `Comparing.compare(getText(), getText())`. Поэтому ранг
теперь виден платформе, и сообщать его приходится двумя способами сразу: `Comparable` — для
сортированного множества за тултипом, `PriorityAction` — для попапа Alt+Enter, где сортирует
`DefaultIntentionsOrderProvider.getPriorityWeight`. Фиксы, пришедшие из инспекции, до попапа едут
завёрнутыми в `QuickFixWrapper`: он `final` и не `Comparable`, зато `PriorityAction` реализует —
там работает вторая половина. Равные ранги при этом обязаны различаться: множества — `TreeSet`,
и ничья молча теряет фикс, а два плохих элемента одного списка дают два предложения ранга ноль.
Ничью разводит текст, как платформа и сделала бы сама.

**Опечатка в одном регистре не подсказывалась вовсе.** `EditDistance.levenshtein(…, false)` — это
сравнение без учёта регистра, поэтому `wallLayer` отстоит от `WallLayer` на ноль правок, фильтр
`1..limit` его выкидывает, и единственная нужная подсказка — то же имя, написанное правильно —
оказывается единственной невозможной. Для значений enum расстояние теперь считается с учётом
регистра; там, где движок сам читает без учёта (обычный enum-датафилд), такая разница ошибкой
не считается вовсе, так что терять нечего.

**Каретку после фикса ставит сам фикс, потому что документ её не двигает.** `DocumentImpl.replaceString`
перед записью срезает общий префикс и общий суффикс (два посимвольных цикла до `subSequence`),
поэтому замена `WallLaye` → `WallLayer` доезжает не заменой восьми символов, а вставкой одной буквы
`r` ровно в позицию каретки. А `CaretImpl$PositionMarker.changedUpdateImpl` перешагивает вставку
в свою же позицию только при `needToShiftWhiteSpaces`: символ слева пробельный, вставленный фрагмент
пробельный и без переводов строк. Буква не подходит ни под одно условие, и пользователь остаётся
стоять внутри слова: `WallLaye|r`. При обычной печати этого не видно, потому что там каретку двигает
само действие ввода, а не документ. Смещение считается **до** записи: начало содержимого не сдвинется
(это и есть срезанный префикс), тогда как `textRange.endOffset` у скаляра в кавычках уехал бы
за закрывающую кавычку.

Помощник (`rewriteContent`) подходит четырём фиксам из шести. `ChangeFieldNameFix` пишет `setName`,
но смещение берёт оттуда же: манипулятор `YAMLKeyValue` — это `YAMLKeyValueKeyManipulator`, и его
содержимое — сырой текст **ключа** без кавычек, то есть начало содержимого и есть начало ключа.
А `ChangeTypeTagFix` помощник взять не может вовсе: он держит носителя тега (ключ или элемент
списка), и манипулятор по нему нашёлся бы — тот самый ключевой, — так что фикс переписал бы имя
ключа на имя типа. Он и `AddRequiredFieldsFix` пишут документом и каретку ставили сами с самого
начала.

**Подсказка id ищется в списке своего вида, а не во всём индексе.** Тот же фикс для прототипов
делал ровно наоборот: Левенштейн по всем 27421 id, а сужение по виду — потом, фильтром через
`sites()` по двум десяткам финалистов. Обратный индекс «вид → id» к тому времени уже существовал,
но его спрашивал только автокомплит. Разница в цене: `entity` — 14274 id вместо 27421, `graph` —
96, `categories` — 8. Дальше те же дешёвые фильтры, что у ключей локализации, но общий префикс
всего два символа: id пишутся PascalCase и опечатка бывает в любом месте слова, тогда как ключ
локализации несёт тему в начале. Настоящий id при этом из-под фильтров не выпадает никогда —
у него та же длина и то же начало, что у опечатки, — так что на полноту подсказок фильтры не
влияют вовсе, только на цену.

Второе — память на проход. Подсказки строятся эагерно, в момент создания `IdProblem`, то есть
на каждом проходе демона и **на каждую ссылку**: на файле, где один сломанный базовый id стоит
под многими `parent:`, в логе видно 17 одинаковых вызовов подряд, по 26 мс каждый — полсекунды
чистого Левенштейна на проход, ради трёх одних и тех же имён. Ответы мемоизируются
`ConcurrentHashMap` в `CachedValuesManager` с зависимостью от `PsiModificationTracker.MODIFICATION_COUNT`:
трекер тикает на любую правку, поэтому мапа живёт ровно один проход демона и не растёт вслед за
набираемым текстом. Замер после правки: 71 опечатка на 14274 id вида `entity`, 69 подсказаны
обратно (две теряются из-за `take(3)`, а не из-за фильтров), среднее 2 мс на вызов.

**Недостающие обязательные поля дописываются через документ, а не через PSI.** Сгенерированный
`YAMLKeyValue` платформа переиндентирует по code style, то есть ровно по тому правилу, которое в
прототипах SS14 неверно. Ключи вставляются текстом на отступе самого `type:` — на нём же стоят
остальные ключи компонента, — а точка вставки берётся как конец строки, на которой кончается
маппинг: иначе хвостовой комментарий уехал бы внутрь вставки.

**`customTypeSerializer` отменяет тип поля, и без флага это 398 ложных ошибок.**
`[DataField("drawdepth", customTypeSerializer: typeof(ConstantSerializer<DrawDepthTag>))] public int
DrawDepth` — тип `int`, а в YAML стоит `drawdepth: Mobs`, потому что значение читает не `int.Parse`,
а сериализатор. Правило общее: любой `customTypeSerializer` подменяет `Read`, поэтому белый список
из одного `ConstantSerializer` завтра снова начнёт ругаться — в модель добавлен флаг
`customSerializer` (`SerializerArgument(attribute) != null` на хосте), и скалярная проверка при нём
молчит целиком. Виды прототипов при этом продолжают работать: там сериализатор не отменяет проверку,
а как раз её и задаёт.

**`ConstantSerializer` вернул `drawdepth` в проверку, но уже как список значений.** Флаг
`customSerializer` глушит скалярную валидацию целиком, и на 398 значениях `drawdepth: Mobs`
не остаётся ни проверки, ни автокомплита. Тег в `ConstantSerializer<DrawDepthTag>` членов не несёт
(`DrawDepthTag` — алиас класса `Robust.Shared.GameObjects.DrawDepth` с одной константой `Default`),
настоящие значения лежат в enum контента, помеченном `[ConstantsFor(typeof(DrawDepthTag))]`.
Обратного поиска «кто помечен этим атрибутом» у symbol cache нет, поэтому enum ищется по короткому
имени тега — движок и контент называют их одинаково (`DrawDepth`), — а атрибут и его аргумент
сверяются уже после, чтобы одноимённый тип без них не прошёл. Искать обязательно в
`LibrarySymbolScope.FULL`, а не в scope модуля-владельца: `drawdepth` объявлен в `Robust.Client`,
enum лежит в `Content.Shared`, а движок на контент не ссылается — в модульном scope его нет вовсе,
и поле молча оставалось без значений. Сверка аргумента при этом необязательная: `typeof(...)`
в универсальном контексте может не зарезолвиться, и тогда хватает самого `[ConstantsFor]`. Найденные члены кладутся в те же `values`,
что и enum, поэтому проверка и автокомплит достаются даром. Сверка по ss14-wega: 31 член enum,
29 разных значений в контенте, несоответствий 0.

**`FlagSerializer` резолвится обратным поиском, а не по имени тега.** Трюк `ConstantSerializer`
здесь не работает: из шести тегов на своё имя похож один — `AtmosDirectionFlags` → `AtmosDirection`,
тогда как `CollisionLayer` и `CollisionMask` оба ведут в `CollisionGroup`, а `VisibilityMaskLayer` —
в `VisibilityFlags`. Карту строит сам движок (`SerializationManager.FlagsAndConstants`): каждый
`[Flags]`-enum регистрируется под каждым своим `[FlagsFor(typeof(tag))]`, второй enum на тот же тег —
исключение, то есть отношение всегда однозначно. Поэтому хост ищет **тег**
(`Finder.FindReferences(tag, domain, NullProgressIndicator.Create())`, домен — всё решение по той же
причине, по которой константы ищутся в `LibrarySymbolScope.FULL`: теги лежат в `Robust.Shared`, enum'ы
в `Content.Shared`), от ссылки поднимается до `IAttribute`, проверяет имя `FlagsFor` и берёт члены
enum'а с носителя атрибута. Ссылок у тега единицы: сам атрибут плюс поля, которыми он сериализуется.
Enum из скомпилированной сборки деклараций не имеет и не найдётся — тогда список пуст, а пустой
список означает «здесь ничего не известно», то есть молчание вместо ошибки.

**Значения кастомного сериализатора сравниваются с учётом регистра, а обычного enum — без.**
`SerializationManager.ReadEnumValue` — это `Enum.Parse(value, true)`, и контент пишет `Belt` рядом
с `BELT`. А `ConstantSerializer.Read` и `FlagSerializer.Read` зовут `Enum.Parse` **без** флага, то
есть `belowMobs` там ошибка загрузки. Различать их отдельным полем в модели не пришлось: оба
источника таких значений — это ровно `customSerializer`. На чекауте это не стоит ничего: все 398
значений `drawdepth` и все значения флагов написаны так же, как объявлены.

**Флаги нельзя проверять по имени ключа, хотя полей всего пять.** `layer`, `mask`, `visMask`,
`airBlockedDirection` — казалось бы, зашей и работай без солюшена. Но имя ключа глобально, а тип
принадлежит владельцу: `mask:` у `PointLightComponent` — путь к текстуре
(`/Textures/Effects/LightMasks/cone.png`), у одежды — id прототипа (`ClothingMaskBreath`), а `layer:`
у слоя спрайта — `enum.HumanoidVisualLayers.Chest`. Правило по имени покрасило бы 122 рабочих
значения (`MeasureFlags`); часть остального спасает только то, что проверка молчит на всём, что не
идентификатор. Одна скалярная запись при этом несёт несколько имён — `Enum.Parse` сам режет по
запятой, — поэтому списочная форма и `mask: Impassable, Opaque` разбираются одинаково.

**`Color`, векторы и `Angle` — три разных сериализатора с непохожими правилами.** `ColorSerializer`
принимает либо имя из `Color.DefaultColors` (145 штук, сравнение через `ToLower()`; кроме привычных
там `betterviolet`, `ruber`, `vividgamboge`), либо hex из `TryFromHex` — обязательно с `#` и длиной
4, 5, 7 или 9. `Vector2Serializer` разбирает значение через `VectorSerializerUtility.TryParseArgs`,
и разделителей два — `,` и `x`; они перебираются по очереди, берётся **первый** давший нужное число
частей, поэтому откатываться на второй разделитель нельзя: `1x2,3` движок разрежет по запятой
и упадёт на `float.Parse("1x2")`, а «умная» проверка сочла бы это валидным вектором. Тем же кодом
живут `Vector2i` (компоненты через `int.Parse`), `Vector3` и `Vector4`. `AngleSerializer` смотрит
`EndsWith("rad")`: с суффиксом это радианы, без него — **градусы**, и в обоих случаях
`double.Parse` без явных `NumberStyles`, то есть с `AllowThousands` — запятая тут разделитель тысяч,
как у `float`. Замер по ss14-wega: 445 значений `Angle`, 209 `Color`, 64 `Vector2`, 532 `Vector2i`,
ноль несоответствий; `Vector3`/`Vector4` в контенте не встречаются вовсе.

**`LocId` проверяется по `.ftl`, и на это есть три правила движка.** `GetString` на неизвестный id
пишет `Warning` в лог и возвращает **сам id** — игрок увидит `comp-thief-target` вместо текста,
прототип при этом жив, поэтому уровень предупреждение. Вторая цена другая:
`LocIdSerializer.Validate` отдаёт `ErrorNode`, а `Content.YAMLLinter` крутится в CI
(`.github/workflows/yaml-linter.yml`), то есть мёртвый ключ валит PR. `HasMessage` обрезает id
по первой точке (дальше идёт атрибут Fluent, не отдельное сообщение) и ищет в текущей культуре,
затем в fallback — значит ключ из любой локали считается известным. Замер по ss14-wega: 4341 файл
`.ftl`, 56280 id (ru-RU 56118, en-US 28632, pt-BR 190, nl-NL 3), 2668 значений `LocId` в прототипах
и ровно один промах — `tool-quality-clockwork-slab-tool-name` в `_Wega/tool_qualities.yml`,
которого в локализации нет ни в одной культуре.

**Ховер по ключу локализации показывает текст, и условие показа — индекс, а не тип поля.**
Таргет появляется, когда значение оказалось известным id (`hasMessage`), а не когда бэкенд назвал
поле `LocId`: так ховер работает на холодном бэкенде и на полях, до типа которых спуск не дошёл,
а ложных срабатываний не даёт — совпасть с одним из 56280 ключей случайной строке негде.
Тело сообщения читается по offset из индекса: текст после `=` плюс строки с отступом, потому что
именно так Fluent пишет многострочные значения и атрибуты; пустая строка или строка с нулевой
колонки завершают запись. На ss14-wega тела не разбираются у 3 сообщений из 56280 — все три
в `en-US/game-ticking/game-presets/preset-wizard.ftl`, где значение начинается с `{` в нулевой
колонке; по спеке Fluent это junk, а не продолжение, и в `ru-RU` те же три написаны с отступом.
Секции — по культуре, поэтому видно и перевод, и оригинал сразу.

**Мёртвый ключ локализации опознаётся по соседям, когда тип молчит.** `wordReplacements` объявлен
`Dictionary<string, string>`, и что обе его стороны — ключи локализации, знает только тот, кто поле
читает: `ReplacementAccentSystem` отдаёт каждую в `Loc.GetString`. Протащить это от `[DataField]`
до аргумента вызова — анализ потока данных, а локальность отвечает на тот же вопрос даром: где
в маппинге лежит толпа ключей и все, кроме одного, объявлены, одинокий промах — опечатка, а не
значение другого рода. Порог мягкий (два живых соседа и половина маппинга) и работу делает не он:
ответ перестаёт меняться далеко ниже самого слабого проверенного условия.

Работу делают два отбора. Ключ, который означает id (`id`, `parent`, `proto`, `prototype`, `entity`),
и значение, объявленное id прототипа: без второго `flavor: raw-egg` читается мёртвым сообщением,
потому что вкусы в `Flavors/flavors.yml` пишутся тем же kebab-case. Поле, которое бэкенд назвал
`LocId`, пропускается целиком — его проверяет `localizationIds`, и два предупреждения на одном
значении не нужны.

**Форма ключа тут строже, чем у `looksLikeMessageId`.** `metamorphicFillBaseName: fill-` — это
префикс имени состояния спрайта, он стоит рядом с живыми `reagent-name-*`, и висящий дефис
`looksLikeMessageId` пропускает: там форма мягкая намеренно, потому что у поля типа `LocId` автор
волен написать что угодно. Здесь же текст — единственная улика, поэтому требуется тот же регекс,
что у индексов использований (`[A-Za-z][A-Za-z0-9_]*(?:-[A-Za-z0-9_]+)+`). Цена ошибки — 150
находок в файлах реагентов, и прикидка на python её не показала: её собственный regex случайно был
строже отгружаемого кода. Поймал это `MeasureSiblings`, потому что зовёт `deadSiblings`, а не
пересказ правила.

Замер по ss14-wega: 24 находки в 7 файлах, ложных ноль. Семь из них не ловит больше ничто —
`JobPrototype.Description` объявлен `public string?`, та же ловушка, что у `AntagPrototype.Name`,
поэтому типизированная проверка на него не смотрит вовсе. Правило читается с маппинга целиком, а не
с каждого ключа: соседи одни и те же, и обход на каждый ключ был бы квадратичным на
`wordReplacements`, где под одним ключом лежат сотни записей. По той же причине объявленность
спрашивается у кэшированного отсортированного списка (`declaresMessage`, `declaresId`), а не у
индекса запросом на каждое значение.

**Проверять хардкод текста вместо `LocId` нельзя, хотя соблазн есть.** Среди 2668 значений
`LocId` человеческого текста нет ни одного. А там, где текст пишут в самом деле — `name:`, `desc:`
у прототипа — тип поля `string`, и это штатный путь: `LocalizationManager.Entity` берёт
`ent-<prototypeId>` (или `localizationId`, если задан), а YAML-текст остаётся дефолтом, когда ключа
нет. Подсветить это — значит покрасить половину контента за то, что он написан правильно.
Первая прикидка «по имени ключа» насчитала 18061 хардкод и все до одного были ложными: `name`
бывает и `LocId`, и `string`, а тип по владельцу знает только бэкенд.

**Корни локализации приходится добавлять в ту же `SyntheticLibrary`.** `Resources/Locale` лежит
вне content root ровно как прототипы, а `findPrototypeRoots` собирает только каталоги с суффиксом
`Prototypes` — без отдельного `findLocaleRoots` индекс `.ftl` оставался бы пустым, и валидация
молчала бы вообще (её и охраняет `hasAnyMessage`: пока индекс пуст, ни одного предупреждения
не выдаётся). Корни локализации ищутся от корней ресурсов, поэтому подхватывается и
`RobustToolbox/Resources/Locale`.

**Гайдбука не было ни в одном корне, и замер этого показать не мог.** `Resources/ServerInfo` не
кончается на `Prototypes` и не называется `Locale`, то есть не попадал в `indexedRoots` — а
`FileBasedIndex` читает только content roots и корни библиотек. Значит `RobustLocaleUsageIndex`,
который с самого начала разбирает `<FTLTextpart Key="…"/>`, в IDE этих файлов не видел вовсе:
476 ключей из 495 не используются больше нигде — ни из `.cs`, ни из YAML, ни placeable'ом из другого
сообщения, — и `RobustUnusedLocalizationAnnotator` красил их все как мёртвые. Замер этого поймать не
мог по построению: он читает диск напрямую и про indexable file sets ничего не знает. Тот же корень
чинит и запись: `RobustFileWritingAccess` выдаёт разрешение по `indexedRoots`, а без него Shift+F6
в гайдбуке останавливается до диалога ввода — файл библиотеки платформа считает не-проектным.

**Ссылки гайдбука — обычный PSI, а не диапазоны руками.** У XML на фронтенде есть парсер, у
`XmlAttributeValue` — манипулятор (`lang.elementManipulator` в `intellij.xml.psi.impl.xml`), а в
`backend.actions.support` регистрации для XML закомментированы, то есть все три действия остаются
фронтенду. Поэтому `PrototypeIdReference` перестал быть `PsiReferenceBase<YAMLScalar>` и принимает
любой элемент: Ctrl+клик, Alt+F7 и Shift+F6 из `<GuideEntityEmbed Entity="Crowbar"/>` работают тем же
кодом, что и в YAML, без `FakePsiElement` и правок через документ — в отличие от `.ftl` и `.cs`.
Обход в `processReferences` для гайдбука идёт по `XmlAttributeValue`, а не по `YAMLScalar`;
сообщений там не ищут — `Key="…"` покрыт индексом использований локализации.

**Имя тега — часть шаблона, иначе индекс соберёт весь чекаут.** `Entity="…"` — обычный атрибут, и
одного его мало: ссылкой считается только атрибут на теге `Guide*`. Ссылочных атрибутов три —
`Entity` (1193 вхождения, вид `entity`), `Reagent` (42, `reagent`) и `Discipline` (5,
`techDiscipline`); `Caption` — текст для читателя, а `Group` у `GuideReagentGroupEmbed` и
`GuideMicrowaveGroupEmbed` сравнивается со строковым полем прототипа, а не с его id. Проверять эти
id стоит ошибкой: `GuideEntityEmbed.TryParseTag` идёт прямо в `IEntityManager.SpawnEntity`, а
реагентный и дисциплинарный embed'ы отказываются собирать тег. В контенте мёртвая ссылка одна —
`MachineTraversalDistorter` в `Science/TraversalDistorter.xml`, и `migration.yml` подтверждает
удаление (`MachineTraversalDistorter: null`).

**Атрибуты читаются по одному, а не одним regex от головы тега.** Форма
`<Guide\w*\s[^>]*?Entity="([A-Za-z][\w.]*)"` роняет три вещи, которые XML разрешает: одинарные
кавычки, второй ссылочный атрибут того же тега (поиск продолжается за первым совпадением) и `>`
внутри значения соседнего атрибута (`Caption="a > b"` обрывает `[^>]*?`). Цена промаха
односторонняя и оттого незаметная: PSI такой атрибут читает, Ctrl+клик работает, а файл просто не
попадает в кандидаты — Find Usages его не видит, rename проходит мимо. Поэтому текстовое правило
устроено как у PSI: `<Guide\w*` находит голову тега, дальше `matchAt` читает атрибуты подряд от
конца предыдущего (`\s+имя\s*=\s*("[^"]*"|'[^']*')`), и обход сам кончается на `>` или `/>`.
В ss14-wega ни одной из трёх форм нет — это и есть причина чинить сразу: замерять потом будет
нечего, а `MeasureGuidebook` слеп по построению, он зовёт ту же функцию.

**`FakePsiElement` обязан сообщать текст и длину, иначе он «занимает» весь файл.** По умолчанию
`getText()` там возвращает `null`, а `getTextLength()` — ноль, и этого хватает на два разных сбоя:
превью в Find Usages красит `.ftl` целиком вместо строки ключа, а любой код, читающий `element.text`
как non-null, падает с `NullPointerException: getText(...) must not be null` — так наша же строка
лога уронила `canFindUsages`, из-за чего платформа отвечала «Cannot search for usages from this
location» и в Alt+F7, и в фоновой подсветке использований.

**Превью объявления красит `.ftl` целиком, потому что у plain text весь файл — один элемент.**
Данные к этому отношения не имеют, и это доказано пробой: диапазон, урезанный до одного символа,
заливку не изменил, тогда как в `.yml` подсвечивается ровно ключ. Всё остальное тоже проверено —
offset из индекса указывает точно на ключ (798 в `ru-RU/_wega/heretic/heretic.ftl`), pointer
оказывается `HardElementInfo` (хранится сам объект), `isValid` истинно, а `UsageInfo` строится
`PsiElement2UsageTargetAdapter` именно от нашего элемента. Красит платформа
`SEARCH_RESULT_ATTRIBUTES` по `EXACT_RANGE`, но диапазон берёт не у нас: в файле без парсера
элемент под offset — это весь текст. В обычном редакторе `.ftl` подсвечивается правильно, то есть
фон файла ни при чём.

**Лечится это без парсера — `UsageInfo(файл, начало, конец)` вместо элемента.** У конструктора с
диапазоном платформа берёт границы напрямую, а не спрашивает их у элемента, поэтому в превью
красится ровно ключ. Заглушка-объявление остаётся целью перехода и переименования, но в списке
использований она больше не участвует: объявления сообщения отдаются диапазонами в своих файлах.

**У `.ftl` на фронтенде нет парсера, поэтому цель перехода — `FakePsiElement`.** Plain text файл
это один токен, и `findElementAt(offset)` вернул бы элемент с `textOffset = 0`: Ctrl+клик всегда
приводил бы на первую строку файла с 56 тысячами ключей. `FakePsiElement` наследует
`PsiElementBase`, а тот реализует `NavigatablePsiElement`, поэтому достаточно переопределить
`navigate` и уйти в `OpenFileDescriptor(project, file, offset)`.

**Замена regex-индексов на бэкенд отложена до первого промаха, а не отвергнута.** Промахов эвристики имён
компонентов на ss14-wega ноль: 16975 ссылок, 2521 имя. Издержки замены при этом конкретные:
аннотатор бэкенд не ждёт вовсе (дедлок read lock и шедулера протокола), а значит на холодном старте
`- type:` какое-то время не проверялся бы; автокомплиту и расчёту проблемных файлов нужен полный
список имён, то есть перечисление наследников `Component` по symbol cache — с уже известным
недетерминизмом; индексы работают без солюшена, бэкенд нет. Наследуемый `[ComponentProtoName]`
(движок читает атрибут с `inherit`) — единственная известная дыра regex, в контенте случай один
(`SharedEyeCursorOffsetComponent` → `EyeCursorOffsetComponent`), и имя там совпадает с выводимым
из класса-наследника, поэтому не стреляет.

**Имя компонента — это имя класса минус суффикс `Component` и минус префикс `Client`/`Server`/
`Shared`.** Правило — `ComponentFactory.CalculateComponentName`; префикс мы не снимали, поэтому
валидный `- type: CanBuildWindowOnTop` (класс `SharedCanBuildWindowOnTopComponent`) считался
неизвестным компонентом, и по нему не работали ни поля, ни go-to-definition. Зарегистрированных
компонентов с префиксом в ss14-wega три (`CanBuildWindowOnTop`, `Instrument`, `ItemModule`),
объявлений с префиксом вообще 29. Снимать префикс обязаны оба индекса — `RobustComponentNameIndex`
и `RobustDataFieldIndex` (ключ `component:`), иначе имя и класс разъедутся.

**Ключ вставляется вместе с `": "` и сразу зовёт следующий автокомплит.** `KeyInsertHandler`
дописывает двоеточие с пробелом, двигает и caret, и `setTailOffset`, коммитит документ и просит
`AutoPopupController.scheduleAutoPopup` — без этого после выбора `type` пришлось бы дописывать
`: ` руками и жать Ctrl+Space ради имени компонента. Двоеточие не дописывается, если правее
курсора в строке оно уже есть: иначе дополнение существующего ключа порождает `size:: Normal`.
Автопопап зовётся не всегда, а только когда следующему списку есть что показать: ключ `type` под
`components:`, путевые ключи (`sprite`, `sound`, …) и поля, у которых бэкенд дал `values`,
`keyValues` или вид прототипа. Иначе на `color: ` (`Color?`) вылезает пустое «No suggestions».

**Ключ `type` в пустом элементе под `components:` подсказывается вручную.** Бэкенд на путь
`entity/components` честно отвечает нулём полей: тип там `ComponentRegistry`, то есть словарь,
и по флагу `dictionary` автокомплит полей молчит — а имя компонента предлагать ещё нечему, `type:`
не набран. Пока список пуст, в позицию лезет стоковый YAML-контрибьютор, поэтому единственный ключ
`type` отдаётся отдельной веткой (`!isComponent && name == "entity" && path == ["components"]`).

**Правила сравнения enum задаёт сам движок, а не догадка.** `SerializationManager.ReadEnumValue` —
это `Enum.Parse<TEnum>(node.Value, true)`, то есть регистр не важен (в контенте пишут и `Belt`,
и `BELT`), а `ReadEnumSequence` склеивает последовательность через `", "` и отдаёт тому же
`Enum.Parse` — значит списком `[ A, B ]` записывается любой enum, не только `[Flags]`, и запятая
внутри одного скаляра тоже легальна. Отсюда валидация: значение режется по запятой, каждый кусок
ищется без учёта регистра, а всё, что не похоже на имя члена (числа — их `Enum.Parse` принимает,
`null`, теги `!type:`, якоря, точки), пропускается молча. Автокомплит при этом вставляет
каноническое написание из метаданных.

**Значения enum — пара `values`/`keyValues`, как и виды прототипов.** Замер по ss14-wega: 390
датафилдов типизированы enum (180 разных enum), и ещё 40 — словари с enum-**ключом** (`Gas` 8,
`MobState` 7, `HumanoidVisualLayers` 6), где имя члена стоит ключом YAML-маппинга. Одним полем
такое не покрыть, поэтому хост считает ключевые значения через
`GetElementTypesForGenericType(declared, GenericIDictionary, 0)`, а значения — сам тип с запасным
`UnwrapType` (`List<Gas>` и голый `Gas` в YAML неразличимы). Список членов даёт
`IEnum.EnumMembers` (`IEnumerable<IField>`), обязателен фильтр `IsEnumMember`: иначе приезжает
скрытое `value__`. `Unlift()` нужен по той же причине, что и у `EntProtoId?`.

**Автокомплит бэкенд не ждёт по той же причине, что и аннотатор.** `CompletionProvider` работает
на фоновом потоке, но под read action, а rd-вызов исполняется на шедулере протокола, привязанном
к UI-потоку: заблокировать поток ожиданием — значит держать read lock, пока UI-поток стоит
в очереди за write lock, то есть дедлок, плюс `runBlocking` не знает про отмену read action
и висит до таймаута. Поэтому значения берутся синхронным `cachedField`. На практике промах редкий:
аннотатор зовёт `prototypeIdValues` на каждый `YAMLKeyValue`, то есть открытый файл прогревает
`ready` сам, до первого Ctrl+Space. Ховер устроен иначе (`asyncDocumentation` — suspend вне read
action, индексы читаются точечными `smartReadAction`), поэтому там ответа как раз дожидаются.

**Путь по вложенным ключам несёт с собой корень: `!type:` меняет класс на середине спуска.**
У `shape: !type:PolygonShape` поле объявлено абстрактным `IPhysShape`, конкретный класс выбирает
тег, поэтому спуск обрывался на `shape` и всё, что ниже, было слепым пятном: ни полей, ни
валидации, ни ховера. В контенте 12591 тегированное значение в 1311 файлах и 792 разных типа
(`DamageTrigger` 626, `NestedSelector` 569, `PolygonShape` и прочие), то есть это не редкий случай.
`RobustYamlContext.Origin` — пара «корень плюс путь»: при подъёме от ключа к объявлению тег
обрывает обход, корнем становится класс из тега, а путь считается от него. Нового rd-метода
не потребовалось — хост с самого начала ищет тип по короткому имени.

**`YAMLValue.getTag()` тега `!type:` не видит.** По байткоду `YAMLValueImpl.getTag()` — это
«первый ребёнок значения имеет тип `YAMLTokenTypes.TAG`», а у блочной формы
(`shape: !type:PolygonShape` и маппинг со следующей строки) тег стоит между двоеточием и маппингом,
то есть он ребёнок `YAMLKeyValue`. Метод честно возвращает `null`, и переключение корня молча
не происходило. `taggedType` обходит прямых детей сам и спрашивается дважды — у значения (там тег
лежит у элемента списка `- !type:DamageTrigger`) и у самого ключа. Проверка обязана стоять **до**
строки, добавляющей сегмент пути: иначе `vertices` искался бы как `PolygonShape/shape/vertices`.

**Правила чтения значений раскрываются на коллекцию, иначе `Vector2[]` не проверяется вовсе.**
Тип поля приходит с хоста presentable-именем, а `PRIMITIVES` искался точным совпадением, поэтому
`vertices: [- ValidaciaHyita]` у `PolygonShape` не давал ни одной ошибки. `scalarKind` снимает `[]`
и один параметр дженерика (`List<X>`, `HashSet<X>`), останавливаясь на всём, где параметров больше
одного: словарь в YAML — маппинг, а не список скаляров. Замер после раскрытия: 24093 проверенных
значения против прежних 23971, отвержений по-прежнему 17 известных — то есть покрытие выросло
(`float[]`, `bool?[]`, `List<Vector2>`, `List<TimeSpan>`) без единого нового ложного.

**Замер обязан резать flow-последовательность так же, как PSI.** `[ True, True, True ]` он проверял
одной строкой и насчитал 22 несуществующих ошибки на `float[]` и `bool?[]`, а
`["-0.3,0.5","0.2,1.6"]` разваливался ещё и по запятой внутри кавычек — 8 отвержений на
`List<Vector2>`. В IDE ничего этого нет: аннотатор получает от PSI готовые элементы уже без кавычек.
Разбиение в `items` идёт с флагом кавычек, а не `split(",")`.

**Ключ-последовательность и ключ-словарь вставляются без пробела после двоеточия.** `layers: `
с висящим пробелом — это `KeyInsertHandler`, дописывавший `": "` всегда; у таких ключей значение
начинается со следующей строки. Флаги `sequence`/`dictionary` из модели уже есть, поэтому решение
стоит ровно на них. У ключей словаря вопрос сложнее: `fixtures:` заполняется именами автора
(`fix1`), и пробел зависит от того, есть ли у **значения** словаря датафилды — у `FixtureData` они
есть, значит запись открывает блочный маппинг, а у `Dictionary<string, int>` пробел нужен.

**Чужие элементы автокомплита достраиваются декоратором, а не подавляются.** На уровне словаря
предлагать нечего — ключи произвольные, — и единственный полезный источник это стоковый
контрибьютор с ключами, уже встречавшимися в документе. Он вставляет голое имя, поэтому его
результаты перехватываются `runRemainingContributors` и оборачиваются
`LookupElementDecorator.withInsertHandler`: сначала работает родной handler элемента
(`item.delegate.handleInsert`), потом наш дописывает двоеточие.

**Дефис равняется по существующим элементам списка, а не по ключу.** Правило «элементы на уровне
ключа» верно для нового списка, но в чужом файле список может быть написан с отступом платформы,
и тогда типнутый дефис разрывал его надвое. `sequenceIndent` смотрит первую непустую строку под
ключом, пропуская набираемую: есть элементы — берётся их отступ, нет — отступ ключа. Оба
обработчика (`-` руками и Enter) считают одинаково.

**Список типов для `!type:` — это поиск наследников, а не symbol cache.** Обратного запроса «кто
наследует X» у symbol cache нет, поэтому хост зовёт
`services.Finder.FindInheritors(TypeFactory.CreateType(type), consumer, domain, NullProgressIndicator.Create())`
(`FinderExtensions`, `JetBrains.ReSharper.Psi.Search`), домен —
`SearchDomainFactory.Instance.CreateSearchDomain(solution, false)`. Отбираются неабстрактные классы
и структуры, плюс сам тип поля, если он инстанцируется: у `Container` тег ставят и на него самого.
Путь запроса тот же, что у полей, только последним сегментом идёт имя ключа, — так `Unwrap` снимает
коллекцию и `behaviors: List<IThresholdBehavior>` даёт наследников элемента, а не списка.

**Массив — это `IArrayType`, а не `IDeclaredType`.** `Unlift() as IDeclaredType` на `Vector2[]` даёт
`null`, поэтому `IsSequence` считал массив скаляром (ключ `vertices:` вставлялся с висящим пробелом),
а `UnwrapType` не раскрывал его вовсе — поля внутри элементов любого `X[]` не резолвились. На
`Vector2` это не проявлялось только потому, что у него нет датафилдов. Обе проверки теперь начинают
с массива: `IsSequence` отвечает `true`, `UnwrapType` берёт `ElementType` и продолжает цикл.

**Носитель тега — ближайший узел вверх, а не первый попавшийся элемент списка.** Поиск
`getParentOfType(position, YAMLSequenceItem)` находил внешний `- type: Fixtures`, то есть тег
`shape:` спрашивался у компонента: в логе это видно как `Tag types for '- type: Fixtures': 1`.
Берётся первый родитель, оказавшийся `YAMLKeyValue` **или** `YAMLSequenceItem`, что бы ни
встретилось раньше.

**Флаг `polymorphic` существует, чтобы не искать наследников у каждого `float`.** На пустом
значении (`shape: ` без тега) предложить `!type:X` можно только зная, что тип поля не
инстанцируется, — а проверить это запросом наследников нельзя: `FindInheritors` идёт по всему
решению, и цена одинакова для `IPhysShape` и для `float`. Хост считает признак сам
(`IInterface` либо абстрактный `IClass` после `Unwrap`) и везёт его в модели; фронтенд спрашивает
список только там, где флаг взведён.

**Шесть имён в теге не являются классами вовсе.** `ReflectionManager.TryLooseGetType` отвечает
`Byte`, `Bool`, `Double`, `SByte`, `Single`, `String` из таблицы примитивов **до** перебора сборок,
поэтому `!type:Bool` в `blackboard:` у HTN — легальный тег, но класса с таким именем нет ни в
чекауте, ни в метаданных (CLR-имя — `Boolean`). Поиск наследников по ним не находит ничего, и без
отдельной ветки аннотатор покрасил бы 157 валидных значений. Замер `MeasureTags` считает их
отдельной строкой по той же причине. Мёртвая ссылка в контенте ровно одна —
`!type:WashCreamPieReaction` в `_Wega/.../Xenobiology/base.yml`. Второй кандидат
(`StashActiveHandOperator`) оказался ошибкой самого замера: тег стоял в закомментированной строке
`#      operator: !type:...`, а замер читал `.yml` как обычный текст. Аннотатор такого не видит —
PSI внутри комментария ключа не строит, — поэтому комментарии вырезаются до поиска тегов.

**Тег лежит в PSI в двух разных местах, и спрашивать надо оба.** У `shape: !type:X` с блочным
маппингом токен `TAG` — ребёнок `YAMLKeyValue`, а в форме, под которую написан `YAMLValue.getTag()`,
он первый ребёнок значения. `originAt` обходит все узлы подряд и находил тег всегда, а `unknownTag`
спрашивал только сам ключ — поэтому сломанный тег не подсвечивался, хотя в логе были видны запросы
полей с корнем из этого же тега. Поиск сведён в `RobustYamlContext.tagToken`, им же пользуются
аннотатор (диапазон подсветки) и `ChangeTypeTagFix`.

**Ctrl+клик по тегу — ссылка на носителе, а не на токене.** Референс висит на `YAMLKeyValue` и
`YAMLSequenceItem`, а `rangeInElement` указывает внутрь тега, начинаясь после `!type:`: иначе клик
по префиксу тоже вёл бы к переходу, а подсвеченной ссылкой читался бы весь тег. Цель — файл класса
из `RobustDataFields.declaringFiles`, тот же индекс, что даёт базы и поля.

**Тег правится через документ, а не манипулятором.** `!type:PolygonShape` — это один лексический
токен `YAMLTokenTypes.TAG`, а не `YAMLScalar`: `ElementManipulators.getManipulator` отдаёт по нему
`null`, и quick fix молча ничего не сделал бы. Плюс менять надо часть токена — префикс `!type:`
обязан уцелеть, а про content ranges тега никто не знает. `ChangeTypeTagFix` держит носителя тега
(ключ или элемент списка), а не сам токен: между построением фикса и его применением PSI
перестраивается, и токен становится невалидным.

**Обрыв поиска по лимиту нельзя отдавать как готовый список.** `FindExecution.Stop` на 500-м
наследнике даёт неполный ответ, и валидация назвала бы верный тег ошибкой — то есть предохранитель
сам стал бы источником ложных срабатываний. Поэтому при достижении лимита возвращается
`resolved=true` с пустым списком: пустой список означает «здесь ничего не известно», проверка
молчит, автокомплит не предлагает. Ровно этим же пустой ответ отличается от `resolved=false`,
который не кэшируется вовсе.

**Под модальным диалогом бэкенд молчит, и ховер, который его ждал, крутился вечно.** Протокольный
шедулер фронтенда — `RdDispatcher`: его `queue` кладёт действие в свою очередь и перевыставляет её
через `invokeLater` с `currentModalityAndCondition`, а это `nonModal()`, пока Rider сам не разрешил
модальность открытого окна (`getPermittedModalitiesInstance`). Диалог разрешения конфликтов мержа
модальный и не разрешён, поэтому за ним rd-вызов даже не уходит, а `await()` в
`asyncDocumentation` висит, пока диалог не закроют. Ждут бэкенд два таргета — тип датафилда и
id прототипа, — то есть почти всё, на что наводят в YAML. Ожидание теперь ограничено 3 секундами
(`HOVER_WAIT` в `RobustBackend.typeFields`), дальше ховер строится по индексам, как без солюшена;
сам вызов не отменяется — он принадлежит scope сервиса, а не ожидающему, — и его ответ всё равно
попадает в кэш. Подменять модальность шедулера глобально отвергнуто: ответ бэкенда приходит той же
очередью, и разрешать её в чужом диалоге значило бы менять поведение всего Rider. Цифра 3 секунды
не замерена — это компромисс между холодным бэкендом (там первый ответ бывает долгим) и тем, сколько
готов ждать ховер.

**`baseContextId="YAML"` ссылался на контекст, которого в 2026.2 нет.** Ни установленный Rider
2026.2.1, ни дистрибутив сборки не регистрируют `liveTemplateContext contextId="YAML"` (есть только
`GENERAL_YAML_FILE` у Swagger), и `TemplateManagerImpl.getBases` бросал
`LiveTemplateContextNotFoundException` прямо из `LiveTemplateCompletionContributor` — в логе
пользователя это `SEVERE … Error in liveTemplateContext with ID 'ROBUST_PROTOTYPE'`. Атрибут снят:
без него `LiveTemplateContextBean` сам подставляет `OTHER` (проверено по байткоду `createInstance`).

**Rename состояния спрайта двигает три вещи сразу, и платформа сама сдвинула бы одну.** Ссылка
`state:` резолвится в кадр, поэтому на Shift+F6 платформа получает `.png` внутри `.rsi` — и стоковый
rename файла переименовал бы только его: `meta.json` продолжал бы объявлять старое имя, а все
`state:` в прототипах (они `SyntheticLibrary`, то есть вне проекта) были бы пропущены с
предупреждением. `RobustSpriteStateRenameProcessor` берёт такой `.png` раньше файловых процессоров
(`order="first"`: `RenamePsiFileDumbProcessor` зарегистрирован без порядка) и переписывает значения,
затем `"name"` в `meta.json`, затем сам файл — последним, пока ссылки ещё резолвятся по старому имени.

Текст значения не говорит, к какому `.rsi` оно относится: `icon` — состояние почти каждого. Поэтому
индекс значений только сужает файлы (ключ `state:<имя>` для `state:` в YAML и состояний из литералов
`.cs`, версия поднята до 7), а спрайт решается на каждом значении тем же обходом, что и проверка
`state:` (`RobustSprites.pathFor`), с запасом на локальный `sprite:` выше по дереву. Значение с тем же
текстом, у которого спрайт не выводится (абстрактный прототип, `state:` визуализатора), не трогается
и не прячется: оно уходит в диалог конфликтов как `UnresolvableCollisionUsageInfo`, решать —
пользователю. Туда же уходит имя, которое `.rsi` уже объявляет. Поиск по тексту и в комментариях
выключен намертво: `open` или `icon` как текст встречаются тысячами. `meta.json` правится в тексте,
а не пересериализуется — дифф в одно слово, и `name: icon` в строке `copyright` не задевается,
потому что поиск начинается от `"states"`.

**`enum.Type.Member` решает не тип поля, а список всех enum'ов игры.** Ссылка встречается в
контенте 4342 раза (550 разных, не считая закомментированных): ключами `limits:` и слоёв
визуализаторов, внутри `map: [...]` и под `key:`. Бэкенд тут бесполезен —
`MarkingsGroupPrototype.Limits` объявлен `Dictionary<Enum, MarkingsLimits>`, то есть тип говорит
только «какой-нибудь enum». Движок читает её `ReflectionManager.TryParseEnumReference`: отрезает
`enum.`, член — после **последней** точки, у типа с точкой отбрасывается первый сегмент
(`enum.Trigger.TriggerVisuals.VisualState` → `TriggerVisuals`, таких 9), и тип ищется в
`_allEnumCache`, куда попадает каждый `type.IsEnum` загруженных сборок под полным и коротким именем.
Сборки игры собраны из исходников чекаута, поэтому хватает индекса по `.cs` (`RobustEnumIndex`),
а BCL в кэш не попадает вовсе. Объявление ищется регексом по тексту с забитыми пробелами
комментариями и литералами: закомментированный член в списке enum — обычное дело. Автокомплит
опознаёт ссылку по тексту строки слева от каретки, а не по PSI: один и тот же текст стоит ключом,
значением и элементом flow-списка в кавычках, а префикс платформы обрывается на точках. Ветка стоит
первой и останавливает остальных. Замер `MeasureEnums` по ss14-wega: 13055 файлов `.cs`, 1196 enum'ов,
`UNKNOWN TYPE: 0`, `UNKNOWN MEMBER: 0`, проход 722 мс. Предложение `enum.` на пустом месте не
делается: без типа ключа это сотни имён на каждой букве `e`.

**Битый `enum.Type.Member` — ошибка, а не предупреждение, и регистр члена важен.**
`EnumSerializer.Validate` отдаёт `ErrorNode("Failed to parse enum …")`, то есть `Content.YAMLLinter`
роняет PR, а во время игры бросают и `EnumSerializer.Read`, и `SpriteComponent.ParseKey`. Член
сравнивается с учётом регистра: `TryParseEnumReference` зовёт `Enum.Parse(type, value)` без
`ignoreCase` — в отличие от обычного enum-датафилда, где `ReadEnumValue` регистр игнорирует.
Подсвечивается тип, если enum неизвестен, иначе член; quick fix предлагает ближайшее по
Левенштейну целой ссылкой (`ChangeEnumReferenceFix` пишет через манипулятор — у ключа это
`YAMLKeyValueKeyManipulator`, так что ссылка-ключ правится на месте). Молчим на числе (`Enum.Parse`
его принимает), на недописанной ссылке и при пустом индексе enum'ов: без C# любая ссылка выглядела бы
битой. Правило стоит вне охраны `inspectionsRun`, потому что инспекции с ним нет и дублировать
нечего. `MeasureEnums` зовёт отгружаемое `RobustValidation.enumReference`: 4360 ссылок, ложных 0.

**Повторный ключ в маппинге роняет весь файл, а стоковая инспекция на прототипах молчит.**
`DataNodeParser.ParseMapping` отдаёт каждую пару в `MappingDataNode.Add`, а там простой
`_children.Add(key, node)` — `Dictionary.Add`, и второй `state:` в одном слое — это
`ArgumentException`, после которого не грузится ни один прототип файла. `YAMLDuplicatedKeysInspection`
это ловит, но инспекции на `SyntheticLibrary` не запускаются, поэтому аннотатор повторяет её ровно
там, где она не работает (`!inspectionsRun`), и красит каждое повторение после первого. Правило —
чистый обход PSI (`RobustYamlContext.duplicateKeys`), тесты на нём. По закоммиченному контенту
ss14-wega дублей ноль (прикидка PyYAML по 3214 файлам, один он не разобрал) — что и понятно: файл с
дублем в игре бы не загрузился.

**Три абстрактных типа читаются из маппинга по ключам, и их поля — это поля конкретных типов.**
У `SpriteSpecifier`, `SoundSpecifier` и `ConstructionGraphStep` датафилдов, которые пишут в YAML,
нет (у `SoundSpecifier` есть только `params`), а конкретный тип выбирает свой сериализатор по ключам
маппинга: `SpriteSpecifierSerializer` читает `Rsi` (`sprite`, `state`) или `EntityPrototype` при
`entity`; `SoundSpecifierTypeSerializer` — `SoundPathSpecifier`, если есть `path` (или нет ни
`path`, ни `collection`), и `SoundCollectionSpecifier`, если есть только `collection`;
`ConstructionGraphStepTypeSerializer` — один из семи шагов по `material`, `tool`, `component`,
`tag`, `allTags`/`anyTags`, `min/maxTemperature`, `assemblyId`/`guideString`. Хост честно отдавал поля
абстрактной базы, поэтому под `sprites:` не было ничего, под `soundHit:` — один `params`, а в пустоту
залезал стоковый контрибьютор с ключами документа. `WrittenAs` при спуске по пути подменяет такой тип
набором конкретных, `CollectForms` отдаёт объединение их полей (первое имя выигрывает, у каждого поля
остаётся свой владелец — для presentable-имени и модуля). Список — по сериализаторам движка и контента:
из типов, которые читаются из маппинга своим сериализатором (`ITypeReader<X, MappingDataNode>`),
абстрактных с выбором по ключам ровно эти три; остальные (`EntityTableSelector`, `IGraphNodeEntity`,
`NPCBlackboard`, …) устроены иначе. Ключ `entity` у спрайта не добавлен: ему нужен свой
`RobustDataField` без члена-носителя. Тестов на .NET-стороне нет — проверено сборкой.

**Обёртка над словарём читается как сам словарь.** `satiations:` у `SatiationComponent` объявлен
`SatiationDictionary` — классом вокруг `Dictionary<ProtoId<SatiationTypePrototype>, Satiation> Data`,
который существует только ради `IRobustCloneable` (TODO в контенте ссылается на RobustToolbox#6972), а
его сериализатор отдаёт `Data` обычному `DictionarySerializer`. Прочитанный как класс, ключ не давал ни
вида ключей, ни полей значения. `ReadAsField` подменяет тип члена при сборе полей на тип его `Data`, и
дальше работает обычная словарная ветка: виды ключей, флаг `dictionary`, спуск в `Satiation`. Среди
типов, которые чекаут читает из маппинга своим сериализатором, такая обёртка одна.

**Спуск по пути обязан нести подстановку дженерика.** `SatiationDamage.satiations` —
`Dictionary<ProtoId<SatiationTypePrototype>, SatiationThresholds<DamageSpecifier?>>`, а внутри
`SatiationThresholds<T>` лежит `Dictionary<SatiationValue, T> Thresholds`. Хост на каждом шаге брал у
поля голый `ITypeElement` и начинал `Collect` с пустой подстановкой, поэтому ниже `thresholds:` значение
словаря было буквой `T`, `UnwrapType` не находил у неё элемента, и под `Parched:` не предлагалось ни
`types`, ни `groups`. Теперь шаг берёт `IDeclaredType` (`UnwrapDeclared`), и его `GetSubstitution()`
уходит стартовой подстановкой в `Collect` следующего уровня — тем же механизмом, которым `Collect` и
так несёт подстановку вверх по базам. Поиск наследников для `!type:` идёт своим спуском и этого пока
не получил.

**Плагины только для песочницы — свойством, а не установкой руками.** `prepareSandbox` — это `Sync`
над каталогом плагинов (`PrepareSandboxTask extends Sync`), и поставленное из Marketplace внутри
песочницы стирается при следующем запуске. Блок `plugins {}` есть только у отдельных задач
`intellijPlatformTesting.runIde.register`, у которых своя песочница со своим `config`. Поэтому
`SandboxPlugins` из `~/.gradle/gradle.properties` (список `id:version`) уходит в
`intellijPlatform { plugin(...) }` обычного `:runIde`; в репозиторий значение не попадает, CI его не
видит. Сейчас там Catppuccin Theme 3.6.2 (без `until-build`; 3.6.1 был ограничен `262.*` и на 2026.3 выключился бы).

**Тег открывают не только после двоеточия, но и после дефиса — а искали только первое.** Начало
`!type:` опознавалось по тексту после последнего `:` строки, и у элемента списка `- !t` двоеточия нет
вовсе: под `effects:` (`EntityEffect[]`, где стоит большинство тегов контента) автокомплит тега не
срабатывал никогда. `tagOpening` берёт значение после двоеточия ключа или после дефиса элемента.
Вторая половина того же симптома — холодный кэш: `cachedImplementations` на промахе только запускает
поиск наследников и отвечает `null`, а лукап, когда ответ приходит, сам не пересчитывается; ветка
теперь зовёт `restartCompletionOnAnyPrefixChange`, и следующая буква спрашивает заново. Поиск
наследников при этом транзитивный — для прямых у ReSharper есть отдельный `FindImmediateInheritors`, —
так что эффекты, наследующие `EntityEffectBase<T>` (102 штуки), в список попадают.

**В первой колонке файла прототипов можно написать только `- type: `.** Каждое объявление —
элемент верхнеуровневого списка, поэтому голый ключ в нулевой колонке — это маппинг, который
загрузчик отвергнет. Именно его и предлагал стоковый `YamlStructuralKeysCompletionContributor`
(ключи, уже встречавшиеся в документе, и `type` среди них самый частый): на пустой строке под
комментарием Ctrl+Space вставлял `type:` без дефиса. Ветка `DeclarationStartProvider` отвечает на
нулевую колонку файла под корнями прототипов — текст строки до каретки из одних букв — целым
началом `- type: `, сразу открывает список видов и глушит остальных. Шаблоны `ent`/`proto` не
страдают: их контрибьютор стоит раньше нашего (`after liveTemplates`), и `stopHere` до них не
достаёт. Корни спрашиваются у `originalFile` по той же причине, что и у `RobustTemplateContext`.

**Ревью диффа 1.0.1 нашло в rename состояний три дыры, и все — в «кто кандидат».** Ревью шло
четырьмя агентами по видам ошибок, у каждой находки свой скептик; из 11 находок одна опровергнута
(запись PNG вне проекта разрешает сам Rider — `RiderWritingAccessExtension`), остальные сводятся к
шести. Первая и главная: ключ `state:<имя>` писался только из построчного регекса индекса, а тот
берёт строку «ключ: одно значение», поэтому `icon: { sprite: …, state: icon }` — 1123 значения
контента — не делал файл кандидатом, и rename молча оставлял их смотреть на исчезнувший кадр, даже не
показывая в конфликтах. Теперь состояние ищется в любой позиции строки, а `MeasureStateKeys` сторожит
это отгружаемым индексом (`NOT KEYED: 0` на 19671 значении). Вторая: имена состояний под другими
ключами (`stateDoorOpen` 94, `magState` 94, `dirtState` 68 и десяток прочих) не собирались вовсе —
теперь индексируются и уходят в конфликты, потому что к какому спрайту они относятся, знает
визуализатор, а не обход. Третья: путь прямо на кадр (`/Textures/Decals/dirty.rsi/damaged.png`, 7 в
прототипах и 13 в `.cs`) оставался старым — процессор, взяв `.png`, подменяет платформенный поиск
ссылок целиком, так что файловые ссылки на кадр надо собирать самим; переписывается только сегмент
имени. Плюс: Continue мимо конфликта «имя уже объявлено» давал половинчатый rename (значения и
`meta.json` переписаны, а переименование файла падает на существующем кадре) — теперь
`renameElement` отказывает до первой записи.

В enum две мелочи того же ревью. Члены сразу после `#region`/`#endregion`/`#if` терялись (кусок
после запятой начинался с `#`) — в ss14-wega это `DrawDepth.ThickPipe`, `BelowFloor` и два члена
`MessageType`, то есть валидная ссылка получила бы ложную ошибку; строки препроцессора теперь
забиваются вместе с комментариями, версия индекса поднята. И склейка одноимённых enum'ов описывалась
неверно: движок разбирает по **первому** подходящему типу, а не по любому, — объединение оставлено,
потому что порядок сборок чекаут не говорит, и оно даёт честное «точно ошибка» только для члена,
которого нет ни в одном.

**`EntProtoId<T>` требует от сущности компонент `T`, и компоненты родителей считаются.**
`EntProtoIdSerializer<T>.Validate` отвечает `"EntityPrototype X doesn't have a T."`, если среди
`components` сущности нет того, под каким зарегистрирован `T`, — и смотрит в `_kinds[kind].Results`,
то есть в маппинг **после** `PushCompositionWithGenericNode` по родителям: компонент предка, в том
числе абстрактного, засчитывается. Мы это раньше не проверяли вовсе — `EntProtoId<T>` читался как
просто `entity`. Теперь `missingComponent` стоит сразу за проверкой вида id: имя компонента выводится
из класса `T` правилом фабрики (`protoName`), и если такого компонента никто не объявляет —
`[ComponentProtoName]` у класса или аргумент вообще не компонент, — правило молчит, а не гадает.
Уровень — как у мёртвого id в поле (предупреждение): линтер роняет PR, игра грузится и ломается там,
где id используют. Абстрактные id в `ProtoId`-полях при этом законны: оба валидатора зовут
`HasMapping`, а не `HasIndex`. `MeasureEntProtoComponents` по ss14-wega: 27 полей `EntProtoId<T>`
(21 в компонентах, 6 на прототипах — замер их не обходит), 178 проверенных значений, `VIOLATIONS: 0`.

**Путь — это тип поля, а не пять имён ключей.** Путями считались `sprite`, `rsiPath`, `path`,
`sound`, `texturePath`, тогда как `ResPathSerializer.Validate` отвечает `File not found` на любом
поле `ResPath`, а скалярной формой путь пишут и `SoundSpecifier` (`useSound: /Audio/…` — это
`SoundPathSpecifier`), и `SpriteSpecifier` (текстура). Индекс полей теперь пишет `pathField:` для
таких типов (коллекции прозрачны, поле со своим `customTypeSerializer` путём не считается) и
`notPathField:` для всех прочих, а `RobustDataFields.pathKeys` берёт разность — тем же приёмом, что
имена `ProtoId`: индекс работает на холодном бэкенде, а ссылки PSI, построенные на промахе
`cachedField`, так и остались бы пустыми до правки файла. `RobustResources.isPathValue` отвечает для
значения ключа и для элемента списка под ним и стоит во всех пяти местах, где раньше спрашивали имя.
Заодно `resolve` приведён к движку: относительный путь, чей первый сегмент уже `Textures` (без учёта
регистра), не префиксуется второй раз. `MeasurePathFields` по ss14-wega: 401 имя объявлено путём,
13 отброшены как неоднозначные (`icon`, `gridPath`, `sounds`…; `path`, `sprite`, `rsiPath` остаются по
старому списку), новых имён с значениями в контенте 53, значений 740, `UNRESOLVED: 0`.

**Варианты прототипов (`!type:CreateVariants`): id живут в элементах `values:`.** Движок
(`PrototypeManager.YamlLoad.ExtractMapping`, `PrototypeManager.Variantization`) разворачивает
прототип, у которого `id: !type:CreateVariants` с `values: [A, B, C]`, в столько прототипов, сколько
id в списке; любое значение-маппинг с тем же тегом внутри него заменяется i-м элементом `values`
(скаляр) или `sequences` (список), а короткий массив — `PrototypeLoadException`. Ключ у id —
`values`: doc-комментарий `CreateVariants` пишет `variants:`, но код читает
`VariantValuesFieldAttribute.Name`. Вне прототипа с вариантами тег не разворачивается. После мержа
ss14-wega (сентябрь 2026) это 13 файлов атмосферики, 68 объявлений, 204 id и 206 тегированных
значений. Индекс id брал текст тега за сам id: в индекс попадал мусорный ключ `!type:CreateVariants`,
а 204 настоящих id не было вовсе — отсюда «Unknown type 'CreateVariants'», мёртвые `graph: GasBinary`,
оборванная цепочка `parent: GasVentPump` (и за ней «обязательное поле не задано») и `state:`,
проверенный против спрайта предка.

Теперь каждый элемент `values` индексируется со своим offset, а `findDeclarations` поднимается от
`values:` к `id:` — обходам по родителям и компонентам нужен маппинг прототипа, и он у `id:` тот же.
Ссылка и rename, наоборот, целятся в элемент списка: `PrototypeIdReference.resolve` отдаёт скаляр,
`declaresId` узнаёт обе формы, а `RobustRenameProcessor` пишет через манипулятор скаляра — у `id:`
значение маппинг, и запись в него молча не сделала бы ничего при переписанных ссылках. `sprite:`,
написанный не путём (`sprite: !type:CreateVariants`), теперь значит «спрайт не выводится», а не
«ищи у предка»: `RobustSprites.spriteIn` отдаёт `OPAQUE`, и обход останавливается. Сторож —
`MeasureVariants`: `MISSING: 0`, `JUNK: 0`, короче числа вариантов ни одного значения. Остались
неподдержанными: ховер, инлей и Ctrl+H по самому элементу `values`, и проверка значений под тегом
как значений поля. Замер `MeasureRequired` по-прежнему печатает три «незаданных» поля — это его
блочный парсер читает `!type:CreateVariants` как пустое значение; плагин смотрит на наличие ключа.

**Значение под тегом вариантов принадлежит своему полю, а не `values:`.** Первая проверка в песочнице
показала две дыры. Alt+F7 по `GasVentPump` нашёл 6 мест из 10: `parent: !type:CreateVariants` с
`sequences: [ [AirSensorVoxBase, GasVentPump], … ]` в `vox.yml` и `freezer.yml` и `entity:` под тегом
в `atmos_unary.yml` ссылками не были вовсе — `owningKey` отдавал `values`/`sequences`, а это имена
неоднозначные и ссылкой не считаются; rename их молча пропустил бы. Теперь `owningKey` прозрачен для
тега (кроме `id:`, чьи элементы объявляют), и через одну эту функцию значения получают ссылку, вид,
проверку и автокомплит своего поля. Вторая половина той же дыры — индекс значений: вложенный список
`[ [A, B], [A, C] ]` не совпадал с построчным регексом целиком, и файл не попадал в кандидаты (версия
поднята до 9). `parentIds` на таком `parent:` отдаёт объединение списков всех вариантов: обходам
компонентов, обязательных полей и спрайтов честнее объединение, чем пустота, оборвавшая цепочку.

**Rename id не должен переформатировать, иначе ломается и сам контент, и откат.** Запись идёт
манипулятором, то есть через PSI, а платформа в конце такой команды переформатирует изменённые места
(`PostprocessReformattingAspect`): первая проверка в песочнице превратила
`[ [AirSensorFreezerBase, GasVentPump], …` в `[ [ AirSensorFreezerBase, s ], …` и удалила строку из
одних пробелов в `atmos_unary.yml`. В той же проверке Ctrl+Z откатил только открытые файлы, а семь
закрытых (`freezer.yml`, `atmos_unary.yml`, `rpd.yml` и четыре страницы гайдбука) остались
переписанными. По байткоду запись undo здесь ни при чём: рефакторинг идёт на EDT
(`runWriteActionWithCancellableProgressInDispatchThread`), команда помечена глобальной,
`DocumentUndoProvider` пишет правку любого документа и в глобальный, и в проектный `UndoManager`, а
Rider подменяет undo только у документов, которые бэкенд пометил сам (`FrontendDocumentUndoDisabler`).
С `disablePostprocessFormattingInside` вокруг всей записи откат прошёл целиком. Связь двух эффектов —
наблюдение, а не найденный в платформе механизм.

**Повторная проверка это наблюдение опровергла.** 2026-12-21, 2026.3.2: rename пресета `Zombie` с ключа
`weights:` в открытом `subsecret.yml` переписал пять файлов (объявление в закрытом `game_presets.yml` и
четыре ключа), а Ctrl+Z в редакторе `subsecret.yml` откатил только его — четыре закрытых файла остались
переписанными, вернул их `git checkout`. Форматирование тут уже выключено, значит общий откат держится не
на нём, и причина не найдена. Кандидаты из байткода Rider: Ctrl+Z в редакторе идёт через
`FrontendUndoCallActionRequest` (`intellij.rd.client.jar`, обёртка над `UndoManager.undo(editor)` внутри
patch engine), а `FrontendDocumentUndoDisabler` выключает фронтендовый undo у документа, если бэкенд
пометил его своим (`UndoParametersDocumentExtension.isUndoDisabled`). Следующий шаг — повтор с категорией
`#com.intellij.openapi.command.impl` в Debug Log Settings песочницы и Ctrl+Z с фокусом в Solution Explorer
(не в редакторе): если там откатится всё, общий undo есть, а обходит его маршрут редактора. Rename состояний и ключей локализации пишут тоже через
PSI и этой обёртки пока не получили.

**Structure View не загружался вовсе.** `YAMLCustomStructureViewFactory` лежит в модуле
`intellij.yaml.backend`, а дескриптор зависел только от `intellij.yaml`: компиляция проходит (jar на
classpath сборки), а в рантайме `NoClassDefFoundError`, и расширение молча выпадает — видно только как
SEVERE в `idea.log`. Это единственный класс модуля, на который ссылается скомпилированный код
(сверено `javap -v` по `build/classes` против списка классов jar).

**Ctrl+клик по id выбирает объявление нужного вида.** `parent: GasVentPump` вёл в `atmospherics.yml`:
тот же id объявлен рецептом `construction`, а `resolve` брал первое объявление из индекса. Дыра старая,
варианты её только вскрыли — с `Syndicate` (четыре вида) было то же самое. Вид берётся у собственного
объявления для `parent:` (наследование видов не пересекает), у атрибута гайдбука и у типа поля из уже
готового ответа бэкенда (`expectedKind`; ждать его в `resolve` нельзя); без вида — по-прежнему первое.

**После `- !type:X` идут ключи элемента, а не следующий элемент.** Замер по ss14-wega: за строкой
`- !type:X` в 6631 случае стоят ключи этого же элемента, в 213 — следующий элемент, а за обычным
`- Foo` наоборот — 24606 раз следующий элемент. Платформа ставила каретку в колонку дефиса, где не
пишется ни то, ни другое. Теперь Enter после такой строки ставит отступ ключей (дефис + 2,
`tagItemContentIndent`), а дефис, набранный там же, `RobustSequenceIndentHandler` возвращает к дефису
выше: внутри элемента, несущего маппинг, последовательность открыться не может. Старое правило
«строка выше кончается двоеточием» этот случай не видело. Попутно найдена регрессия `tagOpening`: в
регексе была голая `^`-ветка, и пустая строка списка считалась началом значения, — там предлагались
теги без дефиса. Ветка снята: значение начинается после двоеточия ключа или после дефиса.

**Уже написанный ключ словаря больше не предлагается.** Под `satiations:` с `Hunger:` и `Thirst:`
автокомплит id по виду ключа снова показывал оба, а второй такой ключ — дубль, на котором движок не
грузит файл. Ветка id по `keyKindAt` берёт занятые ключи тем же `takenAt`, что и автокомплит полей. И закрывает
выбранный id двоеточием (`dictionaryKeyHandler`): до этого `Chemicals` вставлялся голым словом, а ключ
без двоеточия — не ключ. Пробел решается тем же вопросом, что у свободных ключей словаря: есть ли у
значения свои поля (`Satiation` — да, блок ниже; `int` у `materials:` — нет, значение на той же строке).

**`customTypeSerializer: typeof(ResPathSerializer)` — всё ещё путь.** Правило полей-путей отбрасывало
любое поле со своим сериализатором, а `StationEmergencyShuttleComponent.EmergencyShuttlePath` объявлен
ровно так — и Ctrl+клик на `emergencyShuttlePath:` отвечал «Cannot find declaration». Замер после
правки: 406 имён-путей, 11 неоднозначных (`gridPath` и `shuttlePath` из них ушли — их «другой тип» и
был этим сериализатором), `emergencyShuttlePath` 47 значений, `UNRESOLVED: 0`.

**Логи плагина в песочнице включаются `idea.log.debug.categories`.** `logger.debug` по умолчанию
не пишется, и диагностика обработчиков редактора превращается в гадание: `tasks.runIde` передаёт
`-Didea.log.debug.categories=#com.jetbrains.rider.plugins.robustyaml`, после чего в `idea.log`
появляются строки уровня `FINE`. Ими и была найдена причина обоих багов отступа и тега — за один
прогон вместо трёх гипотез.

**Переезд на 2026.3: XML ушёл из платформы, YAML-парсер — за `LanguageSyntaxDefinitions`.** Кроме
двух версий (`ProductVersion=2026.3`, `SdkVersion=2026.3.0`; Kotlin 2.4.10 остаётся — stdlib 263 несёт
метаданные `[2,4,0]`, проверено `javap -v` по `kotlin/KotlinVersion` из `util-8.jar`) сломались ровно две
вещи. PSI XML (`XmlAttributeValue`, `XmlPatterns`) теперь живёт в бандл-плагине `com.intellij.xml`,
модуль `intellij.xml.psi` (`plugins/xml-plugin/lib/modules/`): без него не компилировались гайдбук,
аннотатор embed'ов и обход Find Usages. Модуль объявлен и в `build.gradle.kts` (`bundledModule`), и в
`plugin.xml` (`<module name="intellij.xml.psi"/>`) — первое для компиляции, второе для загрузки. Тесту
гайдбука вдобавок нужны `intellij.xml.parser` и `intellij.xml.psi.impl` (`testBundledModule`, чтобы в
основной classpath не попало то, чего плагин не объявляет). Вторая поломка — 54 теста из 256 с одним и
тем же `NullPointerException … LanguageSyntaxDefinition.createLexer()`: YAML прошёл тот же переезд на
syntax API, что XML релизом раньше. `ParsingTestCase` теперь обязан зарегистрировать
`YamlSyntaxDefinitionExtension` и два конвертера (`YamlElementTypeConverterFactory`,
`YamlFileElementTypeConverterFactory`) — это сделано один раз в `YamlParsingTestCase`, от которого
наследуются все девять YAML-тестов вместо девяти копий `setUp` с `NoReadActionCache`. Бэкенд на SDK
2026.3 собрался без единой правки. `tools/measure/run.sh` берёт теперь дистрибутив той версии, что в
`gradle.properties`, а не первый по алфавиту: после апгрейда в кэше лежат оба, и старый сортируется
раньше.

**Минорный релиз Rider ломает бинарную совместимость, и `until-build` от этого не спасает.** 1.0.1
(собран под 2026.2) встал в Rider 2026.3.2 и повесил Solution Explorer навсегда: `RobustPrototypeNode.calculateChildren`
падал `NoSuchMethodError` на `SolutionExplorerFileNode.<init>`, а исключение внутри подсчёта детей
`AsyncTreeModel` оставляет крутиться всё дерево, а не только наш узел. Причина — Kotlin-конструктор с
параметрами по умолчанию: в 263.7307 (2026.3.0) у него шесть параметров, в 263.9005 (2026.3.2) — восемь
(`Set<VirtualFile>`, `ProjectModelEntityReference?`, оба с дефолтами), и вызов, скомпилированный против
любой из сборок, на другой не линкуется — исходник при этом компилируется против обеих. Поэтому узел строится
рефлексией (`FileNodes` в `RobustPrototypeTreeRoot.kt`): точный шестипараметрический конструктор, если он
есть, иначе синтетический `(…, int mask, DefaultConstructorMarker)` с битами маски на всех хвостовых
параметрах — то есть значения по умолчанию берёт сам Kotlin, а не мы угадываем. Ни той, ни другой формы —
корень не предлагается вовсе, с одним предупреждением в логе. В песочнице 2026.3.2 это видно строкой
`SolutionExplorerFileNode through Kotlin defaults for [Set, ProjectModelEntityReference]`.

Тот же релиз вынес PSI C# (`CSharpStringLiteralExpression`) из `intellij.rider.languages` в новый модуль
`intellij.rider.languages.psi` — FQN прежний, оба `productModuleV2` ядра, видны плагину без объявления.
Нужен только `bundledModule` для компиляции; объявлять модуль в `plugin.xml` нельзя — на 2026.3.0 его нет,
и плагин там бы не загрузился. Сборка теперь идёт против 2026.3.2 (под эту же версию поднимается JBR
песочницы: `jetbrainsRuntime()` берёт `runtimeBuild` из `dependencies.txt` платформы).

Проверять такие вещи надо по байткоду, а не по исходнику. Plugin Verifier (`verifier-cli`) — штатный путь;
когда его нет под рукой, хватает `javap`: все ссылки на члены `com.jetbrains.rider.*`/`com.intellij.*` из
`build/classes` сверяются с jar'ами целевой сборки с подъёмом по базам. Прогон по 1.0.1 нашёл ровно этот
конструктор, по текущей сборке — ноль и на 263.7307, и на 263.9005 (кроме `toString`/`hashCode` от
`Object`, которые проверка не поднимает в `java/*`). Поиск класса по jar'ам — `zipfile`, а не `grep -r`:
grep по jar'ам Rider его не нашёл вовсе.

**Ключ словаря — тоже ссылка, и вид у него берётся двумя способами.** До сих пор ссылками были только
значения, поэтому у `materials: { Steel: 100 }` не было Ctrl+клика, а rename материала оставлял рецепты
со старым ключом. Хуже был `weights:` у `weightedRandom`: это `Dictionary<string, float>`, и смысл ключа
задаёт вызывающий код — `SubSecretRuleSystem` зовёт `TryIndex<GamePresetPrototype>(key)`, `ObjectivesSystem`
индексирует группы целей, `IonStormSystem` — лоусеты. Такого потока данных индекс не видит, зато видит
сами ключи: если все объявленные среди них — id одного и того же вида, они этот вид и называют
(`RobustDictionaryKeys.consensus`). Правило строгое, потому что через него пишет rename: все ключи похожи
на id, объявлено не меньше двух, мёртвых не больше одного, и пересечение видов сводится ровно к одному —
`VeilCult` и `BloodCult` по отдельности сразу пресет, сущность, фракция, ачивка и гайд, и решает их
`Extended` рядом. Где не решается, ключи остаются текстом: переименование сущности `BloodCult` не должно
переписывать таблицу пресетов. Типизированная половина (`Dictionary<ProtoId<X>, Y>`, `Dictionary<EntProtoId, Y>`,
`PrototypeIdDictionarySerializer<Y, X>`) читается из индекса ключом `dictKey:<класс>.<поле>` — **по владельцу**,
а не по имени, как `protoField:`: тот же `weights` строковый у `WeightedRandomPrototype` и типизированный
у трёх его соседей, и правило по имени отвергло бы его как неоднозначное. Отвечает фасад только для
прямого поля объявления, компонента или класса из `!type:` — глубже владельца знает только бэкенд, а
ссылка ждать его не может.

Ссылка на ключе — `PrototypeKeyReference`, наследник `PrototypeIdReference` на самом `YAMLKeyValue`:
манипулятор key-value — это `YAMLKeyValueKeyManipulator`, так что диапазон, значение и rename достаются
от базы без правок. В отличие от значения ключ знает свой вид наверняка, поэтому `isReferenceTo` сверяет
и вид объявления, а `SearchedTarget` получил `kind`, по которому обход Find Usages отбирает ключи. С
каретки на ключе платформа отдаёт тот же `YAMLKeyValue`, что и с каретки в значении, поэтому
`searchedTarget` предпочитает ключ, а `RobustTargetElementEvaluator` сам отдаёт скаляр значения, когда
каретка в нём. Rename с ключа подменяется объявлением **своего** вида — у `Zombie` их шесть, и прежнее
`singleOrNull` отказало бы. Индекс значений (версия 10) читает имена ключей своим регексом, отдельно от
значения, включая ключи flow-маппинга: пока имя ключа вынималось тем же совпадением, что и значение,
`swappable-instrument-style-aah: {52: 0}` (пробел внутри `{}`) не матчился вовсе, и 31 сообщение
`MeasureDeadLocale` объявлял неиспользуемым. `id` и `type` ключами-ссылками не бывают и отсекаются до
обращения к индексу — это заодно держит голые PSI-тесты без индекса.

**Поиск и rename с известным видом фильтруют ссылки по виду, и вид даёт только индекс.** Ссылка узнаёт
цель по одному id (`isReferenceTo` обязан: `Syndicate` объявлен четырьмя видами), поэтому Alt+F7 по пресету
`Zombie` из `weights:` показывал и `EntProtoId InitialInfectedRule = "Zombie"` — сущность, — а rename с ключа
(он подменяется объявлением **своего** вида) переписал бы все ссылки на сущность тоже. Та же дыра была и у
rename с самого объявления `id: Zombie`, просто дойти до неё стало можно одним кликом. Теперь
`processReferences` при `target.kind != null` судит каждую ссылку по `indexedKind()`: свой `parent:` — вид
объявления, embed гайдбука — вид атрибута, иначе вид по имени ключа из `protoField:`/`protoValueField:`
(`RobustDataFields.indexedKind`: все объявления имени сходятся на одном классе прототипа), литерал `.cs` — вид
из `ProtoId<X>`. Бэкенд не спрашивается намеренно — rename обязан переписывать один и тот же набор файлов
независимо от прогретости кэша. Чужой вид выбрасывается отовсюду. Неизвестный вид — уверенная ссылка, только
если id объявлен одним видом цели; иначе Alt+F7 её показывает (лучше показать, чем спрятать), а rename уводит в
диалог конфликтов (`findCollisions`, `UnresolvableCollisionUsageInfo`) и не трогает. Второй обход в
`findCollisions` делается только для id нескольких видов. Rename **со ссылки** на такой id по-прежнему
отказывает — у значения вид известен не всегда.

**Неоднозначное имя ключа решает владелец, а не отказ.** Правило «имя означает прототип, если ничто не
объявляет его иначе» отвергало 120 имён, и под ними лежало 47 305 значений, которые на деле id: `rules:` у
`GamePresetPrototype` — `EntProtoId`, но у пяти других классов это спавны, строка и рецепты; `tags:` у
`TagComponent` — 3233 значения. Ни Ctrl+клика, ни Find Usages, ни rename: переименование сущности-правила
`Zombie` оставило бы все пресеты, которые его включают, ссылаться в пустоту (так это и нашлось — Alt+F7 по
сущности показал два места вместо шести). Индекс теперь пишет тот же факт ещё и по владельцу
(`ownerProtoField:<класс>.<поле>`, версия 13), а `RobustDataFields.namesPrototype` для неоднозначного имени
спрашивает владельца ключа — объявление, компонент или класс из `!type:`, только прямое поле, тем же путём, что
ключи словарей. Проверка по владельцу включается лишь на именах из пересечения `protoField:` и `plainField:`,
чтобы не идти к владельцу на каждом скаляре файла; ответ кэшируется по `(класс, поле)`. Тот же владелец первым
отвечает в `indexedKind()`, по которому поиск и rename фильтруют вид: он точен там, где имя — лишь согласие.
`MeasureOwnedIds`: 47 305 значений, 47 303 — id нужного вида, мёртвый один (`WeaponEnergyTurretStation`), один
другого вида — `BallisticAmmoProviderComponent.proto: GrenadeMini` в `_Wega/…/Boxes/explosives.yml`, где
`GrenadeMini` объявлен только тегом: настоящая ошибка контента. `null` у nullable-полей (`EntProtoId?
MuzzleFlash`, `ProtoId<PaintableGroupPrototype>? Group`) — это «нет», и замер его не считает.

**Автокомплит ключей словаря ранжируется соседями, а не фильтруется.** Под `weights:` годится любой из 28
пресетов, но ротацию собирают из тринадцати, которые уже взвешены в других таблицах, — `Sandbox`, `Deathmatch` и
`Secret*` не стоят ни в одной. `RobustKeyUsage` считает, сколько маппингов того же поля у того же владельца
держат каждый ключ, и элемент получает `PrioritizedLookupElement.withPriority(count)` плюс серое `×N` — порядок
объясняет сам себя. Владелец — вид прототипа или компонент, файлы-кандидаты дают индексы без чтения
(`RobustPrototypeIdsByKindIndex` по виду, `RobustYamlReferenceIndex` по `c:<компонент>`), считается только прямое
поле владельца. Обход PSI повторяется после правки (кэш на `MODIFICATION_COUNT`), поэтому владельцы дальше 150
файлов не ранжируются: `weightedRandom` — 12 файлов, `latheRecipe` — 48, `Construction` — 237. У сущностей
`×N` не видно — их строку рисует свой рендерер с иконкой, — но порядок тот же.

**`YAMLKeyValue.getKey()` — токен, а не `YAMLScalar`, и типизированные ключи не проверялись никогда.**
По байткоду `YAMLKeyValueImpl.getKey` — это узел перед двоеточием, лист `SCALAR_KEY`. В
`prototypeIdValues` стояло `(entry.key as? YAMLScalar)?.let { … }`, то есть проверка ключей
`Dictionary<ProtoId<X>, Y>` молча не запускалась, а запись выше («у маппинга две половины, а проверялась
одна») утверждала обратное. Теперь проблема вешается на сам key-value с диапазоном ключа
(`IdProblem.rangeInElement`), и `ChangePrototypeIdFix` пишет через манипулятор ключа. Тест
`testTheKeyOfAKeyValueIsNotAScalar` закрепляет сам факт. `MeasureDictionaryKeys`: 7193 ключа
типизированных словарей, мёртвых 0 — то есть починка на чистом контенте не подсветит ничего.

**Смысл строкового поля задаёт код, который его читает, и спрашивать надо его.**
`ClothingLayerBookmarkComponent.Layer` объявлен `string`, и ни тип, ни сериализатор не говорят, что
там лежит; говорит только `_sprite.LayerMapTryGet(equipee, bookmark.Layer, out _, false)` в клиенте —
это ключ слоя на спрайте носителя, а `maskUnderHair` объявлен строкой `map: [ "maskUnderHair" ]` в
`species_appearance.yml`. Поэтому у хоста появился вызов `fieldRoles`: `Finder.FindReferences` по члену
поля, и для каждого чтения — параметр, которому достаётся аргумент (`ICSharpArgument.MatchingParameter`).
Аргумент `key` у метода `Layer*` на `SpriteSystem`/`SpriteComponent`/`ISpriteComponent` даёт роль
`spriteLayer` — у всех 26 таких методов движка параметр называется `key`. Один шаг через локальную
переменную (`var key = comp.Layer;`) прослеживается поиском по файлу, дальше поток данных не
преследуется. Вызов дорогой (поиск идёт по всем файлам, где встречается имя члена, а `Layer` и `Name`
встречаются везде), поэтому он только по требованию, по одному полю и только из автокомплита; демон
по ответу не перезапускается — красить нечего. Имена слоёв дают `map:` контента
(`RobustSpriteLayerIndex`, 240 имён в 201 файле ss14-wega, `enum.`-ссылки отсечены: строковое поле их не
держит). Проверки нет и не будет: какие ключи есть у спрайта, зависит от сущности, которую никто не
называет. Строковых полей с этой ролью в контенте немного (`bookmark.Layer`, `component.Layer`,
`component.OverlayLayer`, `component.BaseLayer` — остальные ключи слоёв enum'ы), но тот же вызов
расширяется на `Loc.GetString(comp.X)` и `Index<X>(comp.Y)` одной веткой в `CollectRoles`. Ответ
`fieldRoles` проверяется только в песочнице: поиск ссылок ReSharper офлайн не прогнать.

## Правило: проверять API по дистрибутиву

Сигнатуры не угадывать. Дистрибутив лежит в
`~/.gradle/caches/modules-2/files-2.1/com.jetbrains.intellij.rider/riderRD/2026.2/*/riderRD-2026.2.zip`,
нужный jar извлекается `unzip`, дальше `javap -c -p -cp <jar> <класс>`. Так были найдены причина
молчания демона, требование write action у `fireAdditionalLibraryChanged` и механика inherit-галочки.

**Ссылкой считаются пять имён и всё, что индекс знает как `ProtoId`, — но спрашивать надо индекс,
а не бэкенд.** `parent`/`proto`/`prototype`/`entity`/`id` были единственными ссылками, поэтому
`prototypes:` у спавнера, `result:` у рецепта и `graph:` у графа конструкции не имели ни Ctrl+клика,
ни Find Usages; хуже того, rename переписывал объявление и пятёрку имён, а 23879 значений контента
оставались со старым id — молча, до первой типизированной проверки на прогретом бэкенде.

Взять вид у бэкенда здесь нельзя, и дело не в скорости. `cachedField` знает только те типы, которые
уже спрашивали: файл под кареткой прогрет аннотатором, а те сотни файлов, по которым идёт rename, —
нет. Значит один и тот же rename переписывал бы разный набор файлов в зависимости от того, что успел
прогреться, — недетерминированная правка контента хуже честно неполной. Поэтому вид спрашивается
у regex-индекса: `[DataField]` объявлен `ProtoId<T>`, `EntProtoId` или через сериализатор — это
читается из текста `.cs` и одинаково доступно для любого файла, открытого или нет.

Правило слабее бэкендовского: имя ключа глобально, а тип принадлежит владельцу. Цена ошибки при
этом разная у трёх потребителей — Ctrl+клик промахнётся, Find Usages покажет лишнюю строку, а
rename **пишет**, то есть ложная ссылка означает переписанное чужое значение. Отсюда отбор: имя
принимается, только если **ничто** в чекауте не объявляет его иначе, и обе половины лежат в индексе
отдельными ключами (`protoField:` и `plainField:`), чтобы ответ считался разностью двух перечислений
ключей — без чтения значений. Замер `MeasureTypedIds`: 922 имени объявлены `ProtoId` хоть где-то,
110 из них где-то ещё обычные поля (`name`, `values`, `tags`, `key`, `layer`) — без этой разности
под правило попадает 85244 значения, которые вообще не id, включая 249 совпадающих с настоящими
id и потому переписываемых. Оставшиеся 812 имён несут 23879 значений, и все до одного объявлены
прототипами в контенте.

**У словаря id лежат в значениях маппинга, и имя над ними не знает ничего.** `equipment:` у
`ChameleonOutfitPrototype` объявлен `Dictionary<string, EntProtoId>`: ключи там — имена слотов,
их придумывает автор, а id стоит справа. Правило по имени ключа такое значение не видит вовсе —
над `ClothingMaskBreath` написано `mask`, а это датафилд ничего, да ещё и одно из 110 неоднозначных.
Ctrl+клик отвечал «Cannot find declaration to go to», Find Usages проходил мимо, rename не правил.
Поэтому у индекса появился третий ключ, `protoValueField:`, и вопрос задаётся значению, а не имени:
ссылка — это либо своё имя ключа, либо имя ключа над маппингом, в котором значение лежит. Подъём
ровно на один уровень: `mask:` под `equipment:` — та форма, которой пишет контент, а дальше имя
за два вложения начало бы забирать значения, про которые ничего не знает.

Записывается только сторона значений. `Dictionary<ProtoId<X>, int> Materials` держит id в ключах
маппинга, а ключ — не то место, где сейчас может жить наша ссылка; принять его за сторону значений
значило бы пустить rename по количествам справа. Второй ключ не заменяет первого: имя попадает
в оба, когда тип говорит и то и другое, — они отвечают про разные места в YAML. Из семи
сериализаторов сторону значений задаёт ровно один (`PrototypeIdValueDictionarySerializer`), его
близнец по ключам отличается одним словом в имени.

Замер `MeasureTypedIds` (вторая половина): 29 имён объявлены словарём с id в значениях, 5 отвергнуты
как неоднозначные, под оставшимися 24 лежит 4072 значения, и все до одного объявлены прототипами
в контенте — `NOT AN ID IN A MAPPING: 0`.

**У маппинга две половины, а проверялась одна.** `prototypeIdValues` читал у значения-маппинга
только ключи (`keyPrototypeKind` — это `Dictionary<ProtoId<X>, int>`), поэтому
`cash: { 1: Telecrysta }` не проверялся ничем: id стоит справа, а `prototypeKind` у словарного поля
как раз и есть вид **значения** (хост считает его тем же `UnwrapType`, что и для коллекций).
Спрашивать надо ключ словаря целиком — `cash:` это обычный датафилд объявления, и бэкенд отвечает
по нему без всякого спуска, — а потом пройти по значениям его записей. Отдельного правила по индексу
для этого не нужно: вид приходит с типом, значит работают и сообщение, и quick fix, и уровень.

Тем же одним уровнем чинится автокомплит: `expectedKind` у значения внутри словаря спрашивает поле
над маппингом и берёт его `prototypeKind`, но только если у поля взведён флаг `dictionary`. Флаг тут
не украшение — под вложенной структурой ключи это настоящие поля, и наследовать им вид владельца
значило бы предлагать id там, где стоит что угодно другое.

**Новый ключ индекса не появится, пока не поднят `getVersion`.** Данные `FileBasedIndex` лежат
на диске и пересчитываются только по версии индексера, поэтому `protoValueField:`, добавленный
при `getVersion() = 8`, в песочнице не существовал вовсе: правило читало старый индекс, получало
пустое множество имён и молчало — ни ошибки, ни лога, потому что чекаут без словарей выглядел бы
точно так же. Проверка руками показала ровно то же «Cannot find declaration to go to», что и до
правки, и списать это на что угодно другое было легко. Правило простое: меняется состав того, что
пишется в индекс, — поднимается версия.

**Find Usages ищет не то слово, поэтому обход свой.** `ReferencesSearch` берёт строку у
`PsiNamedElement.getName()`, а имя `YAMLKeyValue` — это ключ: по `id: Crowbar` платформа искала бы
слово `id`. Поэтому `processElementUsages` реализован сам, а `YAMLFindUsagesProvider.canFindUsagesFor`
(`PsiNamedElement || YAMLScalar`) и так пропускает наш элемент — Alt+F7 предлагался и раньше, просто
не находил ничего.

**До фабрики поиска дело доходит не всегда — сначала нужен «именованный элемент».** С кареткой
внутри `id: BaseMobMutant` ссылки нет, а именованным элементом платформа значение не считает,
поэтому `FindUsagesAction` отвечал «Cannot search for usages from this location», не спросив ни
одной `findUsagesHandlerFactory`: цель берётся из `DataContext`
(`ResolverKt.allTargets` → `SearchTargetVariantsDataRuleKt.targetVariants`), а кладёт её туда
`TargetElementUtil`. Лечится своим `TargetElementEvaluatorEx2` (EP `targetElementEvaluator`,
`language="yaml"`): `getNamedElement` отдаёт `YAMLKeyValue`, когда каретка стоит **внутри значения**
объявления id. На самом ключе этого не нужно — `YAMLKeyValue` и так `PsiNamedElement`, и фабрика
получает его обычным путём, а имя для поиска всё равно берётся из значения.

**Каретка чаще стоит на ссылке, чем на объявлении, а платформа отдаёт ключ.** `TargetElementUtil`
поднимается до первого `PsiNamedElement` и находит `YAMLKeyValue` — до ссылки под кареткой он не
доходит, поэтому Alt+F7 на `parent: BaseAction` искал слово `parent`, а на ключе локализации не
находил ничего. Цель поиска поэтому не элемент, а пара «текст плюс вид ссылки»: с объявления и со
ссылки ищется одно и то же. `type:` и вложенный `id:` отсекаются явно — первый именует вид или
компонент, второй в 3% случаев это имя анимации. Ключ локализации опознаётся индексом `.ftl`, как
и в ховере, а не по форме: 111 ключей из 83693 записаны PascalCase (`JobCaptain`) и от id прототипа
неотличимы.

**Область поиска задаёт пользователь, а не плагин.** `FindUsagesManager.findUsages` сразу после
получения options делает `putfield FindUsagesOptions.searchScope`, подставляя
`FindUsagesSettings.getDefaultScopeName()`, поэтому `getFindUsagesHandler().getFindUsagesOptions()`
на область не влияет вовсе. Прототипы подключены `SyntheticLibrary` и в `Solution` не входят —
первый поиск отвечает `270 usages are out of scope 'Solution'`; выбор `All Places` в Find Options
запоминается в настройках IDE, и дальше Alt+F7 работает сразу.

**Кандидатов даёт свой индекс, а не word index.** `IdIndexFilter` пускает файл, если для его типа
есть индексер, а `IdTableBuilding.getFileTypeIndexer` для любого `LanguageFileType` в худшем случае
падает на `SimpleWordsScanner` — то есть `.yml` и `.ftl` в word index есть. Не годится он по другой
причине: сканер режет текст по не-буквенно-цифровым, и `comp-thief-target` лежит там тремя словами
`comp`, `thief`, `target`, целиком не находится никогда. `RobustYamlValueIndex` индексирует значения
двух форм — id прототипа и ключ локализации; точность даёт последующий резолв ссылки, поэтому
лишний ключ стоит лишнего файла, но не ложного результата. Из `.cs` он берёт только id
(`RobustCodeLinks.ids`): пути оттуда никто не ищет, а ключи локализации уже лежат в своём индексе. Замер `MeasureUsages`: 3100 файлов за
484 мс, 41490 значений, 102241 пара, медиана — один файл на значение, 58% значений живут в
единственном файле; худший id — `BaseItem` в 354 файлах.

**Якорь стоит между двоеточием и значением, и построчный regex терял строку целиком.**
`tooltip: &TextOpenClose door-remote-open-close-text` — `&TextOpenClose` читался как значение,
после него оставался текст, и совпадения не было вовсе: ключ не находился ни в одном поиске.
Таких значений в контенте 46 в 15 файлах, и на `id`/`parent`/`type` их нет ни одного, поэтому
индексы объявлений не пострадали. PSI при этом ведёт себя правильно — якорь в `textValue` скаляра
не входит (тест `testAnchorIsNotPartOfTheValue`), так что после правки regex обход находит ссылку
обычным сравнением текста.

**Алиас — не сущность контента, а способ не писать строку дважды.** Прототипы читает не `YamlStream`,
а собственный `DataNodeParser` поверх событийного парсера YamlDotNet. Якорь кладёт в словарь документа
сам узел (`state.Anchors[ev.Anchor] = node`), алиас возвращает **тот же экземпляр**, и после
`ResolveAliases(state)` понятия «алиас» не существует вовсе: у `EntityPrototype.ID` лежит строка.
Отсюда четыре следствия. Область — документ, а не файл (`DocumentState` создаётся в `ParseDocument`),
но файлов прототипов с `---` в ss14-wega ноль, и алиасов с якорем в другом файле тоже ноль. Ссылка
вперёд **разрешена** — это отступление от спеки: при промахе кладётся `DataNodeAlias`, который
доразрешается вторым проходом, поэтому карту якорей нельзя строить на лету сверху вниз. Дубль якоря
и неразрешимый алиас — `DataParseException`, то есть файл не загрузится. И второй проход чинит только
значения маппинга и элементы списка: алиас ключом маппинга со ссылкой вперёд так и останется
заглушкой (в контенте таких ноль, `<<:` тоже ноль).

**Тринадцать прототипов называют себя алиасом, и это была не дыра в поиске, а ложная ошибка.**
`boardPrototype: &BackgammonBoard BackgammonBoardTabletop` объявляет значение, а четырьмя строками
ниже `id: *BackgammonBoard` объявляет прототип с этим id. Регекс индекса брал значение как
`"?([^\s"#]+)"?`, под которое звёздочка подходит, поэтому в индекс попадал мусорный ключ
`*BackgammonBoard`, а настоящего `BackgammonBoardTabletop` там не было. Поля `boardPrototype`,
`prototypePieceWhite` и соседние объявлены `EntProtoId` либо `PrototypeIdSerializer<EntityPrototype>`,
то есть проверяются типизированной веткой, и `check` печатал «Unknown entity prototype» ровно на тех
строках, где значение и объявлено. Плюс 13 мусорных id в автокомплите и Goto Symbol. Разбор алиасов
в контенте: 758 занимают значение целиком, из них 419 смотрят на структурный якорь, 339 на скалярный,
а из скалярных ищутся вообще только 19 (`id` 13, `tooltip` 3, `graph` 3) — остальное пути (219
`sprite:`), цвета (90) и строки. То есть выигрыш не в 759 ссылках, как обещала дорожная карта,
а в тринадцати ложных ошибках.

**Offset у id через алиас кладётся на алиас, а запись rename переносится на якорь.** Выбор не
свободный: каждый из двух вариантов ломает ровно одну операцию. Offset на значении якоря дал бы
верный rename, но Ctrl+клик по единственной ссылке прыгал бы сам в себя — ссылка и есть строка
якоря. Offset на алиасе даёт верный переход (`findElementAt` попадает в токен алиаса, а
`getParentOfType` поднимает до `YAMLKeyValue` объявления), но `renameElement` пишет через
`(keyValue.value as? YAMLScalar)`, а алиас скаляром не является — `YAMLScalar` и `YAMLAlias` оба
наследуют `YAMLValue`, но это разные ветки. Приведение дало бы `null`, объявление осталось бы
нетронутым, а ссылки переписались бы: битая ссылка на ровном месте. Дотянуться до текста тоже нечем,
манипуляторов в YAML ровно два (`YAMLScalarImpl` и `YAMLKeyValue`). Поэтому offset на алиасе, а
`resolvedScalar` переносит запись на значение якоря — одна правка, и все алиасы едут за ней сами,
как у движка.

**Алиасы отдаются в Find Usages как использования, но не как ссылки.** Текст живёт у якоря, туда же
пишет rename, и алиасу правка не нужна — переписав его, мы заменили бы связь литеральной копией.
Поэтому `processReferences` (общий с rename) их не видит, а `processAliasUsages` зовётся только из
хендлера поиска. Объявление (`id: *X`) из результатов исключается так же, как исключается
написанное текстом. Индекс значений трогать не пришлось: якорь всегда в том же файле, значит файл
и так попадает в кандидаты по искомому тексту.

**Якорь резолвится своим кодом, а не стоковой `YAMLAliasReference`.** Две причины. Стоковый резолв
идёт через `YAMLLocalResolveUtil.getResolveAliasMap` → `CachedValuesManager`, а тот в
`ParsingTestCase` падает с NPE в `PsiCachedValue.isVeryPhysical`: мок-проект не регистрирует
`InjectedLanguageManager`, и заглушка на него — это 18 абстрактных методов. Вторая: своя версия
формулирует правило движка, а не спеки, — якорь ищется по всему файлу, поэтому алиас выше своего
якоря тоже резолвится. Карта якорей отдаётся целиком (`anchoredScalars`), а не ищется на каждый
алиас: в `identification_cards.yml` 218 алиасов, и обход дерева на каждого окупался бы 218 раз.

**Категорию по значению не опознать — `Debug` объявлен дважды.** Есть `entityCategory Debug`
в `EnginePrototypes` и `storeCategory Debug` в `Store/categories.yml`, поэтому правило «id объявлен
как категория» показало бы попап категории сущностей на ссылке из магазина. Вид берётся у бэкенда
(`categories` у `EntityPrototype` — это `HashSet<ProtoId<EntityCategoryPrototype>>?`, то есть
`prototypeKind = entityCategory`), ровно как в валидации; проверка по индексу остаётся впереди
только как дешёвое необходимое условие, чтобы не строить таргет на каждый скаляр под курсором.
Ждать бэкенд здесь можно: ховер считается вне потока демона, `asyncDocumentation` для того и есть.
Ключ `categories:` при этом принадлежит четырём видам сразу — `entity` 1140 значений, `listing` 402,
`latheRecipe` 245, `antagSpecifier` 3, — так что по имени ключа вид не выводится в принципе.

**Показывается только то, что не по умолчанию.** `inheritable` у `EntityCategoryPrototype` равен
`true`, пока не сказано иное, и строка «Inheritable: yes» висела бы на каждом попапе; `hideSpawnMenu`
наоборот, `false` по умолчанию, и именно он объясняет, почему прототип пропал из панели спавна —
у самой частой категории (998 значений из 1140) взведён как раз он. Булевы читаются как у движка:
`BooleanSerializer` — это `bool.Parse`, регистр не важен, поэтому `True` и `FALSE` разбираются, а
`yes` нет. Пустая секция не ошибка: у восьми категорий из двенадцати `description` не задан вовсе —
при отсутствии перевода печатается сам `LocId`. Культура подписывается, лишь когда переводов больше
одного, иначе подпись на каждой строке была бы шумом. Переводы движковых категорий лежат в
`RobustToolbox/Resources/Locale`, а не в контенте: поиск только по `Resources/Locale` показывает
`entity-category-name-hide` объявленным в одной культуре, тогда как на деле их две.

**Интерполяция ломала сканер литералов, и это был баг rename, а не инспекции.**
`$"\n{Loc.GetString("ban-list-unbanned-by", x)}"` — автомат видел `$` кодом, `"` открывал строку,
а кавычка перед ключом её **закрывала**: сам ключ становился кодом, в индекс не попадал, и Shift+F6
его не переписывал. Таких ключей 43. Сторож `MeasureLocaleRename` этого не ловил по построению — он
проверяет только «сканер не нашёл больше наивного regex», а тут сканер нашёл меньше. Дырка кода —
это код, поэтому у состояний появился стек: `{` внутри строки кладёт состояние и глубину скобок,
`}` на нулевой глубине возвращает. `{{` и `}}` — литеральная скобка, вложенная интерполяция
возможна, а `$"""` (сырая интерполированная, C# 11) раньше уходила в состояние RAW целиком —
три ключа в `BanDef.cs` были видны только оттуда.

**Ключ живёт ещё в двух видах файлов, и оба не про C#.** XAML пишет `Text="{Loc 'ui-options-title'}"`
— 1560 ключей в 305 файлах, причём в двух формах (1326 в кавычках, 378 без) и иногда с неймспейсом
(`{controls:Loc '...'}`, 7 ключей). Гайдбук — это XML в `Resources/ServerInfo`, где ключ стоит
атрибутом `<FTLTextpart Key="..."/>`, 495 штук; брать любую строку XML нельзя, иначе приезжает
`encoding="utf-8"`. Оба источника теперь в `RobustLocaleUsageIndex`, то есть их видят и Find Usages,
и rename. Там же нашлось, что гайдбук ссылается и на прототипы (`GuideEntityEmbed Entity=`, 1194
значения) — это отдельная дыра, уже не в локализации.

**Форма ключа в `RobustYamlValueIndex` была строчной, и это теряло 330 использований.** Ключи несут
имена: `job-description-wardenHelper`, `contraband-examine-text-GrandTheft`,
`tts-voice-name-Cyberpunk_dexter`. Регекс `[a-z][a-z0-9]*(?:-[a-z0-9]+)+` их не признавал, файл не
попадал в кандидаты, и ключ выглядел неиспользуемым. Расширение до `[A-Za-z][A-Za-z0-9_]*` делает
индекс чуть больше, а ошибиться им нельзя: лишний ключ стоит лишнего файла, но не ложного ответа.

**Ссылкой на сообщение считается не только поле типа `LocId`.** `AntagPrototype.Name` объявлен
`string`, а `Loc.GetString` зовётся уже на месте использования, поэтому по типу поля
`name: roles-antag-heretic-name` ссылкой не является вовсе: Ctrl+клик молчал, а Alt+F7 отвечал двумя
объявлениями и ни одним использованием. Замер: значений-сообщений в прототипах 12040 на 9572 разных
сообщениях, тогда как через типизированный `LocId` их 2668 — то есть три четверти ссылок поиск не
видел. Признак взят тот же, что у ховера: дефис в значении плюс объявленное сообщение в индексе,
чего не бывает ни у id прототипа, ни у имени компонента. Валидация при этом **не** расширяется —
ругаться на неизвестный id там, где поле обычная строка, значит красить половину контента; поэтому
`RobustValidation` по-прежнему смотрит `field.localized`, а расширен только контрибьютор ссылок,
и через него — Ctrl+клик, Find Usages и rename.

**Ключ собирают тремя способами, и третий нашёлся только на живом файле.** Начало (`"cmd-" + command`,
`$"accent-{name}-replacement"`) и `localizedDataset` с префиксом и счётчиком были известны сразу.
Третий — вывод одного ключа из другого: `node.Description.Replace("-desc", "-tooltip")` в
`HereticStoreMenu`, где целиком ключ не написан нигде, а в коде лежат только литералы `"-desc"` и
`"-tooltip"`. Проверка объявила мёртвыми два рабочих тултипа. Начало кончается дефисом, конец с
дефиса начинается, поэтому оба живут в одном индексе и различаются формой сами. Хвосты берутся
только из файла, который зовёт `GetString`: без этого условия приезжают `"-c"`, `"-o"`, `"-unshaded"`
и глушат целые семейства ключей. Цена учёта хвостов — 26 замолчавших из 1776; восемь литералов на
весь чекаут (`-desc`, `-tooltip`, `-all`, `-nonmob`, `-watch`, `-mac`, `-win`, `-linux`).

**Сторож не ловит собранные ключи по построению.** `SPELLED OUT SOMEWHERE: 0` проверяет, что ключ
нигде не написан, а собранный ключ и не должен быть написан — именно поэтому тултипы прошли сторож
и всплыли только у пользователя. Единственная защита здесь — держать список аффиксов широким и
помнить, что ложное срабатывание дороже пропуска.

**Мёртвое сообщение показывается аннотатором по языку `TEXT`.** Инспекция здесь не работает по той
же причине, что и на прототипах: `Locale` подключён `SyntheticLibrary`, а
`HighlightingSettingsPerFile.shouldInspect` для файла из library scope вне content возвращает false.
Plain text этому не мешает — платформа сама вешает на него аннотаторы (`LargeFilesAnnotator` в
`LangExtensions.xml`, `CommitAnnotator` у Grazie), и по байткоду `LargeFilesAnnotator.annotate`
начинается с `element instanceof PsiFile`: на файле без парсера элемент один, и это сам файл.
`DefaultHighlightVisitor.suitableForFile` возвращает `true` безусловно, то есть аннотаторы
запускаются на любом файле. Отключается галочкой в настройках — у аннотатора, в отличие от
инспекции, своего выключателя нет.

**Ключ `name:` у сущности почти всегда мёртв, и показывать надо не его.** Из 14083 сущностей 9712
несут `name:`, но у 9577 из них есть сообщение `ent-<id>`, которое этот ключ перекрывает, — то есть
попап, читающий YAML, показывал бы девелоперскую заглушку ровно там, где выглядит правдоподобно.
Ещё 4371 сущность своего `name:` не имеет вовсе и берёт его у предка. Правило — `CalcEntityLoc`:
сообщение, затем `SetName`/`SetDesc`/`SetSuffix`, и всё это по цепочке родителей; при пустом
результате имя становится пустой строкой, а не id (таких 386).

**Перевод не наследуется, а YAML наследуется — и в цикле движка это одна строка.** Внутри обхода
предков стоит `var locId = prototype?.CustomLocalizationID ?? $"ent-{prototypeId}"`, где
`prototypeId` — **аргумент метода**, а не прототип текущей итерации: `ent-<предок>` не спрашивается
ни разу. Дотянуться до чужого ключа можно только через `localizationId`, а он обычный датафилд и
приезжает наследнику вместе с остальными (в контенте не встречается ни разу). Написанный текст,
наоборот, наследуется — но через `PushInheritance`, а не через обход: `EnumerateParents` роняет
абстрактных предков (`if (!TryIndex(...)) continue; // Abstract parent?`), а базы вроде `BaseItem`
почти всегда абстрактны. Поэтому наш обход абстрактных предков намеренно **не** пропускает.

**Треть текстов сущностей — это `{ ent-X }`, а не текст.** Из 32 тысяч значений и атрибутов 11593
целиком состоят из ссылки на другую запись (`ent-Crowbar = { ent-BaseCrowbar }`), и без раскрытия
попап показывал бы фигурные скобки вместо имени. Раскрытие идёт внутри одной культуры, как и бандл
Fluent: `ru-RU` в `en-US` не заглядывает. Глубина цепочек больше, чем кажется — лимит в 4 прыжка
оставлял скобки в десяти попапах, `ent-ClothingHeadHeadHatBaseFlipped` доходит до `ent-BaseItem`
за пять, — поэтому лимит 16, и он же остаётся защитой от цикла. Ссылку, которой не во что
раскрыться, оставляем как есть: движок делает ровно то же и пишет ошибку в лог; таких в контенте
16, и три из них — атрибут `.suffix` у сообщения, где его нет.

**Перевод перекрывает YAML даже тогда, когда раскрывается в пустоту.** `{ "" }` — это способ
Fluent погасить суффикс или описание, доставшееся от базы: 3310 текстов раскрываются в пустую
строку. Если считать «пусто» за «перевода нет» и падать обратно на YAML, попап вернёт на экран
ровно тот текст, который переводчик убрал. Поэтому запасной вариант включается по наличию поля
в записи, а пустота отсекается только на выводе.

**Разметку рендерят только зарегистрированные теги, остальные скобки — проза.** Имена и описания
несут rich text: 96 строк YAML и 106 строк `.ftl`, из тегов почти всё — `[color]` (386 вхождений),
дальше `[head]` 20, `[bold]` 12, `[italic]` 4. Правило «квадратные скобки — это тег» съело бы текст:
`[redacted]` (3) и `[folded]` (1) не зарегистрированы ни в движке (`MarkupTagManager`: `color`,
`bold`, `italic`, `bolditalic`, `head`, `bullet`, `font`, `cmdlink`), ни в контенте (`mono`,
`scramble`, `tooltip`, `protodata`, `keybind`, `textlink`) — это обычные слова. Незакрытый тег
закрывается на выходе, иначе цвет протёк бы на остальной попап; закрывающий без открывающего
остаётся текстом. Значение `[color=...]` пропускается в CSS только буквенно-цифровым: имена
`Color.DefaultColors` совпадают с именами CSS, а всё прочее — дыра для инъекции в HTML попапа.

**Совпадение с id — ещё не ссылка, и без бэкенда попап строится только по пяти ключам.** В контенте
47230 значений стоят под каким-то другим ключом и при этом буквально совпадают с объявленным id:
`state:` 1126 из 18479, `suffix:` 737, `time:` 889. Показывать по ним карточку сущности — значит
врать на ровном месте. При этом ключи, которые ссылку действительно несут (`graph`, `result`,
`material`, `ReagentId`, `collection`, `shader`, `tool`), все до одного типизированы `ProtoId<X>`,
то есть вид приходит от бэкенда и запасной вариант им не нужен. Поэтому «вид по единственному
объявлению» разрешён только там, где ключ означает id и без солюшена — `parent`, `proto`,
`prototype`, `entity`, `id`. Цена: на холодном бэкенде попап по `categories:` не появится, как и
по любому другому типизированному ключу.

**Категории наследуются, но не все.** `UpdateCategories` подмешивает категории предков с условием
`if (category.Inheritable)`, а единственная категория контента с `inheritable: false` — это
`HideSpawnMenu`, стоящая на 998 значениях из 1140. Наследовать её вслепую значит заявить, что
тысячи сущностей пропали из панели спавна. Категории, которые приносит компонент через
`[EntityCategory]`, не учитываются вовсе — обратного запроса к атрибуту отсюда нет.

**`UnwrapType` при неудаче отдаёт саму коллекцию, и вид пропадает молча.**
`GetElementTypesForGenericEnumerable` внутри делает `?? EmptyList<IType>.InstanceList`, поэтому
«кэш не прогрет» и «это не коллекция» на выходе неразличимы: у `HashSet<ProtoId<X>>` возвращается
`HashSet`, `KindOfType` видит его короткое имя вместо `ProtoId` и отдаёт null. Один и тот же
`EntityPrototype` в соседних запусках дал `[categories=entityCategory, parent=entity]` и
`[parent=entity]` при неизменных исходниках: 12 полей, `resolved`, тип напечатан целиком — нет
только вида. Проверка на `???` такой ответ пропускает, он кэшируется, и на всю сессию умирают
автокомплит id этого вида и типизированная проверка. `parent` уцелел потому, что вид у него берётся
из аргумента сериализатора и раскрытия коллекции не требует.

Судить приходится по presentable name — единственному, про что здесь точно известно, что оно
построено: имя говорит `ProtoId`, а вида нет, значит ответ неполон, и он уходит как `Unbuilt` тем же
путём, что и непостроенный тип. Ложных срабатываний правило не даёт: каждый из 191 типа, встречаемого
в `ProtoId<X>` в контенте, несёт `[Prototype]` (двадцать один кандидат «без атрибута» оказался
восемнадцатью `EntProtoId<T>`, где параметр ограничивает компонент, параметром дженерика `T` и тремя
прототипами, у которых атрибут записан как `[Prototype(2)]`, `[Prototype("ttsVoice")]` и
`[Prototype, PublicAPI]`). Подстроки `ProtoId` достаточно на оба случая: `EntProtoId` её содержит.

**`element.project` у `YAMLKeyValue` требует read action.** `processElementUsages` зовётся без него
(read берётся на каждый файл внутри), а `PsiElementBase.getProject` идёт через `getManager` и
`SharedImplUtil.getParent`, то есть поднимается по AST и роняет `ThreadingAssertions`. Поиск умирал
до первого файла, Alt+F7 отвечал «Nothing found», а исключение лежало в логе как ошибка плагина.
Симптом при этом выглядел избирательным: с каретки на **значении** цель — заглушка объявления из
`.ftl`, у неё `getProject` идёт через `PsiFile` и read lock не спрашивает, поэтому там всё работало.
Project берётся один раз при создании хендлера, под `ReadAction`.

**Объявление сообщения показывается среди использований, а объявление id — нет.** Для прототипа
каретка обычно и стоит на объявлении, оно одно, и показывать его незачем. У сообщения всё наоборот:
объявлений столько, сколько культур (27636 из 56269 объявлены больше чем в одной), и «где написан
этот текст» — как раз то, что спрашивают у Alt+F7. Без них поиск по `heretic-know-ash-name`
отвечал единственным значением YAML, с которого его и позвали.

**`processElementUsages` зовётся без read action, и падение глушится.** Поиск идёт фоновой задачей,
а платформенные searcher'ы берут read action внутри себя — своему обходу его никто не даст. Наружу
это выглядело как «Alt+F7 не делает ничего»: в логе лежало
`Read access is allowed from inside read-action only` от `#c.i.o.p.Task`, помеченное как
`Suppressed a frequent exception`. Read action берётся **на файл**, а не один на весь поиск: удержание
его над тысячами файлов заблокировало бы любую запись в IDE, а между файлами стоит
`ProgressManager.checkCanceled`, иначе Esc не работает.

**Найденное ещё надо пустить через scope, а прототипы вне решения.** `Nothing found in 'Solution'`
при честно найденных ссылках — это фильтр `FindUsagesOptions.searchScope`, и он же прямо сообщает
`270 usages are out of scope 'Solution'`. Прототипы подключены `SyntheticLibrary` и в solution scope
не входят, поэтому handler переопределяет `getFindUsagesOptions` и ставит
`ProjectScope.getAllScope`. Тот же корень, что у «демон не запускается вне content root» и у
«индекс опрашивается в `getAllScope`»: почти каждая платформенная умолчательная область для этого
плагина — неверная.

**EP `renamePsiElementProcessor` объявлен базой, а платформа кастует к наследнику.** В
`RefactoringExtensionPoints.xml` стоит `interface="...RenamePsiElementProcessorBase"`, но код
рефакторинга приводит расширение к `RenamePsiElementProcessor`, и наследование от базы даёт
`ClassCastException` — в логе он глушится как `Suppressed a frequent exception`, а наружу выглядит
как «Shift+F6 не открывает поле ввода»: `canProcessElement` в логе есть, дальше тишина.

**Ссылки при переименовании платформа не трогает — их переписывает сам процессор.** Диалог
«Selected element is used from non-project files. These usages won't be renamed» говорит буквально
то, что делает: usages в файлах вне проекта пропускаются, а прототипы подключены `SyntheticLibrary`.
В логе при этом всё выглядит исправно — `Renaming 'X': N references`, — но в файлах меняется одно
объявление. Поэтому `renameElement` проходит по `usages` сам и зовёт `handleElementRename` у каждой
`PrototypeIdReference`; повторная запись уже верного текста ничего не портит.

**Undo у рефакторинга по нескольким файлам нужно объявить глобальным.** Иначе Ctrl+Z откатывает
только текущий документ, а остальные файлы остаются переписанными. Команда помечается
`CommandProcessor.markCurrentCommandAsGlobal(project)`, а затронутые файлы отдаются через
`addAffectedFiles` — сами по себе они в команду не попадают, потому что правки идут через
манипуляторы, а не через редактор.

**Имя элемента в UI рефакторинга берётся у `PsiNamedElement`, а у `YAMLKeyValue` это ключ.** Диалог
предлагал «Rename key-value 'id'» и подставлял `id` в поле ввода, то есть звал пользователя
переименовать ключ объявления. Правится `elementDescriptionProvider`: для объявления id
`UsageViewShortNameLocation` отдаёт значение, `UsageViewTypeLocation` — «prototype id». Тем же
чинится заголовок окна Find Usages.

Одними объявлениями это не закрывается: с кареткой на `tooltip: door-remote-open-close-text` окно
называлось «tooltip in All Places», а узел цели — «Key-value». Имя ключа всплывает на любой стороне
ссылки, поэтому описание строится от `searchedTarget`, а не от проверки на объявление, и тип берётся
из того же ответа — «localization message» либо «prototype id».

**Rename объявления id — это правка значения, а не имени.** `YAMLKeyValue.setName` переписывает
ключ, то есть стоковое переименование превратило бы `id: Crowbar` в `Crowbar: Crowbar`; поэтому
`renameElement` пишет новое значение через манипулятор скаляра, а ссылки платформа переписывает
сама, получив их из `findReferences` — того же обхода, что и Find Usages. Каретка чаще стоит на
ссылке, и `substituteElementToRename` подменяет её объявлением; при нескольких объявлениях одного
id (разные виды — `Syndicate` их четыре) рефакторинг отказывается, потому что выбрать вид за
пользователя нельзя, а переименование затронуло бы ссылки всех видов сразу.

**`isReferenceTo` обязан сравнивать не с `resolve()`.** У `PrototypeIdReference` резолв отдаёт
**первое** объявление, а `Syndicate` объявлен четырежды — усечение до одного теряло бы использования
остальных трёх; поэтому цель опознаётся по тому, что она объявляет (`isPrototypeIdDeclaration` плюс
совпадение значения). У `LocalizationIdReference` причина другая: цель — `FakePsiElement`, который
строится заново на каждый резолв, и сравнение по идентичности не совпадает никогда.

**Ключ локализации живёт в четырёх местах, и три из них — файлы без парсера.** Замер
`MeasureLocaleRename` по ss14-wega: из 56269 сообщений 10875 используются из прототипов, **5657 из
строковых литералов `.cs`**, 1936 — ссылками `{ key }` из других сообщений, 13951 строит движок как
`ent-<id>`. Rename, знающий только YAML, порвал бы больше ключей, чем починил, поэтому
`RobustLocaleUsageIndex` индексирует литералы `.cs` и placeable-ссылки `.ftl`, а правки идут через
документ. Ещё одна причина обходить всё: 27636 сообщений объявлены больше чем в одной культуре
(`shell-command-success` — в `ru-RU` и `en-US`), и правка одного объявления расщепила бы сообщение
надвое. Самый широкий rename в контенте — `ent-MarkerBase`, 382 места.

**Литералы `.cs` нельзя брать regex — нужен посимвольный автомат.** `// see "comp-thief-target"` —
это проза, а не использование, и rename переписал бы английский текст. Сканер тот же по устройству,
что `classScopes` в `RobustDataFieldIndex`, плюс состояние для raw strings: без него три кавычки
`"""` читаются как пустой литерал и открывающая кавычка, и остаток файла сканируется как строка —
57 файлов ss14-wega начинаются именно так. Сторож замера сравнивает автомат с наивным regex по тому
же файлу: автомат обязан находить **меньше** (комментарии), но никогда больше; непустая разница
роняет прогон.

**Ссылка `{ ent-MarkerBase }` пишется с заглавными, и строчный regex терял 1936 ссылок.** Ключ вида
`ent-<id>` несёт id прототипа как он написан в YAML, поэтому форма ключа — `[A-Za-z][\w-]*` с
обязательным дефисом, а не kebab строчными. Дефис обязателен ради размера индекса: 6052 литерала
из 12748 файлов `.cs` против всех строковых литералов чекаута иначе. Закрывающая `}` или `.` —
часть шаблона: без неё селектор `{ $count ->` и вызов `{ NUMBER($x) }` читаются ссылками на
несуществующие сообщения.

**Shift+F6 внутри `.ftl` требует `renameHandler`, а не процессора.** Цель платформа ищет подъёмом
по PSI, а в plain text файле подниматься не от чего: каретка попадает на весь файл, и рефакторинг
отказывает, не спросив ни одного процессора. `RenameHandler` (EP `com.intellij.renameHandler`)
получает `DataContext` с редактором, поэтому ключ читается по offset каретки — `RobustLocalization.idAt`
разбирает строку сам: объявление открывает строку и кончается на `=`, ссылка стоит внутри placeable.
Дальше зовётся обычный `PsiElementRenameHandler.rename` с найденным объявлением.

**Без `renameInputValidator` диалог не принял бы ни одного ключа.** `RenameUtil.isValidName` сначала
спрашивает `RenameInputValidatorRegistry`, и **только при его отсутствии** уходит в
`LanguageNamesValidation.isIdentifier` для языка элемента. У `FakePsiElement` язык — `Language.ANY`,
файл plain text, и дефолтный валидатор назвал бы `comp-thief-target` не-идентификатором из-за дефисов:
кнопка Rename осталась бы серой. Паттерн валидатора обязан быть по классу
(`PlatformPatterns.psiElement(MessageDeclaration::class.java)`), иначе перехватывалась бы валидация
имён во всей IDE.

**`ent-*` не запрещается, а объявляется конфликтом.** Имя строит `LocalizationManager.Entity` из id
прототипа, ни один файл его не пишет, и переименование сообщения только оторвало бы его от сущности —
переименовывать надо прототип. Отказ здесь неуместен: `findExistingNameConflicts` показывает, что
именно произойдёт, и оставляет решение пользователю. Таких сообщений 13951, у 12038 из них нет ни
одной ссылки.

**Атрибут Fluent обязан пережить rename.** Ссылка `LocalizationIdReference` покрывает всё значение,
а переименовывается только сообщение: `foo.desc` при записи диапазона целиком потеряло бы `.desc`.
Таких значений в контенте 29. Ровно поэтому же в placeable захватывается только id, а точка
остаётся снаружи шаблона.

**`psi.referenceContributor` для `.ftl` бесполезен, и это видно по байткоду.** Ссылки спрашивают
только у элемента, реализующего `ContributedReferenceHost`: `LeafPsiElement.getReferences` уходит в
`SharedPsiElementImplUtil.getReferences`, а тот зовёт `PsiElement.getReference()` и до
`ReferenceProvidersRegistry` не доходит вовсе. `PsiPlainTextImpl` — обычный `OwnBufferLeafPsiElement`
без этого интерфейса, поэтому провайдер, зарегистрированный на plain text, никто не позовёт.
Взамен берутся две точки, которым offset каретки передаётся явно: `gotoDeclarationHandler`
(`getGotoDeclarationTargets(element, offset, editor)`) для Ctrl+клика и `usageTargetProvider`
(`getTargets(editor, file)`) для Alt+F7. Второй отдаёт `PsiElement2UsageTargetAdapter` от заглушки
объявления, после чего работает обычная фабрика поиска. Подчёркивание ссылки под Ctrl при этом
появляется само: `CtrlMouseHandler` спрашивает тот же `gotoDeclarationHandler`, отдельных ссылок
для него заводить не нужно.

**Ctrl+клик по объявлению ведёт в другие культуры, а не никуда.** Цель под кареткой из списка
исключается, иначе переход был бы в самого себя; остаются те же сообщения в остальных культурах —
27636 из 56269 объявлены больше чем в одной, и «как это написано по-английски» спрашивают чаще, чем
кажется. Со ссылки же целями идут все объявления сразу.

**В `.cs` фронтенду достаётся ровно одно действие из трёх, и решает это не EP, а политика.**
`CSharpActionSupportPolicyBase.getCallStrategy` (EP `backend.actions.support`, `language="C#"`)
отвечает `BACKEND_FIRST` на `GotoDeclaration`, `FRONTEND_FIRST` на `FindUsages` — но **только если
элемент оказался `PsiFile`**, — и `BACKEND_ONLY` на всё остальное, включая `RenameElement`.

Ctrl+клик работает потому, что `BACKEND_FIRST` — это `isFrontendInvolved = true` (флаги enum
`ActionCallStrategy`: `BackendOnly(false, true)`, `BackendFirst(true, true)`): ReSharper отвечает
первым, мы запасной вариант, а на строковом литерале объявлять ему нечего.

Alt+F7 не работает: каретка в открытом файле никогда не даёт `PsiFile`. Парсер C# на фронтенде
(`CSharpKotoParserDefinition`) строит настоящее дерево, поэтому `ActionCallPolicy.getElement`
возвращает `psiFile.findElementAt(offset)` — узел, а не файл. Своих `usageTargetProvider` и
`findUsagesHandlerFactory` для C# Rider не регистрирует вовсе.

Shift+F6 не работает, и запись об обратном тут стояла по ошибке — стоит объяснить, в чём был подвох.
`FrontendRenameHandlerRegistry` (подменяет `RenameHandlerRegistry`, `intellij.rd.client.jar`) в
`getRenameHandler` и `hasAvailableHandler` действительно **сначала** прогоняет весь EP `renameHandler`
и отдаёт первое расширение с истинным `isRenaming` (по умолчанию это `isAvailableOnDataContext`),
и только потом смотрит на стратегию. Но этот цикл живёт внутри платформенного `RenameElementAction`,
а оно в `.cs` не запускается: действие подменено на `BackendDelegatingAction`, чей `actionPerformed`
идёт в `performBackendDelegatingAction`, там читает ту же стратегию и при `BACKEND_ONLY` зовёт
`executeBackend` → `backendActionPerformed`. Подмена происходит уровнем выше любого EP платформы,
поэтому «отобрать» действие расширением нельзя в принципе.

Перебить это можно только своим `backend.actions.support` для C# с `order="first"` — то есть заменив
маршрутизацию **всех** действий C# в Rider на свою. Цена не стоит ключа: получить оригинальную
политику неоткуда, пришлось бы переписать её три правила у себя, и любое их изменение в новой версии
ломало бы у пользователя рефакторинги C# целиком.

Поэтому со стороны `.cs` остаётся Ctrl+клик, и он же мост: перешёл в `.ftl` — там и Alt+F7, и
Shift+F6 работают, а литералы `.cs` в результатах и правках учитываются с самого начала.

**Тот же мост построен для id прототипов, путей ресурсов и состояний спрайта.** Из `.cs` работает
Ctrl+клик (`RobustCodeDeclarationHandler`), обратно — Alt+F7 и Shift+F6 с YAML-стороны, потому что
литералы `.cs` теперь попадают в `RobustYamlValueIndex` и в обход `processReferences`. Половина
«в C#» тут не украшение: до неё переименование id в редакторе оставляло `EntProtoId Mob = "MobHuman"`
смотреть в пустоту — молча, потому что строковый литерал продолжает компилироваться и промах виден
только в игре. Замер `MeasureCodeLinks` по ss14-wega: 1127 литералов-id (783 разных), 1133 пути
(705 разных, 972 резолвятся) и 62 состояния.

**Улика у id — тип рядом, и её хватает только на одной строке.** `"MobHuman"` от `"Sprite"`
неотличим, поэтому литерал считается id, лишь когда перед ним на той же строке написан `EntProtoId`
или `ProtoId<X>`; из 1123 объявлений контента так записаны 1117. Шесть оставшихся — элементы списка
под `= new() {`, и ради них правило смотрит на одну строку выше, но только если та и называет тип,
и кончается открытым `=`, `{` или `[`. Дефис в значении отбрасывает литерал целиком: это ключ
локализации, и он принадлежит `RobustLocaleUsageIndex` — два правила не пересекаются по построению.

**Путь опознаётся ведущим `/`, а отсеивается существованием файла.** Индекс про соседние файлы
ничего не знает, поэтому в тексте проверяется только форма; резолв делает `RobustResources`, и
литерал, за которым файла нет, просто не даёт перехода. Цена нулевая: пути в индекс не пишутся
вовсе — из YAML их никто не ищет, — а «мимо» бывает часто и законно. Из 1133 путей 128 вообще не
про ресурсы (`/admin/info` и прочие маршруты серверного API), ещё 33 указывают под `Resources` на
то, чего там нет: собираемые префиксы (`/Fonts/NotoSans/NotoSansSymbols-`), шаблоны с `{2}` и
фикстуры тестов движка.

**Ссылка на литерале лучше хендлера по offset, и с 2026.2 она возможна.** `RobustCodeLinks`
по-прежнему решает, что литерал называет — правило текстовое, потому что тем же правилом живёт
индекс, у которого PSI нет вовсе, — но носителем стал сам `CSharpStringLiteralExpression`. Даёт это
три вещи разом: подчёркивание под Ctrl, честный `rangeInElement` вместо «где-то в файле» и точку,
за которую цепляется автокомплит. Диапазон берётся `ElementManipulators.getValueTextRange(element)`,
а не `getContentRange()`: манипулятор зарегистрирован платформой, и через него форма литерала
(обычный, verbatim, raw, интерполированный) плагину знать не нужно.

Старый `gotoDeclarationHandler` оставлен и уступает дорогу сам: если у литерала под кареткой уже
есть наша ссылка, он молчит, иначе дублировал бы цель в попапе. Проверка сделана вопросом к
элементу, а не предположением, — если механизм ссылок однажды перестанет работать, переход
продолжит жить на хендлере.

**Автокомплиту нужен подрезанный `DUMMY_IDENTIFIER`.** Платформа пишет в копию файла
`IntellijIdeaRulezzz ` — с пробелом на конце, — а все три правила («это id», «это состояние», «это
путь») пробел отвергают: ни одно из этих значений с пробелом не пишется. С пробелом в копии ссылки
нет вовсе, и на пустом литерале — там, где автокомплит и зовут, — список пуст. Поэтому
`RobustCodeCompletionContributor` не строит ни одного элемента, а только переставляет
`context.dummyIdentifier` на `DUMMY_IDENTIFIER_TRIMMED`; сами элементы приезжают из `getVariants`
наших ссылок через платформенный `LegacyCompletionContributor` (`language="any"`, `order="last"`).
Что контрибьюторы платформы в C# вообще работают, видно по политике автопопапа Rider —
`BackendAndGenericIJ`, то есть бэкенд **и** обычный IJ.

**Ховер в `.cs` держится на том, что Rider уступает.** `RiderDocumentationTargetProvider` подменяет
сервис `IdeDocumentationTargetProvider`, но в `documentationTargets(editor, file, offset)` при
неудаче зовёт `IdeDocumentationTargetProviderImpl` — то есть обычный список EP
`platform.backend.documentation.targetProvider`. Неудача — это `null` из
`tryCreateDocumentationTarget`, а он отдаёт `null`, когда бэкенд не вернул сессию; на строковом
литерале ReSharper'у документировать нечего. Проверено в песочнице на всех четырёх видах значений;
там же видно, что наш таргет выигрывает у карточки файла, которую даёт резолвнутая файловая ссылка:
на пути к `job_icons.rsi` показывается сетка из 79 состояний, а не сведения о каталоге. Карточка
платформы остаётся там, где нам сказать нечего, — например на `.ogg`. Поэтому
`RobustCodeDocumentationProvider` переиспользует
те же таргеты, что и YAML (`RsiContentsTarget`, `SpritePreviewTarget`, `PrototypeDocumentationTarget`,
`MessageDocumentationTarget`) — их пришлось из `private` сделать `internal`, и это вся правка
на стороне YAML. Вид прототипа тут не спрашивается у бэкенда, как в YAML: `ProtoId<X>` называет его
прямо, и достаточно сузить объявленные виды до него — тогда таргет читает id как единственное
объявление (`untyped = true`, `kinds.singleOrNull()`).

**Ховер по литералу `.cs` в 2026.3 жив — проверено, а не выведено.** В песочнице 2026.3.2 сначала казалось,
что Rider перестал уступать ховер (`RobustCodeDocumentationProvider` по `.cs` в логе не звался), и по байткоду
это даже выглядело правдоподобно: `RiderQuickDocUtils.isBackendHoverDocEnabled` = `ActionCallPolicy
.getCallStrategy(editor, offset, "QuickJavaDoc").isBackendInvolved()`, к EP Rider уходит, только если бэкенд
вернул `null` вместо `LightweightQuickDocSession`. Гипотезу опровергла временная диагностика: с каретки на
`"Zombie"` `IdeDocumentationTargetProvider` (это `RiderDocumentationTargetProvider`) вне EDT вернул наш
`PrototypeDocumentationTarget`, а лог следующей сессии показал вызовы на ховере и до неё. Наводили не туда:
Ctrl+клик из C# переносит в `roundstart.yml:297`, и «не работает» относилось к ховеру по объявлению
`id: Zombie` в YAML. Урок: «наш EP не позвали» сначала проверять по смещениям в логе — какой файл и какая
строка, — а потом уже читать чужой байткод.

**Ховер по своему `id:` и `parent:` молчал на id нескольких видов.** `PrototypeDocumentationTarget.kind()`
без вида от поля (`id` — просто строка) берёт `kinds.singleOrNull()`, а `Zombie` объявлен шестью видами — ответа
нет, попап пустой. На собственном `id:` и `parent:` декларации вид известен точно — это вид самой декларации,
наследование видов не пересекает, — поэтому провайдер сужает набор до него (`OWN_KIND_KEYS`). Вложенный `id:`
(`- id: Zombie` в таблицах сущностей) не сужается: его маппинг не маппинг декларации.

**Состояние спрайта в C# опознаётся соседним аргументом, а не своей формой.** У
`new SpriteSpecifier.Rsi(new ResPath("/Textures/Interface/Misc/job_icons.rsi"), "Syndicate")` второй
литерал — кадр внутри `.rsi`, и сказать это может только путь, стоящий перед ним: сам по себе
`Syndicate` неотличим от id прототипа, которым он к тому же и является (антаг, департамент и ещё
двое). Правило поэтому смотрит на **предыдущий** литерал и на промежуток между ними — там
допустимы только кавычки, скобки, запятая и пробелы, — а не на строку: из 62 таких мест в 13 файлах
состояние часто написано на следующей строке. Форма самого значения нарочно свободная, с дефисом
(`equipped-INNERCLOTHING`): что это состояние, уже сказал путь, а кадра либо нет в каталоге, либо
переход состоится. Проверка ветки обязана идти **до** проверки на id, иначе дефисные состояния
не опознаются вовсе. Замер: 62 состояния, ни одного без кадра.

**Вид из `ProtoId<X>` — это то, чем правило для rename строже правила для перехода.** Промах
Ctrl+клика стоит бездействия, а промах rename переписывает строку в чужом коде, который после этого
компилируется и падает только в игре. Поэтому ссылка строится, лишь когда id объявлен **под тем
видом**, за который стоит класс `X` (`EntProtoId` — всегда `entity`: параметр его дженерика
ограничивает компонент, а не вид). Класс переводится в вид инверсией `RobustDataFields.prototypeClass`:
обратного индекса нет и не нужно — видов 205, карта кэшируется рядом с ними. Сработало это сразу:
`ProtoId<NpcFactionPrototype> RevPrototypeId = "Rev"` называет фракцию, которой нет (в контенте она
`Revolutionary`), тогда как антаг `Rev` есть, — без проверки вида переименование антага переписало
бы эту строку. Когда вид неизвестен (класс не прототип, `ProtoId<T>` в дженерик-коде), решает один
id, как и везде; на ss14-wega таких классов ноль, и это сторож замера.

**Ключ под кареткой в `.cs` ищется тем же сканером, что и индекс, и обязан быть объявленным.**
Читать строку вокруг каретки нельзя: `// see "comp-thief-target"` — это проза, и Shift+F6 предложил бы
переименовать по комментарию. А проверка `hasMessage` нужна с другой стороны: дефис в литерале ещё
ничего не значит (`"utf-8"`, `"multipart-form-data"`), и без неё рефакторинг отбирался бы у ReSharper
на каждой такой строке. Результат сканера кэшируется на файл: оба вызывающих спрашиваются на каждое
нажатие клавиши — `gotoDeclarationHandler` через `CtrlMouseHandler`, а доступность Shift+F6
пересчитывается на каждом update действия. Update — не read action, поэтому его приходится брать
самим, плюс выход в dumb mode: индекс во время индексации не ответит.

**Правки текстовых файлов идут с конца.** Одна и та же строка `.ftl` может нести и объявление, и
ссылку, а в `.cs` ключ повторяется по нескольку раз; диапазоны ссылок посчитаны заранее, поэтому
любая правка слева сдвинула бы все последующие. Правки группируются по файлу и применяются по
убыванию offset, а перед каждой проверяется, что по этому месту всё ещё стоит старый id.

**Проверка `state:` держится на трёх правилах движка, и два из них — про молчание.** Спрайт ищется
в порядке `SpriteComponent`: свой `sprite:` у слоя, затем `sprite:` компонента, затем тот же
компонент у предков — накопительно и до конца цепочки, потому что `ComponentRegistrySerializer`
мержит компоненты перед чтением, а базы вроде `BaseItem` абстрактны. Молчим в двух случаях, и оба
взяты из кода, а не из осторожности. Первый: `if (layerDatums.Count == 0)` — верхнеуровневое
`state:` превращается в слой, только когда слоёв нет, поэтому рядом с `layers:` оно не читается
вовсе (149 значений в чекауте, и в `jobs.yml` это выглядело сломанным кадром). Второй:
`abstract: true` — такой прототип не инстанцируется, и спрайт ему может дать потомок, а не предок
(`BenchBaseMiddle` объявляет `state: middle` и оставляет `sprite:` скамейкам ниже); ровно поэтому
же абстрактные обходит `RobustRequiredFields`.

Проверка на `layers:` обязана стоять **до** обращения к `sprite:` своего маппинга: у компонентного
`state:` владелец — сам компонент, и его `sprite:` возвращался первым, делая правило недостижимым.
Замер этого не видел (он спрашивает `owner == component` до разрешения), поймал тест.

**Уровень — ошибка, и обоснование двойное.** `SpriteComponent` пишет
`Logger.ErrorS("State '{0}' does not exist in RSI")` и подставляет fallback-текстуру, то есть спрайт
сломан при каждом спавне, а не «когда-нибудь при использовании» — этим случай отличается от мёртвого
id в поле, оставшегося предупреждением. Плюс `ClientSpriteSpecifierSerializer.ValidateRsi` отдаёт
`ErrorNode("Invalid RSI state")`, то есть для формы `{ sprite:, state: }` мёртвое состояние роняет
`Content.YAMLLinter` в CI.

`MeasureStates` по ss14-wega: 30585 объявлений (1299 абстрактных пропущено), 13315 значений `state:`
внутри компонентов, 11520 проверено (5507 — через унаследованный спрайт), молчим на 149 «рядом с
layers», 1449 «спрайт не выводится» и 197 «`.rsi` нет в чекауте». Находок три, все настоящие:
`corgi_eyes_displacement` дважды (в каталоге есть `corgi_head`, `corgi_belt`, `corgi_mask`, но не
`eyes`) и `equipped-HELMET` в `teg.rsi`, где лежит один `icon.png`. Ложных ноль, полный проход
540 мс.

**Замер прототипов разбирает YAML деревом, а не построчными регексами.** `tools/measure/Block.java` —
минимальный блочный парсер: маппинги, последовательности, скаляры, дефис с первым ключом своего
элемента. Причина в том, что вопрос «какому маппингу принадлежит этот ключ» плагин решает по PSI, а
замер по колонкам — и расходятся они там, где контент необычен. Первая же версия парсера отдавала
элементы последовательности не тому владельцу (SS14 пишет `- type:` на уровне самого `components:`,
и правило «выталкивать при `<=`» уводило элемент к объявлению): вместо 14000 значений `state:`
нашлось 949, и в выводе об этом не было ни слова. Отсюда и сторож замера — не находка, а порог:
меньше 10000 проверенных значит, что обход ослеп.

**Один id — не один прототип, и всё, что спрашивает индекс по id без вида, врёт.** `Binoculars` —
это и сущность, и `latheRecipe`, который её собирает; таких совпадений в контенте много. Инлей над
`id:` у рецепта показывал имя предмета, а Ctrl+H по нему уводил в предков сущности (`BaseItem`),
которых у рецепта нет вовсе. Вид берётся из **собственного** `- type:` объявления
(`RobustYamlContext.declarationAround`), а не из `sites(id).first()`; в иерархии он же передаётся в
`findDeclarations` и отсекает чужие ветки при обходе вниз — наследование внутри вида и между видами
не ходит. Поймано вопросом «как рецепт наследует BaseItem», а не проверкой: замеры считают контент,
а тут неверен был сам вопрос к индексу.

**В подсказке разметка снимается, а не печатается.** Имена несут rich text (`[color=purple]Укус
[/color]`), и инлей показывал его буквально — притом что игрок видит слово, а не теги. Раскрасить
нельзя: у декларативной подсказки один `HintFormat` на всю строку, цвета по фрагментам там нет.
Поэтому `RobustMarkup.plain` — тот же разбор, что и `toHtml`, но без HTML: зарегистрированные теги
выбрасываются, всё прочее остаётся текстом, и правило про `[redacted]` действует ровно так же.

**Иконки в автокомплите рисует рендерер, а не `withIcon`.** Список id вида `entity` — это 14274
элемента, а `LookupElementRenderer` платформа зовёт только для видимых строк, то есть для десятка.
С `withIcon` пришлось бы пройти цепочку предков и прочитать PNG четырнадцать тысяч раз, чтобы
показать двенадцать. Кадр берётся тот же, что в гуттере, и тем же размером: строка списка высотой
в строку, крупнее всё равно ужмётся.

**Ctrl+H строится на графе id, а не типов.** Узел дерева — объявление id, найденное индексом, рёбра
читаются из `parent:` в обе стороны. Вниз отдельного индекса не понадобилось:
`RobustYamlReferenceIndex` с самого начала пишет каждый id, названный файлом в `parent:`, под своим
префиксом — значит файлы-кандидаты берутся одним запросом, и открываются только они. Текст узла
задаётся через `myHighlightedText`, потому что `PsiNamedElement` у `YAMLKeyValue` — это ключ, то
есть слово `id`. `TypeHierarchyBrowserBase` требует девять методов от себя и от
`HierarchyBrowserBaseEx`; из них содержательны два — `createHierarchyTreeStructure` и
`isApplicableElement`, остальное подписи и заголовки. Две подписи всё же пришлось задать: без них
вкладка называется «Class id» — платформенное слово для иерархии типов плюс `PsiNamedElement`
у `YAMLKeyValue`, а имя у него это ключ, буквально `id`. `getContentDisplayName` печатает
`Binoculars (latheRecipe)`, а `getPresentableNameMap` переименовывает три вида в Prototype,
Children и Parents: классов здесь нет вовсе.

## Правило: PSI и редактор — тестами, контент — замерами

Замеры стерегут то, что зависит от данных: индексы, правила чтения значений, ссылки, локализацию.
Всё, что зависит от **структуры** — где в дереве лежит тег, кто носитель, что считается сегментом
пути, куда встаёт дефис, — замером не проверяется вовсе, и именно там копились промахи: тег,
прочитанный не у того узла; сегмент, посчитанный за элемент списка; носитель, найденный первым
попавшимся `getParentOfType`. Такие вещи закрываются тестами: `./gradlew :test`, 271 случай,
5 секунд.

**`BasePlatformTestCase` для Rider-плагина не годится.** Light-проект поднимает Rider целиком, и тот
падает ещё на регистрации компонентов: `SolutionHostExtensionsKt.getSolution` бросает
`solution can't be null`. Взят `ParsingTestCase("", "yml", YAMLParserDefinition())` — минимальное
окружение с одним парсером; `declarationAround`, `originAt`, `taggedType` это чистый обход PSI, им
не нужны ни проект, ни индексы, ни бэкенд. Одну заглушку зарегистрировать всё же приходится:
`ReadActionCache` — через него `YAMLScalarImpl.getTextValue` читает текст, а mock-приложение
сервисов не заводит, и без неё каждый тест падает с `getService(...) must not be null`.

Первый же прогон окупил затею: `testTagDoesNotApplyToItsOwnKey` показал `Expected <null> but was:
PolygonShape` — стоя на самом ключе `shape:`, его собственный тег становился корнем, то есть тип
поля искался внутри `PolygonShape`. Отсюда правило: тег описывает содержимое своего значения,
поэтому учитывается, только если обход пришёл вверх **через это значение** (`current.value === child`
у ключа и у элемента списка, для остальных узлов — всегда).

Документные обработчики тестируются без платформы вовсе: `sequenceIndent` и `ownerLine` объявлены
`internal` и принимают `Document`, а в тесте хватает `DocumentImpl("...")`.

## Правило: мерить индекс самим индексом, а не моделью на python

Модель эвристики на python врёт: она успела приписать `- type: DiseaseProtection # комментарий`
предыдущему компоненту и насчитать 536 «мёртвых» ключей вместо 45. Companion-функция индекса
вызывается рефлексией по `build/classes/kotlin/main`: classpath — распакованные jar дистрибутива
плюс `intellij.libraries.fastutil.jar` (иначе `NoClassDefFoundError` на `Hash$Strategy` из
`PluginId`), и обязательны `-Didea.home.path` с пустым `product-info.json` рядом, иначе `ID.create`
падает на `PathManager.getHomeDir`. Полный прогон по 12374 файлам — 3 секунды, дальше покрытие
считается по TSV-дампу.

Замеры живут в `tools/measure/` и запускаются одной командой (`./gradlew :compileKotlin` и затем
`tools/measure/run.sh ~/RiderProjects/ss14-wega`); classpath и фальшивый `idea.home.path` скрипт
собирает сам. `MeasureHoles` — сторож над эвристикой имён: пока он показывает `MISSING: 0`,
regex-индекс эквивалентен чтению `[RegisterComponent]` у каждого класса, и переходить на бэкенд
не за чем; непустой `MISSING` роняет прогон с кодом 1 и служит сигналом к переходу. Ожидаемые
значения на ss14-wega: 0 потерянных имён, 9 лишних (тестовые классы движка), из них 0 используются
в прототипах. `MeasureReferences` печатает то, что подсветит дерево, `MeasureMigrations` стережёт
разбор `migration.yml` и достижимость целей quick fix, а заодно гоняет сам фикс опечатками
(`ChangePrototypeIdFix.suggest` по id самого широкого вида — цена вызова и доля подсказанных
обратно), `MeasureRequired` — инспекцию обязательных полей. `MeasureLocaleRename` — второй сторож с ненулевым кодом возврата: он сверяет посимвольный
сканер литералов `.cs` с наивным regex по тем же файлам, и любой литерал, найденный сканером, но
не найденный regex, означает, что сканер потерял место и rename перепишет не литерал. `MeasureAliases` —
третий: он падает, если в индексе id завёлся ключ со звездой (`STARRED`) или если id, объявленный
через алиас, не вышел из индекса обратно (`MISSING`). Ожидаемые значения на ss14-wega: 758 алиасов,
25 скалярных якорей, 13 id через алиас, `MISSING: 0`, `STARRED: 0`, полный проход 350 мс.
`MeasureEntityLoc` — четвёртый: он собирает бандлы всех культур через `RobustLocalization.entryAt`
и раскрывает каждый текст сущности через `RobustLocalization.resolved`, а падает на `LEFTOVER` —
плейсбле, который остался в тексте, хотя та же культура объявляет и сообщение, и запрошенное поле.
Ожидаемые значения: 13961 запись `ent-*` (13960 значений, 13905 `.desc`, 4536 `.suffix`),
3310 текстов раскрываются в пустоту (`{ "" }`), 16 ссылок раскрывать не во что, `LEFTOVER: 0`,
полный проход 80 мс. Стдлиб Kotlin понадобился на компиляцию замеров именно здесь: `resolved`
принимает лямбду, то есть `Function1`.

`MeasureSiblings` — шестой: он прогоняет `RobustValidation.deadSiblings` по каждому маппингу
прототипов и падает на `FALSE POSITIVES` — ключе, который объявлен в чекауте чем-то другим
(id прототипа, имя компонента или всё-таки сообщение). Именно этот сторож поймал `fill-`.
Ожидаемые значения на ss14-wega: 24 находки в 7 файлах, `FALSE POSITIVES: 0`, полный проход 40 секунд.

`MeasureStates` — одиннадцатый, и сторож у него не про контент: он падает, если проверенных
значений оказалось меньше десяти тысяч, потому что так выглядит ослепший обход, а не изменившийся
чекаут — первая версия блочного парсера нашла 949 значений вместо 14000 и не сказала об этом ничего.
Сами находки печатаются: три на ss14-wega, все настоящие.

`MeasureGuidebook` — седьмой: он читает `ServerInfo/**/*.xml` отгружаемым `RobustGuidebook.references`
и сверяет каждый id с видами из индекса прототипов. Падает он не на мёртвой ссылке (это ошибка
контента), а на `WRONG KIND` — id, который в чекауте объявлен, но другим видом: так выглядел бы
атрибут, приписанный не к тому виду, и плагин красил бы ошибкой работающую страницу. Ожидаемые
значения на ss14-wega: 296 документов, 1240 embed'ов, 726 разных id, `DEAD: 1`, `WRONG KIND: 0`,
полный проход 25 мс.

`MeasureTypedIds` — восьмой, и он стережёт не индекс, а право писать в контент: правило
«имя ключа означает прототип» читается из отгружаемого `RobustDataFieldIndex`, а потом под каждым
принятым именем пересчитываются значения прототипов. Падает он на имени, у которого значений-не-id
больше, чем id, — так выглядит имя, означающее что-то другое там, где оно на самом деле стоит
(`drawdepth`, `mask`, `airBlockedDirection` — на них он и сработал, когда сериализаторы отбирались
по суффиксу). Строка `NOT AN ID` печатает остаток: одиночные чужие значения под именем, которое
в остальном сплошь id, — нормальное состояние, а не регресс. Ожидаемые значения на ss14-wega:
922 имени объявлены прототипом хоть где-то, 110 отвергнуты как неоднозначные, 812 принято,
23879 значений, `NOT AN ID: 0`, полный проход 12 секунд. Вторая половина замера стережёт сторону
значений словарей тем же способом и падает на `NOT AN ID IN A MAPPING`: 29 имён, 5 неоднозначных,
24 принято, 4072 значения, ноль чужих.

`MeasureFlags` — девятый: он строит карту «тег → enum» из `[FlagsFor]` тем же правилом, что и
движок, и падает, если у тега оказалось два enum'а (такой чекаут просто не загрузится). Значения
он читает отгружаемым `RobustValidation.unknownMembers`, но только под теми именами ключей, которые
во всём чекауте означают флаги, — и то, что под этот фильтр не проходят как раз `layer` и `mask`,
и есть его главный вывод: строка `VALUES A BY-NAME RULE WOULD PAINT RED` считает цену правила по
имени. Ожидаемые значения на ss14-wega: 5 enum'ов на 6 тегов, ключи `airBlockedDirection`, `flag`,
`layer`, `mask`, `visMask`, из них однозначны два, 31 проверенное значение, отвергнутых 0,
`PAINT RED: 122`.

`MeasureCodeLinks` — десятый: он читает `.cs` отгружаемым `RobustCodeLinks.links` и сверяет каждый
литерал с диском и с индексом id. Падает он на `UNKNOWN KIND` — классе из `ProtoId<X>`, который
чекаут не объявляет прототипом: сегодня таких нет, и появление любого означает, что карта «класс →
вид» перестала отвечать, а вместе с ней тихо отключилась проверка, которая держит rename в стороне
от одноимённого id другого вида. Остальное — дело контента и печатается: `WRONG KIND` (1 —
`Rev`), `DEAD` (3 живых промаха плюс 69 фикстур, объявленных строкой внутри теста) и `DEAD PATH`
(33). Ожидаемые значения на ss14-wega: 1133 пути, 1127 id и 62 состояния (ни одного без кадра),
полный проход 900 мс.

Мель этого замера стоит помнить, потому что она из нашей же предметной области: обход блочного
списка требовал отступа **глубже** ключа, а SS14 пишет элементы **на уровне** ключа — ровно то,
что делает `RobustSequenceIndentHandler`. Из 17 объявлений `airBlockedDirection` в контенте так
записаны 14, и замер честно показывал три значения вместо двадцати девяти.

Отдельная мель того же замера: `MeasureRequired` искал родителя по id **без учёта вида**
(`byId.putIfAbsent`), а `MaterialCloth` объявлен и сущностью, и `cargoProduct`, `GasValve` — тремя
видами сразу. Родителем сущности оказывался `cargoProduct`, и семь обязательных полей выглядели
незаданными. В плагине этого нет: `RobustRequiredFields` обходит **все** объявления id и мержит их
ключи. Замер теперь берёт в родители только `entity`.

`MeasureDictionaryKeys` гоняет отгружаемые `RobustDataFieldIndex.index` и `RobustDictionaryKeys.consensus`
по прямым полям объявлений и компонентов и падает, если ни один `weights:` у `weightedRandom` не
засчитан, — так выглядит ослепший обход, а не изменившийся контент. Ожидаемые значения на ss14-wega:
195 словарных датафилдов (88 со строковыми ключами), согласием засчитан только `weights` — 28 маппингов,
187 ключей (`entity`, `gamePreset`, `weightedRandom`, `siliconLawset`, `anomalyBehavior`,
`ninjaHackingThreat`), из остальных 4478 строковых маппингов не захвачен ни один; `STRING DEAD: 0`,
`TYPED DEAD: 0` на 7193 ключах. Тринадцать `weights:` остаются текстом по правилу: девять из одного
ключа, два с числовыми ключами у техдисков и `AsteroidOre`, где все ключи сразу трёх видов. Flow-маппинги
и тегированные элементы замер не видит, числа — нижняя граница.

`MeasureOwnedIds` стережёт значения, которые стали ссылками по владельцу ключа, а не по имени: для каждого
прямого поля объявления или компонента с неоднозначным именем вид берётся из `ownerProtoField:` отгружаемого
индекса, и каждое значение сверяется с id этого вида. Падает он на поле, где не-id своего вида больше, чем id, —
так выглядел бы неверно найденный владелец, отдающий rename чужие значения. Ожидаемые значения на ss14-wega:
944 имени объявлены id хоть где-то, 120 из них где-то ещё не id, 1476 полей по владельцу; 47 305 значений,
47 303 id вида, `DEAD: 1`, `OTHER KIND: 1`, `FIELDS MOSTLY NOT IDS: 0`.

`MeasureDeadLocale` — пятый сторож, и самый дорогой: он собирает семь источников использований
(значения прототипов, литералы `.cs`, ссылки `.ftl`, привязки XAML, атрибуты гайдбука, `ent-*` от
движка, аффиксы из кода и `localizedDataset`), а потом перечитывает весь чекаут и падает, если
ключ, объявленный мёртвым, где-нибудь написан вне комментария. Комментарии режутся до поиска: 1436
кандидатов упоминаются только в закомментированном YAML, и без этого проверка объявила бы их живыми.
Ожидаемые значения на ss14-wega: 56280 сообщений, мёртвых 1750, `SPELLED OUT SOMEWHERE: 0`, проход
около трёх минут — единственный замер, который не укладывается в секунды.

`MeasureScalars` зовёт `RobustValidation.accepts`, то есть меряет саму отгружаемую валидацию значений,
а не её пересказ на Java; ради этого правила вынесены из `checkScalar` в чистую функцию от пары
(тип, текст). Имя ключа берётся в проверку, только если все `[DataField]` с этим именем во всём
чекауте объявляют один тип: тип по владельцу знает бэкенд, а замер — нет. Ровно этим объясняются
16 отвержений, которые он печатает и которых в IDE не бывает: `on`/`broken` — ключи
словарей `spriteStateMap:` и `alertVisuals:`, `bar` — цвет в палитре, `step` — мёртвый ключ
`PointingArrow`. Именно этот замер и вскрыл историю с `drawdepth`: 398 отвержений на ровном месте.

Разбор атрибутов в замерах вынесен в `tools/measure/Cs.java` не для красоты: поиск назад до `}`
или `;` промахивается на `[Access(new[] { typeof(X) })]` и на `// … need Solution data;`, из-за чего
первая версия сторожа объявила `DisposalHolder` и `FitsInDispenser` незарегистрированными.
Комментарии и литералы забиваются пробелами с сохранением смещений, атрибуты собираются с
балансировкой скобок, а имя из `[ComponentProtoName("...")]` читается из исходного текста — в
забланкированном литерал уже пустой, и сторож начинал терять 10 имён на ровном месте.

## Дорожная карта

- [x] Аннотатор
- [x] Автокомплит имён компонентов
- [x] Go-to-definition: из `type: Sprite` в `SpriteComponent.cs`
- [x] Валидация имён компонентов с quick fix
- [x] Пути к ресурсам: Ctrl+клик, автокомплит (`FileReferenceSet`), красное на несуществующих
- [x] `state:` → PNG внутри `.rsi`
- [x] Виды прототипов: навигация в `*Prototype.cs`, автокомплит, валидация
- [x] Индекс id прототипов: Ctrl+клик по `parent:`/`proto:`, автокомплит, Goto Symbol
- [x] Автокомплит id по виду поля из бэкенда (обратный индекс `вид → id`)
- [x] Ховер с превью спрайта
- [x] Автокомплит датафилдов внутри компонента и прототипа
- [x] Инспекция неизвестных полей (weak warning, quick fix)
- [x] Валидация id-ссылок и дублей id
- [x] Прототипы в Solution Explorer своим корнем (без Show All Files)
- [x] Подсветка проблемных файлов в дереве (свой корень + `solutionExplorerCustomization`, без Wolf)
- [x] Hover с XML-doc summary компонента
- [x] Hover с XML-doc summary датафилда
- [x] Пикер цвета для `#rrggbb` (свой `lineMarkerProvider`: платформенный открывал пикер всегда с альфой)
- [x] Каркас rd: модель, C#-хост, клиент; тип датафилда в ховере
- [x] Валидация id-значений по виду прототипа из бэкенда (`ProtoId<T>`, `EntProtoId`, сериализаторы)
- [x] Валидация и автокомплит значений enum из бэкенда (`values`/`keyValues`)
- [x] Отступ последовательностей: Enter и `-` в прототипах пишут по стилю SS14
- [x] Валидация чисел и булевых значений из бэкенда
- [x] Кэш ответов бэкенда с инвалидацией по `.cs`
- [x] Бэкенд: цепочка наследования, дженерик-подстановка, `[IncludeDataField]`, прототипы
- [x] Типы вложенных ключей: спуск по пути с раскрытием коллекций и словарей
- [x] XML-doc вложенных ключей: summary с бэкенда, `<inheritdoc/>` раскрывает сам ReSharper
- [x] Асинхронный вызов бэкенда вместо `sync`
- [x] Quick fix по `migration.yml`: мёртвая ссылка → новый id из словаря переименований
- [x] Инспекция обязательных датафилдов с учётом наследования прототипов
- [x] Валидация цветов, векторов и углов; поля с `customTypeSerializer` из проверки исключены
- [x] Локализация: индекс `.ftl`, проверка `LocId`, автокомплит ключей, переход по ключу
- [x] Автокомплит имён цветов и значений `ConstantSerializer`
- [x] Ховер по ключу локализации с текстом сообщения
- [x] Quick fix’ы: недостающие обязательные поля и ближайший ключ локализации
- [x] Полиморфные теги `!type:`: поля, валидация и ховер внутри тегированного значения
- [x] Автокомплит типов после `!type:` и проверка тега по наследникам объявленного типа
- [x] Find Usages для id прототипов и ключей локализации (свой индекс значений и обход)
- [x] Rename для id прототипов: значение объявления, все ссылки, глобальный undo
- [x] Rename для ключей локализации: объявления всех культур, литералы `.cs`, ссылки `.ftl`, YAML
- [x] Предупреждение о неиспользуемых сообщениях `.ftl`: семь источников использований, 1750 мёртвых
      из 56280 (3%), ложных ноль
- [x] Find Usages и Ctrl+клик внутри самого `.ftl` через `gotoDeclarationHandler` и `usageTargetProvider`
- [x] Алиасы YAML: id, объявленный алиасом, в индексе; rename через якорь; алиасы в использованиях
- [x] Ховер по id категории: локализованные `name`/`description`/`suffix` и не-умолчательные флаги
- [x] Ховер по id прототипа: имя, описание и суффикс сущности по правилу движка, категория, общий вид
- [x] Ctrl+клик прямо с литерала в `.cs`. Alt+F7 и Shift+F6 оттуда невозможны: оба действия
      подменены на `BackendDelegatingAction` и уходят в ReSharper выше любого EP платформы
- [x] Мёртвые ключи локализации по соседям: 24 находки в 7 файлах, ложных ноль
- [x] Гайдбук: свой корень (без него ни индекса, ни записи), ссылки на прототипы из embed'ов,
      проверка вида, 476 ключей перестали краситься мёртвыми
- [x] Типизированные ссылки на id: 812 имён ключей из regex-индекса вместо пяти зашитых,
      23879 значений получили Ctrl+клик, Find Usages и rename; вид берётся у индекса, а не
      у бэкенда, иначе rename переписывал бы разный набор файлов от прогретости кэша
- [x] Флаги `layer:`/`mask:`: `FlagSerializer<TTag>` через обратный поиск `[FlagsFor]` — 1336
      значений под пятью полями, 43 члена `CollisionGroup`; значения кастомного сериализатора
      сравниваются с учётом регистра
- [x] Id в значениях словаря: `protoValueField:` — ключ маппинга придумывает автор (`mask:` под
      `equipment:`), поэтому ссылка ищется по имени ключа **над** маппингом; 24 имени, 4072 значения
      получили Ctrl+клик, Find Usages и rename, чужих значений под ними ноль; проверка и автокомплит
      там же, но от бэкенда — вид значения словаря он присылал с самого начала, читать его забыли
- [x] Значения по умолчанию датафилда в ховере: инициализатор из синтаксиса, секция `Default`
      первой; `default!` (763) и голый `new()` (683) отброшены по типу узла, `new X(args)` (491)
      оставлен
- [x] Переходы из `.cs` в контент и обратно: Ctrl+клик с литерала ведёт в файл ресурса (1133 пути,
      972 резолвятся), в объявление прототипа (1127 id, 783 разных) и в кадр `.rsi` (62 состояния,
      мёртвых нет), а Alt+F7 и Shift+F6 по id
      с YAML-стороны теперь видят и правят литералы `.cs` — из C# эти два действия невозможны
      (см. запись про `BackendDelegatingAction`), поэтому обратная половина и делает мост
      двусторонним. Сканер литералов взят готовый (`RobustLocaleUsageIndex.stringRanges`);
      правило для id требует тип на той же строке, а для rename — ещё и совпадение вида
      из `ProtoId<X>`. Сторож — `MeasureCodeLinks`
- [x] `RobustYamlContext` больше не тянет вверх: `isLocalizationValue` переехала к своему
      единственному вызывающему (`RobustYamlReferenceContributor`), и два импорта наверх
      (`inspection.RobustValidation`, `lookup.RobustLocalization`) сняты. В корне остался чистый
      обход дерева — то, ради чего он и тестируется голым `ParsingTestCase`
- [x] Литерал C# как полноценная ссылка: `psi.referenceContributor language="C#"` на
      `CSharpStringLiteralExpression` (Ctrl+клик и подчёркивание), автокомплит через `getVariants`
      с подрезанным `DUMMY_IDENTIFIER`, ховер через `platform.backend.documentation.targetProvider`
      — Rider уступает его, когда бэкенд не отдал сессию. Alt+F7 и Shift+F6 из C# остаются
      невозможными (`BackendDelegatingAction`), подсветка мёртвых ссылок в C# тоже: она едет
      с бэкенда через `rider.grave.*`
- [x] Полировка редактора: спрайт в гуттере (кадр только названный — состояние, одиночный `.png`
      или `icon.png`), инлеи с именем сущности и текстом сообщения, сворачивание объявлений и
      компонентов, Structure View через точку YAML, живые шаблоны `ent`/`proto`/`comp` с макросом
      дефиса. По ходу выяснено, почему шаблоны не попадали в список (контекст спрашивался у копии
      файла автокомплита) и почему их отбирал `stopHere` (порядок с `liveTemplates` не определён)
- [x] Иконки сущностей в автокомплите id: `LookupElementRenderer` вместо `withIcon` — 14274
      элемента у вида `entity`, а рендерер зовут только для видимых строк
- [x] Проверка `state:` по унаследованному `sprite:`: 11520 значений проверяются против `.rsi`,
      5507 из них через спрайт предка. Уровень — ошибка (`Logger.ErrorS` плюс `ErrorNode` у
      валидатора, роняющий линтер в CI); молчим рядом с `layers:` (149), без спрайта в области
      (1449) и без `.rsi` в чекауте (197). `MeasureStates`: три находки, все настоящие, ложных ноль
- [x] Ctrl+H — иерархия прототипов (EP `typeHierarchyProvider`): узел это объявление id, рёбра из
      `parent:` в обе стороны, вниз — через `RobustYamlReferenceIndex`, отдельного индекса не нужно
- [x] Rename состояния спрайта: `.png`, `meta.json`, значения YAML и литералы `.cs`; значения без
      выводимого спрайта уходят в конфликты, а не переписываются вслепую
- [x] `enum.Type.Member`: автокомплит и проверка с quick fix по индексу enum'ов из `.cs`, разбор по
      `TryParseEnumReference`; 4360 ссылок контента, ложных срабатываний ноль
- [x] Варианты прототипов: 204 id из `values:` в индексе, переход и rename на элемент списка,
      тег не считается неизвестным типом, спрайт-вариант не подменяется спрайтом предка
- [x] Rider 2026.3: XML PSI из бандл-плагина, YAML-тесты через syntax API
- [x] Rider 2026.3.2: узел Solution Explorer через рефлексию по конструктору, PSI C# из `intellij.rider.languages.psi`
- [x] Ключи словарей как ссылки: типизированные по `dictKey:` из индекса, строковые — по согласию
      соседей (`weights:`); Ctrl+клик, Find Usages, rename своего вида, автокомплит, мёртвый ключ
- [x] Автокомплит ключей словаря: сначала то, что то же поле уже держит в других местах (`RobustKeyUsage`)
- [x] Неоднозначные имена ключей по владельцу (`ownerProtoField:`): 120 имён, 47 305 значений стали ссылками
- [x] Роль строкового поля по коду-потребителю (`fieldRoles`): ключ слоя спрайта → автокомплит
      имён из `map:`; расширяется на `Loc.GetString` и `Index<X>`
- [ ] Неизвестный ключ внутри вложенного и тегированного значения (`range:` под `!type:FixedAntagCount`)
      — по ответу бэкенда, с quick fix «сменить тег», когда поле есть у соседней реализации
- [ ] Замена эвристики имён на бэкенд — ждёт первого промаха, который покажет замер
