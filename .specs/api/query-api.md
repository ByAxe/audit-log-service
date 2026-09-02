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
- `snapshotId`: optional upper bound on the event identifier.

## Response

```json
{
  "content": [],
  "page": 0,
  "size": 50,
  "totalElements": 0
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

`snapshotId` is an optional input parameter. When it is present, the query is restricted to
`id <= snapshotId`, and `totalElements` is computed over that same restriction. Repeating one
`snapshotId` across every page of a traversal keeps the result set fixed while the journal
keeps growing.

When `snapshotId` is absent, filtering is unchanged: the query is unbounded and reflects the
journal as of each request.

The response does not report a snapshot boundary. A client that wants a bounded traversal
supplies `snapshotId` itself.

## Sort Order

Results are sorted by `recordedAt` descending, then by `id` descending. `id` is unique, so the
order is total: events sharing a `recordedAt` have a defined and repeatable relative order.

## Additive Filter Rule

Filters are additive and read-only; adding a filter must never change results when its parameter is absent.

When both `action` and `outcome` are present, they combine with `AND`.

Invalid enum values return `400 Bad Request` with a message naming the invalid parameter.
