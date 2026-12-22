# How MediQ prevents double-booking

**The rule:** a doctor never has two active appointments (`PENDING_PAYMENT` or `CONFIRMED`) whose times overlap.

## The problem

The obvious code checks that the slot is free and then inserts the appointment. Two requests can both run the check before
either inserts, so both see a free slot and both book it. A Java `synchronized` block does not solve this, because it
only works inside one running copy of the backend.

## The solution: three layers

All three are in `AppointmentService.book`, inside one transaction. `reschedule` uses the same three.

| Layer | What it does | What it is for |
|---|---|---|
| 1. Doctor lock: `pg_advisory_xact_lock(doctorId)` | Bookings for the same doctor run one after another. Released when the transaction ends | Losers get a clean `409` instead of a deadlock error |
| 2. Slot check: `findFreeSlotStartingAt` | Rebuilds the day's slots from the weekly hours, minus leave and active appointments | Rejects times outside working hours, and gives a clear message |
| 3. Exclusion constraint in PostgreSQL | Rejects any row whose time overlaps another active appointment of that doctor | **The guarantee.** It applies to every writer, whatever the code does |

```sql
CONSTRAINT ex_appointments_no_overlap EXCLUDE USING gist (
    doctor_id WITH =,
    tstzrange(start_at, end_at, '[)') WITH &&
) WHERE (status IN ('PENDING_PAYMENT', 'CONFIRMED'))
```

Read it as: no two rows may have the same doctor **and** overlapping times, counting only active appointments.

* `[)` includes the start and excludes the end, so 10:00–10:30 and 10:30–11:00 do not overlap.
* The `WHERE` part is why a cancelled or expired appointment frees its slot without any clean-up.
* `btree_gist` is the PostgreSQL extension that lets one GiST index handle both `=` on a number and `&&` on a range.

```mermaid
sequenceDiagram
    participant A as Patient A
    participant B as Patient B
    participant S as AppointmentService
    participant DB as PostgreSQL
    A->>S: book 10:00
    B->>S: book 10:00
    S->>DB: A: lock doctor
    S->>DB: B: lock doctor (waits)
    S->>DB: A: slot free? yes
    S->>DB: A: INSERT, constraint checked
    S->>DB: A: COMMIT, lock released
    S-->>A: 201 PENDING_PAYMENT
    DB-->>S: B: lock granted
    S->>DB: B: slot free? no
    S-->>B: 409 SLOT_UNAVAILABLE
```

## What each layer does, measured

On 22 December 2026 a scratch copy of the backend ran with the lock and the constraint switched on and off. In each of 40 rounds,
12 patients booked the same slot at the same moment (480 attempts per row; PostgreSQL 16, one backend instance).

| Constraint | Lock | Rounds with a double booking | Outcomes |
|---|---|---|---|
| on | on (**the real code**) | **0 of 40** | 40 booked, 440 answered `SLOT_UNAVAILABLE` |
| on | off | 0 of 40 | 40 booked, 429 `SLOT_UNAVAILABLE`, 11 failed with `deadlock detected` |
| off | on | 0 of 40 | 40 booked, 440 `SLOT_UNAVAILABLE` |
| off | off | **40 of 40** | 461 booked, up to 12 for one slot |

* **The slot check alone is not enough.** With only that layer, every round double-booked.
* **The constraint alone is correct but not tidy.** Two inserts can each wait for the other. PostgreSQL ends the deadlock by
  cancelling one, which the user would see as a server error.
* **The lock alone also passed, but only because every booking in the test took it.** A lock protects nothing from code that
  forgets it, such as a new endpoint or a manual SQL insert. The constraint cannot be forgotten.

The experiment is not part of the repository. The permanent tests are in
[`ConcurrentBookingIT`](../backend/src/test/java/com/mediq/appointment/ConcurrentBookingIT.java): 12 simultaneous bookings
give exactly one success, and a direct SQL insert of an overlapping appointment is refused.

## Details that matter

* **Isolation level.** MediQ uses PostgreSQL's default, `READ COMMITTED`: each statement sees what was committed before it
  started. So the slot check, which runs after the lock is granted, sees the winner's appointment. Under `REPEATABLE READ` it could
  still see the old state, and only the constraint would stop the second booking.
* **`saveAndFlush`, not `save`.** The flush runs the SQL inside the `try` block, so a constraint violation
  can be turned into a `409`.
* **Several backend instances.** Both the lock and the constraint live in the database, so they work across instances.
* **Unpaid holds.** A booking holds the slot for 15 minutes. `AppointmentExpiryJob` then marks it `EXPIRED`. It locks and
  re-checks each row first, because a payment may have just confirmed it.
* **Late payments.** Money that arrives after the hold expired never takes the slot back. It is refunded.

## Alternatives considered

| Option | Why not |
|---|---|
| `UNIQUE (doctor_id, start_at)` | Misses overlaps between different lengths, such as 10:00–10:30 and 10:15–11:00 |
| A table of slots with `SELECT ... FOR UPDATE` | Works, but slots must be generated ahead and rebuilt whenever a doctor changes their hours |
| `SERIALIZABLE` isolation | Correct, but every booking then needs retry code for serialization failures |
| A lock in Redis | One more server, and it can expire while the booking is still running |

## Known gap

Adding leave or changing weekly hours does not take the doctor lock. A booking made at the same moment as new leave can therefore
end up inside it. That is the same result as leave added a second later: existing appointments stay, and the
doctor or an admin cancels them. It never causes a double booking.

Decisions: ADR-002 and ADR-022 in [DECISIONS.md](../DECISIONS.md).
