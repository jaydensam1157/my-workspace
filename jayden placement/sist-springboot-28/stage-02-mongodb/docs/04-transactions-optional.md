# 04 · Transactions (optional)

## Why this project does not need them
The SUBMIT action changes two documents: the user's `activeRequestCount` and the request. Script 05 keeps them correct without a transaction:

1. Reserve a slot with an atomic conditional `$inc` on `users`.
2. Move the request with a guarded `updateOne`.
3. If step 2 matched nothing, undo step 1 with `$inc: -1` (a **compensating** update).

Each step is atomic on its own, and the final consistency check (script 06, query 6.13) proves the counters stay right. This works on any MongoDB, including a plain local `mongod`.

## When a transaction is worth it
- Many documents must change together and an undo step would be complicated.
- The FSD-12 / FSD-19 style "no overlapping bookings" rule: read the overlaps and insert the booking in one transaction, so a second booking cannot slip in between.

## Requirement: a replica set
Transactions need a replica set. MongoDB Atlas always has one. A default local `mongod` does not, so you get:
`Transaction numbers are only allowed on a replica set member or mongos`

To try locally, start a one-node replica set (stop your normal mongod first):

```bash
mongod --dbpath ~/data/rs0 --replSet rs0 --port 27017
```

```bash
mongosh --eval 'rs.initiate()'
```

## Live demo in mongosh

Needs a replica set (see above). Check with `rs.status().ok` → `1`. Reset first, then `use approval_workflow`.

**T1 · Define the SUBMIT transaction.** *For:* both writes of SUBMIT (reserve a slot on the user, move the request to PENDING) succeed together or not at all. Paste this once:
```js
function submitInTx(userId, requestNo) {
  const session = db.getMongo().startSession();
  try {
    session.withTransaction(() => {
      const users = session.getDatabase("approval_workflow").users;
      const requests = session.getDatabase("approval_workflow").requests;

      // write 1: reserve a slot (limit = 1 active request)
      const slot = users.updateOne({ _id: userId, active: true, activeRequestCount: { $lt: 1 } }, { $inc: { activeRequestCount: 1 } });
      if (slot.modifiedCount === 0) throw new Error("ACTIVE_REQUEST_LIMIT");

      // write 2: move the caller's own DRAFT to PENDING
      const moved = requests.updateOne(
        { requestNo, "createdBy.userId": userId, status: "DRAFT", deleted: false },
        { $set: { status: "PENDING", submittedAt: new Date() }, $inc: { version: 1 } });
      if (moved.modifiedCount === 0) throw new Error("INVALID_TRANSITION");   // rolls back write 1 too
    });
    return "SUBMITTED " + requestNo;
  } catch (e) {
    return "REJECTED: " + e.message;
  } finally {
    session.endSession();
  }
}
```

**T2 · Limit reached.** *For:* Asha already has a PENDING request, so her DRAFT cannot be submitted.
```js
submitInTx(ObjectId("6744b0a1f1a2b3c4d5e6f004"), "REQ-2026-000004")
db.users.findOne({ name: "Asha Nair" }, { _id: 0, activeRequestCount: 1 })
```
**Expect:** `REJECTED: ACTIVE_REQUEST_LIMIT`; her counter is still `1`.

**T3 · The rollback.** *For:* seeing write 1 undone. Write 1 succeeds for Suresh (counter 0 → 1), then write 2 fails (REQ-2026-000003 is not his DRAFT), so the whole transaction is rolled back.
```js
db.users.updateOne({ name: "Suresh Babu" }, { $set: { active: true } })   // let him log in for the demo
submitInTx(ObjectId("6744b0a1f1a2b3c4d5e6f007"), "REQ-2026-000003")
db.users.findOne({ name: "Suresh Babu" }, { _id: 0, activeRequestCount: 1 })
```
**Expect:** `REJECTED: INVALID_TRANSITION`, and Suresh's `activeRequestCount` is still `0`. Without the transaction it would be stuck at `1` (that is why script 05 needs a compensating `$inc: -1`).

**T4 · Success.** *For:* both writes committed together.
```js
db.requests.insertOne({ requestNo: "REQ-2026-000099", title: "Monitor for home office", category: "IT", priority: "LOW",
  status: "DRAFT", deleted: false, createdBy: { userId: ObjectId("6744b0a1f1a2b3c4d5e6f007"), name: "Suresh Babu" },
  createdAt: new Date(), updatedAt: new Date(), version: 0 })
submitInTx(ObjectId("6744b0a1f1a2b3c4d5e6f007"), "REQ-2026-000099")
db.users.findOne({ name: "Suresh Babu" }, { _id: 0, activeRequestCount: 1 })
db.requests.findOne({ requestNo: "REQ-2026-000099" }, { _id: 0, status: 1 })
```
**Expect:** `SUBMITTED REQ-2026-000099`, counter `1`, status `PENDING`.

In Spring (Stage 6, optional): a `MongoTransactionManager` bean plus `@Transactional` on the service method.
