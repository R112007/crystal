package crystal.content;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.Events;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Log;
import arc.util.Time;
import crystal.entities.HandEntityGroup;
import crystal.entities.HandUnitPhysics;
import crystal.gen.*;
import crystal.type.CoreUnitType;
import crystal.type.weapons.HandUnitType;
import ent.anno.Annotations.EntityDef;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.content.StatusEffects;
import mindustry.content.UnitTypes;
import mindustry.core.World;
import mindustry.entities.Effect;
import mindustry.entities.Units;
import mindustry.entities.abilities.EnergyFieldAbility;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.EmpBulletType;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.UnitCreateEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Crawlc;
import mindustry.gen.Building;
import mindustry.gen.Mechc;
import mindustry.gen.Sounds;
import mindustry.gen.Unit;
import mindustry.gen.Unitc;
import mindustry.gen.UnitEntity;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.maps.Map;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustry.type.weapons.MineWeapon;
import mindustry.type.weapons.PointDefenseWeapon;
import mindustry.world.Tile;
import static arc.graphics.g2d.Draw.*;
import static arc.graphics.g2d.Lines.*;

public class SpecialUnits {
  /** 实机测试开关；只有主动传入 JVM 参数时才自动进图并生成宿主。 */
  private static final String HAND_TEST_PROPERTY = "crystal.handTest";
  /** 自动移动测试的持续时间；按帧推进，避免一次性位移造成机械手瞬移假象。 */
  private static final int HAND_MOTION_TEST_FRAMES = 56;
  /** 单帧手部位移超过该值时判定为可疑瞬移。 */
  private static final float HAND_TELEPORT_STEP = 6f;
  /** 每帧手掌位移与宿主位移允许的浮点误差。 */
  private static final float HAND_FOLLOW_TOLERANCE = 0.75f;
  /** 宿主抓取回归测试的稳定观察帧数。 */
  private static final int HAND_HOST_GRAB_TEST_FRAMES = 24;
  /** 未移动输入时，宿主合计位移超过该值即视为抓取物理抖动。 */
  private static final float HAND_HOST_GRAB_DRIFT_TOLERANCE = 1.5f;
  private static boolean handAutoTestMapStarted;
  private static boolean handAutoTestHostSpawned;
  private static boolean handAutoTestMotionStarted;
  private static boolean handGrabCollisionTestStarted;
  private static boolean handHostGrabPhysicsTestStarted;

  public static @EntityDef({ Unitc.class, Corec.class, Crawlc.class }) CoreUnitType moveCore1;
  public static @EntityDef({ Unitc.class, Corec.class, RetractableLegsc.class }) CoreUnitType moveCore2;
  public static @EntityDef({ Unitc.class, Corec.class, Mechc.class }) CoreUnitType movecore2;
  public static HandUnitType hand;
  /** 自动搭载测试机械手的宿主单位，可从单位生成器或控制台生成。 */
  public static UnitType handTestHost;

  public static void load() {
    hand = new HandUnitType("hand");
    EntityRegistry.register(hand, HandEntity.class);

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

        // 测试宿主复用原版匕首贴图，避免专用测试贴图缺失时显示错误纹理。
        if (UnitTypes.dagger.region != null) {
          region = UnitTypes.dagger.region;
          baseRegion = UnitTypes.dagger.baseRegion;
          previewRegion = region;
        }
      }
    };

    // 测试宿主成功生成后再搭载机械手，确保宿主已经进入单位分组。
    Events.on(UnitCreateEvent.class, event -> {
      if (event.unit.type != handTestHost || Vars.net.client()) return;

      Time.run(0f, () -> {
        if (event.unit.isAdded() && !event.unit.dead) {
          attachHandTestSet(event.unit);
        }
      });
    });

    if (handAutoTestEnabled()) {
      // ClientLoadEvent 晚于内容加载；延后两帧再启动地图，避免与菜单初始化抢占。
      Events.on(ClientLoadEvent.class, event -> Core.app.post(() -> Core.app.post(
          SpecialUnits::startHandAutoTest)));
      Events.on(WorldLoadEvent.class, event -> Core.app.post(
          () -> Time.run(5f, SpecialUnits::spawnHandAutoTestHost)));
    }

    moveCore1 = new CoreUnitType("moveCore1") {
      {
        alwaysUnlocked = false;
        unit = CUnits.taichu;
        unitCapBonus = 10;
        mineSpeed = 1;
        mineTier = 3;
        buildSpeed = 1;
        storageCapacity = 1000;
        controller = UnitTypes.poly.controller;
        constructor = RetractableLegsCoreUnit::create;
        speed = 0.5f;
        rotateSpeed = 0.7f;
        legCount = 6;
        legGroupSize = 2;
        legLength = 30;
        legBaseOffset = 6;
        legSpeed = 0.06f;
        legMoveSpace = 1f;
        legForwardScl = 0.7f;
        legMinLength = 0.7f;
        legMaxLength = 1.2f;
        legSplashDamage = 8;
        legSplashRange = 10;
        legBaseUnder = true;
        stepShake = 3;
        legSplashDamage = 80;
        legSplashRange = 60;
        outlineColor = Color.valueOf("#43434FFF");
        hitSize = 40;
        weapons.add(new Weapon("crystal-moveCore1-w1") {
          {
            x = -22.75f;
            y = 1.5f;
            rotate = false;
            reload = 65f;
            shake = 3f;
            recoil = 2f;
            cooldownTime = reload - 10f;
            shootSound = Sounds.shootNavanax;
            bullet = new EmpBulletType() {
              {
                float rad = 100f;
                scaleLife = true;
                lightOpacity = 0.7f;
                unitDamageScl = 0.8f;
                healPercent = 10f;
                timeIncrease = 3f;
                timeDuration = 60f * 20f;
                powerDamageScl = 3f;
                damage = 60;
                hitColor = lightColor = Pal.heal;
                lightRadius = 50f;
                clipSize = 160f;
                shootEffect = Fx.hitEmpSpark;
                smokeEffect = Fx.shootBigSmoke2;
                lifetime = 60f;
                sprite = "circle-bullet";
                backColor = Pal.heal;
                frontColor = Color.white;
                width = height = 12f;
                shrinkY = 0f;
                speed = 5f;
                trailLength = 20;
                trailWidth = 6f;
                trailColor = Pal.heal;
                trailInterval = 3f;
                splashDamage = 70f;
                splashDamageRadius = rad;
                hitShake = 4f;
                trailRotation = true;
                status = StatusEffects.electrified;
                hitSound = Sounds.explosionNavanax;

                trailEffect = new Effect(16f, e -> {
                  color(Pal.heal);
                  for (int s : Mathf.signs) {
                    Drawf.tri(e.x, e.y, 4f, 30f * e.fslope(), e.rotation + 90f * s);
                  }
                });

                hitEffect = new Effect(50f, 100f, e -> {
                  e.scaled(7f, b -> {
                    color(Pal.heal, b.fout());
                    Fill.circle(e.x, e.y, rad);
                  });

                  color(Pal.heal);
                  stroke(e.fout() * 3f);
                  Lines.circle(e.x, e.y, rad);

                  int points = 10;
                  float offset = Mathf.randomSeed(e.id, 360f);
                  for (int i = 0; i < points; i++) {
                    float angle = i * 360f / points + offset;
                    Drawf.tri(e.x + Angles.trnsx(angle, rad), e.y + Angles.trnsy(angle, rad), 6f, 50f * e.fout(),
                        angle);
                  }

                  Fill.circle(e.x, e.y, 12f * e.fout());
                  color();
                  Fill.circle(e.x, e.y, 6f * e.fout());
                  Drawf.light(e.x, e.y, rad * 1.6f, Pal.heal, e.fout());
                });
              }
            };
          }
        });
        weapons.add(new MineWeapon("crystal-moveCore1-w2") {
          {
            x = 13.75f;
            y = 15.75f;
            shootY = 6;
          }
        });
        weapons.add(new PointDefenseWeapon("crystal-moveCore1-w2") {
          {
            x = 18.25f;
            y = -10.25f;
            reload = 4f;
            targetInterval = 8f;
            targetSwitchInterval = 8f;
            bullet = new BulletType() {
              {
                shootEffect = Fx.sparkShoot;
                hitEffect = Fx.pointHit;
                maxRange = 180f;
                damage = 30f;
              }
            };
          }
        });
        abilities.add(new EnergyFieldAbility(60f, 120f, 200f) {
          {
            y = 16.5f;
            layer = Layer.groundUnit - 0.01f;
            effectRadius = 3f;
          }
        });
      }
    };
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
    // 直接调用时同步挂载；UnitCreateEvent 中的再次挂载会被重复保护拦下。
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
    if (host == null || !host.isAdded() || host.dead) return;
    if (handTestCount(host) >= 2) return;

    float size = Math.max(1f, host.physicSize());
    float sideOffset = size * 0.58f;
    float reach = size + 30f;

    HandEntity left = HandEntity.create();
    left.setType(hand);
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
    right.setType(hand);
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

  /** 统计宿主已搭载的机械手数量，防止生成事件与直接调用重复创建。 */
  private static int handTestCount(Unit host) {
    if (HandEntityGroup.hands == null) return 0;

    int count = 0;
    for (HandEntity hand : HandEntityGroup.hands) {
      if (hand != null && hand.isAdded() && hand.hostUnit() == host) count++;
    }
    return count;
  }

  private static boolean handAutoTestEnabled() {
    return Boolean.getBoolean(HAND_TEST_PROPERTY) && !Vars.headless;
  }

  /** 实机自动化入口：加载一张默认地图，不覆盖或写入玩家存档。 */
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

  /** 在世界加载完成后生成测试宿主，并把镜头和玩家控制指向宿主。 */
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
      // 留出一段稳定绘制时间后自动移动宿主，验证搭载关系而不依赖人工按键。
      Time.run(90f, () -> runHandAutoTestMotion(host));
    });
  }

  /**
   * 回归检查搭载机械手抓起地面单位后的宿主物理稳定性。
   *
   * <p>旧实现会把地面目标临时抬到飞行碰撞层，却仍让原版刚体参与碰撞；机械手
   * 每帧把目标拉回两指之间，刚体又把宿主推开，最终形成持续抽动。测试等待
   * 手指合拢后保持 24 帧，分别检查宿主位移、双方物理暂停状态和释放恢复。</p>
   */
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

    // 留出指关节合拢和目标移动到两指之间的时间，再记录稳定基线。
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

  /** 每帧记录宿主位移，并持续核对抓取双方没有重新进入刚体推挤。 */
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

  /** 释放被抓单位，确认暂停状态解除并等待一帧让单位退出飞行碰撞层。 */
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

  /**
   * 回归测试地面单位被抓起后跨过实心建筑，以及落在建筑上时自动寻找安全落点。
   *
   * <p>旧实现会在地面单位进入建筑方块的下一帧触发原版“落在实心地块上”
   * 击杀逻辑。测试只在 crystal.handTest 参数启用时运行。</p>
   */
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

    // 铜墙对地面单位不可通行，能够真正覆盖原版“落在实心方块上”的击杀路径。
    center.setBlock(Blocks.copperWall);
    float buildingX = center.worldx();
    float buildingY = center.worldy();
    float victimX = buildingX - Vars.tilesize * 3f;
    Unit victim = UnitTypes.dagger.spawn(host.team, victimX, buildingY);

    HandEntity tester = HandEntity.create();
    tester.setType(hand);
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

    // 两指尖中点在手掌前方 18 个世界单位处。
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
      // 等待物理更新若干帧，确认重定位后的单位不会又被推回建筑。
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

  /** 在宿主附近寻找一块完整空气地块，避免测试覆盖玩家地图上的现有建筑。 */
  private static Tile findHandCollisionTestTile(int centerX, int centerY) {
    // 实机测试可能加载城市、山体等密集地图，需要允许搜索到整张地图。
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

  /** 测试需要左右各留足七个地块，供机械手根部、单位和建筑排布。 */
  private static boolean handCollisionAreaClear(int centerX, int centerY) {
    for (int dx = -8; dx <= 8; dx++) {
      for (int dy = -4; dy <= 4; dy++) {
        Tile tile = Vars.world.tile(centerX + dx, centerY + dy);
        if (tile == null || tile.block() != Blocks.air || tile.build != null) return false;
      }
    }
    return true;
  }

  /**
   * 创建一个世界坐标固定机械手，用于验证建筑锚点、独立生命值和操控范围。
   */
  public static HandEntity spawnFixedHandTest(Team team, float x, float y) {
    if (hand == null) return null;

    HandEntity fixed = HandEntity.create();
    fixed.setType(hand);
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

  /** 输出运行时状态，配合 crystal.handDebug 可同时检查绘制入口是否执行。 */
  private static void logHandAutoTestState(Unit host) {
    int count = handTestCount(host);
    Log.info(
        "[机械手测试] 宿主存活=@ 机械手数量=@ 调度分组数量=@",
        host != null && host.isAdded() && !host.dead,
        count,
        HandEntityGroup.hands == null ? 0 : HandEntityGroup.hands.size());
  }

  /** 在实机中逐帧位移宿主，并检查每只手掌是否连续跟随。 */
  private static void runHandAutoTestMotion(Unit host) {
    if (handAutoTestMotionStarted || host == null || !host.isAdded() || host.dead) return;
    handAutoTestMotionStarted = true;

    HandMotionProbe probe = new HandMotionProbe(host, handPositions(host));
    Core.camera.position.set(host.x, host.y - 90f);
    advanceHandAutoTestMotion(probe);
  }

  /** 将总位移平均分配到每一帧，宿主和机械手都不发生单帧大幅跳跃。 */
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

  /** 在一个完整更新帧后比较宿主和每只手，累计最大偏差与最大单帧步长。 */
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
      // 再留两帧让最后一帧位移完整进入机械手，然后输出总位移核对结果。
      Time.run(2f, () -> finishHandAutoTestMotion(probe));
    }
  }

  /** 输出逐帧测试汇总，并核对机械手累计位移是否与宿主完全一致。 */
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

  /** 获取当前宿主机掌的世界坐标快照，供自动跟随检查使用。 */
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

  /** 返回宿主搭载的第一只机械手，供自动回归测试选择抓取执行者。 */
  private static HandEntity firstAttachedHand(Unit host) {
    if (HandEntityGroup.hands == null) return null;
    for (HandEntity hand : HandEntityGroup.hands) {
      if (hand != null && hand.isAdded() && hand.hostUnit() == host) return hand;
    }
    return null;
  }

  /** 宿主抓取期间的位移和物理暂停观察数据。 */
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

  /** 连续移动测试期间累计的宿主、手掌位移和误差数据。 */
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

    /** 测试快照必须独立保存，避免 Vec2 被后续更新原地覆盖。 */
    private static Vec2[] copyPositions(Vec2[] positions) {
      Vec2[] copied = new Vec2[positions.length];
      for (int i = 0; i < positions.length; i++) {
        copied[i] = new Vec2(positions[i]);
      }
      return copied;
    }
  }
}
