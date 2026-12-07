# 01 · CRUD Cheat Sheet (mongosh ↔ SQL)

Part 1 is the **syntax** at a glance. Part 2 is the **live demo**: every operator as a complete query on the sample data, with what it is for and the result you should see.

---

## How to run the live queries

| Tool | How |
|---|---|
| **mongosh** (terminal) | `mongosh`, then `use approval_workflow`, then paste a query |
| **Compass, shell** | click **`>_ MONGOSH`** at the bottom of the Compass window, type `use approval_workflow`, then paste a query |
| **Compass, Documents tab** | for `find` queries: open `approval_workflow` → `requests` and paste the **Filter / Project / Sort** values shown under the query, then click **Find** (use **Options** to show Project, Sort, Skip, Limit) |

**Reset first:** `mongosh scripts/00-reset-data.js`. The Read section changes nothing. The Create, Update and Delete sections change data, so reset again before each of them if you want the exact results shown here.

**Sample ids used below** (from `data/users.json`):

| Name | Role | `_id` |
|---|---|---|
| Priya Sharma | ADMIN | `ObjectId("6744b0a1f1a2b3c4d5e6f001")` |
| Ravi Kumar | REVIEWER | `ObjectId("6744b0a1f1a2b3c4d5e6f002")` |
| Meena Iyer | REVIEWER | `ObjectId("6744b0a1f1a2b3c4d5e6f003")` |
| Asha Nair | USER | `ObjectId("6744b0a1f1a2b3c4d5e6f004")` |
| Karthik Raj | USER | `ObjectId("6744b0a1f1a2b3c4d5e6f005")` |
| Divya Menon | USER | `ObjectId("6744b0a1f1a2b3c4d5e6f006")` |
| Suresh Babu | USER (inactive) | `ObjectId("6744b0a1f1a2b3c4d5e6f007")` |

---

# Part 1 · Syntax

## Create
| mongosh | SQL | Notes |
|---|---|---|
| `db.requests.insertOne({...})` | `INSERT INTO requests VALUES (...)` | returns `insertedId` |
| `db.users.insertMany([{...}, {...}])` | multi-row `INSERT` | `ordered: true` (default) stops at the first error |
| `insertMany(docs, { ordered: false })` | — | keeps going, reports failures at the end |

## Read
| mongosh | SQL |
|---|---|
| `find({ status: "PENDING" })` | `WHERE status = 'PENDING'` |
| `find({ status: { $in: ["PENDING", "ESCALATED"] } })` | `WHERE status IN (...)` |
| `find({ status: { $ne: "CLOSED" } })` / `$nin` | `<>` / `NOT IN` |
| `find({ createdAt: { $gte: a, $lt: b } })` | `WHERE createdAt >= a AND createdAt < b` |
| `find({ $or: [{...}, {...}] })` | `WHERE ... OR ...` |
| `find({ "createdBy.userId": id })` | JOIN / FK column |
| `find({ "history.action": "ESCALATED" })` | `EXISTS (SELECT 1 FROM history WHERE ...)` |
| `find({ history: { $elemMatch: { a: 1, b: 2 } } })` | both conditions on the **same** child row |
| `find({ decision: null })` | `IS NULL` (also matches a missing field) |
| `find({ field: { $exists: false } })` | — (no SQL equivalent: column always exists) |
| `find({ $expr: { $gt: ["$a", "$b"] } })` | `WHERE a > b` (compare two columns) |
| `find({...}, { _id: 0, title: 1 })` | `SELECT title` |
| `.sort({ createdAt: -1 })` | `ORDER BY createdAt DESC` |
| `.skip(20).limit(10)` | `OFFSET 20 LIMIT 10` |
| `countDocuments({...})` | `SELECT COUNT(*)` |
| `distinct("category")` | `SELECT DISTINCT category` |

## Update operators
| Operator | Does | Example |
|---|---|---|
| `$set` | set fields | `{ $set: { status: "APPROVED" } }` |
| `$unset` | remove a field | `{ $unset: { tempNote: "" } }` |
| `$inc` | add (atomic) | `{ $inc: { version: 1 } }` |
| `$currentDate` | server date | `{ $currentDate: { updatedAt: true } }` |
| `$push` | append to array | `{ $push: { history: {...} } }` |
| `$push` + `$each` | append several | `{ $push: { history: { $each: [a, b] } } }` |
| `$addToSet` | append if absent | `{ $addToSet: { tags: "x" } }` |
| `$pull` | remove matching elements | `{ $pull: { items: { sku: "PEN" } } }` |
| `$` | first array element matched by the filter | `{ $inc: { "items.$.qty": 1 } }` |
| `$[name]` + `arrayFilters` | every matching element | `{ $set: { "items.$[x].bulk": true } }` |
| `$setOnInsert` | only when an upsert inserts | `{ $setOnInsert: defaults }` + `{ upsert: true }` |
| pipeline update `[...]` | compute from other fields | `[{ $set: { email: { $toLower: "$email" } } }]` |

## Update methods
| Method | Returns | Use when |
|---|---|---|
| `updateOne(filter, update)` | `matchedCount`, `modifiedCount` | one document |
| `updateMany(filter, update)` | counts | many documents (escalation job) |
| `findOneAndUpdate(filter, update, { returnDocument })` | the document | you need the value (counter, before/after for audit) |
| `replaceOne(filter, doc)` | counts | **replaces the whole document**: rarely what you want |

## Delete
| Method | Notes |
|---|---|
| `deleteOne(filter)` | first match only |
| `deleteMany(filter)` | all matches; `deleteMany({})` keeps the indexes |
| `findOneAndDelete(filter)` | returns what was removed |
| `drop()` | removes the collection **and** its indexes |

This project uses **soft delete** (`deleted: true`) for drafts, **archive** for closed requests, and **deactivation** for users. Only `revoked_tokens` is hard-deleted, by a TTL index.

---

# Part 2 · Live demo queries

```js
use approval_workflow
```

## Read (changes nothing, run in any order)

**R1 · Equality.** *For:* the admin's "Pending" tab: every request waiting for a decision.
```js
db.requests.find({ status: "PENDING" }, { _id: 0, requestNo: 1, title: 1, status: 1 })
```
Compass → Filter `{ status: "PENDING" }` · Project `{ _id: 0, requestNo: 1, title: 1, status: 1 }`
**Expect:** 2 documents, REQ-2026-000003 and REQ-2026-000009.

**R2 · `$in`.** *For:* a reviewer's work queue: requests that still need action (PENDING or ESCALATED).
```js
db.requests.find(
  { status: { $in: ["PENDING", "ESCALATED"] } },
  { _id: 0, requestNo: 1, status: 1, "assignedReviewer.name": 1 }
)
```
Compass → Filter `{ status: { $in: ["PENDING", "ESCALATED"] } }`
**Expect:** 3 documents: 000003 (Ravi), 000005 ESCALATED (Meena), 000009 (Meena).

**R3 · `$ne` and `$nin`.** *For:* "everything that is not finished yet".
```js
db.requests.countDocuments({ status: { $ne: "CLOSED" } })
db.requests.countDocuments({ status: { $nin: ["CLOSED", "REJECTED"] } })
```
**Expect:** `9` (13 minus 4 CLOSED), then `7` (also minus 2 REJECTED).

**R4 · Date range.** *For:* "requests created in November 2026" (monthly report filter). Upper bound is `$lt` the next month, so no request is counted twice.
```js
db.requests.find(
  { createdAt: { $gte: ISODate("2026-11-01T00:00:00Z"), $lt: ISODate("2026-12-01T00:00:00Z") } },
  { _id: 0, requestNo: 1, createdAt: 1 }
).sort({ createdAt: 1 })
```
Compass → Filter `{ createdAt: { $gte: ISODate("2026-11-01"), $lt: ISODate("2026-12-01") } }` · Sort `{ createdAt: 1 }`
**Expect:** 9 documents, from REQ-2026-000008 (Nov 2) to REQ-2026-000010 (Nov 29). The deleted draft 000007 is included: add `deleted: false` to hide it.

**R5 · `$or`.** *For:* the "needs attention" list: CRITICAL priority **or** SLA already breached.
```js
db.requests.find(
  { $or: [{ priority: "CRITICAL" }, { "sla.breached": true }] },
  { _id: 0, requestNo: 1, priority: 1, "sla.breached": 1 }
)
```
**Expect:** 2 documents: 000005 (CRITICAL, breached) and 000008 (HIGH, breached).

**R6 · Nested field (dot notation).** *For:* "My requests" for Asha. `createdBy` is an embedded object, so we reach inside it with a quoted dotted path.
```js
db.requests.find(
  { "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004") },
  { _id: 0, requestNo: 1, status: 1 }
).sort({ createdAt: -1 })
```
Compass → Filter `{ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004") }` · Sort `{ createdAt: -1 }`
**Expect:** 5 requests, newest first: 000004, 000003, 000012, 000002, 000001.

**R7 · Field inside an array.** *For:* "which requests were ever escalated?" `history` is an array; the filter matches if **any** element has that action.
```js
db.requests.find({ "history.action": "ESCALATED" }, { _id: 0, requestNo: 1, status: 1 })
```
**Expect:** 2 documents: 000005 (still ESCALATED) and 000008 (now CLOSED).

**R8 · `$elemMatch` vs plain dot notation.** *For:* "requests that Meena rejected". Both conditions must be true **on the same history entry**.
```js
// Right: action and person on the SAME entry
db.requests.find(
  { history: { $elemMatch: { action: "REJECTED", "performedBy.name": "Meena Iyer" } } },
  { _id: 0, requestNo: 1 }
)
// Wrong: any entry is REJECTED, and any (other) entry was done by Meena
db.requests.find(
  { "history.action": "REJECTED", "history.performedBy.name": "Meena Iyer" },
  { _id: 0, requestNo: 1 }
)
```
**Expect:** both return 000002 here, because the sample data has no tricky case. Ask the class: *what document would make the second query wrong?* (One where Ravi rejected it and Meena did something else on it.)

**R9 · `null` vs `$exists`.** *For:* "requests with no decision yet". `null` also matches a missing field; `$exists` only checks the field is there.
```js
db.requests.countDocuments({ decision: null })                 // null OR missing
db.requests.countDocuments({ decision: { $exists: false } })   // missing only
db.requests.countDocuments({ decision: { $type: "null" } })    // present and null
```
**Expect:** `6`, `0`, `6`. Every sample document stores `decision: null` explicitly, so nothing is "missing".

**R10 · `$expr` (compare two fields).** *For:* SLA audit: decisions made **after** the due date.
```js
db.requests.find(
  { $expr: { $gt: ["$decision.at", "$sla.dueAt"] } },
  { _id: 0, requestNo: 1, "sla.dueAt": 1, "decision.at": 1 }
)
```
**Expect:** 1 document, REQ-2026-000008 (due Nov 3 08:30, decided Nov 3 10:00).

**R11 · Projection.** *For:* a list screen needs four fields, not the whole document with its history.
```js
db.requests.find(
  { status: "DRAFT", deleted: false },
  { _id: 0, requestNo: 1, title: 1, "createdBy.name": 1 }
)
```
**Expect:** 2 drafts: 000004 (Asha) and 000010 (Divya). 000007 is a deleted draft, so it is hidden.

**R12 · Sort, skip, limit (pagination).** *For:* page 2 of the admin list, 5 per page, newest first. `_id` breaks ties so pages never overlap.
```js
const pageSize = 5, page = 2;                         // page numbers start at 1
db.requests.find({ deleted: false }, { _id: 0, requestNo: 1, createdAt: 1 }).sort({ createdAt: -1, _id: -1 }).skip((page - 1) * pageSize).limit(pageSize)
```
Compass → Filter `{ deleted: false }` · Sort `{ createdAt: -1, _id: -1 }` · Skip `5` · Limit `5`
**Expect:** 000006, 000012, 000008, 000013, 000002 (page 1 was 000010, 000009, 000004, 000003, 000005).

> **Pasting tip:** keep a chain like `.sort(...).skip(...)` on the **same line** as `find(...)`. A line that *starts* with `.` is run as a new command in the shell and fails.

**R13 · Count.** *For:* the badge on the "Pending" tab and the `totalElements` of a page.
```js
db.requests.countDocuments({ status: "PENDING" })
db.requests.countDocuments({ deleted: false })
```
**Expect:** `2`, then `12`.

**R14 · Distinct.** *For:* filling the "Category" drop-down with the values actually used.
```js
db.requests.distinct("category")
db.requests.distinct("category", { status: "CLOSED" })
```
**Expect:** `[ 'FINANCE', 'GENERAL', 'HR', 'IT', 'PROCUREMENT' ]`, then `[ 'FINANCE', 'GENERAL', 'IT' ]`.

**R15 · Keyword search with `$regex`.** *For:* a simple search box. (`i` = ignore case. Script 07 shows the faster text index.)
```js
db.requests.find({ title: { $regex: "laptop", $options: "i" } }, { _id: 0, requestNo: 1, title: 1 })
```
Compass → Filter `{ title: { $regex: "laptop", $options: "i" } }`
**Expect:** 1 document: 000003 "New laptop for data team".

---

## Create (reset first)

**C1 · `insertOne`.** *For:* Divya saves a new DRAFT. Note the shape: same fields as the sample requests, dates from the server.
```js
db.requests.insertOne({
  requestNo: "REQ-2026-000014",
  title: "Standing desks for the finance team",
  description: "Four height-adjustable desks for the finance bay on floor 4.",
  category: "PROCUREMENT", priority: "LOW", status: "DRAFT",
  createdBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f006"), name: "Divya Menon" },
  assignedReviewer: null, submittedAt: null,
  sla: { dueAt: null, breached: false, breachedAt: null },
  escalatedAt: null, decision: null, closedAt: null,
  archived: false, archivedAt: null, deleted: false, deletedAt: null,
  history: [{ action: "CREATED", fromStatus: null, toStatus: "DRAFT",
              performedBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f006"), name: "Divya Menon", role: "USER" },
              remarks: null, at: new Date() }],
  createdAt: new Date(), updatedAt: new Date(), version: 0
})
```
**Expect:** `{ acknowledged: true, insertedId: ObjectId('...') }`. MongoDB made the `_id`. Check: `db.requests.countDocuments()` → `14`.

**C2 · `insertMany`.** *For:* an admin imports two new users at once.
```js
db.users.insertMany([
  { name: "Lakshmi Rao", email: "lakshmi@approvalflow.test", role: "USER", active: true,
    activeRequestCount: 0, createdAt: new Date(), updatedAt: new Date(), version: 0 },
  { name: "Arjun Das", email: "arjun.reviewer@approvalflow.test", role: "REVIEWER", active: true,
    activeRequestCount: 0, createdAt: new Date(), updatedAt: new Date(), version: 0 }
])
```
**Expect:** `insertedIds` with 2 ObjectIds. `db.users.countDocuments()` → `9`.

**C3 · Ordered vs unordered.** *For:* a bulk import where one row is bad. The second document reuses an `_id`, so it fails (error 11000).
```js
db.tags.insertMany([{ _id: 1, name: "urgent" }, { _id: 1, name: "dup" }, { _id: 2, name: "budget" }])
db.tags.countDocuments()      // ordered (default): stopped at the error

db.tags.drop()
db.tags.insertMany([{ _id: 1, name: "urgent" }, { _id: 1, name: "dup" }, { _id: 2, name: "budget" }], { ordered: false })
db.tags.countDocuments()      // unordered: skipped the bad one, kept going
db.tags.drop()
```
**Expect:** both inserts print `E11000 duplicate key error`. The counts are `1` (ordered) and `2` (unordered).

**C4 · Request number from a counter.** *For:* giving every new request a unique `REQ-2026-0000NN`, even when two users click "Create" at the same moment. `$inc` and the read happen in one atomic step.
```js
const c = db.counters.findOneAndUpdate(
  { _id: "requestNo-2026" },
  { $inc: { seq: 1 } },
  { returnDocument: "after" }
);
"REQ-2026-" + String(c.seq).padStart(6, "0")
```
**Expect:** `REQ-2026-000014`. Run it again: `REQ-2026-000015`. (Never use `countDocuments() + 1`: two users would get the same number.)

---

## Update (reset first)

**U1 · The guarded update (`$set` + `$currentDate` + `$inc`).** *For:* Asha edits her DRAFT. The filter carries **all** the rules: right request, her own, still DRAFT, not deleted.
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000004", "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004"), status: "DRAFT", deleted: false },
  { $set: { title: "Ergonomic chairs for the support desk (6 seats)" },
    $currentDate: { updatedAt: true },
    $inc: { version: 1 } }
)
```
**Expect:** `matchedCount: 1, modifiedCount: 1`. Now run the **same** update with `"REQ-2026-000003"` (PENDING): `matchedCount: 0`. The rule "only DRAFTs can be edited" failed; the API returns 409 NOT_EDITABLE.

**U2 · `$unset`.** *For:* removing a field that is no longer needed.
```js
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $set: { tempNote: "call vendor" } })
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $unset: { tempNote: "" } })
db.requests.findOne({ requestNo: "REQ-2026-000004" }, { _id: 0, tempNote: 1 })
```
**Expect:** the last line prints `{}`: the field is gone, not `null`.

**U3 · Status change + `$push` history.** *For:* Ravi approves REQ-2026-000003. One update changes the status **and** appends the history entry, so they can never disagree.
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000003", status: "PENDING", "assignedReviewer.userId": ObjectId("6744b0a1f1a2b3c4d5e6f002") },
  { $set: { status: "APPROVED",
            decision: { outcome: "APPROVED", by: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f002"), name: "Ravi Kumar", role: "REVIEWER" },
                        reason: "Laptops are past warranty", at: new Date() } },
    $push: { history: { action: "APPROVED", fromStatus: "PENDING", toStatus: "APPROVED",
                        performedBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f002"), name: "Ravi Kumar", role: "REVIEWER" },
                        remarks: "Laptops are past warranty", at: new Date() } },
    $currentDate: { updatedAt: true },
    $inc: { version: 1 } }
)
db.requests.findOne({ requestNo: "REQ-2026-000003" }, { _id: 0, status: 1, "history.action": 1 })
```
**Expect:** `matchedCount: 1`; then `status: 'APPROVED'` and history `CREATED, SUBMITTED, APPROVED`. Run the update a second time: `matchedCount: 0` (no longer PENDING), so nobody can approve twice.

**U4 · `$push` + `$each`.** *For:* adding several entries in one step (for example an import that replays two events).
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000010" },
  { $push: { history: { $each: [
      { action: "COMMENTED", performedBy: { name: "Divya Menon", role: "USER" }, remarks: "Added quote 1", at: new Date() },
      { action: "COMMENTED", performedBy: { name: "Divya Menon", role: "USER" }, remarks: "Added quote 2", at: new Date() } ] } } }
)
db.requests.findOne({ requestNo: "REQ-2026-000010" }).history.length
```
**Expect:** `3` (CREATED + the two new ones).

**U5 · `$addToSet` and `$pull`.** *For:* tags on a request, with no duplicates.
```js
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $addToSet: { tags: "server" } })
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $addToSet: { tags: "server" } })   // already there
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $addToSet: { tags: { $each: ["urgent", "infra"] } } })
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $pull: { tags: "infra" } })
db.requests.findOne({ requestNo: "REQ-2026-000005" }, { _id: 0, tags: 1 })
```
**Expect:** the second line reports `modifiedCount: 0`. The final tags are `[ 'server', 'urgent' ]`.

**U6 · Positional `$` (first matching array element).** *For:* adding a remark to the SUBMITTED entry of one request, without rewriting the whole array.
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000009", "history.action": "SUBMITTED" },
  { $set: { "history.$.remarks": "Submitted after HR call" } }
)
db.requests.findOne({ requestNo: "REQ-2026-000009" }, { _id: 0, history: { $elemMatch: { action: "SUBMITTED" } } })
```
**Expect:** the SUBMITTED entry now has `remarks: 'Submitted after HR call'`.

**U7 · `$[name]` + `arrayFilters` (every matching element).** *For:* marking every SYSTEM entry of a request as automatic.
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000001" },
  { $set: { "history.$[sys].automatic": true } },
  { arrayFilters: [{ "sys.performedBy.role": "SYSTEM" }] }
)
db.requests.findOne({ requestNo: "REQ-2026-000001" }).history.map(h => h.action + ":" + (h.automatic === true))
```
**Expect:** `[ 'CREATED:false', 'SUBMITTED:false', 'APPROVED:false', 'CLOSED:true', 'ARCHIVED:true' ]`.

**U8 · Upsert with `$setOnInsert`.** *For:* the first request of 2027 creates its counter; later ones only increment it.
```js
db.counters.updateOne(
  { _id: "requestNo-2027" },
  { $inc: { seq: 1 }, $setOnInsert: { createdAt: new Date() } },
  { upsert: true }
)
db.counters.findOne({ _id: "requestNo-2027" })
```
**Expect:** first run `upsertedCount: 1` and `seq: 1`. Second run `matchedCount: 1`, `seq: 2`, and `createdAt` does not change.

**U9 · Pipeline update (compute from the document itself).** *For:* cleaning data: store every email in lower case.
```js
db.users.updateOne({ email: "asha@approvalflow.test" }, { $set: { email: "Asha@ApprovalFlow.TEST" } })   // make a messy one
db.users.updateMany({}, [{ $set: { email: { $toLower: "$email" } } }])
db.users.findOne({ name: "Asha Nair" }, { _id: 0, email: 1 })
```
**Expect:** `email: 'asha@approvalflow.test'`.

**U10 · `updateMany`.** *For:* the escalation job: every PENDING request past its due date becomes ESCALATED, in one call.
```js
const NOW = ISODate("2026-12-01T00:00:00Z");   // pretend it is Dec 1
db.requests.updateMany(
  { status: "PENDING", "sla.dueAt": { $lt: NOW } },
  { $set: { status: "ESCALATED", escalatedAt: NOW, "sla.breached": true, "sla.breachedAt": NOW },
    $inc: { version: 1 } }
)
```
**Expect:** `matchedCount: 2` on fresh data (000003 and 000009 were both due Nov 30); `1` if you already approved 000003 in U3. Run it again: `matchedCount: 0`.

**U11 · `findOneAndUpdate` with the old value.** *For:* the admin re-activates Suresh, and the audit log needs the value *before* the change.
```js
db.users.findOneAndUpdate(
  { email: "suresh@approvalflow.test" },
  { $set: { active: true }, $currentDate: { updatedAt: true }, $inc: { version: 1 } },
  { returnDocument: "before", projection: { _id: 0, email: 1, active: 1 } }
)
```
**Expect:** `{ email: 'suresh@approvalflow.test', active: false }`, the old value. The stored document now has `active: true`.

**U12 · `replaceOne` (the danger).** *For:* showing why we almost never use it.
```js
db.notes.insertOne({ _id: 1, title: "Budget", owner: "Asha", pinned: true })
db.notes.replaceOne({ _id: 1 }, { title: "Budget v2" })
db.notes.findOne({ _id: 1 })
db.notes.drop()
```
**Expect:** `{ _id: 1, title: 'Budget v2' }`. `owner` and `pinned` are **gone**. With `$set`, they would have stayed.

---

## Delete (reset first)

**D1 · Soft delete.** *For:* Asha deletes her DRAFT. The document stays (for audit) but disappears from every list, because lists filter on `deleted: false`.
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000004", "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004"), status: "DRAFT", deleted: false },
  { $set: { deleted: true, deletedAt: new Date() }, $currentDate: { updatedAt: true }, $inc: { version: 1 } }
)
db.requests.countDocuments({ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004"), deleted: false })
db.requests.countDocuments({ requestNo: "REQ-2026-000004" })
```
**Expect:** `matchedCount: 1`; Asha's visible requests drop from 5 to `4`; the document is still there (`1`).

**D2 · `deleteOne` / `deleteMany`.** *For:* hard delete of throw-away data.
```js
db.scratch.insertMany([{ n: 1, kind: "temp" }, { n: 2, kind: "temp" }, { n: 3, kind: "keep" }])
db.scratch.deleteOne({ kind: "temp" })     // only the first match
db.scratch.deleteMany({ kind: "temp" })    // the rest
db.scratch.find()
```
**Expect:** `deletedCount: 1`, then `deletedCount: 1`; only `{ n: 3, kind: 'keep' }` remains.

**D3 · `findOneAndDelete`.** *For:* "take the oldest job off the queue" and get it back in the same step.
```js
db.jobs.insertMany([{ name: "send-mail", at: ISODate("2026-11-29T09:00:00Z") }, { name: "escalate", at: ISODate("2026-11-29T10:00:00Z") }])
db.jobs.findOneAndDelete({}, { sort: { at: 1 } })
db.jobs.countDocuments()
```
**Expect:** returns the `send-mail` document; `1` job left.

**D4 · `drop`.** *For:* removing a whole collection **and** its indexes.
```js
db.scratch.drop()
db.jobs.drop()
show collections
```
**Expect:** `true`, `true`, and neither `scratch` nor `jobs` is listed.

---

## The pattern behind every business rule: the guarded update

```js
const me = ObjectId("6744b0a1f1a2b3c4d5e6f004");          // Asha (from the login in Stage 5)
const r = db.requests.updateOne(
  { requestNo: "REQ-2026-000004", "createdBy.userId": me, status: "DRAFT", deleted: false, version: 2 },  // ALL the conditions
  { $set: { priority: "MEDIUM" }, $currentDate: { updatedAt: true }, $inc: { version: 1 } }             // ALL the changes
);
if (r.matchedCount === 0) {
  // Some condition failed. Read once to say which, then return 403/404/409.
  print("rejected");
} else {
  print("saved");
}
```
**Expect** (after a reset): `saved`. Run it again: `rejected`, because `version` is now 3. That is optimistic locking: the second of two browser tabs cannot overwrite the first.

The check and the write happen in **one** atomic operation, so nothing can change in between. A separate `findOne` followed by `updateOne` has a gap where another request can slip in.
