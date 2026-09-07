Поведение, которое меняем: Нужно исправить пагинацию, сейчас происходит смещение страниц. Для того чтобы это исправить - нужно добавить snapshotId. Сервер сам определяет границу, когда клиент её не прислал, и всегда возвращает действующую границу в ответе.
Поведение, которое сохраняем: append-only, read-only query-путь, все существующие фильтры, page/size/totalElements, порядок recordedAt DESC, id DESC, входной snapshotId из сессии 2, зелёные характеризационные тесты.
Вход и выход нового контракта: вход не меняется (snapshotId опционален, < 1 → 400). В ответе новое плоское поле snapshotId рядом с page/size/totalElements: значение клиента, иначе max(id) по текущему фильтру, иначе null на пустом множестве.
Что не входит в изменение: курсорная пагинация, hasNext/totalPages, новые endpoint'ы, миграции, зависимости, изменения append-пути, CI.
Исполнимые проверки готовности: ./gradlew test зелёный, 28 тестов, 0 skipped. Новые тесты: обход с границей из ответа не дублирует и не теряет события при append; snapshotId равен max(id) отфильтрованного множества, а не журнала; пустой результат → snapshotId null; snapshotId=0 → 400 с именем параметра. appendBetweenPageRequestsShiftsTheOffsetWindow остаётся зелёным без правок.
Когда агент обязан остановиться: понадобился UPDATE/DELETE, правка append-пути, миграция, новая зависимость или ослабление триггера; max(id) не прочитать, не нарушив read-only query-путь; краснеет существующий тест (не ослаблять); для отчёта границы нужен новый endpoint или курсорный контракт; Testcontainers недоступен.

## Результат

`./gradlew test` — 28 тестов, 0 skipped, 0 failures. Сначала четыре новых теста были красными, реализация писалась под них, тесты не правились.

Тесты:

- `src/test/java/com/example/auditlog/query/PaginationWindowShiftIT.java` — `reportedSnapshotIdKeepsAdjacentPagesDisjointAcrossAnAppend` (основной сценарий: page 0 → POST → page 1 с границей из ответа), `reportedSnapshotIdIsTheBoundaryOfTheFilteredSet`, `anEmptyResultReportsNoBoundary`; `PageSnapshot` расширен полем `snapshotId`.
- `src/test/java/com/example/auditlog/api/QueryAuditEventFilterIT.java` — `snapshotIdBelowOneReturnsBadRequestWithClearMessage`.
- `src/test/java/com/example/auditlog/api/QueryAuditEventIT.java` — assert `$.snapshotId == 12` на seeded-данных.

Код:

- `src/main/java/com/example/auditlog/domain/AuditEventPage.java` — компонент `Long snapshotId` (действующая граница, `null` только при пустом результате).
- `src/main/java/com/example/auditlog/domain/AuditEventSearch.java` — `snapshotId < 1` → `IllegalArgumentException` → `400`.
- `src/main/java/com/example/auditlog/persistence/query/JpaAuditEventReadRepositoryAdapter.java` — `filtersFor` без снапшота; граница = присланная, иначе `greatestIdMatching(filters)` (`findBy` + `sortBy(id DESC)` + `limit(1)`); `boundedBy` применяет `id <= граница`; граница возвращается в `AuditEventPage`.
- `src/main/java/com/example/auditlog/api/query/AuditEventPageResponse.java` — поле `snapshotId` в теле ответа.

Контроллер и `QueryAuditEventService` не менялись.

Документы:

- `.specs/api/query-api.md` — снапшот как вход и как выход, граница относительно фильтров, `null` на пустом множестве, `400` при `< 1`.
- `.specs/investigations/pagination-window-shift.md` — раздел «Session 3 outcome», хендофф закрыт.
- `README.md` — `snapshotId` в списке фильтров, исправлен порядок сортировки.
- `.specs/product/requirements.md` — `snapshotId` в списке фильтров `GET`.
