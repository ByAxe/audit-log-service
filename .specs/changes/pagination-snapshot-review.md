# Проверка изменения: pagination snapshot (session 3)

Дата проверки: 2026-09-03. Ветка: `ermolov/session-3`. Режим: чтение, файлы кода не менялись.

## Факт запуска тестов

Первый запуск `./gradlew test` вернул `:test UP-TO-DATE` — результат из кэша, доказательством не является.
Перезапуск: `./gradlew test --rerun-tasks` → `BUILD SUCCESSFUL in 18s`, `4 actionable tasks: 4 executed`.

По `build/test-results/test/*.xml`: **28 тестов, 0 failures/errors, 0 skipped.**

| Класс | Тестов |
|---|---|
| `AppendAuditEventIT` | 4 |
| `QueryAuditEventFilterIT` | 6 |
| `QueryAuditEventIT` | 3 |
| `AppendAuditEventServiceTest` | 3 |
| `QueryPathReadOnlyRuleTest` | 2 |
| `PaginationWindowShiftIT` | 7 |
| `QueryCharacterizationIT` | 3 |

## Требования → доказательства

| # | Требование карточки | Где реализовано | Чем подтверждено | Вердикт | Объяснение |
|---|---|---|---|---|---|
| 1 | Плоское поле `snapshotId` в ответе рядом с `page/size/totalElements` | `AuditEventPageResponse.java:8,16`, `AuditEventPage.java:11` | `QueryAuditEventIT.pageZero…` (`$.snapshotId=12`) | PASS | Поле добавлено в record ответа и домена, читается из JSON. |
| 2 | Клиент не прислал → граница = `max(id)` **по текущему фильтру** | `JpaAuditEventReadRepositoryAdapter.greatestIdMatching` (`findBy` + `sortBy(id DESC)` + `limit(1)`) | `reportedSnapshotIdIsTheBoundaryOfTheFilteredSet` | PASS | Тест кладёт более новую запись вне фильтра и требует границу отфильтрованного набора. |
| 3 | Клиент прислал → значение возвращается как есть | `find`: `search.snapshotId().or(…)` | `reportedSnapshotIdKeepsAdjacentPagesDisjointAcrossAnAppend` (echo-assert) | PASS | Присланная граница имеет приоритет, повторный запрос эхо-ит её. |
| 4 | Пустой результат → `snapshotId: null` | `snapshotId.orElse(null)` | `anEmptyResultReportsNoBoundary` | PASS | `$.snapshotId` пустой при `totalElements=0`. |
| 5 | `snapshotId < 1` → 400 с именем параметра | `AuditEventSearch.java:23-25` + `ApiExceptionHandler` | `snapshotIdBelowOneReturnsBadRequestWithClearMessage` | PASS | Проверено только `0`; отрицательные значения обрабатываются тем же кодом, но тестом не покрыты. |
| 6 | Вход не меняется, `snapshotId` опционален | контроллер и `QueryAuditEventService` вне диффа | `git diff --name-only` | PASS | Контракт входа не тронут. |
| 7 | Обход с границей из ответа **не дублирует** события при append | тот же механизм | `reportedSnapshotId…AcrossAnAppend`: `doesNotContainAnyElementsOf(page0)`, `doesNotContain(appendedId)`, `totalElements` стабилен | PASS | Прямая проверка сценария инцидента. |
| 8 | …и **не теряет** события | — | нет ассерта полного покрытия | **UNKNOWN** | Тест смотрит только страницы 0 и 1; полный обход без потерь проверяет старый `snapshotIdPinsTheTraversalWhileTheJournalGrows`, но там граница выбрана тестом, а не взята из ответа. |
| 9 | Сохранены все фильтры, `page/size/totalElements` | `filtersFor` (снапшот вынесен из фильтров) | `QueryAuditEventFilterIT` 6/6, `QueryCharacterizationIT` 3/3 зелёные | PASS | Регрессий фильтрации нет. |
| 10 | Порядок `recordedAt DESC, id DESC` | `find` (Sort не менялся) | `equalRecordedAtIsOrderedByIdDescending` зелёный | PASS | Сортировка не затронута. |
| 11 | Append-only и read-only query-путь | новых запросов на запись нет, только `findBy` | `QueryPathReadOnlyRuleTest` 2/2 (ArchUnit) | PASS | Разрешающая граница читается тем же read-репозиторием. |
| 12 | `appendBetweenPageRequestsShiftsTheOffsetWindow` зелёный **без правок** | — | диффа в теле теста нет; тест в результатах, зелёный | PASS | Тело не менялось; изменился только общий хелпер `PageSnapshot` (+поле). |
| 13 | 28 тестов, 0 skipped, зелёный | — | реальный `--rerun-tasks` + JUnit XML | PASS | Совпадает с заявленным. |
| 14 | Вне изменения: нет курсоров, endpoint'ов, миграций, зависимостей, правок append-пути, CI | — | `git diff --name-only`, `build.gradle` не тронут | PASS | Скоуп соблюдён. |

## Изменённые файлы

| Файл | Зачем |
|---|---|
| `src/main/java/com/example/auditlog/domain/AuditEventPage.java` | Носитель границы в домене (`Long snapshotId`, `null` только на пустом множестве). |
| `src/main/java/com/example/auditlog/domain/AuditEventSearch.java` | Валидация входа: `snapshotId < 1` → `IllegalArgumentException` → 400. |
| `src/main/java/com/example/auditlog/persistence/query/JpaAuditEventReadRepositoryAdapter.java` | Суть изменения: `filtersFor` без снапшота, разрешение границы (`greatestIdMatching`), применение `boundedBy`, возврат границы. |
| `src/main/java/com/example/auditlog/api/query/AuditEventPageResponse.java` | Прокидывание границы в тело ответа. |
| `src/test/java/com/example/auditlog/query/PaginationWindowShiftIT.java` | 3 новых теста + `PageSnapshot.snapshotId` и толерантное чтение поля. |
| `src/test/java/com/example/auditlog/api/QueryAuditEventFilterIT.java` | Тест на 400 при `snapshotId=0`. |
| `src/test/java/com/example/auditlog/api/QueryAuditEventIT.java` | Ассерт границы на seeded-данных. |
| `.specs/api/query-api.md` | Контракт: снапшот как вход и выход, привязка к фильтрам, `null`, 400. |
| `.specs/investigations/pagination-window-shift.md` | Закрытие хендоффа сессии 2 («Session 3 outcome»). |
| `.specs/product/requirements.md` | `snapshotId` в списке фильтров `GET` + фраза о фиксированном наборе. |
| `README.md` | `snapshotId` в списке фильтров, описание обхода, правка порядка сортировки. |

## Слабые доказательства

- **`$.snapshotId == 12` в `QueryAuditEventIT`** — на seeded-фикстуре `max(id)`, `totalElements` и `content[0].id` все равны 12, поэтому тест не различает «граница» от «счётчик» или «первый id страницы». Семантику спасает только `reportedSnapshotIdIsTheBoundaryOfTheFilteredSet`.
- **`boundary >= max(page0.ids)`** — неравенство, а не равенство; само по себе почти ничего не фиксирует (равенство пинится в filtered-тесте).
- **Валидация `< 1`** проверена одним значением `0`.

## Непроверенное

- Отсутствие **потерь** при обходе по границе из ответа (см. п. 8).
- Эхо границы, когда клиент присылает `snapshotId` больше фактического `max(id)`.
- Дополнительный `SELECT … limit 1` на каждый непинованный запрос — цена не измерена, в карточке не заявлена.

## Лишнее относительно карточки

- `README.md`: правка порядка сортировки (`then by id descending`) — корректная, но к `snapshotId` не относится; это долг сессии 2.
- Остальное (переименование `idAtMostSnapshotId` → `idAtMost`, вынос `filtersFor`) — необходимая часть изменения, не разрастание.
