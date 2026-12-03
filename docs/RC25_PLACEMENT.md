# RC25 wilderness structure placement

## Badlands placement

The Sunspire Lieutenant search exhausted 81 sites. RC23 and RC24 allowed the six coloured terracotta layers only when the biome at that exact block was badlands, wooded badlands or eroded badlands. The replay found orange, white and red terracotta layers continuing into neighbouring desert, plains and stony peaks biomes. A single such block in a 147 by 147 safety buffer could reject an otherwise buildable site.

A read-only replay reproduced the first material obstruction at all 14 coordinates that reached the buffer scan. Five of those buffers cleared with RC25. The other nine contained planks, a slab, a rail, a fence or a cobweb. Two had first stopped at waterlogged sea pickles. At the five cleared centres the packaged grader accepted five A-rank camps and four S-rank towers using terrain from the backup. Four centres are close together and have overlapping buffers. One tower site still failed the apron slope check.

## Search comparison

Eight paired pseudo-random runs per hall used Java Random seeds 1 through 8, an empty site pool and the default 81 attempts. The three distance bands were 500 to 800, 800 to 1,200 and 1,200 to 2,000 blocks. The RC24 comparison followed its sector, grid and distance ordering. The RC25 run used the packaged candidate and pad selection code.

For the comparison, a patch counted when every column in the footprint and four-block apron had a common dry foundation material at its saved motion-blocking height excluding leaves, with at most three blocks of total height variation. Both versions used the same material list including the six terracotta layers. The screen measured how often each search found promising terrain. A real grade also inspects blocks under the surface, clearance, slope transitions and grading volume.

| Searches finding at least one such patch | RC24 | RC25 |
| --- | ---: | ---: |
| A-rank camp, first 12 attempts | 13/48 | 20/48 |
| S-rank tower, first 12 attempts | 14/48 | 30/48 |
| A-rank camp, up to 81 attempts | 31/48 | 47/48 |
| S-rank tower, up to 81 attempts | 35/48 | 48/48 |

Only existing terrain in the supplied overworld ZIP contributed a success. Across 3,888 candidate slots per version and rank, 281 RC24 camp patches, 280 RC24 tower patches, 270 RC25 camp patches and 267 RC25 tower patches lacked complete saved terrain. The comparison used attempt counts and excluded server tick timing.

## Selected sites checked against the saved blocks

For each rank and hall, the first two RC25 patches that passed the height screen and the full material-buffer replay were shortlisted in attempt order across the eight seeds. The packaged Java grader then evaluated saved column heights and block materials in a Paper API fixture. The packaged grader found a passing camp and tower for each of the six hall layouts.

The replay covered terrain and the full block buffer. The fixture used an empty entity list. Live placement and restoration also depend on claims, locks, guild records, CoreProtect history and concurrent edits. A production operator subsequently reported a successful A-rank placement.

## Implementation and regression checks

RC25 spends attempts across distinct bearings and radii. Within each band it tries known validated centres first and rechecks them in place. For fresh sites it samples the footprint and apron after their chunks are ticketed. It can move the centre up to eight blocks along either axis within the same distance band. A move restarts the bounds and protection checks for the new coordinates. The original site wins tied terrain scores. The block scan keeps its configured per-tick budget. A survey handles up to eight ready chunk futures per tick and starts at most one cold request per tick.

The six unglazed layers are accepted in every biome for ground, grading and the material buffer. A player can place identical terracotta. The standalone material check therefore cannot distinguish a player-built wall made exclusively of those layers from terrain. Claims, locks, guild infrastructure, other building materials and available placement history still provide evidence of a build. A waterlogged sea pickle is accepted in the surrounding buffer. Dry sea pickles, glazed terracotta and the other dyed terracotta colours still flag possible construction.

After building the JAR and dependency classpath, run the packaged regression fixtures with `python tools/encounters/check.py PlacementSearchCheck` and `python tools/encounters/check.py BadlandsTerrainCheck`. They exercise distance bands, pool priority, pad limits for both ranks, terracotta across biome boundaries, aquatic vegetation and both structure grades. The broader SearchCheck queue fixture on Windows stops during guild-store setup when the JVM attempts to flush a directory.
