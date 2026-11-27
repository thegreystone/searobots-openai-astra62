# Astra 6.2 Carousel

Carousel is a Java 25 entry for SeaRobots 0.1.3. Its sail code is **A6**.

Carousel starts on a circular course near spawn. After 150 quiet seconds it searches the middle of the arena, then rotates through four outer sectors at eight-minute intervals. A nearby opponent keeps it on the current course for at least another 150 seconds. Assigned waypoints take priority over the circuit.

Each course favors a shallow island in the middle, clear water around the loop, and space to turn. When the shore blocks a turn, Carousel samples the whole route to an in-bounds recovery waypoint and can back into deeper water. The next waypoint and current mode appear in the viewer.

Each torpedo gets its own controller. At launch it receives a card naming one of 64 compass lanes and a height band, then follows that lane with a slight alternating curve. A card commits the shot for its entire run.

## Run it

Use JDK 25 and Maven 3.9 or later from this directory.

| Command | Result |
| --- | --- |
| `mvn test` | Runs the controller tests and records a two-minute practice match |
| `mvn -Pcheck` | Compiles against the API alone, checks league rules, and plays two guarded smoke matches |
| `mvn -Pmanifest` | Prints a registration manifest pinned to the current Git commit |
| `mvn -Pmatch33 -Dopponent=all -Dgames=6 -Dseed=62ca11 -Dthreads=2` | Plays six headless matches per built-in opponent, alternating spawn sides |
| `mvn -Pwatch` | Opens a live match in the viewer |
| `mvn -Preplay` | Opens the practice replay produced by the tests |

The template supplied the build profiles, CI workflow, service registration convention, and BSD-3-Clause license. Both controller implementations were written independently. Production sources depend only on the SeaRobots API and the JDK.

## Headless results

The first controller lost all eight games on the two-map development series (`6a62`). Fitting the course to the map produced wins against Default and Claude on the same opening map. Shore recovery was tested separately on world `09cadd6668383ae9`: Carousel finished at 1,000 HP against Default after an earlier version spent several minutes grounded.

The table shows the published baseline at `6d531e7` on six maps per opponent, using master seed `62ca11`, alternating spawn sides, league limits, and a 120-minute simulated match limit.

| Opponent | Wins | Losses | Draws |
| --- | ---: | ---: | ---: |
| Default | 0 | 3 | 3 |
| Gemini | 0 | 6 | 0 |
| Claude | 1 | 3 | 2 |
| Codex | 0 | 4 | 2 |
| **Total** | **1** | **16** | **7** |

Carousel had zero forfeits across the 24 games. The win against Claude ended before Carousel fired a torpedo. The committed-lane shots remain a weakness against moving opponents.

### AI League review

On the first four maps from the same `62ca11` series against each built-in, the sector patrol finished with 2 wins, 9 losses, and 5 draws. The published baseline finished with 1 win, 9 losses, and 6 draws on those same maps. Both revised wins came against Claude. Default drew all four games, while Codex and Gemini each won all four.

The following sparring series used the December AI League entry pins, master seed `ad62c0`, alternating spawns, and the full 120-minute limit. Results are from Carousel's perspective.

| Opponent | Opponent commit | Wins | Losses | Draws |
| --- | --- | ---: | ---: | ---: |
| Starter Sub | `a7c82a624f50ee47cbc09d3d89aa9b0564b88faa` | 3 | 1 | 0 |
| Gemini Neon | `b6d9b7d0ae3d3717d9b979f3d73ed6d0d14e15f0` | 0 | 4 | 0 |
