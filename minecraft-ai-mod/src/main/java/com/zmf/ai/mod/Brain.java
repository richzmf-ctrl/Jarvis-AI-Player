package com.zmf.ai.mod;

import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.livingplayer.ControlMode;
import com.zmf.ai.livingplayer.Drive;
import com.zmf.ai.livingplayer.Mission;
import com.zmf.ai.livingplayer.Objective;
import com.zmf.ai.livingplayer.PlayerSnapshot;
import com.zmf.ai.livingplayer.UtilityReasoner;
import com.zmf.ai.mod.task.EatTask;
import com.zmf.ai.mod.task.FightTask;
import com.zmf.ai.mod.task.MiscTasks;
import com.zmf.ai.mod.task.Task;
import com.zmf.ai.survivaldna.HeroStage;
import com.zmf.ai.survivaldna.ProgressionEngine;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * LivingPlayer AI: arbitrates between survival reflexes (utility AI) and the active mission
 * (HTN-planned objectives executed as tasks), honours the control mode, gives control back
 * the instant the user touches the controls, and implements the emergency stop.
 */
public final class Brain {
    private int deathTicks;
    private final ZmfRuntime rt;
    private final Agent agent;
    private final UtilityReasoner reasoner = new UtilityReasoner();
    private final ProgressionEngine progression = new ProgressionEngine();

    private Task missionTask;
    private Objective missionObjective;
    private Task reflexTask;
    private Drive reflexDrive;
    private Drive lastAdvice;
    private int userIdleTicks = 1000;
    private boolean pausedByUser;
    private long tick;
    private String status = "Idle";
    private CameraType savedCamera;

    public Brain(ZmfRuntime rt, Agent agent) { this.rt = rt; this.agent = agent; }

    public String status() { return status; }
    public Drive drive() { return reasoner.current(); }
    public boolean pausedByUser() { return pausedByUser; }

    /** Emergency stop: cancel everything queued, release every key, return to manual control. */
    public void emergencyStop(String why) {
        cancelTasks();
        agent.input.releaseAll();
        Mission m = rt.activeMission();
        if (m != null) { m.status = Mission.Status.PAUSED; m.updatedAt = System.currentTimeMillis(); }
        rt.clearQueue();
        rt.setMode(ControlMode.MANUAL);
        restoreCamera();
        status = "Stopped - manual control";
        rt.feed().log("safety", "Emergency stop (" + why + "). All AI actions cancelled; you have full control.");
        rt.saveMemory();
    }

    public void cancelTasks() {
        if (missionTask != null) missionTask.stop(agent);
        if (reflexTask != null) reflexTask.stop(agent);
        missionTask = null; missionObjective = null; reflexTask = null; reflexDrive = null;
    }

    public void tick() {
        tick++;
        var mc = agent.mc;
        if (mc.player == null || mc.level == null || mc.isPaused()) return;
        ControlMode mode = rt.mode();
        if (!mode.aiControlsInput) {
            // Hand everything back: stop running tasks (closes menus the AI opened); the
            // mission itself is kept and continues if an AI mode is selected again.
            if (missionTask != null || reflexTask != null) cancelTasks();
            if (agent.input.active()) agent.input.releaseAll();
            restoreCamera();
            if (mode.aiAdvises && tick % 40 == 0) advise();
            status = mode == ControlMode.MANUAL ? "Manual - AI observing" : "Assistant - advising";
            return;
        }
        if (!rt.automationAllowed()) {
            if (agent.input.active()) agent.input.releaseAll();
            status = "Automation disabled on this server (use /zmf permit only on servers you own or may automate)";
            return;
        }
        // Death while the AI is driving: press Respawn the way a player would (never in hardcore), then keep going.
        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.DeathScreen && mc.player != null && !mc.level.getLevelData().isHardcore()) {
            if (agent.input.active()) agent.input.releaseAll();
            if (++deathTicks == 60) {
                mc.player.respawn();
                mc.gui.setScreen(null);
                deathTicks = 0;
                rt.feed().log("safety", "AI died and pressed Respawn; the current objective will be retried from the spawn point");
            }
            status = "Died - respawning";
            return;
        }
        deathTicks = 0;
        // The user is typing / in a menu that the AI did not open: hands off.
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof AbstractContainerScreen<?> && missionOwnsContainer())) {
            if (agent.input.active()) agent.input.releaseAll();
            status = "Paused while a menu is open";
            return;
        }
        // Instant manual takeover.
        if (agent.input.userMovementKeyHeld() || agent.input.cameraMovedByUser() && mode != ControlMode.CINEMATIC) {
            if (!pausedByUser) {
                pausedByUser = true;
                if (missionTask != null) missionTask.stop(agent);
                if (reflexTask != null) { reflexTask.stop(agent); reflexTask = null; reflexDrive = null; }
                agent.input.releaseAll();
                rt.feed().log("control", "Manual takeover - AI paused. It resumes after 5 s without input (J = emergency stop).");
            }
            userIdleTicks = 0;
            agent.input.forgetCamera();
            status = "You have control (AI paused)";
            return;
        }
        if (pausedByUser) {
            if (++userIdleTicks < 100) { status = "You have control (AI resumes in " + (5 - userIdleTicks / 20) + " s)"; return; }
            pausedByUser = false;
            rt.feed().log("control", "AI resumed");
        }
        if (mode == ControlMode.CINEMATIC) applyCinematicCamera(); else restoreCamera();

        agent.input.clearAll();
        int interval = Math.max(5, rt.effectiveSettings().planningIntervalTicks / 4);
        Mission mission = rt.activeMission();
        if (tick % interval == 0 || reflexTask == null && reflexDrive != null) chooseReflex(mode, mission);

        if (reflexTask != null) {
            Task.Status s = reflexTask.tick(agent);
            status = "Reflex: " + reflexTask.describe();
            if (s != Task.Status.RUNNING) {
                reflexTask.stop(agent);
                if (s == Task.Status.FAILURE) rt.feed().log("reflex", reflexTask.describe() + ": " + reflexTask.failure());
                // Could not reach it: stop letting it interrupt the mission (it is cleared if it hurts us).
                if (s == Task.Status.FAILURE && reflexTask instanceof com.zmf.ai.mod.task.FightTask f) agent.ignoreHostile(f.target(), 20 * 45);
                reflexTask = null; reflexDrive = null;
            }
        } else {
            runMission(mode);
        }
        agent.input.apply();
    }

    private boolean missionOwnsContainer() {
        return missionTask != null || reflexTask != null;
    }

    private void chooseReflex(ControlMode mode, Mission mission) {
        PlayerSnapshot snap = agent.snapshot();
        var hero = rt.heroes().get(rt.activeHero());
        if (hero != null) { reasoner.aggression = hero.personality.riskTolerance; reasoner.caution = 1 - hero.personality.riskTolerance; }
        UtilityReasoner.Choice c = reasoner.decide(snap, mission != null);
        Drive d = c.drive();
        boolean allowed = switch (d) {
            case ESCAPE_HAZARD, FLEE, EAT, FIGHT -> true;
            case SHELTER, FIND_FOOD -> mode != ControlMode.SHARED && (mission == null || d == Drive.SHELTER);
            default -> false;
        };
        if (!allowed) {
            if (reflexTask != null && reflexDrive != null && (reflexDrive == Drive.FIGHT || reflexDrive == Drive.EAT)) return; // let it finish
            if (reflexTask != null) { reflexTask.stop(agent); reflexTask = null; reflexDrive = null; }
            if (d == Drive.REPAIR_GEAR || d == Drive.CLEAR_INVENTORY) adviseOnce(d, c.reason());
            return;
        }
        if (d == reflexDrive && reflexTask != null) return;
        Task t = switch (d) {
            case ESCAPE_HAZARD -> new HazardTask();
            case FLEE -> new FleeTask();
            case EAT -> new EatTask();
            case FIGHT -> {
                List<LivingEntity> h = agent.hostiles(16);
                yield h.isEmpty() ? null : new FightTask(h.get(0), false, 20 * 20);
            }
            case SHELTER -> new MiscTasks.SurviveNight();
            case FIND_FOOD -> com.zmf.ai.mod.ObjectiveTasks.forObjective(agent, new Objective(Objective.Type.GATHER_SUPPLIES, "Find food").arg("food", 6));
            default -> null;
        };
        if (t == null) return;
        if (reflexTask != null) reflexTask.stop(agent);
        if (missionTask != null) missionTask.stop(agent); // releases keys; the task object is resumed later
        reflexTask = t; reflexDrive = d;
        rt.feed().log("reflex", d.name().toLowerCase().replace('_', ' ') + ": " + c.reason());
    }

    private void runMission(ControlMode mode) {
        Mission m = rt.activeMission();
        if (m == null) {
            if (mode == ControlMode.AUTONOMOUS || mode == ControlMode.CINEMATIC) m = rt.startMission(generateAutonomousMission());
            if (m == null) { status = "Idle - waiting for a command"; return; }
        }
        if (m.status == Mission.Status.QUEUED || m.status == Mission.Status.PAUSED) { m.status = Mission.Status.ACTIVE; rt.feed().log("mission", "Mission started: " + m.title); }
        Objective o = m.currentObjective();
        if (o == null) {
            if (m.openEnded) {
                // Hero progression never stops: append the next objectives.
                HeroPreset hero = rt.heroes().get(m.heroId != null ? m.heroId : rt.activeHero());
                HeroStage stage = progression.evaluate(agent.snapshot(), rt.memory(), hero == null ? null : rt.loadout(hero));
                if (rt.memory() != null) rt.memory().heroStage = stage.name().toLowerCase();
                List<Objective> next = progression.next(stage, agent.snapshot(), rt.memory(), hero == null ? null : rt.loadout(hero), hero);
                if (next.isEmpty()) next = List.of(new Objective(Objective.Type.EXPLORE, "Explore").arg("radius", 128));
                m.objectives.addAll(next);
                rt.feed().log("mission", "Stage " + stage.name().toLowerCase() + ": " + next.size() + " new objective(s)");
                return;
            }
            long failed = m.objectives.stream().filter(x -> x.status == Objective.Status.FAILED || x.status == Objective.Status.BLOCKED).count();
            if (failed == 0) {
                m.status = Mission.Status.COMPLETED;
                rt.finishMission(m, "completed");
                status = "Mission complete: " + m.title;
            } else {
                m.status = failed == m.objectives.size() ? Mission.Status.FAILED : Mission.Status.COMPLETED;
                String outcome = failed == m.objectives.size() ? "failed" : "finished with " + failed + " of " + m.objectives.size() + " objectives not done";
                rt.finishMission(m, outcome);
                status = "Mission " + outcome + ": " + m.title;
            }
            return;
        }
        if (o.type == Objective.Type.STOP) { o.status = Objective.Status.DONE; emergencyStop("STOP objective"); return; }
        if (missionObjective != o || missionTask == null) {
            if (missionTask != null) missionTask.stop(agent);
            missionObjective = o;
            o.status = Objective.Status.ACTIVE;
            missionTask = ObjectiveTasks.forObjective(agent, o);
            rt.feed().log("objective", o.title);
            if (missionTask == null) { o.status = Objective.Status.DONE; m.current++; return; }
        }
        Task.Status s = missionTask.tick(agent);
        status = m.title + " > " + missionTask.describe();
        if (s == Task.Status.RUNNING) return;
        missionTask.stop(agent);
        if (s == Task.Status.SUCCESS) {
            o.status = Objective.Status.DONE;
            rt.feed().log("objective", "Done: " + o.title);
        } else {
            o.attempts++;
            o.lastError = missionTask.failure();
            if (o.status == Objective.Status.BLOCKED || o.attempts >= o.maxAttempts || o.type == Objective.Type.WAIT) {
                o.status = o.status == Objective.Status.BLOCKED ? Objective.Status.BLOCKED : Objective.Status.FAILED;
                rt.feed().log("objective", "Could not complete '" + o.title + "': " + o.lastError + (o.onFailure.isEmpty() ? "" : " -> " + o.onFailure));
            } else {
                rt.feed().log("objective", "Retrying '" + o.title + "' (" + o.attempts + "/" + o.maxAttempts + "): " + o.lastError);
                missionTask = null;
                return;
            }
        }
        missionTask = null; missionObjective = null;
        m.current++;
        m.updatedAt = System.currentTimeMillis();
        if (tick % 2 == 0) rt.saveMemory();
    }

    private Mission generateAutonomousMission() {
        HeroPreset hero = rt.heroes().get(rt.activeHero());
        Mission m = new Mission(hero != null ? "Become " + hero.name : "Survive and thrive");
        m.source = "autonomous";
        m.openEnded = true;
        m.heroId = hero == null ? null : hero.id;
        return m;
    }

    private void advise() {
        PlayerSnapshot snap = agent.snapshot();
        UtilityReasoner.Choice c = reasoner.decide(snap, rt.activeMission() != null);
        if (c.drive() != Drive.IDLE && c.drive() != Drive.MISSION) adviseOnce(c.drive(), c.reason());
        else lastAdvice = null;
    }

    private void adviseOnce(Drive d, String reason) {
        if (d == lastAdvice) return;
        lastAdvice = d;
        rt.feed().log("advice", d.name().toLowerCase().replace('_', ' ') + " recommended: " + reason);
    }

    private void applyCinematicCamera() {
        var o = agent.mc.options;
        if (savedCamera == null) { savedCamera = o.getCameraType(); o.setCameraType(CameraType.THIRD_PERSON_BACK); }
    }

    private void restoreCamera() {
        if (savedCamera != null) { agent.mc.options.setCameraType(savedCamera); savedCamera = null; }
    }

    /** Leave lava/fire/suffocation/drowning: head for the nearest safe standing spot or swim up. */
    final class HazardTask extends Task {
        @Override public String describe() { return "Escape hazard"; }
        @Override protected Status run(Agent a) {
            var p = a.player();
            boolean danger = p.isInLava() || p.isOnFire() || p.getAirSupply() < 60 && p.isInWater();
            if (!danger || ticks > 200) return Status.SUCCESS;
            if (p.isInWater() && p.getAirSupply() < 60) { a.input.setPitch(-60f); a.input.jump(true); a.input.forward(true); return Status.RUNNING; }
            var safe = a.findBlock(st -> !st.getCollisionShape(a.level(), net.minecraft.core.BlockPos.ZERO).isEmpty(), 6, 2,
                    b -> a.level().getBlockState(b.above()).isAir() && a.level().getBlockState(b.above(2)).isAir()
                            && a.level().getBlockState(b.above()).getFluidState().isEmpty());
            if (safe != null) a.input.lookAt(Vec3.atCenterOf(safe.above()), 60f);
            a.input.forward(true); a.input.jump(true); a.input.sprint(true);
            return Status.RUNNING;
        }
    }

    /** Sprint away from the nearest hostile until it is far enough or the drive changes. */
    final class FleeTask extends Task {
        @Override public String describe() { return "Retreat"; }
        @Override protected Status run(Agent a) {
            var h = a.hostiles(16);
            if (h.isEmpty() || ticks > 100) return Status.SUCCESS;
            Vec3 away = a.player().position().subtract(h.get(0).position()).normalize().scale(8).add(a.player().position());
            a.input.lookAt(new Vec3(away.x, a.player().getEyeY(), away.z), 45f);
            a.input.forward(true); a.input.sprint(true);
            a.input.jump(a.player().horizontalCollision || a.player().isInWater());
            return Status.RUNNING;
        }
    }
}
