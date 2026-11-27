package searobots.astra;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import se.hirt.searobots.api.*;
import se.hirt.searobots.engine.LeagueSparringRunner;
import static org.junit.jupiter.api.Assertions.*;

class CarouselTest {
    @Test
    void viewerFindsTheControllerAndEachShotOwnsItsState() {
        var sub = ServiceLoader.load(SubmarineController.class).stream()
                .filter(provider -> provider.type() == AstraSubmarine.class).findFirst().orElseThrow().get();
        assertEquals("A6", sub.shortName());
        var first = sub.createTorpedoController();
        assertInstanceOf(CarouselTorpedo.class, first);
        assertNotSame(first, sub.createTorpedoController());
    }

    @Test
    void laneWrapsAtNorthAndHandlesMissingHeight() {
        assertEquals("0/-3", CarouselTorpedo.lane(-0.001, Double.NaN, -60));
        assertEquals("0/-3", CarouselTorpedo.lane(2 * Math.PI, -60, -10));
        assertEquals("16/-6", CarouselTorpedo.lane(Math.PI / 2, -119, -80));
    }

    @Test
    void recordsAShortLeagueMatchForTheReplayProfile() throws Exception {
        Path replays = Path.of("target", "replays");
        var options = new LeagueSparringRunner.Options(AstraSubmarine.class.getName(), "default",
                1, false, 0xA662L, 2, 1, true, LeagueSparringRunner.RecordMode.ALL, replays, null);
        var series = LeagueSparringRunner.runAll(options).getFirst();
        assertEquals(0, series.forfeits());
        var game = series.games().getFirst();
        assertTrue(game.ticks() > 0);
        assertTrue(Files.size(game.savedReplay()) > 0);
        Files.move(game.savedReplay(), replays.resolve("carousel-vs-default.srl"), StandardCopyOption.REPLACE_EXISTING);
    }

    private record ShotFrame(Pose self) implements TorpedoInput {
        public long tick() { return 1; }
        public double deltaTimeSeconds() { return 0.02; }
        public Velocity velocity() { return Velocity.ZERO; }
        public double speed() { return 8; }
        public double fuelRemaining() { return 50; }
    }

    private static final class ShotControls implements TorpedoOutput {
        double rudder, planes, throttle;
        public void setRudder(double value) { rudder = value; }
        public void setSternPlanes(double value) { planes = value; }
        public void setThrottle(double value) { throttle = value; }
    }

    @Test
    void aNewLaunchDiscardsThePreviousCard() {
        var shot = new CarouselTorpedo();
        var pose = Pose.at(0, 0, -60, 0);
        var frame = new ShotFrame(pose);
        var output = new ShotControls();
        var rules = MatchConfig.withDefaults(17);
        shot.onLaunch(new TorpedoLaunchContext(rules, null, pose.position(), 0, 0, "16/-5"));
        shot.onTick(frame, output);
        assertTrue(output.rudder > 0.9);
        assertTrue(output.planes < -0.9);
        shot.onLaunch(new TorpedoLaunchContext(rules, null, pose.position(), 0, 0, "bad/card"));
        shot.onTick(frame, output);
        assertEquals(0, output.rudder, 0.001);
        assertEquals(0, output.planes, 0.001);
        assertEquals(1, output.throttle);
    }
    private record Frame(long tick, SubmarineState self, EnvironmentSnapshot environment,
            List<SonarContact> activeSonarReturns) implements SubmarineInput {
        public double deltaTimeSeconds() { return 0.02; }
    }

    private static final class Output implements SubmarineOutput {
        Waypoint waypoint;
        String status;
        double throttle;

        public void setRudder(double value) {}
        public void setSternPlanes(double value) {}
        public void setBallast(double value) {}
        public void setThrottle(double value) { throttle = value; }
        public void publishWaypoint(Waypoint next) { waypoint = next; }
        public void setStatus(String value) { status = value; }
    }

    @Test
    void visitsAssignedGatesInOrderAndClearsThemBetweenMatches() {
        var map = new TerrainMap(new double[] {-500, -500, -500, -500}, 2, 2, -2000, -2000, 4000);
        var env = new EnvironmentSnapshot(map, List.of(), new CurrentField(List.of()));
        var match = new MatchContext(MatchConfig.withDefaults(33), map, env.thermalLayers(), env.currentField());
        var sub = new AstraSubmarine();
        sub.onMatchStart(match);
        sub.setObjectives(List.of(new StrategicWaypoint(200, 0, -70, null, null, null, 15, 8),
                new StrategicWaypoint(200, 300, -55, null, null, null, 15, 8)));
        var out = new Output();
        sub.onTick(frame(0, 0, 0, env), out);
        assertEquals(200, out.waypoint.x(), 0.001);
        assertEquals(0, out.waypoint.y(), 0.001);
        sub.onTick(frame(25, 200, 0, env), out);
        assertEquals(300, out.waypoint.y(), 0.001);
        assertEquals(-55, out.waypoint.z(), 0.001);
        sub.onMatchStart(match);
        sub.onTick(frame(0, 0, 0, env), out);
        assertEquals("Circuit", out.status);
    }

    @Test
    void nearTheBoundaryTheNextWaypointIsFurtherInside() {
        var map = new TerrainMap(new double[] {-600, -600, -600, -600}, 2, 2, -8000, -8000, 16000);
        var env = new EnvironmentSnapshot(map, List.of(), new CurrentField(List.of()));
        var rules = MatchConfig.withDefaults(98);
        var sub = new AstraSubmarine();
        sub.onMatchStart(new MatchContext(rules, map, env.thermalLayers(), env.currentField()));
        double startX = rules.battleArea().distanceToBoundary(0, 0) - 380;
        var output = new Output();
        sub.onTick(frame(0, startX, 0, env), output);
        assertEquals("Return inside", output.status);
        assertTrue(output.waypoint.x() < startX - 400);
        assertTrue(rules.battleArea().contains(output.waypoint.x(), output.waypoint.y()));
    }
    @Test
    void backsTowardOpenWaterWhenTheShoreIsAhead() {
        var map = new TerrainMap(new double[] {-300, -300, -5, -5}, 2, 2, -500, -500, 1000);
        var env = new EnvironmentSnapshot(map, List.of(), new CurrentField(List.of()));
        var sub = new AstraSubmarine();
        sub.onMatchStart(new MatchContext(MatchConfig.withDefaults(8), map, env.thermalLayers(), env.currentField()));
        var out = new Output();
        sub.onTick(frame(0, 0, 440, env), out);
        assertEquals("Clear shore", out.status);
        assertTrue(out.waypoint.y() < 440);
        assertTrue(out.throttle < 0);
    }

    @Test
    void shoreRecoveryKeepsTheWholeWaypointInsideTheArena() {
        var map = new TerrainMap(new double[] {-20, -20, -20, -20}, 2, 2, -8000, -8000, 16000);
        var env = new EnvironmentSnapshot(map, List.of(), new CurrentField(List.of()));
        var rules = MatchConfig.withDefaults(8);
        var sub = new AstraSubmarine();
        sub.onMatchStart(new MatchContext(rules, map, env.thermalLayers(), env.currentField()));
        var out = new Output();
        sub.onTick(frame(0, 0, rules.battleArea().distanceToBoundary(0, 0) - 330, env), out);
        assertEquals("Clear shore", out.status);
        assertTrue(rules.battleArea().contains(out.waypoint.x(), out.waypoint.y()));
    }

    @Test
    void anEmptyOpeningSectorSendsTheNextPatrolTowardTheMiddle() {
        var map = new TerrainMap(new double[] {-500, -500, -500, -500}, 2, 2, -8000, -8000, 16000);
        var env = new EnvironmentSnapshot(map, List.of(), new CurrentField(List.of()));
        var match = new MatchContext(MatchConfig.withDefaults(14), map, env.thermalLayers(), env.currentField());
        var sub = new AstraSubmarine();
        sub.onMatchStart(match);
        var out = new Output();
        sub.onTick(frame(0, 0, 4500, env), out);
        var opening = out.waypoint;
        sub.onTick(frame(7500, 0, 4500, env), out);
        assertNotEquals(opening, out.waypoint);
        assertTrue(out.waypoint.y() < 4100);
        sub.onMatchStart(match);
        sub.onTick(frame(0, 0, 4500, env), out);
        assertEquals(opening, out.waypoint);

        var nearby = new SonarContact(0, 12, 500, true, -1, 0, 0, Double.NaN, 1,
                Double.NaN, -60, SonarContact.Classification.SUBMARINE);
        var current = frame(7500, 0, 4500, env);
        sub.onTick(new Frame(current.tick(), current.self(), env, List.of(nearby)), out);
        assertEquals(opening, out.waypoint, "A contact on the relocation tick keeps the current course");
    }

    private static Frame frame(long tick, double x, double y, EnvironmentSnapshot env) {
        return new Frame(tick, new SubmarineState(Pose.at(x, y, -70, 0), Velocity.ZERO, 0, 1000, 8), env, List.of());
    }
}
