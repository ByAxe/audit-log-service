# Query API Contract

## Endpoint

`GET /api/v1/audit-events`

## Filters

- `actor`: exact actor match.
- `from`: include events where `recordedAt >= from`.
- `to`: include events where `recordedAt < to`.
- `action`: exact action enum match.
- `outcome`: exact outcome enum match.
- `page`: zero-based page index, default `0`.
- `size`: page size, default `50`, maximum `200`.
- `snapshotId`: optional upper bound on the event identifier, at least `1`.

## Response

```json
{
  "content": [],
  "page": 0,
  "size": 50,
  "totalElements": 0,
  "snapshotId": null
}
```

`content` items include:

- `id`
- `recordedAt`
- `actor`
- `action`
- `resourceType`
- `resourceId`
- `outcome`
- `reason`
- `metadata`

## Snapshot Boundary

Every response reports the boundary it was read at as `snapshotId`.

`snapshotId` is also an optional input. When the client sends it, the query is restricted to
`id <= snapshotId`, `totalElements` is computed over that same restriction, and the response
echoes the value back.

When the client does not send it, the server resolves the boundary itself: the greatest `id`
matching the same filters. Repeating the `snapshotId` received on page 0 on every following page
keeps the result set fixed while the journal keeps growing — which is how a client pins a
traversal without having to source a boundary of its own.

The boundary belongs to the filters of the request that produced it. A `snapshotId` obtained
under one set of filters is still a valid upper bound under another, but it no longer describes
that set.

When the search matches nothing, there is no boundary to report and `snapshotId` is `null`.

A `snapshotId` below `1` returns `400 Bad Request` with a message naming the parameter.

## Sort Order

Results are sorted by `recordedAt` descending, then by `id` descending. `id` is unique, so the
order is total: events sharing a `recordedAt` have a defined and repeatable relative order.

## Additive Filter Rule

Filters are additive and read-only; adding a filter must never change results when its parameter is absent.

When both `action` and `outcome` are present, they combine with `AND`.

Invalid enum values return `400 Bad Request` with a message naming the invalid parameter.
