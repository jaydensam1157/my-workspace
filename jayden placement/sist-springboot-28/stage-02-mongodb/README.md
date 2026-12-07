# Stage 2 · MongoDB: CRUD, Aggregation, Indexing

**Course:** Java Full Stack (Spring Boot · MongoDB · React), see [../ROADMAP.md](../ROADMAP.md)
**Days:** D3–D4 · **Builds on:** Stage 1 design (collections, rules BR-01…BR-14, index plan I-1…I-13)
**Tools:** MongoDB 7.0+ · mongosh 2.x · MongoDB Compass (optional, to look at the data)

---

## Learning goals

By the end of this stage you can:

1. Load the sample data and reset it whenever you break something.
2. Write CRUD queries with operators, nested fields, arrays, projection, sort and pagination.
3. Enforce a business rule **inside one update** (the guarded update) instead of read-then-write.
4. Use atomic patterns: counters, conditional `$inc` for limits, optimistic locking, compensation.
5. Build reports and role-scoped dashboards with the aggregation pipeline.
6. Create unique, compound, text, TTL and partial indexes, and prove they work with `explain()`.
7. Add a `$jsonSchema` validator as the database's last line of defence.

## What is in this folder

```
stage-02-mongodb-crud-aggregation-indexing/
├── README.md                     ← this lab sheet
├── data/                         sample data from Stage 1 (Extended JSON)
├── scripts/
│   ├── 00-reset-data.js          drop and reload the database
│   ├── 01-create.js              insertOne/insertMany, counter, ordered vs unordered
│   ├── 02-read.js                filters, arrays, projection, pagination, dynamic filters
│   ├── 03-update.js              guarded updates, operators, upsert, arrays
│   ├── 04-delete.js              soft delete vs hard delete
│   ├── 05-atomic-patterns.js     submit with limit, optimistic locking, escalation, close/archive
│   ├── 06-aggregation.js         dashboards, $facet, $lookup, $unwind, reports
│   ├── 07-indexes.js             the Stage 1 index plan + unique/text/TTL/partial demos
│   ├── 08-explain-performance.js 50,000 documents: COLLSCAN vs IXSCAN, ESR, covered queries
│   └── 09-schema-validation.js   $jsonSchema validators
├── docs/
│   ├── collections-diagram.md    the 6 collections, embedded parts and references, as an ER-style diagram
│   ├── 00-crud-basics.md         START HERE: CRUD syntax and every operator, one at a time, on the sample data
│   ├── 01-crud-cheatsheet.md     syntax + 35 live CRUD queries (purpose, Compass filter, expected result)
│   ├── 02-aggregation-guide.md   syntax + 14 live pipelines
│   ├── 03-indexing-and-explain.md ESR, explain() + 12 live index demos (13 docs and 50,000 docs)
│   └── 04-transactions-optional.md when you need them + a live 4-step transaction demo
├── exercise/
│   ├── basic-practice.md         32 short exercises with answers: CRUD, aggregation, indexes, transactions
│   └── practice.md               15 exercises on the approval data + "apply to your FSD-xx"
├── TRAINER-NOTES.md              timing, prompts, common mistakes (remove before sharing)
├── TRAINER-ANSWERS.md            exercise answers as paste-one-at-a-time queries for a live demo (remove before sharing)
└── TRAINER-SOLUTIONS.js          the same answers as one runnable script (remove before sharing)
```

---

## Setup (once)

1. Start MongoDB: `brew services start mongodb-community@7.0` on macOS, or start the MongoDB service on Windows.
2. Check that the shell connects:

```bash
mongosh --eval 'db.runCommand({ ping: 1 })'
```

3. From **this folder**, load the data:

```bash
mongosh scripts/00-reset-data.js
```

You should see 7 users, 13 requests, 61 audit_logs, 1 workflow_config, 1 counters.

**Using Atlas instead of a local MongoDB?** Put the connection string first: `mongosh "mongodb+srv://..." scripts/00-reset-data.js`. Every script switches to the `approval_workflow` database itself.

**Run each script on fresh data.** Scripts 01–07 and 09 change data, so reset before each one:

```bash
mongosh scripts/00-reset-data.js && mongosh scripts/05-atomic-patterns.js
```

Script 08 uses its own `requests_perf` collection and needs no reset.

**Live demo without scripts.** Every doc in `docs/` has a *Live demo* part: complete queries to paste into mongosh or the Compass shell (`>_ MONGOSH`), each with what it is for and the result to expect. Use them to teach each operator live; use the scripts to replay a whole topic at once.

---

## Lab steps

### Day 3: CRUD and atomic patterns

| Step | Do this | Script / doc |
|---|---|---|
| 0 | New to MongoDB? Work through [00-crud-basics](docs/00-crud-basics.md) and Part A of [basic-practice](exercise/basic-practice.md) first (about 90 minutes). | docs/00 |
| 1 | Reset the data, then open it in Compass and look at one request with its `history` array. | `00` |
| 2 | Run `01`. Note why the request number comes from `findOneAndUpdate` and not from `countDocuments() + 1`. | `01` |
| 3 | Run `02` section by section. Type at least five of the queries yourself in an interactive `mongosh`. | `02`, [cheat sheet](docs/01-crud-cheatsheet.md) |
| 4 | In `02`, explain 2.9: why do `{decision: null}` and `{decision: {$exists: false}}` give different counts? | `02` |
| 5 | Run `03`. In 3.1 and 3.2, the filter *is* the business rule. Say which rule each filter field enforces. | `03` |
| 6 | Run `04`. Why does deleting a DRAFT use `updateOne`? | `04` |
| 7 | Run `05` and follow each `submit()` call. Draw the three steps (reserve slot → transition → compensate) on paper. | `05` |
| 8 | In `05`, explain the two-tab scenario: which field made the second click fail? | `05` |
| 9 | Exercises E1–E7. | [practice](exercise/practice.md) |

### Day 4: Aggregation and indexing

| Step | Do this | Script / doc |
|---|---|---|
| 9b | Basic practice Parts B–D (aggregation, indexes, transactions), as a warm-up. | [basic-practice](exercise/basic-practice.md) |
| 10 | Run `06`. For 6.1–6.3, write the SQL first, then compare. | `06`, [aggregation guide](docs/02-aggregation-guide.md) |
| 11 | Study 6.4: one pipeline, three roles. Only the first `$match` changes. This becomes `GET /api/dashboard/stats`. | `06` |
| 12 | Study 6.7: why does it start from `users` and not from `requests`? | `06` |
| 13 | Run `07`. Find each index from the Stage 1 index plan in the output. | `07` |
| 14 | Run `07`, wait 60 seconds, then check `db.revoked_tokens.find()` (TTL). | `07` |
| 15 | Run `08`. For each block, read the plan line and the four numbers aloud. | `08`, [indexing guide](docs/03-indexing-and-explain.md) |
| 16 | Run `09` and read which rule rejected each bad document. | `09` |
| 17 | Exercises E8–E15. | [practice](exercise/practice.md) |

---

## Key ideas to remember

- **The guarded update.** Put *all* the conditions in the filter and *all* the changes in one update. `matchedCount === 0` means a rule failed. Read-then-write has a gap where a second request can slip in.
- **Conditional `$inc` for limits.** `updateOne({_id, count: {$lt: max}}, {$inc: {count: 1}})` is a limit check with no race: the same pattern works for seats, stock, quota and capacity.
- **`version` for optimistic locking.** Two people editing the same document: the second save fails instead of silently overwriting.
- **Server time.** Every date comes from the server. The scripts use a fixed `NOW` only so the demo gives the same output every day; Spring uses an injected `Clock`.
- **Aggregation = `$match` first.** Scope by role in the first stage; only stages before the first `$group` can use indexes.
- **Index from the queries, in ESR order, and measure with `explain()`.** Every index costs on writes.
- **Each rule needs the right tool.** Unique index (duplicates), partial index (fixed one-active), conditional update (limits, transitions), validator (shape), privileges (append-only).

---

## Exit checklist

- [ ] Can reset the data and run any script
- [ ] Can write a guarded update and explain `matchedCount === 0`
- [ ] Can explain the three steps of SUBMIT, including compensation
- [ ] Can write a `$group` + `$project` + `$sort` report and a `$facet` dashboard
- [ ] Can create the Stage 1 indexes and show IXSCAN with no SORT for "my requests"
- [ ] Can explain ESR and a covered query with numbers from `explain()`
- [ ] Exercises E1–E14 done; E15 done for **your** FSD-xx

---

## Next: Stage 3 · Spring Boot CRUD (in-memory)

The same request CRUD as a REST API: layered project, common response envelope, custom exceptions, centralized error handling, Bean Validation and Swagger. Storage is a temporary in-memory map; Stage 4 replaces it with MongoDB and reuses the queries from this stage.

**Install before Day 5:** JDK 21, Maven 3.9+ (or use the project's wrapper), IntelliJ IDEA or VS Code with Java extensions, Postman.
