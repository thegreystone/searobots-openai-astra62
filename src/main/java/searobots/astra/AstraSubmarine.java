package searobots.astra;

import java.util.List;
import se.hirt.searobots.api.MatchConfig;
import se.hirt.searobots.api.MatchContext;
import se.hirt.searobots.api.SonarContact;
import se.hirt.searobots.api.StrategicWaypoint;
import se.hirt.searobots.api.SubmarineController;
import se.hirt.searobots.api.SubmarineInput;
import se.hirt.searobots.api.SubmarineOutput;
import se.hirt.searobots.api.TerrainMap;
import se.hirt.searobots.api.TorpedoController;
import se.hirt.searobots.api.TorpedoLaunchCommand;
import se.hirt.searobots.api.Vec3;
import se.hirt.searobots.api.Waypoint;

public final class AstraSubmarine implements SubmarineController {
    private static final double CIRCUIT_DEPTH = -30;
    private static final double CIRCUIT_POWER = 0.64;
    private static final double[] RADII = {290, 430, 610};
    private static final int[] CENTER_OFFSETS = {0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5};
    private static final int[] COURSE_OFFSETS = {0, -1, 1, -2, 2, -3, 3, -4, 4};
    private static final double OPENING_LAP_SECONDS = 150;
    private static final double[] RING_X = new double[32];
    private static final double[] RING_Y = new double[RING_X.length];
    private static final double[] COURSE_ALIGNMENT = new double[5];
    // Opposite points first, then bisect the unsampled arcs.
    private static final int[] CLEARANCE_ORDER = {
            0, 16, 8, 24, 4, 20, 12, 28,
            2, 18, 10, 26, 6, 22, 14, 30,
            1, 17, 9, 25, 5, 21, 13, 29,
            3, 19, 11, 27, 7, 23, 15, 31
    };

    static {
        for (int i = 0; i < RING_X.length; i++) {
            double a = i * Math.PI / 16;
            RING_X[i] = Math.sin(a);
            RING_Y[i] = Math.cos(a);
        }
        for (int i = 0; i < COURSE_ALIGNMENT.length; i++) {
            COURSE_ALIGNMENT[i] = 100 * Math.cos(i * 0.34);
        }
    }

    private MatchConfig rules;
    private List<StrategicWaypoint> objectives = List.of();
    private int objectiveIndex;
    private double centerX;
    private double centerY;
    private double radius;
    private int direction;
    private boolean enteredCircuit;
    private int nextSector;
    private double relocateAt;
    private boolean returning;
    private Waypoint waypoint;
    private double cruisePower;
    private double nextShot;
    private Waypoint openWater;
    private double openWaterUntil;
    private boolean backing;

    @Override
    public String name() {
        return "Astra 6.2 Carousel";
    }

    @Override
    public String shortName() {
        return "A6";
    }

    @Override
    public void onMatchStart(MatchContext context) {
        rules = context.config();
        objectives = List.of();
        objectiveIndex = 0;
        enteredCircuit = false;
        returning = false;
        waypoint = null;
        nextShot = 0;
        nextSector = 0;
        relocateAt = OPENING_LAP_SECONDS;
        openWater = null;
        backing = false;
    }

    @Override
    public void setObjectives(List<StrategicWaypoint> route) {
        objectives = List.copyOf(route);
        objectiveIndex = 0;
        enteredCircuit = false;
        returning = false;
        waypoint = null;
    }

    @Override
    public TorpedoController createTorpedoController() {
        return new CarouselTorpedo();
    }

    @Override
    public void onTick(SubmarineInput input, SubmarineOutput output) {
        var state = input.self();
        var pose = state.pose();
        var p = pose.position();
        handleContacts(input, output);
        if (waypoint == null || input.tick() % 25 == 0) {
            updateWaypoint(input, p);
        }
        double dx = waypoint.x() - p.x();
        double dy = waypoint.y() - p.y();
        double turn = angle(Math.atan2(dx, dy) - pose.heading());
        if (backing) {
            turn = angle(turn + Math.PI);
        }
        double rudder = clamp(2 * turn - 5 * state.velocity().angular().z());
        output.setRudder(state.surgeSpeed() < -0.5 ? -rudder : rudder);

        double heightError = waypoint.z() - p.z();
        double climb = state.velocity().linear().z();
        output.setSternPlanes(clamp(0.005 * heightError - 2.7 * pose.pitch() - 0.13 * climb));
        output.setBallast(Math.clamp(0.5 + 0.03 * heightError - 0.23 * climb, 0, 1));
        output.setThrottle(cruisePower);
        output.publishWaypoint(waypoint);
        String status = returning ? "Return inside" : "Circuit";
        if (objectiveIndex < objectives.size()) status = "Objective";
        if (openWater != null) status = "Clear shore";
        output.setStatus(status);
    }

    private void handleContacts(SubmarineInput input, SubmarineOutput output) {
        var state = input.self();
        var pose = state.pose();
        if (input.activeSonarCooldownTicks() == 0) {
            output.activeSonarPing();
        }
        double time = input.tick() * input.deltaTimeSeconds();
        for (var contact : input.activeSonarReturns()) {
            if (contact.classification() == SonarContact.Classification.SUBMARINE
                    && contact.range() > 0 && contact.range() < 1200) {
                relocateAt = Math.max(relocateAt, time + OPENING_LAP_SECONDS);
                if (state.torpedoesRemaining() > 0 && time >= nextShot
                        && Math.abs(angle(contact.bearing() - pose.heading())) < 1.5) {
                    String lane = CarouselTorpedo.lane(contact.bearing(), contact.estimatedDepth(), pose.position().z());
                    output.launchTorpedo(new TorpedoLaunchCommand(pose.heading(), pose.pitch(), rules.maxFuseRadius(), lane));
                    nextShot = time + 12;
                    break;
                }
            }
        }
    }

    private void updateWaypoint(SubmarineInput input, Vec3 p) {
        var terrain = input.environment().terrain();
        double time = input.tick() * input.deltaTimeSeconds();
        double floorHere = terrain.elevationAt(p.x(), p.y());
        if (openWater != null && time < openWaterUntil && floorHere > -65) {
            waypoint = openWater;
            return;
        }
        openWater = null;
        backing = false;
        double heading = input.self().pose().heading();
        double speed = input.self().surgeSpeed();
        double shoreStep = Math.max(20, Math.max(0, speed) * 4);
        double forwardFloor = highestAhead(terrain, p, heading, shoreStep);
        boolean clear = Math.max(floorHere, forwardFloor) < -31;
        if (!clear && leaveShore(terrain, p, heading, time)) return;

        // At cruising speed the clearance check and the steering check use the same cells.
        double hullStep = Math.max(12, speed * 4);
        if (hullStep != shoreStep) forwardFloor = highestAhead(terrain, p, heading, hullStep);
        pickWaypoint(input, p, Math.max(floorHere + 20, forwardFloor + 30));
    }

    private static double highestAhead(TerrainMap terrain, Vec3 p, double heading, double step) {
        double x = Math.sin(heading);
        double y = Math.cos(heading);
        double highest = Double.NEGATIVE_INFINITY;
        for (int j = 1; j <= 4; j++) {
            double d = j * step;
            highest = Math.max(highest, terrain.elevationAt(p.x() + d * x, p.y() + d * y));
        }
        return highest;
    }

    // If the bow is boxed in, keep the selected exit while the boat clears the shore.
    private boolean leaveShore(TerrainMap terrain, Vec3 p, double h, double time) {
        double best = Double.NEGATIVE_INFINITY;
        var arena = rules.battleArea();
        double reach = Math.min(400, arena.distanceToBoundary(0, 0) * 0.5);
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            double x = RING_X[2 * i];
            double y = RING_Y[2 * i];
            double endX = p.x() + reach * x;
            double endY = p.y() + reach * y;
            if (!arena.contains(endX, endY)) continue;
            double score = 0;
            for (int j = 1; j <= 8; j++) {
                double px = p.x() + (j * reach / 8) * x;
                double py = p.y() + (j * reach / 8) * y;
                double depth = -terrain.elevationAt(px, py);
                double edge = rules.battleArea().distanceToBoundary(px, py);
                score += Math.min(150, Math.min(depth, edge)) / j;
            }
            if (score > best) {
                best = score;
                openWater = new Waypoint(endX, endY, -8, true);
                backing = Math.cos(a - h) < -0.35;
            }
        }
        if (openWater == null) return false;
        waypoint = openWater;
        openWaterUntil = time + 24;
        cruisePower = backing ? -0.8 : 0.28;
        return true;
    }
    private void pickWaypoint(SubmarineInput input, Vec3 p, double hullFloor) {
        while (objectiveIndex < objectives.size()) {
            var goal = objectives.get(objectiveIndex);
            if (Math.hypot(goal.x() - p.x(), goal.y() - p.y()) > goal.arrivalRadius()) {
                double power = goal.targetSpeed() < 0 ? 0.65 : Math.pow(goal.targetSpeed() / rules.maxSubSpeed(), 2);
                steerAcrossMap(input, p, goal.x(), goal.y(), goal.preferredDepth(), Math.clamp(power, 0, 1), hullFloor);
                return;
            }
            objectiveIndex++;
        }

        var arena = rules.battleArea();
        double margin = arena.distanceToBoundary(p.x(), p.y());
        double buffer = Math.min(650, arena.distanceToBoundary(0, 0) * 0.20);
        if (margin < buffer || (returning && margin < 1.5 * buffer)) {
            returning = true;
            enteredCircuit = false;
            steerAcrossMap(input, p, 0, 0, CIRCUIT_DEPTH, 0.48, hullFloor);
            return;
        }
        returning = false;
        double time = input.tick() * input.deltaTimeSeconds();
        if (time >= relocateAt) {
            // First cross the middle, then visit the four outer sectors in order.
            // The arena's inradius also fits rectangular custom maps.
            double sectorRadius = nextSector == 0 ? 0 : arena.distanceToBoundary(0, 0) * 0.52;
            double a = nextSector * Math.PI / 2;
            chooseCircuit(input, p, sectorRadius * Math.sin(a), sectorRadius * Math.cos(a));
            nextSector = nextSector % 4 + 1;
            double toLoop = Math.abs(Math.hypot(centerX - p.x(), centerY - p.y()) - radius);
            double lapDistance = 2 * Math.PI * radius;
            double travelTime = (toLoop + lapDistance) / Math.max(1, 0.8 * rules.maxSubSpeed());
            relocateAt = time + Math.clamp(travelTime, 180, 780);
            enteredCircuit = true;
        } else if (!enteredCircuit) {
            chooseCircuit(input, p, p.x(), p.y());
            enteredCircuit = true;
        }
        double radial = Math.atan2(p.x() - centerX, p.y() - centerY);
        double ahead = radial + direction * 0.64;
        double courseHeight = CIRCUIT_DEPTH + 18 * Math.sin(2 * radial);
        steerAcrossMap(input, p, centerX + radius * Math.sin(ahead),
                centerY + radius * Math.cos(ahead), courseHeight, CIRCUIT_POWER, hullFloor);
    }

    // Favor clear water both on the patrol loop and where turns cut inside it.
    // Sample both shoulders because the boat cuts corners.
    private void chooseCircuit(SubmarineInput input, Vec3 p, double sectorX, double sectorY) {
        var map = input.environment().terrain();
        double best = Double.NEGATIVE_INFINITY;
        int bestOrder = Integer.MAX_VALUE;
        // Small custom arenas can have no room for a regulation-size loop.
        centerX = 0;
        centerY = 0;
        radius = Math.min(RADII[0], rules.battleArea().distanceToBoundary(0, 0) * 0.30);
        direction = 1;
        double buffer = Math.min(650, rules.battleArea().distanceToBoundary(0, 0) * 0.20);
        for (int ix : CENTER_OFFSETS) {
            for (int iy : CENTER_OFFSETS) {
                double cx = sectorX + ix * 350;
                double cy = sectorY + iy * 350;
                double edge = rules.battleArea().distanceToBoundary(cx, cy);
                if (edge < RADII[0] + buffer) continue;
                double infield = map.elevationAt(cx, cy);
                double fromCenter = Math.hypot(cx - sectorX, cy - sectorY);
                double infieldPenalty = 2 * Math.max(0, infield + 80);
                for (int k = 0; k < RADII.length; k++) {
                    double r = RADII[k];
                    if (edge < r + buffer) continue;
                    int order = ((ix + 5) * CENTER_OFFSETS.length + iy + 5) * RADII.length + k;
                    // An earlier cell in the original grid order also wins an exact tie.
                    double threshold = order < bestOrder ? Math.nextDown(best) : best;
                    double distancePenalty = 0.055 * Math.abs(fromCenter - r);
                    // Even a completely clear ring cannot exceed this score.
                    if (140 - infieldPenalty - distancePenalty <= threshold) continue;
                    double margin = ringClearance(map, cx, cy, r, threshold, infieldPenalty, distancePenalty);
                    double score = Math.min(140, margin) - 5 * Math.max(0, 80 - margin)
                            - infieldPenalty - distancePenalty;
                    if (score > threshold) {
                        best = score;
                        bestOrder = order;
                        centerX = cx;
                        centerY = cy;
                        radius = r;
                        double radial = Math.atan2(p.x() - cx, p.y() - cy);
                        direction = Math.sin(input.self().pose().heading() - radial) >= 0 ? 1 : -1;
                    }
                }
            }
        }
    }

    private double ringClearance(TerrainMap map, double cx, double cy, double r, double bestScore,
                                 double infieldPenalty, double distancePenalty) {
        double margin = 250;
        for (int j : CLEARANCE_ORDER) {
            double dx = RING_X[j];
            double dy = RING_Y[j];
            for (int k = -1; k <= 1; k++) {
                double band = r * 0.9 + k * 100;
                double x = cx + band * dx;
                double y = cy + band * dy;
                margin = Math.min(margin, -map.elevationAt(x, y));
                margin = Math.min(margin, rules.battleArea().distanceToBoundary(x, y));
            }
            // Even the remaining clear samples cannot remove the fixed penalties.
            if (margin - infieldPenalty - distancePenalty <= bestScore) break;
        }
        return margin;
    }

    // Choose the next short map segment. Adjacent headings can get around an island
    // without forcing the boat to climb to the surface for every intervening ridge.
    private void steerAcrossMap(SubmarineInput input, Vec3 p, double x, double y, double z, double power, double hullFloor) {
        var map = input.environment().terrain();
        double direct = Math.atan2(x - p.x(), y - p.y());
        double distance = Math.min(520, Math.hypot(x - p.x(), y - p.y()));
        double best = Double.NEGATIVE_INFINITY;
        int bestOffset = Integer.MIN_VALUE;
        double hullPenalty = 1.8 * Math.max(0, hullFloor - z);
        for (int i : COURSE_OFFSETS) {
            double alignment = COURSE_ALIGNMENT[Math.abs(i)];
            // Every candidate includes the clearance penalty at the current position.
            if (alignment - hullPenalty < best) break;
            double direction = direct + i * 0.34;
            double dx = distance * Math.sin(direction);
            double dy = distance * Math.cos(direction);
            double floor = hullFloor;
            for (int j = 1; j <= 8; j++) {
                floor = Math.max(floor, map.elevationAt(p.x() + dx * j / 8, p.y() + dy * j / 8) + 20);
            }
            double margin = rules.battleArea().distanceToBoundary(p.x() + dx, p.y() + dy);
            double score = alignment - 1.8 * Math.max(0, floor - z)
                    - 5 * Math.max(0, 120 - margin);
            if (score > best || (score == best && i < bestOffset)) {
                best = score;
                bestOffset = i;
                double depth = Math.min(-8, Math.max(Math.max(z, floor), rules.ratedDepth() + 20));
                waypoint = new Waypoint(p.x() + dx, p.y() + dy, depth, true);
                if (score == 100) break;
            }
        }
        cruisePower = power;
    }

    static double angle(double a) {
        return Math.IEEEremainder(a, 2 * Math.PI);
    }

    static double clamp(double value) {
        return Math.clamp(value, -1, 1);
    }
}
