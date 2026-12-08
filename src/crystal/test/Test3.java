package crystal.test;

import arc.Core;
import arc.Events;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Log;
import arc.util.Time;
import crystal.content.CBullets;
import crystal.content.SpecialUnits;
import crystal.entities.HandEntityGroup;
import crystal.entities.HandUnitPhysics;
import crystal.gen.HandEntity;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.World;
import mindustry.entities.Units;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.UnitCreateEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.maps.Map;
import mindustry.type.Category;
import mindustry.type.ItemStack;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.PowerTurret;

public class Test3 {
    public static final String HAND_TEST_PROPERTY = "crystal.handTest";

    private static final int HAND_MOTION_TEST_FRAMES = 56;
    private static final float HAND_TELEPORT_STEP = 6f;
    private static final float HAND_FOLLOW_TOLERANCE = 0.75f;
    private static final int HAND_HOST_GRAB_TEST_FRAMES = 24;
    private static final float HAND_HOST_GRAB_DRIFT_TOLERANCE = 1.5f;

    private static boolean handAutoTestMapStarted;
    private static boolean handAutoTestHostSpawned;
    private static boolean handAutoTestMotionStarted;
    private static boolean handGrabCollisionTestStarted;
    private static boolean handHostGrabPhysicsTestStarted;

    public static boolean allow = true;
    public static Block turret1;
    public static UnitType handTestHost;

    public static void load() {
        if (!allow) {
            return;
        }

        loadTurret();
        loadHandTest();
    }

    private static void loadTurret() {
        turret1 = new PowerTurret("lancerLaserShoot") {
            {
                requirements(Category.turret, ItemStack.with(Items.copper, 60));
                range = 300f;
                recoil = 2f;
                reload = 150f;
                smokeEffect = Fx.none;
                size = 2;
                coolant = consumeCoolant(0.2f);
                consumePower(6f);
                shootType = CBullets.tornadoBullet;
            }
        };
    }

    private static void loadHandTest() {
        handTestHost = new UnitType("hand-test") {
            {
                localizedName = "机械手测试宿主";
                description = "自动搭载左右两只机械手，用于验证跟随、转向和独立生命值。";
                constructor = UnitEntity::create;
                controller = UnitTypes.flare.controller;

                alwaysUnlocked = true;
                hidden = false;
                useUnitCap = false;
                playerControllable = true;
                logicControllable = true;
                controlSelectGlobal = true;
                flying = true;
                lowAltitude = true;
                hovering = true;
                speed = 1.6f;
                accel = 0.12f;
                drag = 0.08f;
                rotateSpeed = 3.5f;
                health = 5000f;
                armor = 8f;
                hitSize = 28f;
                engineOffset = 14f;
                engineSize = 5f;
                createWreck = false;
            }

            @Override
            public void load() {
                super.load();

                if (UnitTypes.dagger.region != null) {
                    region = UnitTypes.dagger.region;
                    baseRegion = UnitTypes.dagger.baseRegion;
                    previewRegion = region;
                }
            }

            @Override
            public void update(Unit unit) {
                super.update(unit);

                // 载荷源先创建未入世界的 UnitPayload 宿主，落地后才开始常规更新。
                if (!Vars.net.client() && unit.isAdded() && !unit.dead
                    && handTestCount(unit) < 2) {
                    attachHandTestSet(unit);
                }
            }
        };

        Events.on(UnitCreateEvent.class, event -> {
            if (event.unit.type != handTestHost || Vars.net.client()) return;

            Time.run(0f, () -> {
                if (event.unit.isAdded() && !event.unit.dead) {
                    attachHandTestSet(event.unit);
                }
            });
        });

        if (handAutoTestEnabled()) {
            Events.on(ClientLoadEvent.class, event -> Core.app.post(() -> Core.app.post(
                Test3::startHandAutoTest)));
            Events.on(WorldLoadEvent.class, event -> Core.app.post(
                () -> Time.run(5f, Test3::spawnHandAutoTestHost)));
        }
    }

    public static boolean autoTestEnabled() {
        return Boolean.getBoolean(HAND_TEST_PROPERTY);
    }

    /**
     * 在指定队伍和世界坐标生成测试宿主。
     *
     * <p>宿主生成事件会自动调用 {@link #attachHandTestSet(Unit)}，因此该入口
     * 也能验证真实的单位生成流程，而不是只创建两只孤立机械手。</p>
     */
    public static Unit spawnHandTest(Team team, float x, float y) {
        if (handTestHost == null) return null;
        Unit host = handTestHost.spawn(team, x, y);
        attachHandTestSet(host);
        return host;
    }

    /**
     * 给任意已生成单位搭载一组测试机械手。
     *
     * <p>左右机械手分别使用不同配置：左侧保留最初胳膊方向并跟随宿主转向，
     * 右侧不固定胳膊方向且只跟随宿主位置，便于直接对比两套控制模式。</p>
     */
    public static void attachHandTestSet(Unit host) {
        if (host == null || !host.isAdded() || host.dead || SpecialUnits.hand == null) return;
        if (handTestCount(host) >= 2) return;

        float size = Math.max(1f, host.physicSize());
        float sideOffset = size * 0.58f;
        float reach = size + 30f;

        HandEntity left = HandEntity.create();
        left.setType(SpecialUnits.hand);
        left.team = host.team;
        left.set(host.x, host.y);
        left.rotation = host.rotation;
        left.fixedPos.set(host.x, host.y);
        left.initialArmAngle = host.rotation;
        left.fixedDirection = true;
        left.armCount = 2;
        left.armSegments = 4;
        left.armSegmentLength = 18f;
        left.add();
        if (!left.attachToUnit(
            host,
            -size * 0.25f,
            sideOffset,
            reach,
            sideOffset,
            0f,
            0f,
            true)) {
            Log.err("[机械手测试] 左侧机械手搭载失败。");
            left.remove();
            return;
        }
        left.setMaxHealth(800f);
        left.healToFull();
        left.configureArms(2, 4, 18f, 35f);
        left.setFixedDirection(true);

        HandEntity right = HandEntity.create();
        right.setType(SpecialUnits.hand);
        right.team = host.team;
        right.set(host.x, host.y);
        right.rotation = host.rotation;
        right.fixedPos.set(host.x, host.y);
        right.initialArmAngle = host.rotation;
        right.fixedDirection = false;
        right.armCount = 3;
        right.armSegments = 5;
        right.armSegmentLength = 16f;
        right.add();
        if (!right.attachToUnit(
            host,
            -size * 0.25f,
            -sideOffset,
            reach + 12f,
            -sideOffset,
            0f,
            0f,
            false)) {
            Log.err("[机械手测试] 右侧机械手搭载失败。");
            right.remove();
            return;
        }
        right.setMaxHealth(1200f);
        right.healToFull();
        right.configureArms(3, 5, 16f, 30f);
        right.setFixedDirection(false);
    }

    private static int handTestCount(Unit host) {
        if (HandEntityGroup.hands == null) return 0;

        int count = 0;
        for (HandEntity hand : HandEntityGroup.hands) {
            if (hand != null && hand.isAdded() && hand.hostUnit() == host) count++;
        }
        return count;
    }

    private static boolean handAutoTestEnabled() {
        return autoTestEnabled() && !Vars.headless;
    }

    private static void startHandAutoTest() {
        if (handAutoTestMapStarted || Vars.state == null) return;
        handAutoTestMapStarted = true;

        if (Vars.state.isGame()) {
            spawnHandAutoTestHost();
            return;
        }

        Map map = Vars.maps.defaultMaps().isEmpty()
            ? Vars.maps.all().first()
            : Vars.maps.defaultMaps().first();
        if (map == null) {
            Log.err("[机械手测试] 找不到可用于实机测试的地图。");
            return;
        }

        Rules rules = map.applyRules(Gamemode.sandbox);
        rules.waves = false;
        rules.waveTimer = false;
        rules.waveSending = false;
        Log.info("[机械手测试] 自动加载地图: @", map.name());
        Vars.control.playMap(map, rules);
    }

    private static void spawnHandAutoTestHost() {
        if (handAutoTestHostSpawned || !handAutoTestEnabled()
            || Vars.state == null || !Vars.state.isGame()) {
            return;
        }

        Team team = Vars.player == null ? Team.sharded : Vars.player.team();
        float x = Vars.world.width() * Vars.tilesize * 0.5f;
        float y = Vars.world.height() * Vars.tilesize * 0.5f;
        Unit host = spawnHandTest(team, x, y);
        if (host == null) {
            Log.err("[机械手测试] 测试宿主生成失败。");
            return;
        }

        handAutoTestHostSpawned = true;
        if (Vars.player != null) Vars.player.unit(host);
        Core.camera.position.set(host);

        Building building = Units.closestBuilding(
            team,
            x,
            y,
            420f,
            build -> build != null && build.isValid() && build.team == team);
        float fixedX = building == null ? x + 190f : building.x + Vars.tilesize * 2f;
        float fixedY = building == null ? y : building.y - Vars.tilesize * 2f;
        HandEntity fixedHand = spawnFixedHandTest(team, fixedX, fixedY);

        Log.info("[机械手测试] 已生成宿主于 (@, @)，队伍=@", x, y, team.name);
        Log.info(
            "[机械手测试] 固定机械手=@，锚点=(@, @)，参照建筑=@",
            fixedHand != null,
            fixedX,
            fixedY,
            building == null ? "无" : building.block.localizedName);
        Time.run(20f, () -> {
            logHandAutoTestState(host);
            runHandGrabCollisionTest(host);
            runHandHostGrabPhysicsTest(host);
            Time.run(90f, () -> runHandAutoTestMotion(host));
        });
    }

    private static void runHandHostGrabPhysicsTest(Unit host) {
        if (handHostGrabPhysicsTestStarted || host == null
            || !host.isAdded() || host.dead || Vars.net.client()) {
            return;
        }
        handHostGrabPhysicsTestStarted = true;

        HandEntity hand = firstAttachedHand(host);
        if (hand == null) {
            Log.err("[机械手宿主动力学] 找不到宿主搭载的机械手。");
            return;
        }

        host.vel.setZero();
        Unit victim = UnitTypes.dagger.spawn(
            host.team,
            hand.gripCenterX(),
            hand.gripCenterY());
        boolean grabbed = hand.grabUnit(victim);
        if (!grabbed) {
            Log.err("[机械手宿主动力学] 测试单位抓取失败。");
            return;
        }

        Time.run(12f, () -> {
            if (!hand.isAdded() || !host.isAdded() || host.dead
                || victim == null || !victim.isAdded() || victim.dead) {
                Log.err("[机械手宿主动力学] 测试目标在准备阶段失效。");
                return;
            }

            HostGrabProbe probe = new HostGrabProbe(
                hand,
                host,
                victim,
                HandUnitPhysics.isSuspended(host),
                HandUnitPhysics.isSuspended(victim));
            advanceHostGrabProbe(probe);
        });
    }

    private static void advanceHostGrabProbe(HostGrabProbe probe) {
        if (!probe.hand.isAdded() || !probe.host.isAdded() || probe.host.dead) {
            Log.err("[机械手宿主动力学] 宿主在观察阶段失效。");
            return;
        }

        probe.frame++;
        probe.maxHostDrift = Math.max(
            probe.maxHostDrift,
            Mathf.dst(probe.host.x, probe.host.y, probe.startHostX, probe.startHostY));
        probe.suspensionLost |= !HandUnitPhysics.isSuspended(probe.host)
            || !HandUnitPhysics.isSuspended(probe.victim);

        if (probe.frame < HAND_HOST_GRAB_TEST_FRAMES) {
            Time.run(1f, () -> advanceHostGrabProbe(probe));
        } else {
            finishHostGrabProbe(probe);
        }
    }

    private static void finishHostGrabProbe(HostGrabProbe probe) {
        probe.hand.releaseGrabbedUnit(false);
        boolean hostRestored = !HandUnitPhysics.isSuspended(probe.host);
        boolean victimRestored = !HandUnitPhysics.isSuspended(probe.victim);
        boolean stable = probe.maxHostDrift <= HAND_HOST_GRAB_DRIFT_TOLERANCE;
        boolean passed = stable && !probe.suspensionLost && hostRestored && victimRestored;

        Log.info(
            "[机械手宿主动力学] 完成 帧数=@ 宿主最大漂移=@ 抓取期间暂停=@ "
                + "释放后宿主恢复=@ 目标恢复=@ 通过=@",
            HAND_HOST_GRAB_TEST_FRAMES,
            probe.maxHostDrift,
            !probe.suspensionLost,
            hostRestored,
            victimRestored,
            passed);
        if (!passed) {
            Log.err("[机械手宿主动力学] 抓起单位时宿主仍存在刚体推挤或不稳定状态。");
        }
    }

    private static void runHandGrabCollisionTest(Unit host) {
        if (handGrabCollisionTestStarted || host == null
            || !host.isAdded() || host.dead || Vars.world == null) {
            return;
        }
        handGrabCollisionTestStarted = true;

        Tile center = findHandCollisionTestTile(World.toTile(host.x), World.toTile(host.y));
        if (center == null) {
            Log.err("[机械手碰撞测试] 找不到足够空旷的测试区域。");
            return;
        }

        center.setBlock(Blocks.copperWall);
        float buildingX = center.worldx();
        float buildingY = center.worldy();
        float victimX = buildingX - Vars.tilesize * 3f;
        Unit victim = UnitTypes.dagger.spawn(host.team, victimX, buildingY);

        HandEntity tester = HandEntity.create();
        tester.setType(SpecialUnits.hand);
        tester.team = host.team;
        float anchorX = buildingX - Vars.tilesize * 7f;
        tester.set(anchorX, buildingY);
        tester.rotation = 0f;
        tester.fixedPos.set(anchorX, buildingY);
        tester.initialArmAngle = 0f;
        tester.fixedDirection = true;
        tester.armCount = 3;
        tester.armSegments = 5;
        tester.armSegmentLength = 18f;
        tester.armSpread = 35f;
        tester.add();
        tester.setArmAnchor(anchorX, buildingY, 0f, true);

        tester.setPalm(victimX - 18f, buildingY, 0f);
        boolean grabbed = tester.grabUnit(victim);
        tester.setPalm(buildingX - 18f, buildingY, 0f);

        Log.info(
            "[机械手碰撞测试] 开始 抓取成功=@ 单位=@ 建筑地块=(@, @)",
            grabbed,
            victim.type.localizedName,
            center.x,
            center.y);

        Time.run(8f, () -> {
            boolean survivedCarry = victim.isAdded() && !victim.dead;
            boolean lifted = victim.elevation >= 0.09f;
            boolean overBuilding = victim.tileX() == center.x && victim.tileY() == center.y;
            Log.info(
                "[机械手碰撞测试] 跨建筑 单位存活=@ 临时悬空=@ 位于建筑地块=@ 高度=@",
                survivedCarry,
                lifted,
                overBuilding,
                victim.elevation);

            tester.releaseGrabbedUnit(false);
            Time.run(8f, () -> {
                boolean survivedRelease = victim.isAdded() && !victim.dead;
                boolean clearOfBuilding = victim.tileX() != center.x || victim.tileY() != center.y;
                boolean passable = victim.canPassOn();
                Log.info(
                    "[机械手碰撞测试] 松手后 存活=@ 已移出建筑=@ 当前可通行=@ 坐标=(@, @) 高度=@",
                    survivedRelease,
                    clearOfBuilding,
                    passable,
                    victim.x,
                    victim.y,
                    victim.elevation);
                if (!survivedRelease || !clearOfBuilding || !passable) {
                    Log.err("[机械手碰撞测试] 地面单位安全落点回归失败。");
                }
            });
        });
    }

    private static Tile findHandCollisionTestTile(int centerX, int centerY) {
        int maxRadius = Math.max(Vars.world.width(), Vars.world.height());
        for (int radius = 0; radius <= maxRadius; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    if (radius > 0 && Math.max(Math.abs(dx), Math.abs(dy)) != radius) continue;

                    int tileX = centerX + dx;
                    int tileY = centerY + dy;
                    if (handCollisionAreaClear(tileX, tileY)) {
                        return Vars.world.tile(tileX, tileY);
                    }
                }
            }
        }
        return null;
    }

    private static boolean handCollisionAreaClear(int centerX, int centerY) {
        for (int dx = -8; dx <= 8; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                Tile tile = Vars.world.tile(centerX + dx, centerY + dy);
                if (tile == null || tile.block() != Blocks.air || tile.build != null) return false;
            }
        }
        return true;
    }

    public static HandEntity spawnFixedHandTest(Team team, float x, float y) {
        if (SpecialUnits.hand == null) return null;

        HandEntity fixed = HandEntity.create();
        fixed.setType(SpecialUnits.hand);
        fixed.team = team;
        fixed.set(x + 54f, y);
        fixed.rotation = 0f;
        fixed.fixedPos.set(x, y);
        fixed.initialArmAngle = 0f;
        fixed.fixedDirection = true;
        fixed.armCount = 2;
        fixed.armSegments = 5;
        fixed.armSegmentLength = 18f;
        fixed.armSpread = 38f;
        fixed.maxControlReach = 210f;
        fixed.add();
        fixed.setMaxHealth(900f);
        fixed.healToFull();
        fixed.setArmAnchor(x, y, 0f, true);
        fixed.setPalm(x + 54f, y, 0f);
        return fixed;
    }

    private static void logHandAutoTestState(Unit host) {
        int count = handTestCount(host);
        Log.info(
            "[机械手测试] 宿主存活=@ 机械手数量=@ 调度分组数量=@",
            host != null && host.isAdded() && !host.dead,
            count,
            HandEntityGroup.hands == null ? 0 : HandEntityGroup.hands.size());
    }

    private static void runHandAutoTestMotion(Unit host) {
        if (handAutoTestMotionStarted || host == null || !host.isAdded() || host.dead) return;
        handAutoTestMotionStarted = true;

        HandMotionProbe probe = new HandMotionProbe(host, handPositions(host));
        Core.camera.position.set(host.x, host.y - 90f);
        advanceHandAutoTestMotion(probe);
    }

    private static void advanceHandAutoTestMotion(HandMotionProbe probe) {
        if (!probe.host.isAdded() || probe.host.dead) {
            Log.err("[机械手连续移动] 测试宿主在移动途中失效。");
            return;
        }

        float progress = (probe.frame + 1) / (float) HAND_MOTION_TEST_FRAMES;
        probe.targetHostX = probe.startHostX + 96f * progress;
        probe.targetHostY = probe.startHostY + 48f * progress;
        probe.host.set(probe.targetHostX, probe.targetHostY);

        Time.run(1f, () -> checkHandAutoTestMotion(probe));
    }

    private static void checkHandAutoTestMotion(HandMotionProbe probe) {
        Unit host = probe.host;
        if (!host.isAdded() || host.dead) {
            Log.err("[机械手连续移动] 测试宿主在移动途中失效。");
            return;
        }

        probe.frame++;
        Vec2[] currentHands = handPositions(host);
        float hostDeltaX = host.x - probe.lastHostX;
        float hostDeltaY = host.y - probe.lastHostY;
        float hostStep = Mathf.len(hostDeltaX, hostDeltaY);
        probe.maxHostStep = Math.max(probe.maxHostStep, hostStep);

        if (currentHands.length != probe.lastHands.length || currentHands.length == 0) {
            probe.mismatch = true;
        }

        for (int i = 0; i < currentHands.length && i < probe.lastHands.length; i++) {
            Vec2 previous = probe.lastHands[i];
            Vec2 current = currentHands[i];
            float handDeltaX = current.x - previous.x;
            float handDeltaY = current.y - previous.y;
            float handStep = Mathf.len(handDeltaX, handDeltaY);
            float followError = Mathf.dst(handDeltaX, handDeltaY, hostDeltaX, hostDeltaY);

            probe.maxHandStep = Math.max(probe.maxHandStep, handStep);
            probe.maxFollowError = Math.max(probe.maxFollowError, followError);
            if (followError > HAND_FOLLOW_TOLERANCE) probe.mismatch = true;
            if (handStep > HAND_TELEPORT_STEP) probe.teleportDetected = true;
        }

        probe.lastHands = currentHands;
        probe.lastHostX = host.x;
        probe.lastHostY = host.y;

        if (probe.frame == 1 || probe.frame % 14 == 0) {
            Log.info(
                "[机械手连续移动] 帧=@ 宿主步长=@ 最大手部步长=@ 最大跟随误差=@ 可疑瞬移=@",
                probe.frame,
                hostStep,
                probe.maxHandStep,
                probe.maxFollowError,
                probe.teleportDetected);
        }

        if (probe.frame < HAND_MOTION_TEST_FRAMES) {
            advanceHandAutoTestMotion(probe);
        } else {
            Time.run(2f, () -> finishHandAutoTestMotion(probe));
        }
    }

    private static void finishHandAutoTestMotion(HandMotionProbe probe) {
        Vec2[] finalHands = handPositions(probe.host);
        boolean sameTotalDelta = finalHands.length == probe.initialHands.length
            && finalHands.length > 0;
        float hostDeltaX = probe.host.x - probe.startHostX;
        float hostDeltaY = probe.host.y - probe.startHostY;

        for (int i = 0; i < finalHands.length && i < probe.initialHands.length; i++) {
            float handDeltaX = finalHands[i].x - probe.initialHands[i].x;
            float handDeltaY = finalHands[i].y - probe.initialHands[i].y;
            boolean matches = Math.abs(handDeltaX - hostDeltaX) <= HAND_FOLLOW_TOLERANCE
                && Math.abs(handDeltaY - hostDeltaY) <= HAND_FOLLOW_TOLERANCE;
            sameTotalDelta &= matches;
            Log.info(
                "[机械手跟随] 第@只 累计手掌位移=(@, @) 累计宿主位移=(@, @) 一致=@",
                i + 1,
                handDeltaX,
                handDeltaY,
                hostDeltaX,
                hostDeltaY,
                matches);
        }

        Log.info(
            "[机械手连续移动] 完成 帧数=@ 宿主最大步长=@ 手部最大步长=@ 最大跟随误差=@ "
                + "逐帧一致=@ 累计一致=@ 可疑瞬移=@",
            HAND_MOTION_TEST_FRAMES,
            probe.maxHostStep,
            probe.maxHandStep,
            probe.maxFollowError,
            !probe.mismatch,
            sameTotalDelta,
            probe.teleportDetected);
    }

    private static Vec2[] handPositions(Unit host) {
        if (HandEntityGroup.hands == null) return new Vec2[0];

        int count = handTestCount(host);
        Vec2[] positions = new Vec2[count];
        int index = 0;
        for (HandEntity hand : HandEntityGroup.hands) {
            if (hand != null && hand.isAdded() && hand.hostUnit() == host) {
                positions[index++] = new Vec2(hand.x, hand.y);
            }
        }
        return positions;
    }

    private static HandEntity firstAttachedHand(Unit host) {
        if (HandEntityGroup.hands == null) return null;
        for (HandEntity hand : HandEntityGroup.hands) {
            if (hand != null && hand.isAdded() && hand.hostUnit() == host) return hand;
        }
        return null;
    }

    private static final class HostGrabProbe {
        final HandEntity hand;
        final Unit host;
        final Unit victim;
        final float startHostX;
        final float startHostY;
        final boolean suspendedAtStart;
        int frame;
        float maxHostDrift;
        boolean suspensionLost;

        HostGrabProbe(
            HandEntity hand,
            Unit host,
            Unit victim,
            boolean hostSuspended,
            boolean victimSuspended) {
            this.hand = hand;
            this.host = host;
            this.victim = victim;
            this.startHostX = host.x;
            this.startHostY = host.y;
            this.suspendedAtStart = hostSuspended && victimSuspended;
            this.suspensionLost = !suspendedAtStart;
        }
    }

    private static final class HandMotionProbe {
        final Unit host;
        final Vec2[] initialHands;
        Vec2[] lastHands;
        final float startHostX;
        final float startHostY;
        float lastHostX;
        float lastHostY;
        float targetHostX;
        float targetHostY;
        int frame;
        float maxHostStep;
        float maxHandStep;
        float maxFollowError;
        boolean mismatch;
        boolean teleportDetected;

        HandMotionProbe(Unit host, Vec2[] positions) {
            this.host = host;
            this.initialHands = copyPositions(positions);
            this.lastHands = copyPositions(positions);
            this.startHostX = host.x;
            this.startHostY = host.y;
            this.lastHostX = host.x;
            this.lastHostY = host.y;
        }

        private static Vec2[] copyPositions(Vec2[] positions) {
            Vec2[] copied = new Vec2[positions.length];
            for (int i = 0; i < positions.length; i++) {
                copied[i] = new Vec2(positions[i]);
            }
            return copied;
        }
    }
}
