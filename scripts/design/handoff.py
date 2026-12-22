"""Read the production desk's existing assets and placements without creating a job, package or charge."""

from collections import Counter
import re
from animatic.planning import planning
from production.model import current_asset, filehash, need, package_id, read, validate
from production.rates import art_cases, fictional_rates


def validate_manifest(manifest):
    need(
        manifest["schema"] == "visual/design-manifest.v1"
        and re.fullmatch(r"[a-z0-9-]{1,64}", manifest["world"])
        and isinstance(manifest["designs"], list)
        and manifest["designs"],
        "Unsupported manifest",
    )
    seen = set()
    for d in manifest["designs"]:
        keys = {
            "id",
            "revision",
            "role",
            "view",
            "state",
            "placements",
            "dependencies",
            "focus",
            "composition",
            "aspect",
            "audience",
            "rights",
            "approval",
            "invalidate",
            "external",
        }
        need(
            set(d) == keys
            and d["id"].startswith(manifest["world"] + "/")
            and d["id"] not in seen,
            "Invalid or cross-world design",
        )
        need(
            re.fullmatch(re.escape(manifest["world"]) + r"/[a-z0-9-]+", d["id"])
            and all(
                isinstance(d[k], str) and d[k].strip()
                for k in (
                    "revision",
                    "role",
                    "view",
                    "state",
                    "focus",
                    "composition",
                    "rights",
                    "approval",
                )
            )
            and d["aspect"] == "16:9",
            "Malformed design identity or description",
        )
        for field in ("placements", "invalidate"):
            values = d[field]
            need(
                isinstance(values, list)
                and all(isinstance(v, str) and v.strip() for v in values)
                and len(values) == len(set(values)),
                "Invalid manifest list",
            )
        seen.add(d["id"])
        need(
            all(d[k] for k in keys - {"external", "dependencies"})
            and type(d["external"]) is bool
            and isinstance(d["placements"], list)
            and isinstance(d["dependencies"], dict)
            and d["audience"] in ("author", "invented-rehearsal"),
            "Incomplete design",
        )
        need(
            not d["external"], "The local design manifest cannot grant provider rights"
        )
    by_id = {d["id"]: d for d in manifest["designs"]}
    verified = set()

    def walk(key, stack):
        need(key not in stack, "Cyclic design dependency")
        if key in verified:
            return
        for dep, pin in by_id[key]["dependencies"].items():
            need(
                dep in seen and isinstance(pin, str) and pin,
                "Unresolved or cross-world design dependency",
            )
            walk(dep, stack | {key})
        verified.add(key)

    for key in by_id:
        walk(key, set())


def readiness(*, present, approved, current, visible, rights, cleared):
    if not present:
        return "missing design", "Identify an asset and reference role"
    if not current:
        return "stale", "Review the current revision and its dependents"
    if not approved:
        return "provisional", "Approve this design revision"
    if not visible:
        return "restricted", "Review disclosure at this placement"
    if rights is None:
        return "unresolved rights", "Establish the rights for this use"
    if not rights:
        return "blocked", "Withhold the asset or obtain permission"
    if not cleared:
        return "existing approved asset", "Decide destination-specific permission"
    return (
        "cleared for this specific use",
        "Review spend and any returned take separately",
    )


def inspect(desk, board, manifest=None):
    ed = read(desk / "edit.json")
    plans = read(board / "private/015-planning.json")
    need(
        read(desk / "source.json")["manifest"]
        == filehash(board / "private/manifest.json"),
        "The planning list belongs to a different screening",
    )
    need(plans["schema"] == "animatic/planning-015.v1", "Unknown planning schema")
    assets = read(desk / "assets.json")
    grants = read(desk / "permissions.json")
    packages = read(desk / "packages.json")
    rows = []
    links = {}
    uses = Counter()
    for setup in plans["shots"]:
        for label, shot in setup["uses"]:
            uses[label, shot] += 1
        for ref in setup["referenceRoles"]:
            links[ref["revision"]] = ref["role"]
    need(
        uses
        == Counter(
            (label, shot["id"])
            for label, e in ed["cuts"].items()
            for shot in e["shots"]
        )
        and len(uses) == 45
        and len(plans["shots"]) == plans["uniqueSetups"] == 17,
        "Incomplete 014/015 join",
    )
    designs = []
    for key in ["cast", "location", "prop", "opening", "closing"]:
        a = assets[key]
        need(
            all(links.get(r["revision"]) == r["role"] for r in a["sourceDesigns"]),
            "Unknown reference role",
        )
        designs.append(
            dict(
                id="ferry/" + key,
                revision=a["revision"],
                role=a["model"],
                view=a["view"],
                state=a["state"],
                placements=[
                    f"{label}/{shot}"
                    for s in plans["shots"]
                    if s["shot"] == "cross-03"
                    for label, shot in s["uses"]
                ],
                dependencies={"ferry/" + k: v for k, v in a["dependencies"].items()},
                focus=a["subject"],
                composition="preserve the released framing",
                aspect="16:9",
                audience="invented-rehearsal",
                rights="simulation only",
                approval="existing fixture revision",
                invalidate=[
                    "asset digest",
                    "dependency revision",
                    "destination permission",
                ],
                external=False,
            )
        )
    source = read(board / "private/manifest.json")
    fresh = planning(
        source["editions"],
        [
            dict(designRevision=revision, appearance=role)
            for revision, role in links.items()
        ],
    )

    # JSON serialization can change dictionary order. Placement order within each cut is significant.
    def normalized(plan):
        return {s["shot"]: dict(s, uses=sorted(s["uses"])) for s in plan["shots"]}

    need(
        normalized(fresh) == normalized(plans)
        and fresh["approvedHolds"] == plans["approvedHolds"],
        "Regenerated planning projection differs",
    )
    current = dict(schema="visual/design-manifest.v1", world="ferry", designs=designs)
    validate_manifest(current)
    revisions = {d["id"]: d["revision"] for d in designs}
    stale = {
        d["id"]
        for d in designs
        if any(revisions[k] != v for k, v in d["dependencies"].items())
    }
    if manifest is not None:
        validate_manifest(manifest)
        need(manifest == current, "Design handoff belongs to another world or revision")
    for name, packet in packages.items():
        s = packet["settings"]
        validate(s)
        keys = [k for k in (s.get("opening"), s.get("closing")) if k] + [
            r["asset"] for r in s["refs"]
        ]
        try:
            for key in keys + ["wording"] + [r["guidance"] for r in s["refs"]]:
                current_asset(key, assets, grants, s["route"], desk)
            valid = package_id(desk / packet["path"]) == packet["fingerprint"]
        except (ValueError, KeyError):
            valid = False
        rows.append(
            dict(
                template=name,
                assets=keys,
                eligible=valid,
                route=s["route"],
                referenceOrder=[r["asset"] for r in s["refs"]],
                opening=s.get("opening"),
                closing=s.get("closing"),
                approval="invented rehearsal only",
                providerRelease="simulation only" if valid else "withheld",
                spendAuthorized=False,
                takeAccepted=False,
            )
        )
    new = [s["shot"] for s in plans["shots"] if not s["referenceRoles"]]
    placements = []
    for setup in fresh["shots"]:
        for cut, shot in setup["uses"]:
            cleared = bool(setup["referenceRoles"])
            status, next_step = readiness(
                present=cleared,
                approved=cleared,
                current=not (setup["shot"] == "cross-03" and stale),
                visible=True,
                rights=True,
                cleared=False,
            )
            placements.append(
                dict(
                    cut=cut,
                    shot=shot,
                    setup=setup["shot"],
                    roles=setup["referenceRoles"],
                    status=status,
                    nextStep=next_step,
                    external=False,
                )
            )
    return dict(
        uses=placements,
        staleDesigns=sorted(stale),
        manifest=current,
        placements=len(uses),
        setups=plans["uniqueSetups"],
        packages=rows,
        requirements=new,
        existingArtCredits=art_cases(fictional_rates())["paid"]["existingDesigns"],
        productionApproval=False,
        spendAuthorized=False,
        restrictedHold="A-03 / one second / silent",
    )
