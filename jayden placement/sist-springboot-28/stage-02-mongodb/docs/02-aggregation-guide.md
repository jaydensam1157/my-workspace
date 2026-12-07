# 02 · Aggregation Guide

Part 1 is the **syntax** at a glance. Part 2 is the **live demo**: complete pipelines on the sample data, each with what it is for and the result you should see.

An aggregation is a **pipeline**: documents flow through stages, and each stage hands its output to the next.

```
requests ──► $match ──► $group ──► $project ──► $sort ──► result
            (filter)   (combine)   (reshape)    (order)
```

---

# Part 1 · Syntax

## Stages used in this project
| Stage | SQL idea | Used in |
|---|---|---|
| `$match` | `WHERE` | first stage of almost everything (put it first so indexes are used) |
| `$group` | `GROUP BY` with `$sum`, `$avg`, `$max`, `$min`, `$addToSet`, `$first` | A1, A2, A9, A10 |
| `$project` / `$addFields` | `SELECT` expressions | A2, A4 |
| `$sort`, `$skip`, `$limit` | `ORDER BY`, `OFFSET`, `LIMIT` | A3 |
| `$count` | `COUNT(*)` | A5 |
| `$facet` | several queries at once | A6 (dashboard), A7 (page + total) |
| `$lookup` | `LEFT JOIN` | A8 (creator details), A9 (reviewer workload) |
| `$unwind` | one row per array element | A11 (history analysis) |
| `$merge` / `$out` | `INSERT INTO ... SELECT` | A14 (saved reports) |
| `$indexStats` | — | index usage (doc 03) |

## Expressions you will use often
| Expression | Does |
|---|---|
| `{ $cond: [cond, a, b] }` | if/else: `$sum: { $cond: ["$sla.breached", 1, 0] }` counts breached |
| `{ $subtract: [date1, date2] }` | milliseconds between two dates |
| `{ $divide: [x, 3600000] }` | ms → hours |
| `{ $dateTrunc: { date, unit: "month" } }` | start of the month (5.0+) |
| `{ $dateToString: { date, format: "%Y-%m" } }` | format a date |
| `{ $indexOfArray: [["CRITICAL","HIGH","MEDIUM","LOW"], "$priority"] }` | custom sort rank |
| `{ $ifNull: [x, 0] }` | default when missing |
| `{ $arrayToObject: ... }` | `[{k, v}]` → `{ k: v }` (dashboard maps) |
| `"$$NOW"` | the server's current time |

## Rules of thumb
1. **`$match` first.** Only the stages before the first `$group`/`$project` can use indexes.
2. **Start from the side that must appear in every row.** Reviewer workload starts from `users`, so reviewers with zero open requests still show up (A9). Starting from `requests` would hide them.
3. **`$lookup` is a join, so it costs.** The extended reference `createdBy: {userId, name}` exists so that lists never need it.
4. **`$facet` gives one round trip for many numbers.** Each facet runs on the same input, but facets cannot use indexes inside them, so `$match` first.
5. **Scope by role in the first `$match`.** The same pipeline serves USER, REVIEWER and ADMIN; only the scope changes (A6). That is how `GET /api/dashboard/stats` works.
6. **Pipelines have a 100 MB memory limit per blocking stage.** For big reports pass `{ allowDiskUse: true }`, or better, `$match` more narrowly.

---

# Part 2 · Live demo pipelines

**Reset first** (`mongosh scripts/00-reset-data.js`), then `use approval_workflow`. Nothing here changes the sample data except A14, which writes to its own `report_category_monthly` collection.

**In Compass:** open `approval_workflow` → `requests` → **Aggregations** tab → click **`</>` (Text)** and paste only the array `[ ... ]` (the part inside `aggregate( )`). The preview on the right shows the result. Or paste the whole command into the **`>_ MONGOSH`** shell at the bottom.

**A1 · `$match` + `$group` + `$sum`.** *For:* the admin's "requests per status" chart. SQL: `SELECT status, COUNT(*) FROM requests WHERE deleted = false GROUP BY status`.
```js
db.requests.aggregate([
  { $match: { deleted: false } },
  { $group: { _id: "$status", count: { $sum: 1 } } },
  { $sort: { count: -1, _id: 1 } }
])
```
**Expect:** CLOSED 4, DRAFT 2, PENDING 2, REJECTED 2, APPROVED 1, ESCALATED 1 (12 in total; the deleted draft is not counted).

**A2 · Group by two fields + `$project`.** *For:* a category × priority table. `$project` renames `_id.category` to a clean `category` column.
```js
db.requests.aggregate([
  { $match: { deleted: false } },
  { $group: { _id: { category: "$category", priority: "$priority" }, count: { $sum: 1 } } },
  { $project: { _id: 0, category: "$_id.category", priority: "$_id.priority", count: 1 } },
  { $sort: { category: 1, priority: 1 } }
])
```
**Expect:** 11 rows, starting `{ count: 1, category: 'FINANCE', priority: 'HIGH' }`. Only IT + MEDIUM has 2.

**A3 · `$sort` + `$limit` (top N).** *For:* "the 3 most recently submitted requests" widget.
```js
db.requests.aggregate([
  { $match: { submittedAt: { $ne: null } } },
  { $sort: { submittedAt: -1 } },
  { $limit: 3 },
  { $project: { _id: 0, requestNo: 1, submittedAt: 1 } }
])
```
**Expect:** 000009 (Nov 29), 000003 (Nov 28), 000005 (Nov 26).

**A4 · Custom sort order with `$indexOfArray`.** *For:* sorting by priority as CRITICAL > HIGH > MEDIUM > LOW. Sorting the text would give CRITICAL, HIGH, LOW, MEDIUM (alphabetical).
```js
db.requests.aggregate([
  { $match: { status: { $in: ["PENDING", "ESCALATED"] } } },
  { $addFields: { rank: { $indexOfArray: [["CRITICAL", "HIGH", "MEDIUM", "LOW"], "$priority"] } } },
  { $sort: { rank: 1, createdAt: 1 } },
  { $project: { _id: 0, requestNo: 1, priority: 1, rank: 1 } }
])
```
**Expect:** 000005 CRITICAL (rank 0), 000009 HIGH (1), 000003 MEDIUM (2).

**A5 · `$count`.** *For:* a single number: "how many requests breached their SLA?"
```js
db.requests.aggregate([
  { $match: { "sla.breached": true } },
  { $count: "breached" }
])
```
**Expect:** `{ breached: 2 }` (000005 and 000008).

**A6 · Role-scoped dashboard with `$facet`.** *For:* `GET /api/dashboard/stats`: several numbers for the dashboard in **one** round trip. Only the first `$match` changes per role.
```js
// Try each scope: ADMIN = all, REVIEWER = assigned to Ravi, USER = created by Asha
const scope = { "assignedReviewer.userId": ObjectId("6744b0a1f1a2b3c4d5e6f002") };   // Ravi
// const scope = { "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004") };      // Asha
// const scope = {};                                                                // admin
db.requests.aggregate([
  { $match: { deleted: false, ...scope } },
  { $facet: {
      byStatus:   [{ $group: { _id: "$status", n: { $sum: 1 } } }],
      byPriority: [{ $group: { _id: "$priority", n: { $sum: 1 } } }],
      breached:   [{ $match: { "sla.breached": true } }, { $count: "n" }],
      total:      [{ $count: "n" }]
  } },
  { $project: {
      byStatus:   { $arrayToObject: { $map: { input: "$byStatus",   in: { k: "$$this._id", v: "$$this.n" } } } },
      byPriority: { $arrayToObject: { $map: { input: "$byPriority", in: { k: "$$this._id", v: "$$this.n" } } } },
      breached:   { $ifNull: [{ $first: "$breached.n" }, 0] },
      total:      { $ifNull: [{ $first: "$total.n" }, 0] }
  } }
])
```
**Expect for Ravi:** `total: 5`, `breached: 1`, `byStatus: { CLOSED: 3, REJECTED: 1, PENDING: 1 }`, `byPriority: { MEDIUM: 2, HIGH: 1, LOW: 2 }` (key order can differ). Swap the comment to try Asha (`total: 5`) and the admin (`total: 12`).

**A7 · Page + total in one call (`$facet`).** *For:* what Spring's `Page` gives you: the rows of page 1 **and** the total count, without a second query.
```js
db.requests.aggregate([
  { $match: { deleted: false } },
  { $sort: { createdAt: -1, _id: -1 } },
  { $facet: {
      content: [{ $skip: 0 }, { $limit: 4 }, { $project: { _id: 0, requestNo: 1 } }],
      total:   [{ $count: "n" }]
  } },
  { $project: { content: 1, totalElements: { $first: "$total.n" } } }
])
```
**Expect:** `content` = 000010, 000009, 000004, 000003 and `totalElements: 12`.

**A8 · `$lookup` (LEFT JOIN).** *For:* the admin wants each active request with its creator's **current** email and active flag (not stored in the request).
```js
db.requests.aggregate([
  { $match: { status: { $in: ["PENDING", "ESCALATED"] } } },
  { $lookup: { from: "users", localField: "createdBy.userId", foreignField: "_id", as: "creator" } },
  { $unwind: "$creator" },
  { $project: { _id: 0, requestNo: 1, status: 1, "creator.email": 1, "creator.active": 1 } }
])
```
**Expect:** 3 rows: 000003 asha@…, 000005 karthik@…, 000009 divya@…, all `active: true`.

**A9 · Start from the right collection.** *For:* reviewer workload, **including** reviewers with zero open requests. Starting from `users` keeps every reviewer; starting from `requests` would hide anyone with no work.
```js
db.users.aggregate([
  { $match: { role: "REVIEWER", active: true } },
  { $lookup: {
      from: "requests",
      let: { rid: "$_id" },
      pipeline: [{ $match: { $expr: { $and: [
        { $eq: ["$assignedReviewer.userId", "$$rid"] },
        { $in: ["$status", ["PENDING", "ESCALATED"]] } ] } } }],
      as: "open" } },
  { $project: { _id: 0, name: 1, openRequests: { $size: "$open" } } },
  { $sort: { openRequests: -1, name: 1 } }
])
```
**Expect:** Meena Iyer 2, Ravi Kumar 1.

**A10 · `$avg`, `$max` and date math.** *For:* "how fast do we decide?" Hours between submission and decision, per priority.
```js
db.requests.aggregate([
  { $match: { "decision.at": { $ne: null } } },
  { $project: { priority: 1, hours: { $divide: [{ $subtract: ["$decision.at", "$submittedAt"] }, 3600000] } } },
  { $group: { _id: "$priority", decided: { $sum: 1 }, avgHours: { $avg: "$hours" }, maxHours: { $max: "$hours" } } },
  { $project: { _id: 0, priority: "$_id", decided: 1, avgHours: { $round: ["$avgHours", 1] }, maxHours: { $round: ["$maxHours", 1] } } },
  { $sort: { priority: 1 } }
])
```
**Expect:** HIGH 2 decided, avg 15.7 h, max 25.5 h · LOW 3, avg 31.2 h, max 44.8 h · MEDIUM 2, avg 26 h, max 26.2 h.

**A11 · `$unwind` the embedded array.** *For:* "who does what?" One row per history entry, then count actions per role.
```js
db.requests.aggregate([
  { $unwind: "$history" },
  { $group: { _id: { role: "$history.performedBy.role", action: "$history.action" }, n: { $sum: 1 } } },
  { $sort: { "_id.role": 1, n: -1 } }
])
```
**Expect:** 9 rows, e.g. `{ role: 'USER', action: 'CREATED' } → 13`, `{ role: 'USER', action: 'SUBMITTED' } → 10`, `{ role: 'REVIEWER', action: 'APPROVED' } → 3`, `{ role: 'SYSTEM', action: 'ESCALATED' } → 2`.

**A12 · Trend per month (`$dateTrunc` / `$dateToString`).** *For:* a "requests created per month" line chart.
```js
db.requests.aggregate([
  { $group: { _id: { $dateTrunc: { date: "$createdAt", unit: "month" } }, created: { $sum: 1 } } },
  { $sort: { _id: 1 } },
  { $project: { _id: 0, month: { $dateToString: { date: "$_id", format: "%Y-%m" } }, created: 1 } }
])
```
**Expect:** `2026-10` → 4, `2026-11` → 9.

**A13 · `$cond` inside `$sum` + percentage.** *For:* SLA compliance per reviewer: how many of their requests breached the SLA, as a percentage.
```js
db.requests.aggregate([
  { $match: { "assignedReviewer.userId": { $ne: null } } },
  { $group: { _id: "$assignedReviewer.name",
              assigned: { $sum: 1 },
              breached: { $sum: { $cond: ["$sla.breached", 1, 0] } } } },
  { $project: { _id: 0, reviewer: "$_id", assigned: 1, breached: 1,
                breachPct: { $round: [{ $multiply: [{ $divide: ["$breached", "$assigned"] }, 100] }, 1] } } },
  { $sort: { reviewer: 1 } }
])
```
**Expect:** Meena Iyer 5 assigned, 1 breached, 20 % · Ravi Kumar 5 assigned, 1 breached, 20 %.

**A14 · Save a report with `$merge`.** *For:* a nightly job that stores a monthly report. Running it again **updates** the same rows instead of adding duplicates.
```js
db.requests.aggregate([
  { $group: { _id: { month: { $dateToString: { date: "$createdAt", format: "%Y-%m" } }, category: "$category" },
              count: { $sum: 1 } } },
  { $merge: { into: "report_category_monthly", whenMatched: "replace", whenNotMatched: "insert" } }
])
db.report_category_monthly.find().sort({ "_id.month": 1, "_id.category": 1 })
db.report_category_monthly.countDocuments()
```
**Expect:** the `aggregate` prints nothing (the result went into the collection), then 8 report rows such as `{ _id: { month: '2026-10', category: 'IT' }, count: 2 }`. Run it again: still `8`.

---

## From mongosh to Spring (preview of Stage 4)
```js
// mongosh
db.requests.aggregate([
  { $match: { deleted: false } },
  { $group: { _id: "$status", count: { $sum: 1 } } }
])
```
```java
// Spring Data MongoDB (Stage 4)
Aggregation agg = Aggregation.newAggregation(
    Aggregation.match(Criteria.where("deleted").is(false)),
    Aggregation.group("status").count().as("count"));
mongoTemplate.aggregate(agg, "requests", StatusCount.class);
```
The pipeline is the same. Only the syntax changes.
