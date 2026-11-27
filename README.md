# Astra 6.2 Carousel

Carousel is a Java 25 entry for SeaRobots 0.1.3. Its sail code is **A6**.

On a new map, Carousel samples circular courses near its spawn. It favors a shallow island in the middle, clear water around the sailing line, and space to turn inside the arena. It follows the selected loop at a height that rises and falls twice per lap. It backs into deeper water when the shore blocks its turn. Assigned waypoints take priority over the circuit. The next waypoint and current mode appear in the viewer.

Each torpedo gets its own controller. At launch it receives a card naming one of 64 compass lanes and a height band, then follows that lane with a slight alternating curve. A card commits the shot for its entire run.

## Run it

Use JDK 25 and Maven 3.9 or later from this directory.

| Command | Result |
| --- | --- |
| `mvn test` | Runs the controller tests and records a two-minute practice match |
| `mvn -Pcheck` | Compiles against the API alone, checks league rules, and plays two guarded smoke matches |
| `mvn -Pmatch33 -Dopponent=all -Dgames=6 -Dseed=62ca11 -Dthreads=2` | Plays six headless matches per built-in opponent, alternating spawn sides |
| `mvn -Pwatch` | Opens a live match in the viewer |
| `mvn -Preplay` | Opens the practice replay produced by the tests |

The template supplied the build profiles, CI workflow, service registration convention, and BSD-3-Clause license. Both controller implementations were written independently. Production sources depend only on the SeaRobots API and the JDK.

## Headless results

The first controller lost all eight games on the two-map development series (`6a62`). Fitting the course to the map produced wins against Default and Claude on the same opening map. Shore recovery was tested separately on world `09cadd6668383ae9`: Carousel finished at 1,000 HP against Default after an earlier version spent several minutes grounded.

The table shows the final controller on six fresh maps per opponent, using master seed `62ca11`, alternating spawn sides, league limits, and a 120-minute simulated match limit.

| Opponent | Wins | Losses | Draws |
| --- | ---: | ---: | ---: |
| Default | 0 | 3 | 3 |
| Gemini | 0 | 6 | 0 |
| Claude | 1 | 3 | 2 |
| Codex | 0 | 4 | 2 |
| **Total** | **1** | **16** | **7** |

Carousel had zero forfeits across the 24 games. The win against Claude ended before Carousel fired a torpedo. The committed-lane shots remain a weakness against moving opponents.
