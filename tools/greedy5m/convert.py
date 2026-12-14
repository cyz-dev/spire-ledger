"""Replay Greedy5M-001 games (CC BY 4.0, Kevin Kainan Li) with sts-trace and write one vanilla .run-like JSON line per game.

    uv run --project tools/greedy5m tools/greedy5m/convert.py --data DIR --parts p00-p09 --out DIR [--jar desktop-1.0.jar]

The dataset stores action indices only, so cards, relics, events and monsters come from the replay. Output is
DIR/projection/pNN.jsonl.gz (sorted by game, byte-stable) plus pNN.report.json and colorless-ids.json beside them. Ids are the
engine's vocabulary, which equals the game's ids (checked against the jar's localization keys); anything unknown raises."""

from __future__ import annotations

import argparse
import functools
import gzip
import json
import os
import re
import sys
import zipfile
from collections import Counter
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import polars as pl

REPO = "StS-Apotheosis/Greedy5M-001"
JAR = "D:/SteamLibrary/steamapps/common/SlayTheSpire/desktop-1.0.jar"
COLS = ["game", "t", "kind", "turn", "act", "floor", "room", "hp", "max_hp", "gold", "deck_size", "action", "in_combat", "macro", "x0"]
ROOM = {"MONSTER": "M", "ELITE": "E", "EMERALD": "E", "REST": "R", "SHOP": "$", "TREASURE": "T", "EVENT": "?", "BOSS": "B"}
FIRE = {"RestOption": "REST", "SmithOption": "SMITH", "LiftOption": "LIFT", "TokeOption": "PURGE", "DigOption": "DIG", "RecallOption": "RECALL"}
STOP = {"DECISION_CAP": "AI_DECISION_CAP", "TURN_CAP": "AI_TURN_CAP", "STALLED": "AI_STALLED"}
MIND_BLOOM = {"Hexaghost", "Slime Boss", "The Guardian"}  # vanilla logs the event's boss fight under one name
NO_EVENT_REMOVAL = {"Vampires", "N'loth"}  # metrics.md: card swap and a relic given away with its curse are not removals
PROCEED = 23  # an EVENT row's label index for the base "[ Proceed ]" (narrate.PROCEED_LABEL)


class Anomaly(Exception):
    pass


# ---- engine vocabulary (per process) ----------------------------------------------------------------------------------

@functools.cache
def env():
    from sts_env import layout as L
    from sts_trace import describe as D, narrate as N
    c = N.ctx()
    ec = lambda t: c.col[t]
    import sts_env
    meta = sts_env.VecEnv(1, num_threads=1).static_tables()
    return dict(L=L, D=D, N=N, v=c.vocab, enums=c.enums, sc=ec("scalars"), cc=ec("cards"), oc=ec("options"), rc=ec("relics"),
                pc=ec("potions"), mc=ec("monsters"), card_meta=meta["card_meta"])


@functools.cache
def encounter_key(ids: tuple, room: str) -> str:
    """The game's MonsterHelper key of a fight, from the engine's encounter list (sts_trace.describe, but the raw key)."""
    E = env()
    best = None
    for name, mons in E["D"]._encounters():
        if mons and set(ids) <= set(mons):
            key = (abs(sum(mons.values()) - len(ids)), room != E["D"].ENCOUNTER_ROOM.get(name, "MONSTER"))
            if best is None or key < best[0]:
                best = (key, name)
    if best is None:
        raise Anomaly(f"no encounter for monsters {ids} in {room}")
    return "Mind Bloom Boss Battle" if room == "EVENT" and best[1] in MIND_BLOOM else best[1]


def load_options(jar: str) -> dict[str, list[str]]:
    with zipfile.ZipFile(jar) as z:
        ev = json.loads(z.read("localization/eng/events.json").decode("utf-8-sig"))
    return {k: list(v.get("OPTIONS") or []) for k, v in ev.items() if isinstance(v, dict)}


def check_vocab(jar: str) -> None:
    """The engine's card, relic, potion and event names must be the game's ids (the jar's localization keys)."""
    E = env()
    with zipfile.ZipFile(jar) as z:
        for vocab, f in (("card", "cards"), ("relic", "relics"), ("potion", "potions"), ("event", "events")):
            keys = set(json.loads(z.read(f"localization/eng/{f}.json").decode("utf-8-sig")))
            bad = [n for n in E["v"][vocab] if n not in keys and n != "Neow"]
            if bad:
                raise Anomaly(f"{vocab} names that are not game ids: {bad}")


def colorless_ids() -> list[str]:
    E = env()
    color = E["enums"]["card_color"].index("COLORLESS")
    meta = E["card_meta"]
    return sorted(n for i, n in enumerate(E["v"]["card"], 1) if int(meta[i][2]) == color)


# ---- one chunk of games -----------------------------------------------------------------------------------------------

def run_chunk(part_dir: str, keys: list[int], jar: str):
    from sts_trace import Trace
    from sts_trace.replay import replay
    E = env()
    L, N = E["L"], E["N"]
    opts = load_options(jar)
    tr = Trace(part_dir)
    ks = pl.Series("k", keys, dtype=pl.UInt64)
    dec = tr.decisions(COLS, complete=None, lazy=True).filter(pl.col("game").is_in(ks.implode())).sort(["game", "t"]).collect()
    g = dec["game"].to_numpy()
    inc, x0, mac = dec["in_combat"].to_numpy(), dec["x0"].to_numpy(), dec["macro"].to_numpy()
    act = dec["action"].to_numpy().astype(np.int64)
    if not (mac == ~inc).all():
        raise Anomaly("macro rows differ from out-of-combat rows")
    end = np.r_[g[1:] != g[:-1], True]
    fl = inc & (end | ~np.r_[inc[1:], False] | np.r_[x0[1:], False])  # last decision of a fight
    pu = (act >= L.USE_POTION_BASE) & (act < L.DISCARD_POTION_BASE)
    want = mac | x0 | fl | pu | end
    rep = replay(tr, games=np.array(keys, dtype=np.uint64), rows=want, tables=N.TABLES, complete=None)
    recs = tr.games.filter(pl.col("game").is_in(ks.implode())).sort("game").drop("actions")
    rec = {int(r["game"]): r for r in recs.iter_rows(named=True)}
    cols = {c: dec[c].to_numpy() for c in COLS}
    selidx = np.cumsum(want) - 1
    bounds = np.searchsorted(g, np.array(keys, dtype=np.uint64)), np.searchsorted(g, np.array(keys, dtype=np.uint64), side="right")
    out = []
    for key, i0, i1 in zip(keys, *bounds):
        r0 = int(selidx[i0]) if want[i0] else int(selidx[i0]) + 1
        gg = Game(E, opts, rec[key], {c: cols[c][i0:i1] for c in COLS}, want[i0:i1], selidx[i0:i1] - r0,
                  {n: rep.tables[n][r0:r0 + int(want[i0:i1].sum())] for n in rep.tables}, tr.manifest["enums"])
        out.append(gg.project())
    return out


class Game:
    def __init__(self, E, opts, rec, cols, want, pos, T, man_enums):
        self.E, self.opts, self.rec, self.T = E, opts, rec, T
        self.n = len(cols["t"])
        if not (cols["t"] == np.arange(self.n)).all():
            raise Anomaly(f"game {rec['game']}: decisions are not 0..n-1")
        self.pos = np.where(want, pos, -1).tolist()
        enums = man_enums["decision_kind"]
        self.kind = [enums[k] for k in cols["kind"].tolist()]
        self.room = [man_enums["room_symbol"][r] for r in cols["room"].tolist()]
        self.outcome_name = man_enums["outcome"][int(rec["outcome"])]
        for c in ("turn", "act", "floor", "hp", "max_hp", "gold", "deck_size", "action"):
            setattr(self, c, cols[c].tolist())
        self.inc, self.x0 = cols["in_combat"].tolist(), cols["x0"].tolist()
        self.decks: dict[int, Counter] = {}

    # -- table readers
    def card(self, cid, up):
        return self.E["v"]["card"][cid - 1] + ("" if up == 0 else f"+{up}")

    def deck(self, k) -> Counter:
        d = self.decks.get(k)
        if d is None:
            E = self.E
            cc, a = E["cc"], self.T["cards"][self.pos[k]]
            loc = E["enums"]["loc"].index("DECK")
            d = Counter()
            for r in a[(a[:, cc["loc"]] == loc) & (a[:, cc["card_id"]] > 0)]:
                d[(int(r[cc["card_id"]]), int(r[cc["upgrades"]]))] += max(1, int(r[cc["count"]]))
            self.decks[k] = d
        return d

    @staticmethod
    def gone(d0: Counter, d1: Counter) -> Counter:
        """The cards of d0 that left d1, an upgraded card (same id, one more upgrade arriving) not counted as left."""
        out, added = d0 - d1, d1 - d0
        for (c, u) in sorted(out):
            for _ in range(min(out[(c, u)], added[(c, u + 1)])):
                out[(c, u)] -= 1
                added[(c, u + 1)] -= 1
        return +out

    def deck_names(self, d: Counter) -> list[str]:
        return [self.card(c, u) for (c, u), n in sorted(d.items()) for _ in range(n)]

    def options(self, k):
        """The option rows at decision k as (row, kind, content_id, p0, enabled)."""
        E = self.E
        oc, a = E["oc"], self.T["options"][self.pos[k]]
        kinds = E["enums"]["option_kind"]
        return [(i, kinds[int(r[oc["kind"]])], int(r[oc["content_id"]]), int(r[oc["p0"]]), int(r[oc["enabled"]]))
                for i, r in enumerate(a) if r[oc["kind"]]]

    def chosen(self, k):
        a, L = self.action[k], self.E["L"]
        return a - L.CHOOSE_OPTION_BASE if L.CHOOSE_OPTION_BASE <= a < L.CONFIRM else None

    def forced(self, k) -> bool:
        L = self.E["L"]
        m = self.T["mask"][self.pos[k]].astype(bool)
        return int(m.sum()) - int(m[L.USE_POTION_BASE:L.SELECT_CARD_BASE].sum()) <= 1

    def sc(self, k, name):
        return int(self.T["scalars"][self.pos[k]][self.E["sc"][name]])

    def relics(self, k):
        E = self.E
        r = self.T["relics"][self.pos[k]][:, E["rc"]["relic_id"]]
        return [E["v"]["relic"][int(i) - 1] for i in r if i > 0]

    def parent(self, k):
        while k > 0 and self.kind[k] == "DECK_SELECT":
            k -= 1
        return k

    def source(self, p):
        """A decision's removal source for the report: its kind, plus the event or the boss relic it belongs to."""
        E = self.E
        if self.kind[p] in ("EVENT", "MATCH_GAME") and self.sc(p, "event_id") > 0:
            return "EVENT/" + E["v"]["event"][self.sc(p, "event_id") - 1]
        if self.kind[p] == "BOSS_RELIC":
            return "BOSS_RELIC/" + ",".join(self.relics(p + 1) and sorted(set(self.relics(min(p + 1, self.n - 1))) - set(self.relics(p))) or [])
        return self.kind[p]

    def upgradable(self, k):
        """The card kinds a smith screen at ooc decision k offers: not curse or status, unupgraded (Searing Blow always)."""
        E = self.E
        type_ = {"CURSE": E["enums"]["card_type"].index("CURSE"), "STATUS": E["enums"]["card_type"].index("STATUS")}
        out = []
        for (c, u) in self.deck(k):
            name = E["v"]["card"][c - 1]
            if int(E["card_meta"][c][0]) in type_.values():
                continue
            if (u == 0 or name == "Searing Blow") and name not in out:
                out.append(name)
        return out

    # -- the projection
    def project(self):
        E, N, L = self.E, self.E["N"], self.E["L"]
        rec, n = self.rec, self.n
        last_ooc = max(k for k in range(n) if not self.inc[k])
        floor_reached = int(rec["floor"])
        victory = bool(rec["win"])
        st = Counter()
        o = {"play_id": f"AI-{rec['game']}", "character_chosen": "IRONCLAD", "seed_played": str(int(rec["seed"])), "ascension_level": 20,
             "floor_reached": floor_reached, "victory": victory, "is_daily": False, "is_trial": False, "is_endless": False}

        # Neow
        k = next((k for k in range(n) if self.kind[k] == "NEOW" and self.floor[k] == 0
                  and any(x[1] == "NEOW" and x[2] > 0 for x in self.options(k))), None)
        neow_type = None
        if k is not None:
            row = self.chosen(k)
            offers = [x for x in self.options(k) if x[1] == "NEOW" and x[2] > 0]
            pick = next(x for x in offers if x[0] == row)
            cost = lambda x: E["v"]["neow_drawback"][x[3] - 1] if x[3] > 0 else "NONE"
            neow_type = E["v"]["neow_type"][pick[2] - 1]
            o["neow_bonus"], o["neow_cost"] = neow_type, cost(pick)
            rest = [x for x in offers if x is not pick]
            o["neow_bonuses_skipped_log"] = [E["v"]["neow_type"][x[2] - 1] for x in rest]
            o["neow_costs_skipped_log"] = [cost(x) for x in rest]

        # fights -> damage_taken
        fights = []
        flk = [k for k in range(n) if self.inc[k] and (k == n - 1 or not self.inc[k + 1] or self.x0[k + 1])]
        for k in (k for k in range(n) if self.x0[k]):
            m = self.T["monsters"][self.pos[k]][:, E["mc"]["monster_id"]]
            ids = tuple(sorted(int(i) for i in m if i > 0))
            e = next(j for j in flk if j >= k)
            f = {"floor": self.floor[k], "room": self.room[k], "enemies": encounter_key(ids, self.room[k]), "end": e,
                 "turns": max(self.turn[k:e + 1])}
            fights.append(f)
        died_in_fight = victory is False and self.outcome_name == "DEATH" and self.inc[n - 1] and fights and fights[-1]["floor"] == floor_reached
        # the compact damage_taken of pr/37: the verified death fight and the Heart kill, no damage numbers
        keep = [f for i, f in enumerate(fights) if (died_in_fight and i == len(fights) - 1) or (victory and f["enemies"] == "The Heart")]
        o["damage_taken"] = [{"enemies": f["enemies"], "floor": f["floor"], "turns": f["turns"]} for f in keep]
        if victory:
            killed = None
        elif self.outcome_name == "DEATH":
            killed = fights[-1]["enemies"] if died_in_fight else "AI_DEATH"
        else:
            killed = STOP.get(self.outcome_name)
            if killed is None:
                raise Anomaly(f"game {rec['game']}: unhandled outcome {self.outcome_name}")
        o["killed_by"] = killed

        # per-floor arrays: the state at the end of each floor (its last decision)
        lastrow = {}
        for k in range(n):
            lastrow[self.floor[k]] = k
        first = {}
        for k in range(n - 1, -1, -1):
            first[self.floor[k]] = k
        path, hp, mhp, gold = [], [], [], []
        dead = self.outcome_name == "DEATH"
        for f in range(1, floor_reached + 1):
            if f in first:
                kk = first[f]
                chest = any(self.kind[j] == "BOSS_RELIC" for j in range(first[f], lastrow[f] + 1))
                path.append(None if chest or self.room[kk] == "NONE" else ROOM[self.room[kk]])
                j = lastrow[f]
                hp.append(0 if dead and f == floor_reached else self.hp[j])
                mhp.append(self.max_hp[j])
                gold.append(self.gold[j])
            else:  # a floor with no decision (the Heart's victory room)
                path.append(None); hp.append(hp[-1]); mhp.append(mhp[-1]); gold.append(gold[-1])
        o["path_per_floor"], o["current_hp_per_floor"], o["max_hp_per_floor"], o["gold_per_floor"] = path, hp, mhp, gold

        # potions used
        used = [[] for _ in range(floor_reached)]
        for k in range(n):
            a = self.action[k]
            if self.pos[k] >= 0 and L.USE_POTION_BASE <= a < L.DISCARD_POTION_BASE and 1 <= self.floor[k] <= floor_reached:
                slot = (a - L.USE_POTION_BASE) // L.TARGETS_PER_SOURCE
                pid = int(self.T["potions"][self.pos[k]][slot][E["pc"]["potion_id"]])
                used[self.floor[k] - 1].append(E["v"]["potion"][pid - 1])
        o["potion_use_per_floor"] = used

        # card rewards (one entry per screen: the last choice of a screen visited twice, as guides/02_card_picks.py)
        last = {}
        for k in range(n):
            a = self.action[k]
            if self.kind[k] != "CARD_REWARD" or L.USE_POTION_BASE <= a < L.SELECT_CARD_BASE:
                continue
            cc, cards = E["cc"], self.T["cards"][self.pos[k]]
            loc = E["enums"]["loc"].index("OFFER_REWARD")
            rows = sorted((r for r in cards if r[cc["card_id"]] > 0 and r[cc["loc"]] == loc), key=lambda r: int(r[cc["pos"]]))
            offer = tuple(self.card(int(r[cc["card_id"]]), int(r[cc["upgrades"]])) for r in rows)
            if L.SELECT_CARD_BASE <= a < L.CHOOSE_OPTION_BASE:
                r = cards[a - L.SELECT_CARD_BASE]
                choice = self.card(int(r[cc["card_id"]]), int(r[cc["upgrades"]]))
            elif L.CHOOSE_OPTION_BASE <= a < L.CONFIRM and any(x[0] == a - L.CHOOSE_OPTION_BASE and x[1] == "SINGING_BOWL" for x in self.options(k)):
                choice = "Singing Bowl"
            else:
                choice = "SKIP"
            if offer:
                last[(self.floor[k], offer)] = (self.act[k], choice)
        cr = []
        for (fl_, offer), (_, choice) in last.items():
            rest = list(offer)
            if choice not in ("SKIP", "Singing Bowl"):
                rest.remove(choice)
            cr.append({"floor": fl_, "picked": choice, "not_picked": rest})
        o["card_choices"] = cr

        # boss relics (floor 0 is Neow's swap, which vanilla does not list)
        screens = {}
        for k in range(n):
            if self.kind[k] != "BOSS_RELIC" or self.floor[k] == 0 or self.pos[k] < 0:
                continue
            ops = [x for x in self.options(k) if x[1] == "BOSS_RELIC"]
            row = self.chosen(k)
            names = [E["v"]["relic"][x[2] - 1] for x in ops]
            pick = next((E["v"]["relic"][x[2] - 1] for x in ops if x[0] == row), "SKIP")
            if L.USE_POTION_BASE <= self.action[k] < L.SELECT_CARD_BASE:
                continue
            screens[self.floor[k]] = {"picked": pick, "not_picked": [x for x in names if x != pick]}
        o["boss_relics"] = list(screens.values())
        cage_floors = {f for f, s in screens.items() if s["picked"] == "Empty Cage"}

        # deck changes between consecutive out-of-combat decisions, attributed to their source
        removals = Counter()
        purged, purged_floors = [], []
        ev_cards = {}
        for k in range(n - 1):
            if self.inc[k] or self.inc[k + 1]:
                continue
            d0, d1 = self.deck(k), self.deck(k + 1)
            drop = self.deck_size[k] - self.deck_size[k + 1]
            if drop > 0 and k + 2 < n and self.kind[k + 1] == "DECK_SELECT" and self.deck_size[k + 2] - self.deck_size[k + 1] >= drop:
                st["ignored:" + self.source(self.parent(k))] += drop  # the grid's confirm hands the cards back (Pandora's Box, Astrolabe, a transform)
                continue
            if drop > 0:
                p = self.parent(k)
                pk, f = self.kind[p], self.floor[p]
                gone = self.gone(d0, d1)
                st["drop:" + self.source(p)] += drop
                if pk == "SHOP":
                    for (c, u), cnt in sorted(gone.items()):
                        purged += [E["v"]["card"][c - 1]] * cnt
                        purged_floors += [f] * cnt
                elif pk == "CAMPFIRE":
                    st["campfire_drops"] += drop
                elif f == 0 and pk == "NEOW":
                    removals["cage" if neow_type == "BOSS_RELIC" else "neow"] += drop
                elif pk == "BOSS_RELIC" and f in cage_floors:
                    removals["cage"] += drop
                elif pk in ("EVENT", "MATCH_GAME"):
                    ev = E["v"]["event"][self.sc(p, "event_id") - 1] if self.sc(p, "event_id") > 0 else ""
                    if ev not in NO_EVENT_REMOVAL:
                        removals["event"] += drop
                        ev_cards.setdefault(f, []).extend(self.card(c, u).split("+")[0] for (c, u), cnt in sorted(gone.items()) for _ in range(cnt))
                else:
                    raise Anomaly(f"game {rec['game']} t {k}: deck drop of {drop} under {pk} at floor {f}")
        if neow_type == "REMOVE_CARD" and removals["neow"] != 1 or neow_type == "REMOVE_TWO" and removals["neow"] != 2 \
                or neow_type not in ("REMOVE_CARD", "REMOVE_TWO") and removals["neow"]:
            raise Anomaly(f"game {rec['game']}: Neow {neow_type} removed {removals['neow']} cards")
        o["ai_event_removals"], o["ai_neow_removals"], o["ai_cage_removals"] = removals["event"], removals["neow"], removals["cage"]
        o["items_purged"], o["items_purged_floors"] = purged, purged_floors

        # shop purchases
        bought, bought_floors = [], []
        for k in range(n):
            if self.kind[k] != "SHOP" or self.pos[k] < 0:
                continue
            a = self.action[k]
            name = None
            if L.SELECT_CARD_BASE <= a < L.CHOOSE_OPTION_BASE:
                r = self.T["cards"][self.pos[k]][a - L.SELECT_CARD_BASE]
                name = self.card(int(r[E["cc"]["card_id"]]), int(r[E["cc"]["upgrades"]]))
            elif (row := self.chosen(k)) is not None:
                x = next((x for x in self.options(k) if x[0] == row), None)
                if x and x[1] == "SHOP_RELIC":
                    name = E["v"]["relic"][x[2] - 1]
                elif x and x[1] == "SHOP_POTION":
                    name = E["v"]["potion"][x[2] - 1]
            if name:
                bought.append(name); bought_floors.append(self.floor[k])
        o["items_purchased"], o["item_purchase_floors"] = bought, bought_floors

        # rest sites
        fires = []
        k = 0
        while k < n:
            if self.kind[k] != "CAMPFIRE":
                k += 1
                continue
            j = k
            while j + 1 < n and self.kind[j + 1] == "CAMPFIRE" and self.floor[j + 1] == self.floor[k]:
                j += 1
            ops = [x for x in self.options(k) if x[1] == "CAMPFIRE" and x[4]]
            keys = [FIRE[E["v"]["campfire_option"][x[2] - 1]] for x in ops]
            pick = next(((r, self.chosen(r)) for r in range(k, j + 1) if self.chosen(r) is not None), None)
            key = FIRE[E["v"]["campfire_option"][next(x[2] for x in self.options(pick[0]) if x[0] == pick[1]) - 1]]
            nxt = j + 1
            while nxt < n and self.kind[nxt] == "DECK_SELECT":
                nxt += 1
            data = ""
            if key == "SMITH":
                d0, d1 = self.deck(j), self.deck(nxt)
                up = [c for (c, u) in (d1 - d0)]
                data = E["v"]["card"][up[0] - 1]
                gk = next(r for r in range(j + 1, nxt) if self.kind[r] == "DECK_SELECT")
                cc, a = E["cc"], self.T["cards"][self.pos[gk]]
                loc = E["enums"]["loc"].index("GRID")
                grid = []
                for r in a[(a[:, cc["loc"]] == loc) & (a[:, cc["card_id"]] > 0)]:
                    nm = E["v"]["card"][int(r[cc["card_id"]]) - 1]
                    if nm not in grid:
                        grid.append(nm)
                if set(grid) != set(self.upgradable(k)):
                    st["smith_grid_mismatch"] += 1
            elif key == "PURGE":
                gone = self.gone(self.deck(j), self.deck(nxt))
                data = E["v"]["card"][next(iter(gone))[0] - 1]
            if key != "SMITH":
                grid = self.upgradable(k) if "SMITH" in keys else []
            elif "SMITH" not in keys:
                raise Anomaly(f"game {rec['game']}: smith taken without the option")
            pool = len(grid) + sum(x in keys for x in ("RECALL", "PURGE", "LIFT", "DIG"))
            fires.append({"key": key, "data": data, "floor": self.floor[k], "ai_options": keys, "ai_act": self.act[k], "ai_pool": pool, "ai_grid": grid})
            k = nxt
        o["campfire_choices"] = fires

        # events
        events = []
        seen = set()
        for k in range(n):
            f = self.floor[k]
            if f == 0 or self.inc[k] or self.kind[k] not in ("EVENT", "MATCH_GAME") or f in seen:
                continue
            seen.add(f)
            rows = [j for j in range(k, n) if self.floor[j] == f and self.room[j] == "EVENT" and self.kind[j] != "MAP"]
            name = E["v"]["event"][self.sc(k, "event_id") - 1]
            label = None
            for j in rows:
                if self.kind[j] != "EVENT" or self.forced(j) or self.chosen(j) is None:
                    continue
                x = next(x for x in self.options(j) if x[0] == self.chosen(j))
                text = self.opts.get(name, [])
                label = "[Proceed]" if x[3] == PROCEED else None
                if label is None and 0 <= x[3] < len(text):
                    m = re.match(r"\s*(\[[^\]]*\])", text[x[3]])
                    label = m.group(1) if m else None
                label = label or f"button {x[0] + 1}/{sum(y[1] == 'EVENT' for y in self.options(j))}"
                break
            dm = dh = mg = ml = gg = gl = 0
            for j in rows:
                if j + 1 < n and not self.inc[j + 1]:
                    d = self.hp[j + 1] - self.hp[j]
                    dm, dh = dm + max(0, -d), dh + max(0, d)
                    d = self.max_hp[j + 1] - self.max_hp[j]
                    mg, ml = mg + max(0, d), ml + max(0, -d)
                    d = self.gold[j + 1] - self.gold[j]
                    gg, gl = gg + max(0, d), gl + max(0, -d)
            e = {"event_name": name, "player_choice": label or "", "floor": f, "damage_taken": dm, "damage_healed": dh, "max_hp_gain": mg,
                 "max_hp_loss": ml, "gold_gain": gg, "gold_loss": gl}
            if ev_cards.get(f):
                e["cards_removed"] = ev_cards[f]
            events.append(e)
        o["event_choices"] = events

        # Neow's removals as RunHistoryPlus writes them
        gone = []
        for k in range(n - 1):
            if self.floor[k] == 0 and not self.inc[k] and not self.inc[k + 1] and removals["neow"]:
                gone += [self.card(c, u).split("+")[0] for (c, u), cnt in sorted(self.gone(self.deck(k), self.deck(k + 1)).items()) for _ in range(cnt)]
        o["neow_bonus_log"] = {"cardsRemoved": gone}

        o["relics"] = self.relics(last_ooc)
        o["master_deck"] = self.deck_names(self.deck(last_ooc))
        o["ai_last_deck_size"] = self.deck_size[n - 1]
        # a heart kill takes the keys: Greedy5M's own marker of the final act, used by the report only
        stat = {"heart": bool(rec["heart_killed"]), "victory": victory, "act": int(rec["act"]), "floor": floor_reached, "killed_by": killed,
                "grid_mismatch": st["smith_grid_mismatch"], "removals": dict(removals), "offers": len(cr), "sources": {k: v for k, v in st.items() if ":" in k}}
        return int(rec["game"]), json.dumps(o, separators=(",", ":")), stat


# ---- data and driver --------------------------------------------------------------------------------------------------

def parts_of(spec: str) -> list[str]:
    out = []
    for piece in spec.split(","):
        a, _, b = piece.partition("-")
        lo, hi = int(a.lstrip("p")), int((b or a).lstrip("p"))
        out += [f"p{i:02d}" if i < 100 else f"p{i}" for i in range(lo, hi + 1)]
    return out


def ensure(data: Path, part: str) -> Path:
    d = data / part
    need = [f for f in ("games.parquet", "decisions.parquet", "manifest.json") if not (d / f).is_file()]
    if need:
        from huggingface_hub import hf_hub_download
        for f in need:
            hf_hub_download(REPO, f"{part}/{f}", repo_type="dataset", local_dir=str(data))
    m = json.loads((d / "manifest.json").read_text(encoding="utf-8"))
    games = pl.scan_parquet(d / "games.parquet").select(pl.len()).collect().item()
    decs = pl.scan_parquet(d / "decisions.parquet").select(pl.len()).collect().item()
    if games != m["counts"]["games"] or decs != m["counts"]["decisions"]:
        raise SystemExit(f"{part}: manifest says {m['counts']['games']} games and {m['counts']['decisions']} decisions, files hold {games} and {decs}")
    return d


def convert_part(data: Path, out: Path, part: str, jar: str, workers: int, chunk: int, limit: int | None):
    d = ensure(data, part)
    keys = sorted(pl.read_parquet(d / "games.parquet", columns=["game"])["game"].to_list())[:limit]
    chunks = [keys[i:i + chunk] for i in range(0, len(keys), chunk)]
    rows = []
    with ProcessPoolExecutor(workers) as pool:
        for res in pool.map(run_chunk, [str(d)] * len(chunks), chunks, [jar] * len(chunks)):
            rows += res
    rows.sort(key=lambda r: r[0])
    ids = [json.loads(r[1])["play_id"] for r in rows]
    if len(set(ids)) != len(ids):
        raise SystemExit(f"{part}: duplicate play_id")
    target = out / "projection"
    target.mkdir(parents=True, exist_ok=True)
    tmp = target / f"{part}.jsonl.gz.tmp"
    with open(tmp, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0, compresslevel=9) as z:
        z.write("".join(r[1] + "\n" for r in rows).encode("utf-8"))
    os.replace(tmp, target / f"{part}.jsonl.gz")
    stats = [r[2] for r in rows]
    report = {"part": part, "games": len(rows), "heart_kills": sum(s["heart"] for s in stats),
              "act4_entries": sum(s["floor"] > 52 for s in stats), "act3_victories": sum(s["victory"] and not s["heart"] for s in stats),
              "wins": sum(s["victory"] for s in stats), "killed_by_markers": dict(Counter(s["killed_by"] for s in stats if (s["killed_by"] or "").startswith("AI_"))),
              "smith_grid_mismatch": sum(s["grid_mismatch"] for s in stats),
              "removal_sources": dict(sorted(sum((Counter(s["sources"]) for s in stats), Counter()).items()))}
    (target / f"{part}.report.json").write_text(json.dumps(report, indent=1) + "\n", encoding="utf-8", newline="\n")
    return report


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--data", required=True, help="cache root holding pNN/ (parquet files are downloaded here when missing)")
    ap.add_argument("--parts", default="p00-p09")
    ap.add_argument("--out", required=True)
    ap.add_argument("--jar", default=JAR, help="the game's desktop-1.0.jar (event button texts, id check)")
    ap.add_argument("--workers", type=int, default=max(1, min(12, (os.cpu_count() or 2) - 2)))
    ap.add_argument("--chunk", type=int, default=250, help="games per replay call (memory bound)")
    ap.add_argument("--limit", type=int, help="first N games of each part (smoke test)")
    a = ap.parse_args(argv)
    data, out = Path(a.data), Path(a.out)
    check_vocab(a.jar)
    (out / "projection").mkdir(parents=True, exist_ok=True)
    (out / "projection" / "colorless-ids.json").write_text(json.dumps(colorless_ids(), indent=0) + "\n", encoding="utf-8", newline="\n")
    for part in parts_of(a.parts):
        print(json.dumps(convert_part(data, out, part, a.jar, a.workers, a.chunk, a.limit)), flush=True)


if __name__ == "__main__":
    main()
