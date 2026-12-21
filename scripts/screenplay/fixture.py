"""Original adaptation notes and explicit sample approvals for the invented ferry only."""

from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[2] / "examples/screenplay/ferry.screenplay"


def plan():
    def scene(title, purpose, turn, beats=(), kind="scripted", seconds=None):
        return dict(
            title=title,
            purpose=purpose,
            turn=turn,
            beats=list(beats),
            kind=kind,
            seconds=seconds,
        )

    scenes = {
        "dusk": scene(
            "The empty peg",
            "Let the audience learn the movement of Oren’s red cloak.",
            "A nuisance at the latch becomes a shape worth remembering.",
            ["S1"],
        ),
        "crossing": scene(
            "A shape on the water",
            "Give Nia a chance to speak.",
            "Recognition catches in her throat; the face stays hidden.",
            ["S2"],
        ),
        "account": scene(
            "The cup",
            "Put Nia’s account within the guard’s hearing.",
            "A silent room now contains an accusation.",
            ["S3"],
        ),
        "dawn": scene(
            "The unanswered question",
            "Give the guard a reason to knock.",
            "A routine question leaves Oren in the doorway.",
            ["S4"],
        ),
        "loan": scene(
            "Earlier that night",
            "Return to the interval after dusk and before midnight.",
            "The loan to Vale loosens the cloak’s association with Oren; a loan does not identify a wearer.",
            ["S5"],
            "outlined",
            [70, 90],
        ),
        "reveal": scene(
            "A passenger speaks",
            "Reserve a later place for the passenger’s own account.",
            "Vale identifies herself. This is a planned page, still unwritten.",
            ["S6"],
            "outlined",
            None,
        ),
        "ledger": scene(
            "The missing fare",
            "Nia finds one more chalk mark than fares in the tray.",
            "She gives up her supper break to count the marks again.",
            kind="outlined",
            seconds=255,
        ),
        "bell": scene(
            "A bell from the wrong bank",
            "The guard tries to send the waiting passengers home.",
            "A bell answers from the far bank after the landing has closed.",
            kind="outlined",
            seconds=208,
        ),
        "return": scene(
            "Two hands for the rope",
            "Oren makes the last waiting child coil the rope with him.",
            "The child gets the rhythm right just as the light fails.",
            kind="outlined",
            seconds=182,
        ),
        "open": scene(
            "Opening titles",
            "Establish the river rhythm.",
            "Music gives way to the landing.",
            kind="reserved",
            seconds=90,
        ),
        "end": scene(
            "Ending titles",
            "Hold the episode boundary.",
            "The story resumes in the next episode.",
            kind="reserved",
            seconds=90,
        ),
    }
    lengths = dict(
        hook=5,
        fold=6,
        peg=6,
        latch=3,
        rope=5,
        oar=4,
        red=6,
        hood=5,
        breath=5,
        lastA=3,
        lastB=7,
        cup=5,
        still=7,
        step=6,
        door=6,
    )
    timing = {k: dict(seconds=v) for k, v in lengths.items()}
    timing.update(say=dict(pause=2), ask=dict(seconds=3, pause=1))
    return dict(
        version=1,
        target=1440,
        rate=120,
        threads={
            "mystery": dict(
                setup="S1",
                payoff="S6",
                carry="intentionally deferred",
                absent="missing",
            )
        },
        telling="main",
        thread="mystery",
        scenes=scenes,
        timing=timing,
        variants={"lastA": ["A"], "lastB": ["B"]},
        blocks={
            "say": dict(
                mode="verbatim",
                beat="S3",
                phrase="I saw the keeper cross",
                sourceText="I saw the keeper cross.",
                terminalPeriod=True,
                speaker="NIA",
                basis="heard",
                recipient="GUARD",
                registered=dict(speaker="NIA", recipient="GUARD", basis="heard"),
            ),
            "ask": dict(mode="paraphrase", beat="S4"),
            "fold": dict(mode="compression", beat="S1"),
            "red": dict(mode="compression", beat="S2"),
            "hood": dict(mode="omission", beat="S2"),
            "cup": dict(mode="relocation", beat="S3"),
        },
        notes={
            "dusk": "Adaptation: the latch, peg, narrow light and the work of freeing the wool are invented. Keep the movement legible without a spoken explanation.",
            "crossing": "Private adaptation thought: “If I call and the keeper turns, I’ll know.” Translate that thought into a raised hand and silence so the audience cannot hear an answer. Rope, oar, fog staging and the last plank need a geography decision. The hem may be wet or dry.",
            "account": "Adaptation: the cup is new. A finger on its rim gives the guard a playable response without settling his belief.",
            "dawn": "Adaptation: the guard’s exact question, the doorway and the bare peg are invented. His motivation is the account he heard.",
        },
    )
