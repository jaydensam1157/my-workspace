# Stage 2 · Practice Exercises

Reset before you start: `mongosh scripts/00-reset-data.js`. Then open an interactive shell with `mongosh`, and run `use approval_workflow`.
Save your answers in `exercise/answers-<your-name>.js` so you can run them again.

---

## Part A · CRUD (Day 3)

**E1.** List all of Karthik's requests (email `karthik@approvalflow.test`), newest first. Show only `requestNo` and `status`, without `_id`.
_Hint: find the user first, then use `createdBy.userId`._

**E2.** How many PENDING requests are assigned to Meena? Use `countDocuments`, not aggregation.

**E3.** Find the requests whose decision was made by an ADMIN. Show `requestNo` and `decision.reason`.

**E4.** Find the requests that were escalated at some point **and** are now CLOSED.

**E5.** Return page 2 (size 4) of all non-deleted requests, sorted by `createdAt` descending, and print `totalPages`.

**E6.** Change the title of Divya's DRAFT (`REQ-2026-000010`) with a guarded update (owner + DRAFT + not deleted + bump `version` + server `updatedAt`). Then run the _same_ update on her PENDING request `REQ-2026-000009`. Write down both `matchedCount` values and the HTTP error the API would return for the second one.

**E7.** ADMIN deactivates Karthik. Use `findOneAndUpdate` to get the old value, then insert a `USER_STATUS_CHANGED` audit entry with `details: { before: {active: true}, after: {active: false} }`.

---

## Part B · Aggregation (Day 4)

**E8.** For each category: total requests, approved and rejected (based on `decision.outcome`). Sort by total, highest first.

**E9.** For each USER: total requests, the real number of active (PENDING + ESCALATED) requests, and the stored `activeRequestCount`. Should these two ever differ?

**E10.** Average number of hours between `createdAt` and `submittedAt`, per priority. Round to one decimal place.

**E11.** From `audit_logs`: the top 3 users by number of actions in November 2026, with the list of distinct actions each one did.

**E12.** Percentage of submitted requests that breached the SLA, per priority, in the order CRITICAL, HIGH, MEDIUM, LOW.

---

## Part C · Indexing (Day 4; run `scripts/08-explain-performance.js` first)

**E13.** On `requests_perf`, the ADMIN list runs:
`find({ status: "PENDING", priority: { $in: ["HIGH", "CRITICAL"] } }).sort({ createdAt: -1 }).limit(20)`
Drop all indexes, create the one you think is best, and show with `explain("executionStats")` that the plan has no blocking `SORT` and `totalDocsExamined` is about 20.

**E14.** Make this query **covered** (`totalDocsExamined: 0`), changing only the projection and/or the index:
`find({ "assignedReviewer.userId": <some reviewer id>, status: "PENDING" }, { requestNo: 1, "sla.dueAt": 1 })`

---

## Part D · Your own assignment

**E15.** For **your** FSD-xx (from your Stage 1 design template):

1. Write the 3 most important queries in mongosh against a few sample documents you insert yourself.
2. Write the database mechanism for your critical business rule (unique index, partial unique index, conditional `$inc`, guarded update or overlap query) and show it rejecting a violation.
3. Create the indexes from your index plan and show one `explain()` with IXSCAN.
