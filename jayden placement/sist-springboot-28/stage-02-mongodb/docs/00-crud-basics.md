# 00 · MongoDB CRUD Basics: Syntax and Operators

Start here, before the other docs. This page teaches the **syntax** of create, read, update and delete, **one operator at a time**, on the approval-workflow sample data you use for the whole of Stage 2. Once the syntax is clear, [01-crud-cheatsheet.md](01-crud-cheatsheet.md) combines the same operators into the patterns the project needs (guarded updates, counters, soft delete).

Every query below is complete: paste it, run it, and compare with the **Result** shown.

---

## 1. How MongoDB stores data

| MongoDB | SQL | In this project |
|---|---|---|
| database | database | `approval_workflow` |
| collection | table | `users`, `requests`, `audit_logs`, `counters`, `workflow_config` |
| document | row | one user, one request |
| field | column | `status`, `priority` |
| `_id` | primary key | `ObjectId("6744b0a1f1a2b3c4d5e6f004")`; MongoDB makes one if you leave it out |

A request, shortened (see the full one in Compass):

```js
{
  _id: ObjectId("6744c0a1f1a2b3c4d5e6f703"),
  requestNo: "REQ-2026-000003",
  title: "New laptop for data team",
  category: "IT", priority: "MEDIUM", status: "PENDING",
  createdBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f004"), name: "Asha Nair" },        // an embedded object
  assignedReviewer: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f002"), name: "Ravi Kumar" },
  sla: { dueAt: ISODate("2026-11-30T10:00:00Z"), breached: false, breachedAt: null },
  decision: null,
  history: [ { action: "CREATED", ... }, { action: "SUBMITTED", ... } ],                    // an array of objects
  deleted: false, archived: false,
  createdAt: ISODate("2026-11-27T09:30:00Z"), version: 1
}
```

How the collections link to each other (who refers to whom, what is embedded) is drawn in [collections-diagram.md](collections-diagram.md).

Three differences from SQL that matter from the first query:

1. **A document can hold objects and arrays** (`createdBy`, `sla`, `history`). SQL would need extra tables and joins.
2. **A query is itself a document:** `{ status: "PENDING" }` means "where status = 'PENDING'".
3. **The shape is flexible:** a field can be added to one document without changing the others (we do that in section 5).

## 2. Load the sample data

From the `stage-02-mongodb-crud-aggregation-indexing` folder, in a terminal:

```bash
mongosh scripts/00-reset-data.js
```

**Result:** 7 users, 13 requests, 61 audit_logs, 1 workflow_config, 1 counters. Run it again **any time** you want the original data back; each section below says when.

**No terminal? Use Compass with the same files.** Create the database `approval_workflow`, then for each file in this stage's **`data/`** folder (`users.json`, `requests.json`, `audit_logs.json`, `workflow_config.json`, `counters.json`): create a collection with the same name, then **Add Data → Import JSON or CSV file** and pick the file. Compass understands the `{"$oid": ...}` and `{"$date": ...}` values in them. To reset later, drop the collections and import again (or run the script).

Then open a shell on the database: `mongosh`, then `use approval_workflow`. In **Compass**, open the **`>_ MONGOSH`** panel at the bottom and type `use approval_workflow`. The **Filter** box at the top of a collection's Documents tab takes the same `{ ... }` filters used below.

The people in the data:

| Name | Role | `_id` | Email |
|---|---|---|---|
| Priya Sharma | ADMIN | `ObjectId("6744b0a1f1a2b3c4d5e6f001")` | admin@approvalflow.test |
| Ravi Kumar | REVIEWER | `ObjectId("6744b0a1f1a2b3c4d5e6f002")` | ravi.reviewer@approvalflow.test |
| Meena Iyer | REVIEWER | `ObjectId("6744b0a1f1a2b3c4d5e6f003")` | meena.reviewer@approvalflow.test |
| Asha Nair | USER | `ObjectId("6744b0a1f1a2b3c4d5e6f004")` | asha@approvalflow.test |
| Karthik Raj | USER | `ObjectId("6744b0a1f1a2b3c4d5e6f005")` | karthik@approvalflow.test |
| Divya Menon | USER | `ObjectId("6744b0a1f1a2b3c4d5e6f006")` | divya@approvalflow.test |
| Suresh Babu | USER (inactive) | `ObjectId("6744b0a1f1a2b3c4d5e6f007")` | suresh@approvalflow.test |

> **Pasting tip.** Keep a chain like `.sort(...).limit(...)` on the **same line** as `find(...)`. A line that *starts* with `.` is run as a new command and fails.

---

## 3. Create

### `insertOne`: add one document
Asha saves a new DRAFT request (only the main fields, to keep it short):
```js
db.requests.insertOne({
  requestNo: "REQ-2026-000014",
  title: "Whiteboard for meeting room",
  category: "GENERAL", priority: "LOW", status: "DRAFT",
  createdBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f004"), name: "Asha Nair" },
  deleted: false, archived: false,
  createdAt: new Date(), updatedAt: new Date(), version: 0
})
```
**Result:** `{ acknowledged: true, insertedId: ObjectId('...') }`. We gave no `_id`, so MongoDB created an `ObjectId`.

### `insertMany`: add several documents
An admin adds two users at once:
```js
db.users.insertMany([
  { name: "Lakshmi Rao", email: "lakshmi@approvalflow.test", role: "USER", active: true, activeRequestCount: 0, createdAt: new Date() },
  { name: "Arjun Das", email: "arjun.reviewer@approvalflow.test", role: "REVIEWER", active: true, activeRequestCount: 0, createdAt: new Date() }
])
```
**Result:** `{ acknowledged: true, insertedIds: { '0': ObjectId('...'), '1': ObjectId('...') } }`. `db.users.countDocuments()` is now `9`.

### The `_id` must be unique
```js
db.users.insertOne({ _id: ObjectId("6744b0a1f1a2b3c4d5e6f001"), name: "Fake Admin", role: "ADMIN" })
```
**Result:** `MongoServerError: E11000 duplicate key error ... dup key: { _id: ObjectId('6744b0a1f1a2b3c4d5e6f001') }`. Priya already has that `_id`; nothing was inserted.

**Reset the data now** (`mongosh scripts/00-reset-data.js`) so the results below match.

---

## 4. Read

The shape of every read:

```text
db.<collection>.find( <filter>, <projection> ).sort( ... ).skip( ... ).limit( ... )
```

| Part | Meaning | SQL |
|---|---|---|
| filter | which documents | `WHERE` |
| projection | which fields | `SELECT col1, col2` |
| `sort` / `skip` / `limit` | order and paging | `ORDER BY` / `OFFSET` / `LIMIT` |

Most examples show only `requestNo` (projection `{ _id: 0, requestNo: 1 }`) so the results stay short. Section 4.10 explains projections.

### 4.1 All documents, one document
```js
db.users.find()
db.users.findOne({ email: "asha@approvalflow.test" })
```
**Result:** `find()` returns all 7 users. `findOne` returns one document (not a list): Asha. If nothing matches, `findOne` returns `null`.

### 4.2 Equality
```js
db.requests.find({ status: "PENDING" }, { _id: 0, requestNo: 1 })
```
**Result:** REQ-2026-000003, REQ-2026-000009. SQL: `WHERE status = 'PENDING'`.

Several fields in one filter means **AND**:
```js
db.requests.find({ category: "IT", status: "PENDING" }, { _id: 0, requestNo: 1 })
```
**Result:** REQ-2026-000003.

### 4.3 Comparison operators

An operator goes **inside** the field's value: `{ field: { $operator: value } }`.

| Operator | Meaning | SQL |
|---|---|---|
| `$eq` | equal (same as writing the value directly) | `=` |
| `$ne` | not equal | `<>` |
| `$gt` / `$gte` | greater than / or equal | `>` / `>=` |
| `$lt` / `$lte` | less than / or equal | `<` / `<=` |
| `$in` | equal to any value in the list | `IN (...)` |
| `$nin` | not equal to any value in the list | `NOT IN (...)` |

`version` counts how many times a request was saved:
```js
db.requests.find({ version: { $gt: 2 } }, { _id: 0, requestNo: 1, version: 1 })
```
**Result:** 000001 (4), 000008 (4), 000011 (3), 000012 (3).

```js
db.requests.find({ version: { $lte: 1 } }, { _id: 0, requestNo: 1 })
```
**Result:** 000003, 000007, 000009, 000010.

**A range** is two operators on the same field. Requests created in November 2026:
```js
db.requests.countDocuments({ createdAt: { $gte: ISODate("2026-11-01"), $lt: ISODate("2026-12-01") } })
```
**Result:** `9`. SQL: `WHERE createdAt >= '2026-11-01' AND createdAt < '2026-12-01'`.

```js
db.requests.countDocuments({ status: { $ne: "CLOSED" } })
```
**Result:** `9` (13 requests, 4 of them CLOSED).

```js
db.requests.find({ priority: { $in: ["HIGH", "CRITICAL"] } }, { _id: 0, requestNo: 1, priority: 1 })
```
**Result:** 000005 CRITICAL, 000008 HIGH, 000009 HIGH, 000012 HIGH.

```js
db.requests.find({ status: { $nin: ["CLOSED", "REJECTED", "DRAFT"] } }, { _id: 0, requestNo: 1, status: 1 })
```
**Result:** 000003 PENDING, 000005 ESCALATED, 000006 APPROVED, 000009 PENDING.

### 4.4 Logical operators

| Operator | Meaning | SQL |
|---|---|---|
| (several fields) or `$and` | all conditions true | `AND` |
| `$or` | at least one true | `OR` |
| `$nor` | none true | `NOT (... OR ...)` |
| `$not` | negates **one operator** on a field | `NOT` |

```js
db.requests.find({ $or: [{ priority: "CRITICAL" }, { "sla.breached": true }] }, { _id: 0, requestNo: 1 })
```
**Result:** 000005, 000008. "CRITICAL **or** already late."

```js
db.requests.find({ $and: [{ category: "IT" }, { priority: "LOW" }] }, { _id: 0, requestNo: 1 })
db.requests.find({ category: "IT", priority: "LOW" }, { _id: 0, requestNo: 1 })
```
**Result:** both return 000013. They mean the same; the second form is shorter. You **need** `$and` only when the same operator appears twice, e.g. two `$or` lists in one filter.

```js
db.requests.find({ $nor: [{ status: "CLOSED" }, { status: "DRAFT" }, { status: "REJECTED" }] }, { _id: 0, requestNo: 1 })
```
**Result:** 000003, 000005, 000006, 000009. Neither CLOSED, DRAFT nor REJECTED.

```js
db.requests.find({ version: { $not: { $gt: 2 } } }, { _id: 0, requestNo: 1 })
```
**Result:** 9 requests (all except 000001, 000008, 000011, 000012). "Version is **not** greater than 2." `$not` wraps another operator; `{ version: { $not: 2 } }` alone is an error.

### 4.5 Nested fields (dot notation)
To reach inside an embedded object, join the names with a dot and **put the path in quotes**:
```js
db.requests.find({ "createdBy.name": "Divya Menon" }, { _id: 0, requestNo: 1, status: 1 })
```
**Result:** 000008 CLOSED, 000009 PENDING, 000010 DRAFT.

```js
db.requests.find({ "decision.by.role": "ADMIN" }, { _id: 0, requestNo: 1, "decision.by.name": 1 })
```
**Result:** 000008, decided by Priya Sharma. Two levels deep: `decision` → `by` → `role`.

The real project filters by **id**, not by name (names can change):
```js
db.requests.find({ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f006") }, { _id: 0, requestNo: 1 })
```
**Result:** the same three requests.

### 4.6 Missing or empty: `null` and `$exists`
```js
db.requests.countDocuments({ decision: null })                 // null OR missing
db.requests.countDocuments({ decision: { $exists: false } })   // missing only
db.requests.countDocuments({ "decision.outcome": { $exists: true } })
```
**Result:** `6`, `0`, `7`. Every request has a `decision` field, but in 6 of them it is `null` (no decision yet). `decision.outcome` exists only in the 7 decided ones. `{ field: null }` matches **both** null and missing, which is why `$exists` is needed to tell them apart.

### 4.7 Checking the type: `$type`
```js
db.requests.countDocuments({ createdAt: { $type: "date" } })
db.requests.countDocuments({ history: { $type: "array" } })
```
**Result:** `13` and `13`. Useful to find bad data, such as a date saved as the text `"2026-11-01"`, which would break every date range query.

### 4.8 Arrays

`history` is an array of objects. A dotted path into an array means **"some element has this value"**:
```js
db.requests.find({ "history.action": "ESCALATED" }, { _id: 0, requestNo: 1, status: 1 })
```
**Result:** 000005 (still ESCALATED), 000008 (now CLOSED). "Was **ever** escalated."

| Operator | Meaning |
|---|---|
| `$all` | contains **all** of these values (any order) |
| `$size` | has exactly this many elements |
| `$elemMatch` | **one** element meets **all** these conditions |

```js
db.requests.find({ "history.action": { $all: ["ESCALATED", "APPROVED"] } }, { _id: 0, requestNo: 1 })
```
**Result:** 000008, the only request that was escalated **and** approved.

```js
db.requests.find({ history: { $size: 1 } }, { _id: 0, requestNo: 1, status: 1 })
```
**Result:** 000004, 000007, 000010: drafts that were only created (one history entry).

Now the important difference. "Requests that an **ADMIN approved**". Two ways to write it, and they do **not** mean the same:
```js
db.requests.find({ "history.action": "APPROVED", "history.performedBy.role": "ADMIN" }, { _id: 0, requestNo: 1 })
db.requests.find({ history: { $elemMatch: { action: "APPROVED", "performedBy.role": "ADMIN" } } }, { _id: 0, requestNo: 1 })
```
**Result:** the first returns 000008 **and 000012**; the second returns **only 000008**.
Why? In 000012, Meena (a REVIEWER) did the APPROVED step and Priya (an ADMIN) later did the CLOSED step. The plain dotted filter is happy with *some* entry being APPROVED and *some other* entry being by an ADMIN. `$elemMatch` asks for **one** entry that is both, which only 000008 has (Priya approved it herself).

**Rule:** when several conditions must hold for the **same** array element, use `$elemMatch`.

### 4.9 Text patterns: `$regex`
```js
db.requests.find({ title: { $regex: "cloud", $options: "i" } }, { _id: 0, requestNo: 1, title: 1 })
```
**Result:** 000008 "Vendor payment for cloud credits", 000010 "Training budget for cloud certification". `$options: "i"` = ignore case. Same as `{ title: /cloud/i }`. SQL: `WHERE LOWER(title) LIKE '%cloud%'`.

```js
db.requests.find({ title: { $regex: "^New" } }, { _id: 0, title: 1 })
```
**Result:** "New laptop for data team". `^` = starts with.

### 4.10 Projection: choose the fields

The second argument of `find`. `1` = include, `0` = exclude.
```js
db.users.find({ role: "REVIEWER" }, { name: 1, email: 1 })
```
**Result:** Ravi and Meena, each with `_id`, `name`, `email`. `_id` comes along unless you exclude it:

```js
db.users.find({ role: "REVIEWER" }, { _id: 0, name: 1, email: 1 })
```
**Result:** `{ name: 'Ravi Kumar', email: 'ravi.reviewer@approvalflow.test' }`, `{ name: 'Meena Iyer', email: 'meena.reviewer@approvalflow.test' }`

```js
db.users.findOne({ email: "asha@approvalflow.test" }, { passwordHash: 0 })
```
**Result:** every field of Asha **except** `passwordHash`. Excluding is how an API avoids ever sending password hashes.
Do not mix include and exclude in one projection (`{ name: 1, passwordHash: 0 }` is an error). `_id: 0` is the only exception.

### 4.11 Sort, limit, skip
The 3 newest requests:
```js
db.requests.find({}, { _id: 0, requestNo: 1, createdAt: 1 }).sort({ createdAt: -1 }).limit(3)
```
**Result:** 000010 (Nov 29), 000009 (Nov 28 16:00), 000004 (Nov 28 15:00). `1` = ascending, `-1` = descending.

Users by role, then by name:
```js
db.users.find({}, { _id: 0, role: 1, name: 1 }).sort({ role: 1, name: 1 })
```
**Result:** ADMIN Priya Sharma; REVIEWER Meena Iyer, Ravi Kumar; USER Asha Nair, Divya Menon, Karthik Raj, Suresh Babu.

**Paging:** page 2 of the users list, 3 per page, by name:
```js
db.users.find({}, { _id: 0, name: 1 }).sort({ name: 1 }).skip(3).limit(3)
```
**Result:** Meena Iyer, Priya Sharma, Ravi Kumar. (Page 1 is Asha, Divya, Karthik.) `skip = (page - 1) × size`.

### 4.12 Counting and distinct values
```js
db.requests.countDocuments()
db.requests.countDocuments({ status: "DRAFT" })
db.requests.distinct("category")
db.requests.distinct("assignedReviewer.name")
```
**Result:** `13`; `3`; `[ 'FINANCE', 'GENERAL', 'HR', 'IT', 'PROCUREMENT' ]`; `[ 'Meena Iyer', 'Ravi Kumar' ]`.

---

## 5. Update

The shape:

```text
db.<collection>.updateOne( <filter>, <update> )      // the first matching document
db.<collection>.updateMany( <filter>, <update> )     // every matching document
```

The result tells you what happened:

| Field | Meaning |
|---|---|
| `matchedCount` | how many documents the filter found |
| `modifiedCount` | how many actually changed (setting a field to the value it already has is a match, but not a modification) |
| `upsertedCount` / `insertedId` | 1 and the new `_id` when an upsert inserted a document (mongosh prints it as `insertedId`) |

**Always use an update operator** (`$set`, `$inc`, ...). Without one, the whole document is replaced (see `replaceOne` below).

**Reset the data** (`mongosh scripts/00-reset-data.js`) before this section.

### 5.1 Field operators

| Operator | Does | Example |
|---|---|---|
| `$set` | set a field (creates it if missing) | `{ $set: { priority: "MEDIUM" } }` |
| `$unset` | remove a field | `{ $unset: { tempNote: "" } }` |
| `$inc` | add a number (negative = subtract) | `{ $inc: { version: 1 } }` |
| `$mul` | multiply a number | `{ $mul: { "slaHours.LOW": 2 } }` |
| `$rename` | rename a field | `{ $rename: { lastLoginAt: "lastSeenAt" } }` |
| `$min` / `$max` | set only if the new value is lower / higher | `{ $min: { "slaHours.CRITICAL": 6 } }` |
| `$currentDate` | set to the server's current date | `{ $currentDate: { updatedAt: true } }` |

Asha edits her DRAFT 000004:
```js
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $set: { title: "Ergonomic chairs (6 seats)", priority: "MEDIUM" } })
db.requests.findOne({ requestNo: "REQ-2026-000004" }, { _id: 0, title: 1, priority: 1 })
```
**Result:** `matchedCount: 1, modifiedCount: 1`, then `{ title: 'Ergonomic chairs (6 seats)', priority: 'MEDIUM' }`.

`$set` can also **create** a field. Add a note, then remove it with `$unset`:
```js
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $set: { tempNote: "call the vendor" } })
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $unset: { tempNote: "" } })
db.requests.findOne({ requestNo: "REQ-2026-000004" }, { _id: 0, tempNote: 1 })
```
**Result:** `{}`: the field is gone. (The `""` value is ignored; any value works.)

Every save adds 1 to `version`:
```js
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $inc: { version: 1 } })
db.requests.findOne({ requestNo: "REQ-2026-000004" }, { _id: 0, version: 1 })
```
**Result:** `{ version: 3 }` (it was 2). `$inc` is **atomic**: two saves at the same moment cannot lose a count, unlike "read version, add 1, write it back".

The admin doubles the SLA for LOW priority (the setting lives in `workflow_config`):
```js
db.workflow_config.updateOne({ _id: "WORKFLOW" }, { $mul: { "slaHours.LOW": 2 } })
db.workflow_config.findOne({}, { _id: 0, slaHours: 1 })
```
**Result:** `{ slaHours: { CRITICAL: 8, HIGH: 24, MEDIUM: 48, LOW: 144 } }` (72 × 2).

`$min` / `$max`: change only if the new value is lower / higher:
```js
db.workflow_config.updateOne({ _id: "WORKFLOW" }, { $min: { "slaHours.CRITICAL": 12 } })
db.workflow_config.updateOne({ _id: "WORKFLOW" }, { $min: { "slaHours.CRITICAL": 6 } })
db.workflow_config.findOne({}, { _id: 0, "slaHours.CRITICAL": 1 })
```
**Result:** the first has `modifiedCount: 0` (12 is not lower than 8); the second has `modifiedCount: 1`; CRITICAL is now `6`.

```js
db.users.updateOne({ name: "Suresh Babu" }, { $rename: { lastLoginAt: "lastSeenAt" } })
db.users.findOne({ name: "Suresh Babu" }, { _id: 0, lastLoginAt: 1, lastSeenAt: 1 })
```
**Result:** `{ lastSeenAt: ISODate('2026-10-08T09:55:00.000Z') }`. The old name is gone.

```js
db.requests.updateOne({ requestNo: "REQ-2026-000004" }, { $currentDate: { updatedAt: true } })
db.requests.findOne({ requestNo: "REQ-2026-000004" }, { _id: 0, updatedAt: 1 })
```
**Result:** `{ updatedAt: ISODate('<now>') }`. The time comes from the **database server**, not from the client's clock (rule BR-12).

**Several operators in one update** are one atomic change. This is how the project saves an edit:
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000010" },
  { $set: { title: "Cloud certification for three engineers" }, $inc: { version: 1 }, $currentDate: { updatedAt: true } }
)
db.requests.findOne({ requestNo: "REQ-2026-000010" }, { _id: 0, title: 1, version: 1 })
```
**Result:** `{ title: 'Cloud certification for three engineers', version: 2 }`

### 5.2 Array operators

| Operator | Does | Example |
|---|---|---|
| `$push` | append (duplicates allowed) | `{ $push: { tags: "urgent" } }` |
| `$push` + `$each` | append several | `{ $push: { tags: { $each: ["a", "b"] } } }` |
| `$addToSet` | append only if not already there | `{ $addToSet: { tags: "urgent" } }` |
| `$pull` | remove every element that matches | `{ $pull: { tags: "urgent" } }` |
| `$pop` | remove the last (`1`) or first (`-1`) element | `{ $pop: { tags: 1 } }` |

The sample requests have no `tags` yet; `$push` creates the array:
```js
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $push: { tags: "urgent" } })
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $push: { tags: "urgent" } })
db.requests.findOne({ requestNo: "REQ-2026-000005" }, { _id: 0, tags: 1 })
```
**Result:** `{ tags: [ 'urgent', 'urgent' ] }`. `$push` added it twice.

```js
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $pull: { tags: "urgent" } })
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $addToSet: { tags: "urgent" } })
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $addToSet: { tags: "urgent" } })
db.requests.findOne({ requestNo: "REQ-2026-000005" }, { _id: 0, tags: 1 })
```
**Result:** `$pull` removed both copies; the first `$addToSet` added one (`modifiedCount: 1`), the second did nothing (`modifiedCount: 0`): `{ tags: [ 'urgent' ] }`.

```js
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $push: { tags: { $each: ["server", "month-end"] } } })
db.requests.updateOne({ requestNo: "REQ-2026-000005" }, { $pop: { tags: 1 } })
db.requests.findOne({ requestNo: "REQ-2026-000005" }, { _id: 0, tags: 1 })
```
**Result:** `{ tags: [ 'urgent', 'server' ] }`. `$each` added two; `$pop: 1` removed the last one (`month-end`).

The project's real array is `history`. A status change appends an entry:
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000003" },
  { $set: { status: "APPROVED" },
    $push: { history: { action: "APPROVED", fromStatus: "PENDING", toStatus: "APPROVED",
                        performedBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f002"), name: "Ravi Kumar", role: "REVIEWER" },
                        remarks: "Budget available", at: new Date() } } }
)
db.requests.findOne({ requestNo: "REQ-2026-000003" }, { _id: 0, status: 1, "history.action": 1 })
```
**Result:** `{ status: 'APPROVED', history: [ { action: 'CREATED' }, { action: 'SUBMITTED' }, { action: 'APPROVED' } ] }`. The status and its history entry change together, in one update.

`$pull` with a **condition** removes every matching element:
```js
db.requests.updateOne({ requestNo: "REQ-2026-000001" }, { $pull: { history: { "performedBy.role": "SYSTEM" } } })
db.requests.findOne({ requestNo: "REQ-2026-000001" }).history.map(h => h.action)
```
**Result:** `[ 'CREATED', 'SUBMITTED', 'APPROVED' ]`: the CLOSED and ARCHIVED entries (done by SYSTEM) were removed. (A real application never deletes history: this is only to show the operator.)

### 5.3 `updateMany`
Send a reminder flag to every open DRAFT:
```js
db.requests.updateMany({ status: "DRAFT", deleted: false }, { $set: { reminderSent: true }, $currentDate: { updatedAt: true } })
```
**Result:** `matchedCount: 2, modifiedCount: 2` (000004 and 000010; 000007 is deleted).

An update that matches nothing is **not an error**:
```js
db.requests.updateMany({ status: "ON_HOLD" }, { $set: { reminderSent: true } })
```
**Result:** `matchedCount: 0, modifiedCount: 0`. Always check `matchedCount` when "nothing happened" matters.

### 5.4 Upsert: update, or insert if missing
The first request of 2027 needs a new counter:
```js
db.counters.updateOne(
  { _id: "requestNo-2027" },
  { $inc: { seq: 1 }, $setOnInsert: { createdAt: new Date() } },
  { upsert: true }
)
db.counters.findOne({ _id: "requestNo-2027" })
```
**Result:** first run `insertedId: 'requestNo-2027', matchedCount: 0, upsertedCount: 1`, and the counter has `seq: 1`: it was created from the filter + `$inc` + `$setOnInsert`. Run both lines again: `matchedCount: 1, upsertedCount: 0`, `seq: 2`, and `createdAt` keeps its first value (`$setOnInsert` runs only on insert).

### 5.5 `replaceOne`: replaces the whole document
```js
db.requests.replaceOne({ requestNo: "REQ-2026-000007" }, { requestNo: "REQ-2026-000007", title: "Duplicate printer request" })
db.requests.findOne({ requestNo: "REQ-2026-000007" })
```
**Result:** `{ _id: ObjectId('6744c0a1f1a2b3c4d5e6f707'), requestNo: 'REQ-2026-000007', title: 'Duplicate printer request' }`. `status`, `createdBy`, `history` and every other field are **gone**. That is why updates use `$set`: it changes only the fields you name.

### 5.6 `findOneAndUpdate`: update and get the document back
The next request number, in one atomic step:
```js
db.counters.findOneAndUpdate({ _id: "requestNo-2026" }, { $inc: { seq: 1 } }, { returnDocument: "after" })
```
**Result:** `{ _id: 'requestNo-2026', seq: Long('14') }`: the document **after** the change. The next request is REQ-2026-000014. Use `returnDocument: "before"` to get the old value.

---

## 6. Delete

**Reset the data** first.

```text
db.<collection>.deleteOne( <filter> )    // the first match
db.<collection>.deleteMany( <filter> )   // every match
```

**This project rarely deletes for real.** Requests are *soft-deleted* (`deleted: true`), users are *deactivated*, audit entries are never removed. The one collection that is hard-deleted is `revoked_tokens` (logged-out login tokens), so we practise on it. Create three tokens first:

```js
db.revoked_tokens.insertMany([
  { jti: "token-a", userId: ObjectId("6744b0a1f1a2b3c4d5e6f004"), revokedAt: ISODate("2026-11-01T10:00:00Z"), expiresAt: ISODate("2026-11-01T11:00:00Z") },
  { jti: "token-b", userId: ObjectId("6744b0a1f1a2b3c4d5e6f004"), revokedAt: ISODate("2026-11-02T10:00:00Z"), expiresAt: ISODate("2026-11-02T11:00:00Z") },
  { jti: "token-c", userId: ObjectId("6744b0a1f1a2b3c4d5e6f005"), revokedAt: ISODate("2026-11-03T10:00:00Z"), expiresAt: ISODate("2026-11-03T11:00:00Z") }
])
```

```js
db.revoked_tokens.deleteOne({ jti: "token-c" })
```
**Result:** `{ acknowledged: true, deletedCount: 1 }`. Run it again: `deletedCount: 0`, no error.

```js
db.revoked_tokens.deleteMany({ userId: ObjectId("6744b0a1f1a2b3c4d5e6f004") })
db.revoked_tokens.countDocuments()
```
**Result:** `deletedCount: 2` (both of Asha's tokens), then `0`.

`findOneAndDelete` returns what it removed. Purge the oldest soft-deleted request:
```js
db.requests.findOneAndDelete({ deleted: true }, { sort: { createdAt: 1 }, projection: { _id: 0, requestNo: 1, title: 1 } })
db.requests.countDocuments()
```
**Result:** `{ requestNo: 'REQ-2026-000007', title: 'Duplicate printer request' }`, then `12`.

The **soft delete** the project really uses is an update:
```js
db.requests.updateOne(
  { requestNo: "REQ-2026-000010", status: "DRAFT", deleted: false },
  { $set: { deleted: true, deletedAt: new Date() }, $inc: { version: 1 } }
)
db.requests.countDocuments({ deleted: false })
```
**Result:** `matchedCount: 1`, then `11`. The document is still stored (for audit) but every list filters on `deleted: false`, so it disappears for users.

```js
db.revoked_tokens.drop()
show collections
```
**Result:** `true`, and `revoked_tokens` is no longer listed. `drop()` removes a collection **and** its indexes. `deleteMany({})` would remove every document but keep the empty collection. **Double-check every filter before you run a delete:** `deleteMany({})` with an empty filter deletes everything.

---

## 7. Operator reference

| Group | Operators |
|---|---|
| Comparison | `$eq` `$ne` `$gt` `$gte` `$lt` `$lte` `$in` `$nin` |
| Logical | `$and` `$or` `$nor` `$not` |
| Element | `$exists` `$type` |
| Array (query) | `$all` `$size` `$elemMatch` |
| Text | `$regex` (+ `$options: "i"`) |
| Update: fields | `$set` `$unset` `$inc` `$mul` `$rename` `$min` `$max` `$currentDate` `$setOnInsert` |
| Update: arrays | `$push` (+ `$each`) `$addToSet` `$pull` `$pop` |

| Method | Use |
|---|---|
| `insertOne` / `insertMany` | create |
| `find` / `findOne` / `countDocuments` / `distinct` | read |
| `updateOne` / `updateMany` / `replaceOne` / `findOneAndUpdate` | update (`{ upsert: true }` to insert when missing) |
| `deleteOne` / `deleteMany` / `findOneAndDelete` / `drop` | delete |

---

## 8. Try it yourself

Each question starts from **fresh data**: run `mongosh scripts/00-reset-data.js` before each one. Answers are below each question; try before you open them.

**Q1.** `requestNo` and `priority` of every IT request that is not CLOSED, newest first.
<details><summary>Answer</summary>

```js
db.requests.find({ category: "IT", status: { $ne: "CLOSED" } }, { _id: 0, requestNo: 1, priority: 1 }).sort({ createdAt: -1 })
```
**Result:** 000003 MEDIUM, 000005 CRITICAL, 000013 LOW. (000001 is IT but CLOSED.)
</details>

**Q2.** Requests assigned to Meena that are still waiting (PENDING or ESCALATED).
<details><summary>Answer</summary>

```js
db.requests.find({ "assignedReviewer.name": "Meena Iyer", status: { $in: ["PENDING", "ESCALATED"] } }, { _id: 0, requestNo: 1, status: 1 })
```
**Result:** 000005 ESCALATED, 000009 PENDING.
</details>

**Q3.** How many active USER accounts are there?
<details><summary>Answer</summary>

```js
db.users.countDocuments({ role: "USER", active: true })
```
**Result:** `3` (Asha, Karthik, Divya; Suresh is inactive).
</details>

**Q4.** Requests that were rejected at some point **or** breached their SLA.
<details><summary>Answer</summary>

```js
db.requests.find({ $or: [{ "history.action": "REJECTED" }, { "sla.breached": true }] }, { _id: 0, requestNo: 1 })
```
**Result:** 000002, 000005, 000008, 000011, 000013. Rejected: 000002, 000011, 000013. Breached: 000005, 000008.
</details>

**Q5.** Karthik logged in just now: set his `lastLoginAt` to the server time. Run it and read it back.
<details><summary>Answer</summary>

```js
db.users.updateOne({ email: "karthik@approvalflow.test" }, { $currentDate: { lastLoginAt: true } })
db.users.findOne({ email: "karthik@approvalflow.test" }, { _id: 0, lastLoginAt: 1 })
```
**Result:** `matchedCount: 1, modifiedCount: 1`, then `{ lastLoginAt: ISODate('<now>') }`.
</details>

**Q6.** Add the tag `finance-review` to every FINANCE request, never twice. Run it twice and compare `modifiedCount`.
<details><summary>Answer</summary>

```js
db.requests.updateMany({ category: "FINANCE" }, { $addToSet: { tags: "finance-review" } })
db.requests.updateMany({ category: "FINANCE" }, { $addToSet: { tags: "finance-review" } })
```
**Result:** first run `matchedCount: 3, modifiedCount: 3` (000008, 000010, 000011); second run `matchedCount: 3, modifiedCount: 0`: the tag was already there.
</details>

**Q7.** Change Ravi's email to `ravi.k@approvalflow.test` and add 1 to his `version`, in one update.
<details><summary>Answer</summary>

```js
db.users.updateOne({ name: "Ravi Kumar" }, { $set: { email: "ravi.k@approvalflow.test" }, $inc: { version: 1 } })
db.users.findOne({ name: "Ravi Kumar" }, { _id: 0, email: 1, version: 1 })
```
**Result:** `{ email: 'ravi.k@approvalflow.test', version: 1 }`.
</details>

**Q8.** Soft-delete Asha's DRAFT REQ-2026-000004 (only if it is still a DRAFT and not deleted). Then try the same on her PENDING request 000003. What is different?
<details><summary>Answer</summary>

```js
db.requests.updateOne({ requestNo: "REQ-2026-000004", status: "DRAFT", deleted: false }, { $set: { deleted: true, deletedAt: new Date() } })
db.requests.updateOne({ requestNo: "REQ-2026-000003", status: "DRAFT", deleted: false }, { $set: { deleted: true, deletedAt: new Date() } })
```
**Result:** the first gives `matchedCount: 1`; the second gives `matchedCount: 0`. The filter **is** the rule "only DRAFTs can be deleted": 000003 is PENDING, so nothing matches and nothing changes. The API turns that into 409 NOT_EDITABLE. This is the *guarded update*, explained in [01-crud-cheatsheet.md](01-crud-cheatsheet.md).
</details>

**Practise more:** [exercise/basic-practice.md](../exercise/basic-practice.md) has short exercises with answers on this same data, for CRUD, aggregation, indexes and transactions.

**Next:** the business patterns built from these operators (guarded updates, counters, soft delete), with SQL equivalents: [01-crud-cheatsheet.md](01-crud-cheatsheet.md).
