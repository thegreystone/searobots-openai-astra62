package searobots.astra;

import se.hirt.searobots.api.TorpedoController;
import se.hirt.searobots.api.TorpedoInput;
import se.hirt.searobots.api.TorpedoLaunchContext;
import se.hirt.searobots.api.TorpedoOutput;

// An arcade-style lane shot. Its path is committed at launch.
public final class CarouselTorpedo implements TorpedoController {
    private double side;
    private double heading;
    private double laneHeight;
    private double age;

    // A lane is a compass notch and a floor on the game's board. Adjacent
    // shots on different notches bend in opposite directions.
    static String lane(double bearing, double z, double fallbackZ) {
        int notch = Math.floorMod((int) Math.round(bearing * 32 / Math.PI), 64);
        int floor = (int) Math.round((Double.isFinite(z) ? z : fallbackZ) / 20);
        return notch + "/" + floor;
    }

    @Override
    public void onLaunch(TorpedoLaunchContext context) {
        heading = context.launchHeading();
        laneHeight = context.launchPosition().z();
        side = 0;
        String card = context.missionData();
        if (card != null && card.contains("/")) {
            int cut = card.indexOf('/');
            try {
                int notch = Integer.parseInt(card.substring(0, cut));
                int floor = Integer.parseInt(card.substring(cut + 1));
                heading = Math.floorMod(notch, 64) * Math.PI / 32;
                laneHeight = Math.clamp(floor * 20.0, context.config().ratedDepth(), -5);
                side = (notch % 2 == 0) ? 1 : -1;
            } catch (NumberFormatException ignored) {
                // An empty or invalid card runs straight down the launch lane.
            }
        }
        age = 0;
    }

    @Override
    public void onTick(TorpedoInput input, TorpedoOutput output) {
        age += input.deltaTimeSeconds();
        double arc = side * 0.12 * Math.sin(age / 11);
        double turn = AstraSubmarine.angle(heading + arc - input.self().heading());
        output.setRudder(AstraSubmarine.clamp(2 * turn));
        double height = laneHeight - input.self().position().z();
        output.setSternPlanes(AstraSubmarine.clamp(0.035 * height - 2 * input.self().pitch()));
        output.setThrottle(1);
    }
}
