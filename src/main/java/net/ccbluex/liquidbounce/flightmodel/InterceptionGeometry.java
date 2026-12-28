package net.ccbluex.liquidbounce.flightmodel;

import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Open-air charge trajectories with a nominal entry into the pearl's swept segment. */
public final class InterceptionGeometry {
    public static final double CENTER_Y = .15625 - .15F;
    public static final double SPREAD_PER_TICK = 1.5 * .0172275;

    private static final Axis[] AXES = Axis.values();
    private static final double[] ENTRY_FRACTIONS = {.5, .2, .35, .65, .8};

    private InterceptionGeometry() {}

    public static double halfWidth(int pearlAge) {
        return .15625 + Math.clamp((pearlAge - 2) / 20f, 0f, .3f);
    }

    public record Candidate(Vec3 direction, Vec3 relativeStart, double prior) {}

    /** The base is the charge's inherited displacement, including the box's vertical center offset. */
    public static List<Candidate> candidates(Vec3 start, Vec3 step, Vec3 base, int flightTicks, double half) {
        double radius = 1.5 * flightTicks;
        double spread = SPREAD_PER_TICK * flightTicks;
        Vec3 middle = start.add(step.scale(.5));
        if (Math.abs(middle.distanceTo(base) - radius) > step.length() * .5 + Math.sqrt(3) * half) {
            return List.of();
        }

        List<Candidate> candidates = new ArrayList<>();
        AABB centeredBox = AABB.ofSize(Vec3.ZERO, 2 * half, 2 * half, 2 * half);
        for (Axis axis : AXES) {
            double delta = step.get(axis);
            if (Math.abs(delta) < 1e-6) continue;
            Vec3 radial = middle.subtract(base).with(axis, 0).normalize();
            if (radial.lengthSqr() == 0) {
                radial = Vec3.ZERO.with(axis == Axis.X ? Axis.Y : Axis.X, 1);
            }
            Vec3 tangent = Vec3.ZERO.with(axis, 1).cross(radial);

            for (double fraction : ENTRY_FRACTIONS) {
                double fixed = start.get(axis) + fraction * delta - base.get(axis) + Math.copySign(half, delta);
                double remaining = radius * radius - fixed * fixed;
                if (remaining < 0) continue;
                for (int side = -2; side <= 2; side++) {
                    double offset = side * half * .30;
                    if (offset * offset > remaining) continue;
                    Vec3 travel = radial.scale(Math.sqrt(remaining - offset * offset))
                        .add(tangent.scale(offset)).with(axis, fixed);
                    Vec3 relativeStart = start.subtract(base.add(travel));
                    if (centeredBox.clip(relativeStart, relativeStart.add(step)).isEmpty()) continue;

                    double prior = Math.min(1, entryChance(relativeStart.add(step.scale(.5)), step, half, spread));
                    candidates.add(new Candidate(travel.scale(1 / radius), relativeStart, prior));
                }
            }
        }
        return candidates;
    }

    // Integrate the probability mass of crossing either half of each leading face.
    public static double entryChance(Vec3 middle, Vec3 step, double half, double spread) {
        double chance = 0;
        for (Axis axis : AXES) {
            double delta = step.get(axis);
            if (Math.abs(delta) < 1e-7) continue;
            for (int part = -1; part <= 1; part += 2) {
                double fraction = part * .25;
                double face = middle.get(axis) + Math.copySign(half, delta) + fraction * delta;
                double probability = mass(face, Math.abs(delta) * .25, spread);
                for (Axis other : AXES) {
                    if (other != axis) probability *= mass(middle.get(other) + fraction * step.get(other), half, spread);
                }
                chance += probability;
            }
        }
        return chance;
    }

    private static double mass(double offset, double half, double spread) {
        return cumulative((offset + half) / spread) - cumulative((offset - half) / spread);
    }

    private static double cumulative(double value) {
        double tail = Math.max(0, 1 - Math.abs(value));
        return value < 0 ? .5 * tail * tail : 1 - .5 * tail * tail;
    }
}
