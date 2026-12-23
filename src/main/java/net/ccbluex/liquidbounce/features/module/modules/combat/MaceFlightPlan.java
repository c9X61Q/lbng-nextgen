package net.ccbluex.liquidbounce.features.module.modules.combat;

import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** Discrete 1.21.11 projectile motion. All times are ticks, positions are relative to the launch eye. */
record MaceFlightPlan(Vec3 pearl, int tick, Vec3 destination) {
    record Intercept(Vec3 direction, int age, double error) {}
    record JumpShot(int jumpAt, int fireAt, Vec3 origin, Vec3 motion, Intercept shot) {}
    record Boost(int delay, MaceFlightPlan plan) {}
    record Landing(int age, Vec3 eye) {}

    // After Wind Burst both projectiles inherit a different player velocity.
    // Plan the charge two ticks after the pearl, while both are still in flight.
    static MaceFlightPlan airborne(Vec3 target, Vec3 inherited, Vec3 next, int landingAge) {
        Vec3 flat = target.with(Axis.Y, 0);
        Vec3 axis = flat.normalize();
        Vec3 windMotion = nextMotion(next, false);
        Vec3 origin = next.add(windMotion);
        MaceFlightPlan best = null;
        double cost = Double.POSITIVE_INFINITY;
        for (int age = 6; age < Math.min(landingAge - 1, 38); age++) {
            for (int step = -6; step <= 6; step++) {
                Vec3 horizontal = flat.add(axis.scale(step * .25)).scale(1 / travel(age))
                    .subtract(inherited.with(Axis.Y, 0));
                double y2 = 2.25 - horizontal.lengthSqr();
                if (y2 <= 0) continue;
                Vec3 shot = horizontal.with(Axis.Y, Math.sqrt(y2));
                Vec3 velocity = shot.add(inherited);
                Vec3 end = position(velocity, age);
                if (end.y < target.y + 6) continue;
                var catchShot = entryAt(velocity, 2, origin, windMotion, age, age);
                if (catchShot == null) continue;
                double score = age + Math.abs(step) * .45 + 55 * (1 + Math.max(-1, catchShot.error));
                if (score < cost) {
                    cost = score;
                    best = new MaceFlightPlan(shot.scale(1 / 1.5), age, end);
                }
            }
        }
        return best;
    }

    static Intercept airShot(Vec3 v, Vec3 target, int elapsed, Vec3 origin, Vec3 inherited, int landingAge) {
        Intercept best = null;
        for (int age = elapsed + 2; age < Math.min(landingAge - 1, 38); age++) {
            Vec3 offset = position(v, age).subtract(target);
            if (offset.y < 5 || offset.horizontalDistance() > 2.5) continue;
            var shot = entryAt(v, elapsed, origin, inherited, age, age);
            if (shot != null && (best == null || shot.error < best.error)) best = shot;
        }
        return best;
    }

    private static final double MIN_HEIGHT = .8;

    // The charge is pickable, the pearl isn't. The pearl must cross the top
    // or bottom face during a single tick, not just be inside the volume.
    static JumpShot highCatch(Vec3 v, int landingAge, Vec3 floor) {
        int peak = apex(v.y);
        // Use the previous 40.73-block launch as the boost baseline. The pearl
        // itself now travels higher to cross the charge faster on the way down.
        double peakRise = position(v, peak).y - floor.y;
        double minY = floor.y + (floor.y < -2 ? 41 * MIN_HEIGHT - 1.62 : MIN_HEIGHT * peakRise);
        JumpShot best = null;
        for (int t = Math.max(landingAge + 2, 2); t <= peak + 65; t++) {
            Vec3 start = position(v, t - 1);
            Vec3 end = position(v, t);
            if (t > peak && end.y < minY) break;
            if (start.y < minY || Math.abs(end.y - start.y) < .18) continue;
            Vec3 origin = floor;
            Vec3 motion = Vec3.ZERO;
            for (int j = 0; j <= 5; j++) {
                if (j > 0) {
                    motion = j == 1 ? new Vec3(0, .42F, 0) : nextMotion(motion, false);
                    origin = origin.add(motion);
                }
                Vec3 aim = start.lerp(end, .5).add(0, Math.copySign(HALF, end.y-start.y) - CENTER_Y, 0)
                    .subtract(origin);
                // Solve |aim - n * inherited| = speed * n before quantizing to ticks.
                double dot = aim.dot(motion);
                double a = 2.25 - motion.lengthSqr();
                int n = (int) Math.round((Math.sqrt(dot*dot + a * aim.lengthSqr()) - dot) / a);
                int fire = t - n - 1;
                if (n < 1 || fire - j < landingAge) continue;
                var shot = verticalEntry(v, t, fire, origin, motion);
                if (shot != null && (best == null || shot.error < best.shot.error)) {
                    best = new JumpShot(j == 0 ? -1 : fire - j, fire, origin, motion, shot);
                }
            }
        }
        return best;
    }

    static Intercept verticalEntry(Vec3 v, int age, int fire, Vec3 origin, Vec3 motion) {
        int n = age - fire - 1;
        if (n <= 0) return null;
        Vec3 start = position(v, age-1);
        Vec3 end = position(v, age);
        Vec3 diff = end.subtract(start);
        Vec3 base = origin.add(motion.scale(n)).add(0, CENTER_Y, 0);
        Vec3 mid = start.lerp(end, .5).subtract(base);
        Vec3 lateral = mid.with(Axis.Y, 0);
        double horizontal = lateral.horizontalDistance();
        double radius = 1.5 * n;
        Intercept best = null;
        for (int i = -4; i <= 4; i++) {
            double r = horizontal + i * .04;
            if (r < 0 || r >= radius) continue;
            double y = Math.sqrt(radius * radius - r * r);
            if (Math.abs(y - mid.y - Math.copySign(HALF, diff.y)) > Math.abs(diff.y)*.5) continue;
            Vec3 wind = lateral.normalize().scale(r).add(0,y,0);
            Vec3 center = base.add(wind);
            if (AABB.ofSize(center, 2*HALF, 2*HALF, 2*HALF).clip(start, end).isEmpty()) continue;
            double chance = entryChance(mid.subtract(wind), diff, SPREAD*n);
            double clearance = Math.min(HALF - Math.abs(mid.x-wind.x) - Math.abs(diff.x)*.5,
                HALF - Math.abs(mid.z-wind.z) - Math.abs(diff.z)*.5);
            clearance = Math.min(clearance, Math.abs(diff.y)*.5-Math.abs(y-mid.y-Math.copySign(HALF,diff.y))) - SPREAD*n;
            double score = clearance > .004 ? 1.1 + clearance : chance;
            if (best == null || score > -best.error) best = new Intercept(wind.normalize(), age, -score);
        }
        return best;
    }

    static MaceFlightPlan forCatch(Vec3 target, Vec3 movement) {
        // Aim for the target on descent. Aiming at it at the apex overshoots.
        int peak = apex(1.5 + movement.y);
        int t = peak + (movement.y > .4 ? 49 : 21);
        var offset = target.with(Axis.Y, 0);
        return solve(offset.scale(travel(peak) / travel(t)), movement);
    }

    // A long charge flight can scatter wider than the projectile hitbox.
    // Instead solve the earliest low arc into melee range and save the charge.
    static MaceFlightPlan approach(Vec3 target, Vec3 inherited) {
        Vec3 flat = target.with(Axis.Y, 0);
        double best = 1.2;
        MaceFlightPlan result = null;
        for (int t = 2; t <= 70; t++) {
            double distance = travel(t);
            double y = (target.y + 1.2 + TERMINAL * (t - distance)) / distance - inherited.y;
            if (Math.abs(y) >= 1.5) continue;
            Vec3 horizontal = flat.scale(1 / distance).subtract(inherited.with(Axis.Y, 0));
            Vec3 shot = horizontal.normalize().scale(Math.sqrt(2.25 - y * y)).with(Axis.Y, y);
            Vec3 end = position(shot.add(inherited), t);
            double miss = end.subtract(target).horizontalDistance();
            if (miss >= best) continue;
            best = miss;
            result = new MaceFlightPlan(shot.scale(1 / 1.5), t, end);
            if (miss < .45) break;
        }
        return result;
    }

    record TargetStep(AABB box, Vec3 motion) {}

    static Vec3 velocityAfterSample(Vec3 displacement, int ticks, double gravity) {
        Vec3 average = displacement.scale(1.0 / ticks);
        if (gravity == 0) return average;
        // movement(n) = (movement(0) + terminal) * drag^n - terminal
        // The samples measure the moves already completed, so return the velocity for the next move.
        double drag = .98F;
        double decay = Math.pow(drag, ticks);
        double sum = (1 - decay) / (1 - drag);
        double terminal = gravity * drag / (1 - drag);
        return average.with(Axis.Y, (displacement.y + ticks * terminal) / sum * decay - terminal);
    }

    // Match a fixed target box to each swept segment, including the time before the throw reaches the server.
    static MaceFlightPlan directHit(TargetStep target, Vec3 inherited, int leadTicks, double eyeHeight, double reach,
                                    UnaryOperator<TargetStep> advance) {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(target.box());
        MaceFlightPlan best = null;
        double bestScore = -1;
        int firstIntercept = 50;
        for (int t = 1; t <= Math.min(50, firstIntercept + 2); t++) {
            while (boxes.size() <= leadTicks + t + 3) {
                target = advance.apply(target);
                boxes.add(target.box());
            }
            Vec3 baseStart = position(inherited, t - 1);
            Vec3 baseEnd = position(inherited, t);
            for (int offset = -1; offset <= 1; offset++) {
                AABB box = boxes.get(Math.max(0, leadTicks + t + offset));
                if (box.distanceToSqr(baseEnd) > Math.pow(1.5 * travel(t) + .3, 2)) continue;
                for (int height = -1; height <= 1; height++) {
                    Vec3 center = box.getCenter().add(0, height * box.getYsize() * .2, 0);
                    Vec3 aim = pearlDirection(center.subtract(baseStart), center.subtract(baseEnd), t);
                    Vec3 initial = aim.scale(1.5).add(inherited);
                    int lastStep = t + 2;
                    var impact = directImpact(initial, boxes, leadTicks, lastStep, eyeHeight, reach);
                    if (impact == null) continue;
                    // Prefer shots with room for projectile spread and one tick of snapshot jitter.
                    double score = -impact.age() * .05;
                    int worst = PEARL_SPREAD_SAMPLES.length;
                    for (int jitter = -1; jitter <= 1; jitter++) {
                        int age = Math.max(0, leadTicks + jitter);
                        int hits = 0;
                        for (Vec3 spread : PEARL_SPREAD_SAMPLES) {
                            if (directImpact(initial.add(spread), boxes, age, lastStep, eyeHeight, reach) != null) {
                                hits++;
                            }
                        }
                        worst = Math.min(worst, hits);
                        score += jitter == 0 ? 2 * hits : hits;
                    }
                    if (worst <= PEARL_SPREAD_SAMPLES.length / 2) continue;
                    firstIntercept = Math.min(firstIntercept, t);
                    score += 4 * worst;
                    if (score > bestScore) {
                        bestScore = score;
                        best = new MaceFlightPlan(aim, impact.age(), impact.point());
                    }
                }
            }
        }
        return best;
    }

    private static Vec3 pearlDirection(Vec3 from, Vec3 to, int tick) {
        double startRadius = 1.5 * travel(tick - 1);
        double endRadius = 1.5 * travel(tick);
        double low = 0, high = 1;
        for (int i = 0; i < 8; i++) {
            double fraction = (low + high) * .5;
            double radius = startRadius + (endRadius - startRadius) * fraction;
            if (from.lerp(to, fraction).lengthSqr() > radius * radius) low = fraction;
            else high = fraction;
        }
        return from.lerp(to, (low + high) * .5).normalize();
    }

    private record PearlImpact(int age, Vec3 point) {}

    private static PearlImpact directImpact(Vec3 velocity, List<AABB> boxes, int leadTicks,
                                             int maxAge, double eyeHeight, double reach) {
        Vec3 start = position(velocity, 0);
        for (int t = 1; t <= maxAge; t++) {
            Vec3 end = position(velocity, t);
            AABB box = boxes.get(t + leadTicks);
            // Vanilla clips against the expanded box and requires an entry face on this step.
            Vec3 hit = box.inflate(Math.clamp((t - 2) / 20f, 0, .3f)).clip(start, end).orElse(null);
            if (hit != null) {
                return box.distanceToSqr(start.add(0, eyeHeight, 0)) <= reach * reach ? new PearlImpact(t, hit) : null;
            }
            start = end;
        }
        return null;
    }

    // Aim at the intercept, not the summit. The first three ticks allow the
    // server's spawn velocity to arrive before committing to a jump or throw.
    static MaceFlightPlan quick(Vec3 target, Vec3 inherited) {
        return quick(target, inherited, 3, Vec3.ZERO, true);
    }

    static MaceFlightPlan quick(Vec3 target, Vec3 inherited, int earliest, Vec3 origin, boolean canJump) {
        return quick(target, inherited, earliest, origin, canJump, false);
    }

    static MaceFlightPlan quick(Vec3 target, Vec3 inherited, int earliest, Vec3 origin, boolean canJump, boolean close) {
        Vec3 flat = target.with(Axis.Y, 0);
        MaceFlightPlan best = null;
        double cost = Double.POSITIVE_INFINITY;
        for (int t = Math.max(8, (int) (flat.length() / 1.5)); t <= 75 && t < cost; t++) {
            Vec3 horizontal = flat.scale(1 / travel(t)).subtract(inherited.with(Axis.Y, 0));
            double y2 = 2.25 - horizontal.lengthSqr();
            if (y2 <= 0) continue;
            Vec3 shot = horizontal.with(Axis.Y, Math.sqrt(y2));
            Vec3 v = shot.add(inherited);
            var jump = canJump ? atTick(v, target, earliest, origin, t, close)
                : runningAt(v, target, earliest, inherited.scale(earliest), inherited, t);
            if (jump == null || close && !closeRelease(jump.fireAt)) continue;
            double score = hitCost(v, target, jump, close);
            if (score < cost) {
                cost = score;
                best = new MaceFlightPlan(shot.scale(1 / 1.5), t, position(v, t));
            }
        }
        return best;
    }

    static JumpShot quickShot(Vec3 v, Vec3 target, int elapsed, Vec3 origin) {
        return quickShot(v, target, elapsed, origin, null);
    }

    static JumpShot quickShot(Vec3 v, Vec3 target, int elapsed, Vec3 origin, Vec3 drift) {
        return quickShot(v, target, elapsed, origin, drift, false);
    }

    static boolean closeRelease(int elapsed) {
        return elapsed >= 8 && elapsed <= 14;
    }

    static JumpShot quickShot(Vec3 v, Vec3 target, int elapsed, Vec3 origin, Vec3 drift, boolean close) {
        JumpShot best = null;
        double cost = Double.POSITIVE_INFINITY;
        for (int t = elapsed + 2; t <= 75 && t < cost; t++) {
            var jump = drift == null ? atTick(v, target, elapsed, origin, t, close)
                : runningAt(v, target, elapsed, origin, drift, t);
            if (jump == null || close && !closeRelease(jump.fireAt)) continue;
            double score = hitCost(v, target, jump, close);
            if (score < cost) {
                cost = score;
                best = jump;
            }
        }
        return best;
    }

    private static double hitCost(Vec3 v, Vec3 target, JumpShot jump, boolean close) {
        int age = jump.shot.age;
        Vec3 offset = position(v, age).subtract(target);
        // Include the fall to melee reach and penalize shots sensitive to spread.
        return age + Math.sqrt(25 * (offset.y - 3)) + 2 * offset.horizontalDistance()
            + (close ? 120 : 40) * Math.max(0, 1 + jump.shot.error);
    }

    private static JumpShot atTick(Vec3 v, Vec3 target, int elapsed, Vec3 origin, int t, boolean close) {
        Vec3 end = position(v, t);
        if (end.y < Math.max(4, target.y + 5) || end.subtract(target).horizontalDistance() >= 2) return null;
        Vec3 mid = position(v, t - 1).lerp(end, .5);
        JumpShot best = null;
        Vec3 motion = Vec3.ZERO;
        for (int j = 0; j <= 5; j++) {
            if (j > 0) {
                motion = j == 1 ? new Vec3(0, .42F, 0) : nextMotion(motion, false);
                origin = origin.add(motion);
            }
            Vec3 aim = mid.subtract(origin);
            double dot = aim.dot(motion);
            double a = 2.25 - motion.lengthSqr();
            int steps = (int) Math.round((Math.sqrt(dot * dot + a * aim.lengthSqr()) - dot) / a);
            int fire = t - steps - 1;
            if (fire - j < elapsed || close && !closeRelease(fire)) continue;
            var shot = entryAt(v, fire, origin, motion, t, t);
            if (shot != null && (best == null || shot.error < best.shot.error)) {
                best = new JumpShot(j == 0 ? -1 : fire - j, fire, origin, motion, shot);
            }
        }
        return best;
    }

    // When the player controls movement, keep the current velocity only until
    // the next update. The wind charge also inherits that velocity on release.

    private static JumpShot runningAt(Vec3 v, Vec3 target, int elapsed, Vec3 origin, Vec3 motion, int t) {
        Vec3 end = position(v, t);
        if (end.y < Math.max(4, target.y + 5) || end.subtract(target).horizontalDistance() >= 2) return null;
        Vec3 mid = position(v, t - 1).lerp(end, .5);
        Vec3 relative = mid.subtract(origin).subtract(motion.scale(t - 1 - elapsed));
        int fire = t - 1 - (int) Math.round(relative.length() / 1.5);
        if (fire < elapsed) return null;
        Vec3 from = origin.add(motion.scale(fire - elapsed));
        var shot = entryAt(v, fire, from, motion, t, t);
        return shot == null ? null : new JumpShot(-1, fire, from, motion, shot);
    }
    private record Candidate(MaceFlightPlan plan, double cost) {}
    // ThrowableProjectile applies gravity before multiplying by a float, then moves.
    private static final double DRAG = .99F;
    private static final double TERMINAL = .03 * DRAG / (1 - DRAG);
    private static final double HALF = .3125 / 2 + .3F;
    private static final double CENTER_Y = .3125 / 2 - .15F;
    private static final double SPREAD = 1.5 * .0172275;
    private static final Vec3[] PEARL_SPREAD_SAMPLES = {
        Vec3.ZERO, new Vec3(SPREAD, 0, 0), new Vec3(-SPREAD, 0, 0),
        new Vec3(0, SPREAD, 0), new Vec3(0, -SPREAD, 0), new Vec3(0, 0, SPREAD), new Vec3(0, 0, -SPREAD),
        new Vec3( SPREAD,  SPREAD,  SPREAD), new Vec3( SPREAD,  SPREAD, -SPREAD),
        new Vec3( SPREAD, -SPREAD,  SPREAD), new Vec3( SPREAD, -SPREAD, -SPREAD),
        new Vec3(-SPREAD,  SPREAD,  SPREAD), new Vec3(-SPREAD,  SPREAD, -SPREAD),
        new Vec3(-SPREAD, -SPREAD,  SPREAD), new Vec3(-SPREAD, -SPREAD, -SPREAD)
    };
    private static final Axis[] AXES = Axis.values();

    // Vanilla Player.causeFallDamage caps the fall at the height of the wind
    // impact. A pearl teleport or a new launch invalidates this cap.
    static boolean needsClutch(double peakY, double windImpactY, double landingY, double safe, double multiplier) {
        double drop = Math.min(peakY, windImpactY) - landingY;
        return (drop + 1e-6 - safe) * multiplier >= 1;
    }

    static boolean clutchWindow(double height, double eyeHeight, double inheritedY, double nextY) {
        // The charge starts at the eye and inherits the last completed step.
        // Aim to burst one movement tick before ground contact.
        int steps = (int) Math.ceil((height + eyeHeight) / (1.5 - inheritedY));
        if (steps > 4) return false;
        for (int tick = 0; tick < steps; tick++) {
            height += nextY;
            nextY = (nextY - .08) * .98F;
        }
        return height + nextY <= .15;
    }

    static boolean preferEmpty(int ticks, double swordDelay, double emptyDelay, double charge, boolean empty) {
        // On an item change the next player tick resets attack strength. Keep the current
        // hand if switching would leave less charge at impact, even when neither can fill.
        double afterSwitch = Math.max(0, ticks - .5);
        if (empty) return afterSwitch < swordDelay;
        double sword = Math.min(1, charge + ticks / swordDelay);
        return Math.min(1, afterSwitch / emptyDelay) > sword;
    }

    static boolean arrived(Vec3 eye, Vec3 launch, Vec3 destination) {
        return eye.subtract(launch).subtract(destination).horizontalDistance() < 6;
    }

    private static double travel(int t) {
        return DRAG * (1 - Math.pow(DRAG, t)) / (1 - DRAG);
    }

    static Vec3 position(Vec3 initialVelocity, int t) {
        double travel = travel(t);
        return initialVelocity.scale(travel).add(0, -.1 - TERMINAL * (t - travel), 0);
    }

    static Vec3 initialVelocity(Vec3 observed, int ticks) {
        return observed.add(0, TERMINAL, 0).scale(1 / Math.pow(DRAG, ticks)).add(0, -TERMINAL, 0);
    }

    static int apex(double vy) {
        return vy <= 0 ? 0 : (int) Math.floor(Math.log(TERMINAL / (vy + TERMINAL)) / Math.log(DRAG));
    }

    static MaceFlightPlan solve(Vec3 offset, Vec3 inherited) {
        int t = apex(1.5 + inherited.y);
        for (int i = 0; i < 5 && t > 0; i++) {
            double x = offset.x / travel(t) - inherited.x;
            double z = offset.z / travel(t) - inherited.z;
            double vertical = 2.25 - x*x - z*z;
            if (vertical <= 0) return null;
            Vec3 shot = new Vec3(x, Math.sqrt(vertical), z);
            Vec3 velocity = shot.add(inherited);
            int next = apex(velocity.y);
            if (next == t) return new MaceFlightPlan(shot.scale(1 / 1.5), t, position(velocity, t));
            t = next;
        }
        return null;
    }

    // Every tick of delay changes the reachable radius by 1.5 blocks. Search nearby
    // drop points which the player can steer back from during the descent.
    static MaceFlightPlan choose(Vec3 target, Vec3 movement, Vec3 next, boolean grounded) {
        var candidate = search(target, movement, next, grounded);
        return candidate == null ? null : candidate.plan;
    }

    static Vec3 nextMotion(Vec3 motion, boolean grounded) {
        return grounded ? new Vec3(motion.x * .546, 0, motion.z * .546)
            : airMotion(motion, .08);
    }

    static Vec3 airMotion(Vec3 motion, double gravity) {
        return motion.multiply(.91F, .98F, .91F).add(0, -gravity * .98F, 0);
    }

    static Landing landing(Vec3 origin, Vec3 next, double height, int elapsed) {
        Vec3 floor = origin.add(0, -height, 0);
        for (int i = 1; i <= 36; i++) {
            floor = floor.add(next.x, 0, next.z);
            height += next.y;
            if (height <= 0) return new Landing(elapsed + i, floor);
            next = nextMotion(next, false);
        }
        return null;
    }

    // Choose the pearl release before the player reaches the top. Rescore the
    // predicted landing against the measured pearl velocity after it spawns.
    static Boost boost(Vec3 target, Vec3 movement, Vec3 next, double height, int maxWait) {
        Boost best = null;
        double score = Double.POSITIVE_INFINITY;
        boolean simulateJump = height > 0;
        for (int i = 0; i <= maxWait && movement.y > 0; i++) {
            var early = search(target, movement, next, false);
            if (early != null && early.cost < score) {
                best = new Boost(i, early.plan);
                score = early.cost;
            }
            Landing floor = simulateJump ? landing(Vec3.ZERO, next, height, 0) : null;
            Vec3 axis = new Vec3(target.x, 0, target.z).normalize();
            for (int step = 0; floor != null && step <= 26; step++) {
                double extra = step * .25;
                var plan = solve(target.add(axis.scale(extra)), movement);
                if (plan == null) continue;
                Vec3 v = plan.pearl.scale(1.5).add(movement);
                var jump = jumpShot(v, floor.age, floor.eye);
                if (jump == null) continue;
                // Test both sides of the drag-dependent apex tick boundary.
                // A plan that only works at exactly the mean launch speed is brittle.
                double cost = .5 * jump.shot.error + extra * extra * .0007;
                for (int side = -1; side <= 1; side += 2) {
                    var sample = jumpShot(v.add(0, side * SPREAD * .5, 0), floor.age, floor.eye);
                    if (sample != null) cost += .25 * sample.shot.error;
                }
                if (cost < score) {
                    score = cost;
                    best = new Boost(i, plan);
                }
            }
            height += next.y;
            target = target.subtract(next);
            movement = next;
            next = nextMotion(next, false);
        }
        return best;
    }

    // A normal jump after landing trades a few ticks of waiting for a shorter
    // charge flight. Each extra flight tick increases the width of the spread.
    static JumpShot jumpShot(Vec3 velocity, int landingAge, Vec3 floorEye) {
        JumpShot best = null;
        for (int wait = 0; wait <= 4; wait++) {
            Vec3 origin = floorEye;
            Vec3 motion = new Vec3(0, .42F, 0);
            for (int tick = 1; tick <= 3; tick++) {
                origin = origin.add(motion);
                int fire = landingAge + wait + tick;
                var shot = intercept(velocity, fire, origin, motion);
                if (shot != null && shot.age == apex(velocity.y)
                    && (best == null || shot.error < best.shot.error)) {
                    best = new JumpShot(landingAge + wait, fire, origin, motion, shot);
                }
                motion = nextMotion(motion, false);
            }
        }
        return best;
    }

    private static Candidate search(Vec3 target, Vec3 movement, Vec3 next, boolean grounded) {
        Vec3 axis = new Vec3(target.x, 0, target.z).normalize();
        MaceFlightPlan best = null;
        double score = Double.POSITIVE_INFINITY;
        for (int step = -8; step <= (grounded ? 16 : 21); step++) {
            double correction = .25 * step;
            if (target.horizontalDistance() + correction < .5) continue;
            var plan = solve(target.add(axis.scale(correction)), movement);
            if (plan == null) continue;
            Vec3 velocity = plan.pearl.scale(1.5).add(movement);
            Vec3 displacement = Vec3.ZERO;
            Vec3 motion = next;
            for (int dt = 1; dt <= (grounded ? 26 : 16); dt++) {
                displacement = displacement.add(motion);
                if (dt >= 4) {
                    var shot = intercept(velocity, dt, displacement, motion);
                    if (shot != null) {
                        double value = shot.error + correction * correction * .0006;
                        if (value < score) {
                            best = plan;
                            score = value;
                        }
                    }
                }
                motion = nextMotion(motion, grounded);
            }
        }
        return best == null ? null : new Candidate(best, score);
    }

    // CDF of the difference of two independent uniform samples (RandomSource.triangle).
    private static double cumulative(double x) {
        double tail = Math.max(0, 1 - Math.abs(x));
        return x < 0 ? .5 * tail * tail : 1 - .5 * tail * tail;
    }

    private static double mass(double offset, double half, double spread) {
        return cumulative((offset + half) / spread) - cumulative((offset - half) / spread);
    }

    // Integrate the swept leading faces. With diagonal motion either face can be
    // entered first. Their volumes only meet at the edges, so their masses add.
    static double entryChance(Vec3 mid, Vec3 diff, double spread) {
        double chance = 0;
        for (Axis axis : AXES) {
            double delta = diff.get(axis);
            if (Math.abs(delta) < 1e-7) continue;
            for (int part = -1; part <= 1; part += 2) {
                double face = mid.get(axis) + Math.copySign(HALF, delta) + part * delta * .25;
                double probability = mass(face, Math.abs(delta) * .25, spread);
                for (Axis a : AXES) {
                    if (a != axis) probability *= mass(mid.get(a) + part * .25 * diff.get(a), HALF, spread);
                }
                chance += probability;
            }
        }
        return chance;
    }

    // The pearl moves first. Target the leading face, as a ray starting inside the box
    // does not register entry. The charge is 0.3125 wide with a 0.3 projectile margin.
    static Intercept intercept(Vec3 velocity, int elapsed, Vec3 windOrigin, Vec3 inherited) {
        int peak = apex(velocity.y);
        return entryAt(velocity, elapsed, windOrigin, inherited, peak - 1, peak + 1);
    }

    static Intercept entryAt(Vec3 velocity, int elapsed, Vec3 windOrigin, Vec3 inherited, int first, int last) {
        int peak = (first + last) / 2;
        Intercept best = null;
        for (int t = first; t <= last; t++) {
            int steps = t - elapsed - 1;
            if (steps <= 0) continue;
            Vec3 start = position(velocity, t - 1);
            Vec3 end = position(velocity, t);
            Vec3 mid = start.lerp(end, .5);
            Vec3 diff = end.subtract(start);
            Vec3 base = windOrigin.add(inherited.scale(steps));
            double radius = 1.5 * steps;
            if (Math.abs(mid.distanceTo(base) - radius) > .85) continue;
            for (var axis : AXES) {
                double delta = diff.get(axis);
                if (Math.abs(delta) < .001) continue;
                // Fix the entry axis and solve the two remaining coordinates on the speed sphere.
                Vec3 relative = mid.subtract(base);
                double fixed = relative.get(axis) + Math.copySign(HALF, delta)
                    - (axis == Axis.Y ? CENTER_Y : 0);
                Vec3 perpendicular = relative.with(axis, 0);
                double radiusSq = radius * radius - fixed * fixed;
                if (radiusSq < 0 || perpendicular.lengthSqr() < 1e-9) continue;
                // For a diagonal pearl, bias the second horizontal axis too. Keep
                // the first entry point fixed and solve Y again at constant speed.
                Axis side = axis == Axis.X ? Axis.Z : Axis.X;
                int samples = axis != Axis.Y && Math.abs(diff.get(side)) > .04 ? 3 : 1;
                Vec3 closest = perpendicular.normalize().scale(Math.sqrt(radiusSq)).with(axis, fixed);
                for (int k = 0; k < samples; k++) {
                    Vec3 wind = closest;
                    if (k > 0) {
                        double across = relative.get(side) + Math.copySign(.15 * k, diff.get(side));
                        if (across * across >= radiusSq) continue;
                        wind = wind.with(side, across).with(Axis.Y, Math.sqrt(radiusSq - across * across));
                    }
                    Vec3 center = base.add(wind).add(0, CENTER_Y, 0);
                    var box = AABB.ofSize(center, 2 * HALF, 2 * HALF, 2 * HALF);
                    if (box.clip(start, end).isEmpty()) continue;
                    double chance = entryChance(mid.subtract(center), diff, SPREAD * steps);
                    double error = .25 * Math.abs(t - peak) - chance;
                    if (best == null || error < best.error) best = new Intercept(wind.scale(1 / radius), t, error);
                }
            }
        }
        return best;
    }
}
