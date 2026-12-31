package net.ccbluex.liquidbounce.features.module.modules.combat;

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceFlightPlan;
import net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceDirectTrajectoryKt;
import net.ccbluex.liquidbounce.flightmodel.AutoMaceFlightModels;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceClimbKt.planClimb;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMacePursuitForecastKt.canFollowUp;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMacePursuitForecastKt.shouldDismount;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceWindTrajectoryKt.liveEntryAt;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceWindTrajectoryKt.windBox;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceBoostTrajectoryKt.boost;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceBoostTrajectoryKt.choose;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceBoostTrajectoryKt.jumpShot;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceBoostTrajectoryKt.solve;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceDirectTrajectoryKt.velocityAfterSample;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceHighTrajectoryKt.airShot;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceHighTrajectoryKt.airborne;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceHighTrajectoryKt.approach;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceHighTrajectoryKt.forCatch;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceHighTrajectoryKt.highCatch;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceImpactKt.arrived;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceImpactKt.clutchWindow;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceImpactKt.needsClutch;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceImpactKt.preferEmpty;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceMotionKt.apex;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceMotionKt.initialVelocity;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceMotionKt.nextMotion;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceMotionKt.position;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceQuickTrajectoryKt.quick;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceQuickTrajectoryKt.quickShot;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceWindTrajectoryKt.entryChance;
import static net.ccbluex.liquidbounce.features.module.modules.combat.automace.AutoMaceWindTrajectoryKt.intercept;

import net.ccbluex.agent.v26_3.GameTypesKt;
import net.ccbluex.liquidbounce.test.MinecraftBootstrap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class MaceFlightPlanTest {
    @BeforeAll
    static void loadGameTypesAndModels() {
        MinecraftBootstrap.INSTANCE.ensureInitialized();
        GameTypesKt.defineGameTypes();
        AutoMaceFlightModels.INSTANCE.preload();
    }

    @Test
    void liveInterceptionStillRequiresAnEntryIntoTheWindCharge() {
        Vec3 velocity = new Vec3(.54, 1.4, .22);
        int impact = apex(velocity.y);
        int elapsed = impact - 8;
        Vec3 projected = position(velocity, impact);
        Vec3 origin = projected.add(0, -10.5, 0);
        var shot = liveEntryAt(velocity, elapsed, origin, Vec3.ZERO, impact, impact, true);
        assertNotNull(shot);
        Vec3 endpoint = origin.add(shot.direction().scale(1.5 * (impact - elapsed - 1)));
        assertTrue(windBox(endpoint, impact).clip(position(velocity, impact - 1), projected).isPresent());
        assertNull(liveEntryAt(velocity, elapsed, origin.add(100, 0, 0), Vec3.ZERO, impact, impact, true));
    }

    @Test
    void bundledGlideForecastRotatesWithHeadingAndCanChooseToDrop() {
        Vec3 velocity = new Vec3(0, -.3, .82);
        var forward = AutoMaceFlightModels.glideForecast(velocity, 0f);
        var rotated = AutoMaceFlightModels.glideForecast(new Vec3(-.82, -.3, 0), 90f);
        assertNotNull(forward);
        assertNotNull(rotated);
        assertEquals(forward.getDisplacement().z, -rotated.getDisplacement().x, 1e-5);
        assertEquals(forward.getDisplacement().y, rotated.getDisplacement().y, 1e-5);
        assertTrue(shouldDismount(new Vec3(0, -4, 4), Vec3.ZERO, velocity, forward, 3));
        assertFalse(shouldDismount(new Vec3(0, -18, 30), Vec3.ZERO, velocity, forward, 3));
        assertNull(AutoMaceFlightModels.glideForecast(new Vec3(0, 3, 8), 0f));
    }

    @Test
    void bundledLungeForecastUsesTheHeadingAndRejectsUnsupportedInputs() {
        var forward = AutoMaceFlightModels.lungeDisplacement(new Vec3(0, -.1, .15), 0f, 25f, 2, 3.0);
        var rotated = AutoMaceFlightModels.lungeDisplacement(new Vec3(-.15, -.1, 0), 90f, 25f, 2, 3.0);
        assertNotNull(forward);
        assertNotNull(rotated);
        assertEquals(forward.z, -rotated.x, 1e-5);
        assertEquals(forward.y, rotated.y, 1e-5);
        assertNull(AutoMaceFlightModels.lungeDisplacement(new Vec3(0, -.8, .15), 0f, 25f, 2, 3.0));
    }

    @Test
    void partialPearlArrivalNeedsHeightAndARemainingPursuitPath() {
        Vec3 reachFromAbove = new Vec3(0, -18, 8);
        assertTrue(canFollowUp(reachFromAbove, 3, 3, false));
        assertTrue(canFollowUp(reachFromAbove, 3, 0, true));
        assertFalse(canFollowUp(reachFromAbove, 3, 0, false));
        assertFalse(canFollowUp(new Vec3(0, -2, 8), 3, 3, true));
        assertFalse(canFollowUp(new Vec3(0, -18, 30), 3, 3, true));
    }

    @Test
    void directPearlMeetsTheMovingTargetInsideItsBox() {
        var box = new net.minecraft.world.phys.AABB(-.3, 3.4, 6.7, .3, 5.2, 7.3);
        var motion = new Vec3(.16, .04, 0);
        var inherited = new Vec3(.08, -.2, .04);
        var path = directHit(box, motion, inherited, v -> v);
        assertNotNull(path);
        assertEquals(0.0, pearlHitbox(box.move(motion.scale(path.tick())), path.tick())
            .distanceToSqr(path.destination()), 1e-8);
        assertEquals(1.0, path.pearl().length(), 1e-6);
        assertNull(directHit(box, new Vec3(0, 0, 2), Vec3.ZERO, v -> v));
    }

    @Test
    void fallingTargetMovesDownDuringThePearlFlight() {
        var box = new net.minecraft.world.phys.AABB(-.3, 9.3, 6.7, .3, 11.25, 7.3);
        var shot = directHit(box, new Vec3(0, -.3, 0), Vec3.ZERO,
            v -> nextMotion(v, false));
        assertNotNull(shot);
        assertTrue(shot.destination().y < 8);
        assertTrue(shot.tick() <= 8);
    }

    @Test
    void directPearlCrossesTheActualTickBoxAfterTheTargetStrafes() {
        var box = new net.minecraft.world.phys.AABB(-.3, 5, 11.7, .3, 6.8, 12.3);
        var motion = new Vec3(.55, -.3, -.1);
        var inherited = new Vec3(-.18, .45, .02);
        var plan = directHit(box, motion, inherited, v -> v);
        assertNotNull(plan);

        var initial = plan.pearl().scale(1.5).add(inherited);
        var start = position(initial, plan.tick() - 1);
        var end = position(initial, plan.tick());
        var hit = pearlHitbox(box.move(motion.scale(plan.tick())), plan.tick()).clip(start, end).orElseThrow();
        assertEquals(0.0, hit.distanceToSqr(plan.destination()), 1e-8);
    }

    @Test
    void directPearlAccountsForTheTargetMovingBeforeTheServerReceivesTheThrow() {
        var box = new AABB(-.3, 4, 8.7, .3, 5.8, 9.3);
        var motion = new Vec3(.32, -.25, 0);
        var plan = AutoMaceDirectTrajectoryKt.directHit(new AutoMaceFlightPlan.TargetStep(box, motion),
            Vec3.ZERO, 3, 1.62, 3, step -> new AutoMaceFlightPlan.TargetStep(step.box().move(motion), motion));
        assertNotNull(plan);

        var initial = plan.pearl().scale(1.5);
        var start = position(initial, plan.tick() - 1);
        var end = position(initial, plan.tick());
        var target = box.move(motion.scale(plan.tick() + 3));
        assertTrue(pearlHitbox(target, plan.tick()).clip(start, end).isPresent());
        assertTrue(box.move(motion.scale(plan.tick())).clip(start, end).isEmpty());
        assertTrue(target.distanceToSqr(start.add(0, 1.62, 0)) <= 9);
    }

    @Test
    void fallingTargetSamplesRecoverItsNextStepInsteadOfItsAverageSpeed() {
        var velocity = new Vec3(.8, -.21, .12);
        var displacement = Vec3.ZERO;
        for (int i = 0; i < 3; i++) {
            displacement = displacement.add(velocity);
            velocity = velocity.with(net.minecraft.core.Direction.Axis.Y, nextMotion(velocity, false).y);
        }
        assertEquals(0, velocity.distanceTo(
            velocityAfterSample(displacement, 3, .08)), 1e-8);
    }

    private static AutoMaceFlightPlan directHit(AABB box, Vec3 motion, Vec3 inherited, UnaryOperator<Vec3> nextMotion) {
        return AutoMaceDirectTrajectoryKt.directHit(new AutoMaceFlightPlan.TargetStep(box, motion), inherited, 0, 1.62, 3,
            step -> new AutoMaceFlightPlan.TargetStep(step.box().move(step.motion()), nextMotion.apply(step.motion())));
    }

    private static AABB pearlHitbox(AABB entity, int tick) {
        return entity.inflate(Math.clamp((tick - 2) / 20f, 0, .3f));
    }

    @Test
    void passiveClimbTargetsTheHeightBeforeAQuickImpact() {
        Vec3 target = new Vec3(0, 3 - 1.62, 5.8);
        var cast = planClimb(target, Vec3.ZERO, Vec3.ZERO, true, true, plan -> true);
        assertNotNull(cast);
        var plan = cast.getPlan();
        assertTrue(plan.tick() <= 12);
        assertTrue(cast.getFireAt() < plan.tick());
        for (int tick : new int[]{plan.tick() - 2, plan.tick() - 1}) {
            double rise = position(plan.pearl().scale(1.5), tick).y - target.y;
            assertTrue(rise >= 2 && rise <= 4);
        }
    }

    @Test
    void closeBoostFiresBetweenEightAndFourteenTicksAfterThePearl() {
        for (double distance : new double[]{.5, 1.5, 2.4, 3.1}) {
            Vec3 target = new Vec3(0, -1.62, distance);
            var plan = quick(target, Vec3.ZERO, 3, Vec3.ZERO, true, true);
            assertNotNull(plan);
            var shot = quickShot(plan.pearl().scale(1.5), target, 3, Vec3.ZERO, null, true);
            assertNotNull(shot);
            assertTrue(shot.fireAt() >= 8 && shot.fireAt() <= 14);
            assertTrue(plan.destination().subtract(target).horizontalDistance() < 2);
        }
    }

    @Test
    void fallingWindBurstUsesTheLastAirborneImpactWindow() {
        assertFalse(clutchWindow(5, 4));
        assertFalse(clutchWindow(5, 5));
        assertTrue(clutchWindow(3, 3));
        assertTrue(clutchWindow(2, 3));
    }

    @Test
    void airborneCatchPrecedesLandingAndReachesASecondTarget() {
        Vec3 inherited = new Vec3(.10, .86, .015);
        Vec3 next = nextMotion(inherited, false);
        for (Vec3 target : new Vec3[]{new Vec3(13, -15, 0), new Vec3(9, -15, 9)}) {
            var plan = airborne(target, inherited, next, 30);
            assertNotNull(plan);
            assertTrue(plan.tick() < 30);
            assertTrue(plan.destination().subtract(target).horizontalDistance() < 2);
            var v = plan.pearl().scale(1.5).add(inherited);
            Vec3 motion = nextMotion(next, false);
            var shot = airShot(v, target, 2, next.add(motion), motion, 30);
            assertNotNull(shot);
            var center = next.add(motion).add(shot.direction().scale(1.5).add(motion)
                .scale(shot.age() - 3)).add(0, .00625, 0);
            assertTrue(net.minecraft.world.phys.AABB.ofSize(center, .9125, .9125, .9125)
                .clip(position(v, shot.age()-1), position(v, shot.age())).isPresent());
        }
        assertNull(airborne(new Vec3(13, -2, 0), inherited, next, 3));
    }

    @Test
    void highAltitudeKeepsTheOriginalBoostedDescentWindow() {
        var v = new Vec3(.07406330855, 2.31400032696, .0597305934);
        var floor = new Vec3(.0065, -5.71, .013);
        var jump = highCatch(v, 23, floor);
        assertNotNull(jump);
        int age = jump.shot().age();
        assertTrue(jump.fireAt() >= 23);
        assertTrue(age > apex(v.y));
        var center = jump.origin().add(jump.shot().direction().scale(1.5)
            .add(jump.motion()).scale(age - jump.fireAt() - 1)).add(0, .00625, 0);
        var hit = net.minecraft.world.phys.AABB.ofSize(center, .9125, .9125, .9125)
            .clip(position(v, age - 1), position(v, age)).orElseThrow();
        assertTrue(hit.y - floor.y + 1.62 >= 32.8);
    }

    @Test
    void singleChargeHighArcReachesHigherThanTheQuickArc() {
        Vec3 target = new Vec3(0, -1.62, 5.8);
        var plan = forCatch(target, Vec3.ZERO);
        var shot = highCatch(plan.pearl().scale(1.5), 3, Vec3.ZERO);
        assertNotNull(shot);
        double height = position(plan.pearl().scale(1.5), shot.shot().age()).y;
        assertTrue(height > 20);
        assertTrue(height > quick(target, Vec3.ZERO, 3, Vec3.ZERO, true).destination().y);
    }

    @Test
    void longPearlAimsAtTheTargetEvenWhenTheWindChargeIsReserved() {
        for (double d : new double[]{32, 40, 45, 50}) {
            var target = new Vec3(.6 * d, -1.62, .8 * d);
            var plan = approach(target, Vec3.ZERO);
            if (plan == null) {
                assertTrue(d > 40);
                target = target.add(0, -1.166, 0);
                plan = approach(target, new Vec3(0, .165, 0));
            }
            assertNotNull(plan);
            assertTrue(plan.destination().subtract(target).horizontalDistance() < 1.2);
            assertEquals(1.1, plan.destination().y - target.y, 1e-6);
            assertTrue(plan.tick() < 65);
        }
    }

    @Test
    void quickPearlPlansAnEarlyInterceptAboveTheTarget() {
        for (double distance : new double[]{5.8, 10, 18, 28, 36, 42}) {
            var target = new Vec3(0, -1.62, distance);
            var plan = quick(target, Vec3.ZERO, 3, Vec3.ZERO, true);
            assertNotNull(plan, "range " + distance);
            var v = plan.pearl().scale(1.5);
            var jump = quickShot(v, target, 3, Vec3.ZERO, null, false);
            assertNotNull(jump);
            assertTrue(jump.fireAt() >= 3);
            assertTrue(jump.jumpAt() < 0 || jump.jumpAt() >= 3);
            int age = jump.shot().age();
            var point = position(v, age);
            assertTrue(point.subtract(target).horizontalDistance() < 2);
            assertTrue(point.y - target.y >= 5);
            if (distance <= 10) assertTrue(age <= 20);
        }
    }

    @Test
    void longApproachUsesALowJumpAndMovementDoesNotRequireAnAutomaticJump() {
        Vec3 target = new Vec3(0, -2.78, 50);
        Vec3 floor = new Vec3(0, -1.166, 0);
        Vec3 up = new Vec3(0, .165, 0);
        var plan = quick(target, up, 8, floor, true);
        assertNotNull(plan);
        assertTrue(plan.tick() < 60 && plan.destination().y < 12);
        var shot = quickShot(plan.pearl().scale(1.5).add(up), target, 8, floor, null, false);
        assertNotNull(shot);
        assertTrue(shot.fireAt() >= 8);
        Vec3 moving = new Vec3(0, 0, .22);
        Vec3 near = new Vec3(0, -1.62, 6);
        var run = quick(near, moving, 3, Vec3.ZERO, false);
        assertNotNull(run);
        var wind = quickShot(run.pearl().scale(1.5).add(moving), near, 3, moving.scale(3), moving, false);
        assertNotNull(wind);
        assertEquals(-1, wind.jumpAt());
    }

    @Test
    void onlyDamageBelowTheWindImpactHeightCountsUntilAnotherLaunch() {
        assertFalse(needsClutch(74, 64.75, 64, 3, 1));
        assertFalse(needsClutch(74, 64.75, 61, 3, 1));
        assertTrue(needsClutch(74, 64.75, 60, 3, 1));
        assertTrue(needsClutch(74, Double.POSITIVE_INFINITY, 64, 3, 1));
        assertFalse(needsClutch(74, Double.POSITIVE_INFINITY, 64, 3, 0));
    }

    @Test
    void replaysTwoServerLaunchesWithDifferentOutcomesAtTick42() {
        // ViaProxy to Paper 1.21.11. Positions here use the pearl spawn, not the eye, as origin.
        var hit = new Vec3(-.00521506463, 1.57133720147, .32495773026);
        var miss = new Vec3(-.01800961068, 1.56130090893, .32550286477);
        assertEquals(42, apex(hit.y));
        assertEquals(42, apex(miss.y));
        assertTrue(entersAtPeak(hit, 19, -8.211878289,
            new Vec3(-.0181518838, 1.7360692242, .5187170187)));
        assertFalse(entersAtPeak(miss, 20, -8.545927153,
            new Vec3(-.0183350882, 1.8104326191, .5546170054)));
    }

    private static boolean entersAtPeak(Vec3 pearl, int delay, double originY, Vec3 charge) {
        int age = apex(pearl.y);
        Vec3 center = charge.scale(age - delay - 1).add(0, originY + .15625 - .15F, 0);
        var box = net.minecraft.world.phys.AABB.ofSize(center, .9125, .9125, .9125);
        return box.clip(position(pearl, age - 1).add(0,.1,0),
            position(pearl, age).add(0,.1,0)).isPresent();
    }

    @Test
    void comparesLaunchWindowsUsingHeightAndNotJustVelocity() {
        for (double height : new double[]{7.69, 9.1, 10.5}) {
            var boost = boost(new Vec3(4.1, 0, 4.1), new Vec3(0,.535,0),
                new Vec3(0,.4459,0), height, 8);
            assertNotNull(boost);
            assertTrue(boost.delay() > 0);
            assertTrue(boost.plan().destination().y > 24);
            assertTrue(boost.plan().destination().horizontalDistance() <= 12.31);
        }
    }

    @Test
    void diagonalEntryReceivesCreditForBothFaces() {
        Vec3 delta = new Vec3(.15, 0, .15);
        double both = entryChance(new Vec3(-.35,0,-.35),delta,.55);
        double one = entryChance(new Vec3(-.35,0,-.35),delta.with(net.minecraft.core.Direction.Axis.X,0),.55);
        assertTrue(both > one && both <= 1);
        assertEquals(0, entryChance(Vec3.ZERO, Vec3.ZERO, .55));
    }

    @Test
    void aSecondJumpShortensChargeTravelWithoutSpendingAnotherCharge() {
        // Recorded PearlObserver launch, 9.064 blocks above a flat floor.
        Vec3 v = new Vec3(-.007244069505, 1.552303482302, .336046231101);
        var jump = jumpShot(v, 17, new Vec3(0, -9.064, 0));
        assertNotNull(jump);
        assertEquals(apex(v.y), jump.shot().age());
        int steps = jump.shot().age() - jump.fireAt() - 1;
        assertTrue(steps > 0 && steps <= 24);
        Vec3 center = jump.origin().add(jump.shot().direction().scale(1.5)
            .add(jump.motion()).scale(steps)).add(0, .15625 - .15F, 0);
        assertTrue(net.minecraft.world.phys.AABB.ofSize(center,.9125,.9125,.9125)
            .clip(position(v, jump.shot().age()-1), position(v, jump.shot().age())).isPresent());
    }

    @Test
    void reproducesServerPearlMotionAndRecoversSpawnVelocity() {
        var launch = new Vec3(.002334631114454, 2.01518522397422, .157944795295558);
        var v = launch;
        var pos = new Vec3(0, -.1, 0);
        for (int t = 1; t <= 65; t++) {
            v = v.add(0, -.03, 0).scale(.99F);
            pos = pos.add(v);
            assertEquals(0, pos.distanceTo(position(launch, t)), 1e-9);
            assertEquals(0, launch.distanceTo(initialVelocity(v, t)), 1e-9);
        }
    }

    @Test
    void plansAnActualSummitEntryAfterTheJumpForStraightAndDiagonalTargets() {
        for (var offset : new Vec3[]{new Vec3(0,0,5.8), new Vec3(-4,0,4), new Vec3(2,0,0)}) {
            var motion = new Vec3(0,.535,0);
            var next = new Vec3(0,(motion.y-.08)*.98,0);
            int wait = boost(offset, motion, next, 0, 7).delay();
            assertTrue(wait > 0 && wait <= 6);
            for (int t = 0; t < wait; t++) {
                motion = next;
                next = new Vec3(0,(motion.y-.08)*.98,0);
            }
            assertTrue(motion.y > 0);
            var plan = choose(offset, motion, next, false);
            assertNotNull(plan);
            var v = plan.pearl().scale(1.5).add(motion);
            var at = Vec3.ZERO;
            boolean exact = false;
            for (int delay = 1; delay < 16; delay++) {
                at = at.add(next);
                var shot = intercept(v, delay, at, next);
                if (shot != null && shot.age() == plan.tick()) {
                    var center = at.add(shot.direction().scale(1.5).add(next)
                        .scale(shot.age() - delay - 1)).add(0, .15625 - .15F, 0);
                    assertTrue(net.minecraft.world.phys.AABB.ofSize(center,.9125,.9125,.9125)
                        .clip(position(v, shot.age()-1), plan.destination()).isPresent());
                    exact = true;
                }
                next = new Vec3(0,(next.y-.08)*.98,0);
            }
            assertTrue(exact, offset.toString());
        }
    }

    @Test
    void shortApproachKeepsTheChargedHandAndLongApproachPrefersTheSword() {
        // Iron sword 12.5 ticks, empty hand 5 ticks. A hand change costs the first tick.
        assertTrue(preferEmpty(7, 12.5, 5, 0, false));
        assertFalse(preferEmpty(7, 12.5, 5, .6, false));
        assertFalse(preferEmpty(2, 12.5, 5, .75, false));
        assertTrue(preferEmpty(2, 12.5, 5, .5, true));
        assertFalse(preferEmpty(15, 12.5, 5, 1, true));
        assertFalse(preferEmpty(0, 12.5, 5, .1, false));
    }

    @Test
    void walkingForwardDoesNotCountAsAPearlTeleport() {
        Vec3 launch = new Vec3(23, 64, -10);
        Vec3 destination = new Vec3(30, -1, 40);
        assertFalse(arrived(launch.add(6, 0, 8), launch, destination));
        assertTrue(arrived(launch.add(29, 0, 39), launch, destination));
    }

    @Test
    void leadsDiagonalTargetsAtTheRealSummit() {
        for (double rise : new double[]{0, .42, .65}) {
            for (Vec3 offset : new Vec3[]{new Vec3(0,0,2), new Vec3(5,0,-5), new Vec3(-7,0,1)}) {
                var motion = new Vec3(.05, rise, -.03);
                var plan = solve(offset, motion);
                assertNotNull(plan);
                assertTrue(plan.destination().subtract(offset).horizontalDistance() < .001);
                Vec3 velocity = plan.pearl().scale(1.5).add(motion);
                assertTrue(position(velocity, plan.tick() - 1).y < plan.destination().y);
                assertTrue(position(velocity, plan.tick() + 1).y <= plan.destination().y);
            }
        }
    }

    @Test
    void onlyAcceptsEntriesInTheSummitWindow() {
        Vec3 offset = new Vec3(0, 0, 5.8);
        var plan = choose(offset, Vec3.ZERO, Vec3.ZERO, true);
        assertNotNull(plan);
        Vec3 initial = plan.pearl().scale(1.5);
        int matches = 0;
        for (int delay = 0; delay < plan.tick(); delay++) {
            var shot = intercept(initial, delay, Vec3.ZERO, Vec3.ZERO);
            if (shot == null) continue;
            int t = shot.age();
            assertTrue(Math.abs(t - plan.tick()) <= 2);
            Vec3 center = shot.direction().scale(1.5 * (t - delay - 1)).add(0, .00625, 0);
            assertTrue(net.minecraft.world.phys.AABB.ofSize(center, .9125, .9125, .9125)
                .clip(position(initial, t-1), position(initial, t)).isPresent());
            matches++;
        }
        assertTrue(matches > 0);
    }
}
