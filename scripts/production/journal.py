"""Append-only rehearsal journal. Every state-changing decision runs under BEGIN IMMEDIATE."""

import csv
import json
import sqlite3
import time
from contextlib import contextmanager
from decimal import Decimal
from pathlib import Path
from .model import amount, decimalstr, need, identity, union_frames


class Journal:
    def __init__(self, path):
        self.db = sqlite3.connect(path, timeout=12, isolation_level=None)
        self.db.executescript("""
        CREATE TABLE IF NOT EXISTS events(seq INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, body TEXT NOT NULL);
        CREATE TRIGGER IF NOT EXISTS immutable_update BEFORE UPDATE ON events BEGIN SELECT RAISE(ABORT,'append only'); END;
        CREATE TRIGGER IF NOT EXISTS immutable_delete BEFORE DELETE ON events BEGIN SELECT RAISE(ABORT,'append only'); END;
        """)

    def close(self):
        self.db.close()

    @contextmanager
    def transaction(self):
        self.db.execute("BEGIN IMMEDIATE")
        try:
            yield
        except BaseException:
            self.db.rollback()
            raise
        else:
            self.db.commit()

    def rows(self):
        return [
            (seq, i, k, json.loads(b))
            for seq, i, k, b in self.db.execute(
                "SELECT seq,id,kind,body FROM events ORDER BY seq"
            )
        ]

    def put(self, id, kind, obj):
        need(self.db.in_transaction, "Journal writes require a transaction")
        need(
            obj.get("simulation") is True
            and obj.get("account")
            and obj.get("workspace"),
            "Simulation scope required",
        )
        need("localEntry" not in obj, "Journal metadata is assigned on first receipt")
        row = self.db.execute(
            "SELECT kind,body FROM events WHERE id=?", (id,)
        ).fetchone()
        if row:
            previous = json.loads(row[1])
            previous.pop("localEntry", None)
            need(row[0] == kind and previous == obj, "Conflicting duplicate event")
            return False
        provenance = dict(
            recorded=int(time.time()),
            source=obj.get("evidence", obj.get("source", "Local rehearsal")),
            confidence=obj.get("confidence", "simulated"),
        )
        data = json.dumps(
            dict(obj, localEntry=provenance),
            sort_keys=True,
            separators=(",", ":"),
            allow_nan=False,
        )
        self.db.execute(
            "INSERT INTO events(id,kind,body) VALUES(?,?,?)", (id, kind, data)
        )
        return True

    def append(self, id, kind, scope, **fields):
        with self.transaction():
            return self.put(id, kind, dict(scope, **fields))

    def lookup(self, id, kind):
        row = self.db.execute(
            "SELECT kind,body FROM events WHERE id=?", (id,)
        ).fetchone()
        need(row and row[0] == kind, "Missing or wrong journal event")
        return json.loads(row[1])

    def reservation(self, job):
        return self.lookup("reserve:" + job, "reserve")

    @staticmethod
    def scoped(a, b):
        return all(a[k] == b[k] for k in ("account", "workspace", "period", "unit"))

    def view(self, scope):
        rows = [r for r in self.rows() if self.scoped(r[3], scope)]
        balance = None
        gross = Decimal(0)
        refunds = Decimal(0)
        held = {}
        used = {}
        unresolved = {}
        discrepancy = Decimal(0)
        other = Decimal(0)
        for seq, i, k, b in rows:
            val = amount(b.get("amount", "0"), True)
            job = b.get("job")
            if k == "snapshot":
                discrepancy = (val - balance) if balance is not None else Decimal(0)
                balance = val
            elif k in ("topup", "outside", "adjust", "refund", "charge"):
                delta = -val if k in ("outside", "charge") else val
                if balance is not None:
                    balance += delta
                if k == "charge":
                    gross += val
                    held.pop(job, None)
                    unresolved.pop(job, None)
                if k == "refund":
                    refunds += val
            elif k == "allocation":
                other = val
            elif k == "reserve":
                held[job] = val
            elif k == "settle-zero":
                held.pop(job, None)
                unresolved.pop(job, None)
            elif k == "uncertain":
                unresolved[job] = b["reason"]
            elif k == "resolve":
                held.pop(job, None)
                unresolved.pop(job, None)
            elif k == "counter-use":
                used[b["counter"]] = used.get(b["counter"], 0) + 1
            elif k == "reconciliation":
                discrepancy = Decimal(0)
        reserved = sum(held.values(), Decimal(0))
        return dict(
            balance=balance,
            gross=gross,
            refunds=refunds,
            held=held,
            unresolved=unresolved,
            discrepancy=discrepancy,
            allocated=other,
            available=None if balance is None else balance - reserved - other,
            used=used,
        )

    def quote(
        self, id, scope, plan, price, now, expires, billing="paid", ceiling=False
    ):
        need(
            plan["route"] in ("cli", "plugin", "website", "direct-kling", "prepaid-api")
            and expires > now,
            "Invalid quote",
        )
        self.append(
            id,
            "quote",
            scope,
            plan=plan,
            price=decimalstr(amount(price)),
            observed=now,
            expires=expires,
            billing=billing,
            enforceableZero=ceiling,
        )

    def authorize(
        self, id, scope, quote, job, max_job, max_period, expires, editorial, transmit
    ):
        q = self.lookup(quote, "quote")
        need(
            self.scoped(q, scope) and editorial and transmit,
            "Independent editorial and transfer decisions required",
        )
        self.append(
            id,
            "authorization",
            scope,
            quote=quote,
            job=job,
            fingerprint=identity(q["plan"]),
            maxJob=decimalstr(amount(max_job)),
            maxPeriod=decimalstr(amount(max_period)),
            expires=expires,
            attempts=1,
            editorial=editorial,
            transmit=transmit,
        )

    def check(self, a, q, scope, plan, now, zero, entitlement):
        need(
            self.scoped(a, scope)
            and self.scoped(q, scope)
            and q["observed"] <= now < min(q["expires"], a["expires"]),
            "Expired or mismatched authorization",
        )
        need(
            a["fingerprint"] == identity(plan)
            and q["plan"] == plan
            and a["attempts"] == 1,
            "Settings or outgoing bytes changed",
        )
        price = amount(q["price"])
        need(price <= amount(a["maxJob"]), "Per-attempt ceiling exceeded")
        if zero or q["billing"] == "entitlement":
            need(
                price == 0
                and amount(a["maxJob"]) == 0
                and q["billing"] == "entitlement"
                and q["enforceableZero"]
                and entitlement
                and entitlement["active"]
                and now < entitlement["expires"]
                and entitlement["fingerprint"] == identity(plan)
                and self.scoped(entitlement, scope),
                "Exact enforceable zero coverage unavailable",
            )
        return price

    def fresh_snapshot(self, scope, now):
        latest = next(
            (
                b
                for _, _, k, b in reversed(self.rows())
                if k == "snapshot" and self.scoped(b, scope)
            ),
            None,
        )
        need(
            latest is not None and latest["asOf"] <= now < latest["validUntil"],
            "Missing or stale balance snapshot",
        )

    def reserve(self, scope, job, auth, plan, now, zero=False, entitlement=None):
        with self.transaction():
            a = self.lookup(auth, "authorization")
            q = self.lookup(a["quote"], "quote")
            price = self.check(a, q, scope, plan, now, zero, entitlement)
            need(
                job == a["job"]
                and not self.db.execute(
                    "SELECT 1 FROM events WHERE id=?", ("reserve:" + job,)
                ).fetchone(),
                "Attempt already claimed",
            )
            self.fresh_snapshot(scope, now)
            prior = {
                b["period"]
                for _, _, _, b in self.rows()
                if b["account"] == scope["account"]
                and b["workspace"] == scope["workspace"]
                and b["unit"] == scope["unit"]
                and b["period"] != scope["period"]
            }
            need(
                not any(self.view(dict(scope, period=p))["held"] for p in prior),
                "Reconcile earlier-period commitments",
            )
            v = self.view(scope)
            for held in v["held"]:
                claimed = self.reservation(held)["plan"]
                need(
                    (claimed["shot"], claimed.get("revision"))
                    != (plan["shot"], plan.get("revision")),
                    "Reconcile the existing claim for this shot first",
                )
            need(
                v["available"] is not None
                and not v["discrepancy"]
                and not v["unresolved"]
                and price <= v["available"],
                "Insufficient or unreconciled balance",
            )
            need(
                v["gross"] + sum(v["held"].values(), Decimal(0)) + price
                <= amount(a["maxPeriod"]),
                "Aggregate exposure exceeded",
            )
            if entitlement and entitlement.get("counter"):
                count = entitlement["counter"]
                need(
                    v["used"].get(count, 0) < entitlement["limit"],
                    "Shared counter exhausted",
                )
                self.put("counter:" + job, "counter-use", dict(scope, counter=count))
            self.put(
                "reserve:" + job,
                "reserve",
                dict(
                    scope,
                    job=job,
                    auth=auth,
                    plan=plan,
                    amount=decimalstr(price),
                    zero=zero,
                ),
            )

    def intent(self, scope, job, now, plan, entitlement=None):
        with self.transaction():
            self.fresh_snapshot(scope, now)
            res = self.reservation(job)
            a = self.lookup(res["auth"], "authorization")
            q = self.lookup(a["quote"], "quote")
            self.check(a, q, scope, plan, now, res["zero"], entitlement)
            current = self.view(scope)
            need(
                self.scoped(res, scope) and job in current["held"],
                "No active reservation",
            )
            need(
                not current["discrepancy"]
                and not current["unresolved"]
                and current["available"] >= 0,
                "Reconcile balance before dispatch",
            )
            need(
                self.put("intent:" + job, "intent", dict(scope, job=job, at=now)),
                "Intent already recorded; reconcile instead",
            )

    def uncertain(self, scope, job, reason):
        self.lookup("intent:" + job, "intent")
        self.append("uncertain:" + job, "uncertain", scope, job=job, reason=reason)

    def resolve(self, scope, job, evidence):
        need(bool(evidence), "Reconciliation evidence required")
        with self.transaction():
            r = self.reservation(job)
            need(
                self.scoped(r, scope)
                and (
                    job in self.view(scope)["held"]
                    or job in self.view(scope)["unresolved"]
                ),
                "No matching hold or discrepancy",
            )
            self.put(
                "resolve:" + job, "resolve", dict(scope, job=job, evidence=evidence)
            )

    def receipt(self, scope, job, provider_job, paid, source):
        val = decimalstr(amount(paid))
        r = self.reservation(job)
        self.lookup("intent:" + job, "intent")
        need(
            self.scoped(r, scope) and bool(provider_job) and source,
            "Wrong receipt scope",
        )
        with self.transaction():
            # One provider receipt and one settlement per attempt, even across manual/CLI imports.
            body = dict(
                scope, job=job, providerJob=provider_job, amount=val, evidence=source
            )
            self.put(
                "provider:" + scope["account"] + ":" + provider_job, "receipt", body
            )
            self.put(
                "settle:" + job, "charge" if amount(val) > 0 else "settle-zero", body
            )
            if amount(val) > amount(r["amount"]):
                self.put(
                    "overrun:" + job,
                    "uncertain",
                    dict(
                        scope, job=job, reason="Actual debit exceeds authorized quote"
                    ),
                )

    def refund(self, scope, job, ref, value, evidence):
        with self.transaction():
            charge = self.lookup("settle:" + job, "charge")
            need(
                self.scoped(charge, scope) and evidence,
                "Refund requires matched evidence",
            )
            previous = sum(
                (
                    amount(b["amount"])
                    for _, i, k, b in self.rows()
                    if k == "refund" and b.get("job") == job and i != "refund:" + ref
                ),
                Decimal(0),
            )
            need(
                previous + amount(value) <= amount(charge["amount"]),
                "Refund exceeds posted charge",
            )
            self.put(
                "refund:" + ref,
                "refund",
                dict(
                    scope, job=job, amount=decimalstr(amount(value)), evidence=evidence
                ),
            )

    def metrics(self, scope, fps):
        records = [(k, b) for _, _, k, b in self.rows() if self.scoped(b, scope)]
        jobs = {b["job"]: b for k, b in records if k == "reserve"}
        sent = {b["job"] for k, b in records if k == "intent"}
        takes = {b["job"]: b for k, b in records if k == "take"}
        uses = [b for k, b in records if k == "use"]
        by = {}
        for b in uses:
            by.setdefault(b["asset"], []).append((b["start"], b["end"]))
        retained = sum(union_frames(v) for v in by.values())
        first = {}
        attribution = {}
        for job, b in jobs.items():
            if job in sent:
                first.setdefault(b["plan"]["shot"], job)
        for k, b in records:
            if k not in ("charge", "refund"):
                continue
            shot = jobs[b["job"]]["plan"]["shot"]
            attribution[shot] = attribution.get(shot, Decimal(0)) + (
                1 if k == "charge" else -1
            ) * amount(b["amount"])
        byLevel = {}
        for k, b in records:
            if k not in ("charge", "refund"):
                continue
            plan = jobs[b["job"]]["plan"]
            for level in ("scene", "episode", "project"):
                name = str(plan.get(level, "unassigned"))
                levelTotals = byLevel.setdefault(level, {})
                levelTotals[name] = levelTotals.get(name, Decimal(0)) + (
                    1 if k == "charge" else -1
                ) * amount(b["amount"])
        unsettled = sent - {
            b["job"] for k, b in records if k in ("charge", "settle-zero", "resolve")
        }
        net = sum(attribution.values(), Decimal(0))
        accepted = sum(
            takes.get(j, {}).get("decision") == "usable" for j in first.values()
        )
        return dict(
            jobs=len(sent),
            submittedSeconds=sum(jobs[j]["plan"]["seconds"] for j in sent),
            deliveredSeconds=sum(b["frames"] for b in takes.values()) / fps,
            unknownOutcomes=len(sent - set(takes)),
            discardedSeconds=sum(
                b["frames"] for b in takes.values() if b["decision"] == "reject"
            )
            / fps,
            uniqueFrames=retained,
            uniqueSeconds=retained / fps,
            timelineUses=sum(b["end"] - b["start"] for b in uses) / fps,
            unsettledAttempts=len(unsettled),
            byLevel={
                level: {k: decimalstr(v) for k, v in vals.items()}
                for level, vals in byLevel.items()
            },
            firstPass=f"{accepted}/{len(first)}" if first else None,
            net=decimalstr(net),
            byShot={k: decimalstr(v) for k, v in attribution.items()},
            perUniqueSecond=decimalstr(net * fps / retained)
            if retained and not unsettled
            else None,
        )

    def export(self, path):
        with Path(path).open("w", newline="") as f:
            w = csv.writer(f)
            w.writerow(
                [
                    "simulation",
                    "sequence",
                    "event",
                    "kind",
                    "unit",
                    "amount",
                    "job",
                    "details",
                ]
            )
            for seq, i, k, b in self.rows():
                w.writerow(
                    [
                        "SIMULATED",
                        seq,
                        i,
                        k,
                        b["unit"],
                        b.get("amount", b.get("price", "")),
                        b.get("job", ""),
                        json.dumps(b, sort_keys=True),
                    ]
                )
