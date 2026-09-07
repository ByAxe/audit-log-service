# План: сервер сообщает границу снимка

Контракт: [`pagination-snapshot.md`](pagination-snapshot.md).
Суть: `snapshotId` уже есть на входе — теперь сервер сам определяет действующую границу и
возвращает её в ответе, чтобы клиент не добывал её сам.

## Шаг 1. Тесты (сначала красные)

`src/test/java/com/example/auditlog/query/PaginationWindowShiftIT.java` — переиспользовать
`readPage(...)`, `appendEvent(...)`, расширить `PageSnapshot` полем `Long snapshotId` из
`$.snapshotId`:

- `reportedSnapshotIdPinsTheTraversalWithoutTheClientChoosingABoundary` — границу берём **из
  ответа** на page 0 (а не через `Collections.max(ids)`, как тест сессии 2), затем append,
  затем обход остальных страниц с этой границей: `totalElements` не двигается, дублей нет,
  добавленное событие не попало, все id `<= границы`, пройдено ровно `totalElements`, а
  неограниченное чтение новое событие видит.
- `snapshotIdIsReportedForTheFilteredSet` — с `actor=...` граница равна max(id) событий этого
  актора, а не максимуму журнала.
- `emptyResultReportsNoSnapshotId` — фильтр без совпадений: `snapshotId` `null`, `content` пуст.

`src/test/java/com/example/auditlog/api/QueryAuditEventFilterIT.java`:

- `snapshotIdBelowOneReturnsBadRequestWithClearMessage` — `snapshotId=0` → `400`, сообщение
  называет параметр.

`src/test/java/com/example/auditlog/api/QueryAuditEventIT.java`:

- один assert `$.snapshotId == 12` в существующий `noFilterReturnsSeededRows...`.

Прогнать: четыре новых теста красные, остальные 24 зелёные.

## Шаг 2. Изменения

| Файл | Что делаем |
| --- | --- |
| `domain/AuditEventPage.java` | Компонент `Long snapshotId` — действующая граница, nullable. |
| `domain/AuditEventSearch.java` | Рядом с проверками `page`/`size`: `snapshotId < 1` → `IllegalArgumentException` (существующий `ApiExceptionHandler` даст `400`). |
| `persistence/query/JpaAuditEventReadRepositoryAdapter.java` | Разделить спецификацию: `filtersFor(search)` без снапшота. Граница = присланная, иначе `repository.findBy(filters, q -> q.sortBy(Sort.by(DESC, "id")).limit(1).firstValue())`. Порядок: разрешить границу → применить `id <= граница` → count + страница → вернуть границу в `AuditEventPage`. |
| `api/query/AuditEventPageResponse.java` | Поле `Long snapshotId` из `page.snapshotId()`. Без `@JsonInclude(NON_NULL)` — поле присутствует всегда. |

Контроллер и `QueryAuditEventService` не меняются: нормализация paging остаётся, границу
разрешает персистентность внутри уже существующего `@Transactional(readOnly = true)`.

Документы: `.specs/api/query-api.md` (поле в Response; переписать Snapshot Boundary, снять
«response does not report a snapshot boundary» и «absent `snapshotId`, filtering is unchanged»),
`README.md` и `.specs/product/requirements.md` (`snapshotId` в списке фильтров),
`.specs/investigations/pagination-window-shift.md` (закрыть хендофф сессии 3).

## Шаг 3. Проверка

1. `./gradlew test` → 28 тестов, 0 skipped. Отдельно убедиться, что зелёные без правок:
   `appendBetweenPageRequestsShiftsTheOffsetWindow` (неограниченный обход по-прежнему съезжает),
   `equalRecordedAtIsOrderedByIdDescending`, `QueryCharacterizationIT`,
   `QueryPathReadOnlyRuleTest`.
2. Живой прогон: `docker compose up -d && ./gradlew bootRun`, затем

   ```bash
   curl -s 'localhost:8080/api/v1/audit-events?page=0&size=3'   # взять snapshotId
   curl -s -XPOST localhost:8080/api/v1/audit-events -H 'content-type: application/json' \
     -d '{"actor":"a@b.test","action":"LOGIN","outcome":"ALLOWED"}'
   curl -s 'localhost:8080/api/v1/audit-events?page=1&size=3&snapshotId=<взятый>'  # пересечений нет
   curl -s 'localhost:8080/api/v1/audit-events?page=1&size=3'                      # одна строка повторяется
   curl -s -o /dev/null -w '%{http_code}\n' 'localhost:8080/api/v1/audit-events?snapshotId=0'  # 400
   ```

Остановиться, если понадобился `UPDATE`/`DELETE`, правка append-пути, миграция, новая
зависимость, обход `QueryPathReadOnlyRuleTest` или ослабление существующего теста.
