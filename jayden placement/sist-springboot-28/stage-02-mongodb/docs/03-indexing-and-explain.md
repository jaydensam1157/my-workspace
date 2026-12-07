# 03 · Indexing and `explain()`

## What an index is
A sorted copy of one or more fields, each entry pointing to its document. Without one, MongoDB reads **every** document (COLLSCAN). With the right one, it jumps to the matching range (IXSCAN) and reads only what it returns.

## Index types in this project
| Type | Example | Purpose |
|---|---|---|
| Single field | `{ at: -1 }` | latest audit entries |
| Compound | `{ "createdBy.userId": 1, status: 1, createdAt: -1 }` | "my requests" filtered by status, newest first |
| Unique | `{ email: 1 }, { unique: true }` | BR-13; duplicate insert → error 11000 |
| Compound unique | `{ pollId: 1, userId: 1 }, { unique: true }` | one vote per user per poll |
| Partial unique | `{ "createdBy.userId": 1 }`, `unique` + `partialFilterExpression` | one *active* request per user (fixed limit) |
| Text | `{ title: "text", description: "text" }` | keyword search with relevance score |
| TTL | `{ expiresAt: 1 }, { expireAfterSeconds: 0 }` | auto-delete expired revoked tokens |

## The ESR rule for compound indexes
Order the fields: **E**quality → **S**ort → **R**ange.

| Query | Fields by role | Index |
|---|---|---|
| owner = X, status = PENDING, sort createdAt desc | E: owner, status · S: createdAt | `{ owner: 1, status: 1, createdAt: -1 }` |
| reviewer = X, status = PENDING, sort dueAt asc | E: reviewer, status · S: dueAt | `{ reviewer: 1, status: 1, "sla.dueAt": 1 }` |
| status = PENDING, dueAt < now | E: status · R: dueAt | `{ status: 1, "sla.dueAt": 1 }` |
| reviewer = X, dueAt < D, sort createdAt desc | E: reviewer · S: createdAt · R: dueAt | `{ reviewer: 1, createdAt: -1, "sla.dueAt": 1 }` |

**Prefix rule:** an index on `{a, b, c}` also serves queries on `{a}` and `{a, b}`, but not on `{b}` or `{c}` alone. Put the field that appears in the most queries first.

## Reading `explain("executionStats")`
```js
db.requests.find({...}).sort({...}).limit(10).explain("executionStats")
```
| Look at | Good | Bad |
|---|---|---|
| winning plan stages | `IXSCAN` → `FETCH` (→ `LIMIT`) | `COLLSCAN`; a `SORT` stage |
| `nReturned` vs `totalKeysExamined` | about equal | keys ≫ returned (index not selective) |
| `nReturned` vs `totalDocsExamined` | about equal, or 0 (covered) | docs ≫ returned |
| `executionTimeMillis` | small, and stays small as data grows | grows with collection size |

Script 08 prints these numbers in one line per query.

### What each stage means
| Stage | Meaning |
|---|---|
| `COLLSCAN` | read the whole collection |
| `IXSCAN` | walked an index range |
| `FETCH` | loaded the documents the index pointed to |
| `SORT` | sorted in memory: the index order does not match the sort |
| `SORT_MERGE` | merged several index ranges that are each already sorted (fine) |
| `PROJECTION_COVERED` | answered from the index alone: no documents read |
| `LIMIT` | stopped early |

## Results on 50,000 documents (from script 08)
| Index | Plan | Keys | Docs | Returned |
|---|---|---|---|---|
| none | SORT ← COLLSCAN | 0 | 50,000 | 10 |
| `{ status: 1 }` | SORT ← FETCH ← IXSCAN | ~14,900 | ~14,900 | 10 |
| `{ owner, status, createdAt }` (ESR) | LIMIT ← FETCH ← SORT_MERGE ← IXSCAN | 11 | 10 | 10 |

Exact numbers vary slightly by MongoDB version. The pattern does not.


---

# Live demo queries

**Reset first** (`mongosh scripts/00-reset-data.js`), then `use approval_workflow`. The reset leaves only the `_id` indexes, so you can watch each index make a difference. Run I1 to I9 in order.

**In Compass:** the **Indexes** tab of a collection lists, creates and drops indexes. In the **Documents** tab, type the Filter/Sort and click **Explain** to see the plan as a diagram (look for the `COLLSCAN` or `IXSCAN` box and the "documents examined" number).

**Paste this helper once per shell session.** It prints one line per `explain()` instead of a page of JSON:
```js
const planOf = (e) => { const out = []; const walk = (n) => { if (!n || typeof n !== "object") return; if (n.stage) out.push(n.indexName ? n.stage + "(" + n.indexName + ")" : n.stage); [n.queryPlan, n.inputStage].forEach(walk); (n.inputStages || []).forEach(walk); }; walk(e.queryPlanner.winningPlan); const s = e.executionStats; return { plan: out.join(" <- "), returned: s.nReturned, keysExamined: s.totalKeysExamined, docsExamined: s.totalDocsExamined }; };
```

**I1 · Before any index: COLLSCAN.** *For:* seeing the problem. "Asha's PENDING requests, newest first" reads the whole collection and sorts in memory.
```js
planOf(db.requests.find({ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004"), status: "PENDING" }).sort({ createdAt: -1 }).explain("executionStats"))
```
**Expect:** `plan: 'SORT <- COLLSCAN'`, `returned: 1`, `docsExamined: 13` (every document was read to return one).

**I2 · Compound index in ESR order.** *For:* the "My requests" screen (index I-4). Equality fields first (owner, status), then the sort field (createdAt).
```js
db.requests.createIndex({ "createdBy.userId": 1, status: 1, createdAt: -1 }, { name: "ix_requests_owner_status_created" })
planOf(db.requests.find({ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004"), status: "PENDING" }).sort({ createdAt: -1 }).explain("executionStats"))
```
**Expect:** `plan: 'FETCH <- IXSCAN(ix_requests_owner_status_created)'`, `keysExamined: 1`, `docsExamined: 1`. No `SORT`: the index is already in the right order.

**I3 · The prefix rule.** *For:* knowing which queries an index can serve. `{owner, status, createdAt}` helps a query on `owner` alone, but not on `status` alone.
```js
planOf(db.requests.find({ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004") }).explain("executionStats"))
planOf(db.requests.find({ status: "PENDING" }).explain("executionStats"))
```
**Expect:** the first uses `IXSCAN(ix_requests_owner_status_created)`; the second is `COLLSCAN` (status is not the first field).

**I4 · Unique index.** *For:* BR-13, "one account per email". The database refuses the duplicate even if the Java check is forgotten.
```js
db.users.createIndex({ email: 1 }, { unique: true, name: "uk_users_email" })
db.users.insertOne({ name: "Asha Again", email: "asha@approvalflow.test", role: "USER", active: true })
```
**Expect:** `E11000 duplicate key error ... index: uk_users_email dup key: { email: "asha@approvalflow.test" }`. (Spring turns this into 409 in Stage 4.)

**I5 · Compound unique index.** *For:* "one vote per user per poll" (the FSD-13 pattern). The *pair* must be unique, not each field.
```js
db.demo_votes.createIndex({ pollId: 1, userId: 1 }, { unique: true, name: "uk_vote_poll_user" })
db.demo_votes.insertOne({ pollId: "P1", userId: "asha", option: "A" })
db.demo_votes.insertOne({ pollId: "P2", userId: "asha", option: "B" })   // other poll: fine
db.demo_votes.insertOne({ pollId: "P1", userId: "asha", option: "C" })   // same poll again: rejected
db.demo_votes.drop()
```
**Expect:** the first two succeed, the third fails with `E11000`.

**I6 · Partial unique index.** *For:* a **fixed** rule "only one active request per user". Only PENDING/ESCALATED documents are in the index, so DRAFTs and CLOSED requests never clash. We use a copy so the real collection stays as designed.
```js
db.requests.aggregate([{ $out: "requests_fixed_limit" }])
db.requests_fixed_limit.createIndex(
  { "createdBy.userId": 1 },
  { unique: true, name: "uk_one_active_request_per_user",
    partialFilterExpression: { status: { $in: ["PENDING", "ESCALATED"] } } }
)
// Asha already has REQ-2026-000003 PENDING, so submitting her DRAFT must fail:
db.requests_fixed_limit.updateOne({ requestNo: "REQ-2026-000004" }, { $set: { status: "PENDING" } })
// Editing the DRAFT is still fine:
db.requests_fixed_limit.updateOne({ requestNo: "REQ-2026-000004" }, { $set: { title: "Edits to a DRAFT are fine" } })
db.requests_fixed_limit.drop()
```
**Expect:** the submit fails with `E11000 ... uk_one_active_request_per_user`; the edit returns `modifiedCount: 1`.

**I7 · Text index and `$text` search.** *For:* the keyword search box, ranked by relevance. A title match counts 3 times as much as a description match.
```js
db.requests.createIndex(
  { title: "text", description: "text" },
  { name: "tx_requests_title_description", weights: { title: 3, description: 1 } }
)
db.requests.find(
  { $text: { $search: "laptop training" } },
  { _id: 0, requestNo: 1, title: 1, score: { $meta: "textScore" } }
).sort({ score: { $meta: "textScore" } })
```
**Expect:** 2 results, the best match first: 000003 "New laptop for data team" (laptop in the title, training in the description) and 000010 "Training budget for cloud certification". Plural/singular forms match too ("laptops" finds "laptop").

**I8 · TTL index.** *For:* revoked login tokens that delete themselves when they expire (Stage 5 logout).
```js
db.revoked_tokens.createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0, name: "ttl_revoked_expiresAt" })
db.revoked_tokens.insertMany([
  { jti: "demo-expired", revokedAt: new Date(), expiresAt: new Date(Date.now() - 1000) },
  { jti: "demo-valid",   revokedAt: new Date(), expiresAt: new Date(Date.now() + 3600 * 1000) }
])
db.revoked_tokens.find({}, { _id: 0, jti: 1 })
```
**Expect:** both tokens now. Wait about 60 seconds (the TTL monitor runs once a minute) and run the last line again: only `demo-valid` is left.

**I9 · List, hide and measure indexes.** *For:* finding indexes nobody uses (they only slow down writes).
```js
db.requests.getIndexes().map(i => i.name)
db.requests.hideIndex("ix_requests_owner_status_created")
planOf(db.requests.find({ "createdBy.userId": ObjectId("6744b0a1f1a2b3c4d5e6f004"), status: "PENDING" }).sort({ createdAt: -1 }).explain("executionStats"))
db.requests.unhideIndex("ix_requests_owner_status_created")
db.requests.aggregate([{ $indexStats: {} }, { $project: { _id: 0, name: 1, ops: "$accesses.ops" } }])
```
**Expect:** the names list shows `_id_`, `ix_requests_owner_status_created`, `tx_requests_title_description`. While hidden, the plan goes back to `SORT <- COLLSCAN`. `$indexStats` shows how many times each index was used since it was created or the server started (`ops`).

## Live demo on 50,000 documents

Run `mongosh scripts/08-explain-performance.js` once: it fills `requests_perf`. Then, in the shell (with `planOf` pasted):

**P1 · ESR in numbers.** *For:* proving the right index turns "read 50,000" into "read 10".
```js
const someUser = db.requests_perf.findOne().createdBy.userId;
db.requests_perf.dropIndexes();
planOf(db.requests_perf.find({ "createdBy.userId": someUser, status: "PENDING" }).sort({ createdAt: -1 }).limit(10).explain("executionStats"))
db.requests_perf.createIndex({ status: 1 }, { name: "ix_status" });
planOf(db.requests_perf.find({ "createdBy.userId": someUser, status: "PENDING" }).sort({ createdAt: -1 }).limit(10).explain("executionStats"))
db.requests_perf.createIndex({ "createdBy.userId": 1, status: 1, createdAt: -1 }, { name: "ix_owner_status_created" });
planOf(db.requests_perf.find({ "createdBy.userId": someUser, status: "PENDING" }).sort({ createdAt: -1 }).limit(10).explain("executionStats"))
```
**Expect** (all three return 10):

| Index | plan | keysExamined | docsExamined |
|---|---|---|---|
| none | `SORT <- COLLSCAN` | 0 | 50,000 |
| `ix_status` | `SORT <- FETCH <- IXSCAN(ix_status)` | ~10,000 | ~10,000 |
| ESR `ix_owner_status_created` | `LIMIT <- FETCH <- IXSCAN(...)` | 10 | 10 |

**P2 · Covered query.** *For:* a list that is answered from the index alone. The projection asks only for indexed fields and hides `_id`.
```js
planOf(db.requests_perf.find({ "createdBy.userId": someUser, status: "PENDING" }, { _id: 0, status: 1, createdAt: 1 }).explain("executionStats"))
```
**Expect:** `plan: 'PROJECTION_COVERED <- IXSCAN(ix_owner_status_created)'` and `docsExamined: 0`: no document was read.

**P3 · Regex and indexes.** *For:* knowing when a search box can use an index.
```js
db.requests_perf.createIndex({ requestNo: 1 }, { unique: true, name: "uk_requestNo" });
planOf(db.requests_perf.find({ requestNo: /^PERF-0123/ }).explain("executionStats"))
planOf(db.requests_perf.find({ requestNo: /0123/i }).explain("executionStats"))
```
**Expect:** the prefix regex examines about 100 keys for 100 results; the `/0123/i` regex examines all 50,000 keys (it still uses the index, but walks every entry).

---

## The cost of indexes
- Every insert, update and delete must update **every** index on the collection (script 8.7: about twice as slow with 7 indexes).
- Indexes use RAM. If the indexes do not fit in memory, everything slows down.
- Find unused indexes with `db.requests.aggregate([{ $indexStats: {} }])`, and test removing one with `hideIndex()` before you `dropIndex()`.

## Things that cannot use an index well
- `$regex` with `i`, or not anchored with `^` (it scans every key).
- `$ne`, `$nin` and `$not` (they match almost everything).
- `$expr` comparing two fields of the same document.
- A sort on a field that is not in the index, or in a different order.
