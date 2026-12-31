"""Walk the three expansion plans in every orientation, without creative flight or jumps."""
from collections import deque
from pathlib import Path
import re

# Coordinates are across, elevation and inward from the original entrance.
DIRECTIONS = {"north": (0, 1), "east": (1, 0), "south": (0, -1), "west": (-1, 0)}
# Five boards, reception, trader and the three possible recycling mounts. Always keep
# an adjacent approach even if the chosen wall changes after an admin remodel.
SERVICE = {
    "stonewatch": [(8,0,7), (8,0,13), (-8,5,13), (8,5,3), (0,10,15),
                   (0,0,16), (6,0,4), (-5,0,16), (5,0,16), (9,0,5)],
    "tideglass": [(-8,0,7), (-8,0,12), (8,0,7), (-4,6,7), (4,6,7),
                  (0,0,10), (-5,6,15), (-5,0,5), (-3,0,5), (5,0,5)],
    "red-mesa": [(-11,0,5), (-11,0,8), (-11,0,11), (11,0,6), (11,0,10),
                 (0,0,10), (-12,0,16), (-4,0,4), (4,0,4), (-12,0,6)],
}
DESTINATIONS = {
    "stonewatch": [(-5,0,5), (-6,5,11), (-7,5,13), (0,5,-2), (5,5,6), (5,10,12), (0,10,14)],
    "tideglass": [(5,0,11), (5,6,18), (-15,0,8), (-14,1,15), (-14,6,9), (0,6,2),
                  (-11,6,15), (-12,6,15), (-11,18,16), (-14,18,19), (-14,18,11),
                  (-18,18,15), (-5,0,27), (5,0,27), (12,0,16)],
    "red-mesa": [(-5,0,6), (-5,-5,12), (0,-5,12), (0,-5,18), (6,-5,16), (-6,-5,16),
                 (4,5,12), (10,5,10), (0,5,1), (-10,5,7), (-9,10,7), (0,5,17),
                 (-10,5,12), (8,5,18), (-8,5,18)],
}
# First lower landing, ascending direction, rise and width.
FLIGHTS = {
    "stonewatch": [(-6,0,6,"north",5,2), (4,5,7,"north",5,2)],
    "tideglass": [(5,0,12,"north",6,2), (-12,6,16,"north",1,1), (-13,7,17,"west",3,1),
                  (-16,10,16,"south",3,1), (-15,13,13,"east",3,1), (-12,16,14,"north",2,1)],
    "red-mesa": [(-5,-5,11,"south",5,2), (4,0,7,"north",5,2)],
}


def check(plan: Path):
    layout, face = plan.stem.split("_")
    if layout not in FLIGHTS:
        return
    turns = ("SOUTH", "WEST", "NORTH", "EAST").index(face)
    blocks = {}
    for line in plan.read_text().splitlines():
        a, b, c, state, _ = line.split("\t")
        x, y, v = int(a), int(b), -int(c)
        for _ in range(turns):
            x, v = -v, x
        blocks[x, y, v] = state.removeprefix("minecraft:")

    def name(p):
        return blocks.get(p, "air").partition("[")[0]

    def clear(p):
        material = name(p)
        return material in ("air", "ladder", "wall_torch") or material.endswith(
            ("_banner", "_door", "_sign", "_carpet", "_button"))

    def supports(p):
        material = name(p)
        return (material == "ladder" or (not clear(p) and not material.endswith(
            ("_fence", "_wall", "_bars", "_bed", "_pane", "_chain", "_leaves", "_gate",
             "_trapdoor", "lectern", "water")) and material not in
            ("lantern", "chest", "flower_pot", "cake", "campfire", "decorated_pot")))

    def climb(lower, upper):
        x, y, v = lower
        u, _, w = upper
        if not name(upper).endswith("_stairs") or "half=top" in blocks[upper]:
            return False
        direction = re.search("facing=([a-z]+)", blocks[upper])
        dx, dv = DIRECTIONS[direction[1] if direction else "north"]
        for _ in range(turns):
            dx, dv = -dv, dx
        return (u-x, w-v) == (dx, dv) and clear((x, y+3, v))

    def require(ok, what, p):
        if not ok:
            raise AssertionError(f"{plan.name}: {what} at {p} ({blocks.get(p, 'air')})")

    floors = {(x,y,v) for x,y,v in blocks if supports((x,y,v))
              and clear((x,y+1,v)) and clear((x,y+2,v))}
    entry = (0,0,1)
    require(entry in floors, "obstructed entrance", entry)
    seen = {entry}
    queue = deque([entry])

    def visit(pos):
        if pos in floors and pos not in seen:
            seen.add(pos)
            queue.append(pos)

    while queue:
        x, y, v = queue.popleft()
        for dx, dv in DIRECTIONS.values():
            a, b = x+dx, v+dv
            visit((a,y,b))
            if climb((x,y,v), (a,y+1,b)):
                visit((a,y+1,b))
            if climb((a,y-1,b), (x,y,v)):
                visit((a,y-1,b))
        for offset in (-1, 1):
            if name((x,y+max(0,offset),v)) == "ladder":
                visit((x,y+offset,v))

    beds = [(x,y-1,v) for (x,y,v), state in blocks.items() if "_bed[" in state and "part=foot" in state]
    require(len(beds) == {"stonewatch":3, "tideglass":0, "red-mesa":8}[layout],
            "unexpected number of beds", entry)
    for x, y, v in SERVICE[layout] + beds:
        require(any((x+dx,y,v+dv) in seen for dx,dv in DIRECTIONS.values()), "inaccessible service or bed", (x,y,v))
    for pos in DESTINATIONS[layout]:
        require(pos in seen, "unreachable destination", pos)
    # An alternate path to the same room can hide a chair across a landing.
    passages = []
    if layout == "stonewatch":
        desks = SERVICE[layout][:5]
        actual = {(x,y-1,v) for x,y,v in blocks if name((x,y,v)) == "lectern"}
        require(actual == set(desks), "missing or duplicate station", entry)
        for (x,y,v), facing in zip(desks, ("west", "west", "east", "north", "south")):
            dx, dv = DIRECTIONS[facing]
            reader = (x+dx, y, v+dv)
            book = (x, y+1, v)
            sign = (x-dx, y+2, v-dv)
            require(reader in seen, "cannot stand in front of book", reader)
            require(name(sign) == "dark_oak_sign", "missing desk label", sign)
            face = re.search("facing=([a-z]+)", blocks[book])
            ux, uv = DIRECTIONS[face[1] if face else "north"]
            for _ in range(turns):
                ux, uv = -uv, ux
            require((dx,dv) == (ux,uv), "book turned away from reader", book)
        for p in [(-9,7,12), (-9,7,15)]:
            require(name(p) == "lantern", "missing gallery light", p)
        for x in (-1, 1):
            require(name((x,11,15)) == "cartography_table", "missing map table", (x,11,15))
        passages = ([(x,5,11) for x in range(-8,-4)] + [(-8,5,v) for v in range(7,11)]
                    + [(7,5,v) for v in range(4,14)] + [(6,5,6), (8,5,4), (8,5,5), (9,5,5)]
                    + [(x,10,12) for x in range(6)] + [(0,10,v) for v in (13,14)])
    if layout == "tideglass":
        passages = [(x,6,v) for x in (-1,0,1) for v in range(17,20)]
    for x, y, v in passages:
        require((x,y,v) in seen, "blocked upper walkway", (x,y+1,v))
        require(not name((x,y,v)).endswith("_stairs"), "uneven upper walkway", (x,y,v))
    treads = 0
    for x, y, v, direction, height, width in FLIGHTS[layout]:
        dx, dv = DIRECTIONS[direction]
        for j in range(height):
            for k in range(width):
                u, h, w = x+j*dx+k*abs(dv), y+j+1, v+j*dv+k*abs(dx)
                step, lower = (u,h,w), (u-dx,h-1,w-dv)
                require(step in seen and lower in seen and climb(lower,step), "invalid stair", step)
                treads += 1
    for u, y, v in [(-3,0,-2), (3,1,20) if layout=="tideglass" else (3,0,-2)]:
        for x in range(u-1,u+2):
            for z in range(v-1,v+2):
                for h in range(y,y+3):
                    require(name((x,h,z)) == "air", "blocked guard post", (x,h,z))
    print(f"{plan.stem} routes={len(SERVICE[layout])+len(DESTINATIONS[layout])+len(beds)+treads}"
          f" treads={treads} beds={len(beds)} guard_posts=2 walkway={len(passages)}")


if __name__ == "__main__":
    import sys
    for file in sorted(Path(sys.argv[1]).glob("*.tsv")):
        check(file)
