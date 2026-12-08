package crystal.entities.comp;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.Shader;
import arc.math.Angles;
import arc.math.Interp;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Time;
import arc.util.Log;
import crystal.entities.HandEntityGroup;
import crystal.entities.HandUnitPhysics;
import crystal.gen.HandEntityc;
import crystal.gen.MindustryXc;
import crystal.type.weapons.HandUnitType;
import crystal.world.blocks.unit.MoveUpgradeFactory;
import ent.anno.Annotations;
import ent.anno.Annotations.EntityDef;
import ent.anno.Annotations.Import;
import ent.anno.Annotations.Insert;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Statusc;
import mindustry.gen.Unit;
import mindustry.gen.Unitc;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.payloads.BuildPayload;
import mindustry.world.blocks.payloads.Payload;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild;

/**
 * 以单个物理单位作为载体的机械手。
 *
 * <p>只有手掌是实际参与模拟的单位，负责生命值、碰撞和受击判定。胳膊和手指是用于
 * IK 求解及绘制的轻量链条。胳膊根部使用世界坐标保存，因此无需依赖宿主建筑，
 * 可以在世界任意位置创建机械手。</p>
 */
@EntityDef({HandEntityc.class})
@Annotations.EntityComponent
public abstract class HandEntityComp implements Unitc, MindustryXc {
    private static final int GRAB_NONE = 0;
    private static final int GRAB_UNIT = 1;
    private static final int GRAB_BUILDING = 2;
    private static final int FINGER_COUNT = 2;
    private static final int FINGER_POINTS = 3;
    private static final float FINGER_SEGMENT_LENGTH = 15f;
    private static final float FINGER_ROOT_FORWARD = 5f;
    private static final float FINGER_ROOT_SPACING = 5.5f;
    private static final float FINGER_TIP_FORWARD = 18f;
    /** 类型配置异常时仍能绘制机械手所需的最小尺寸。 */
    private static final float DEFAULT_PALM_WIDTH = 22f;
    private static final float DEFAULT_PALM_HEIGHT = 18f;
    private static final float DEFAULT_ARM_WIDTH = 4.5f;
    private static final float DEFAULT_ARM_JOINT_SIZE = 5.5f;
    private static final float DEFAULT_FINGER_WIDTH = 4f;
    private static final float DEFAULT_FINGER_JOINT_SIZE = 4.5f;
    /** 合拢中途指尖额外向前绕出的距离，使夹爪沿弧线收拢而不是横向直缩。 */
    private static final float FINGER_GRIP_ARC = 4.2f;
    /** 多根胳膊共同可达区域使用交替投影求解的迭代次数。 */
    private static final int ARM_REACH_ITERATIONS = 48;
    /** 单根胳膊的 FABRIK 迭代次数；极限弯曲时更多迭代可保持最后关节贴合手掌。 */
    private static final int ARM_SOLVE_ITERATIONS = 24;
    /** FABRIK 末端位置误差小于该值时提前结束求解。 */
    private static final float ARM_SOLVE_EPSILON = 0.03f;
    /** 阴影、载荷和机械手本体使用独立的绘制批次，避免阴影覆盖本体。 */
    private static final float HAND_SHADOW_LAYER = Layer.groundUnit - 1f;
    private static final float HAND_HELD_LAYER = Layer.flyingUnit + 2f;
    private static final float HAND_BODY_LAYER = Layer.flyingUnit + 4f;
    /** 仅用于实机诊断，避免正常游戏中持续刷日志。 */
    private static boolean drawDiagnosticLogged;
    /** 仅用于确认队伍色归一结果，首次绘制后不再重复输出。 */
    private static boolean tintDiagnosticLogged;
    /** 每局只在开启调试参数时检查一次胳膊长度和末端误差。 */
    private static boolean armDiagnosticLogged;

    @Import
    UnitType type;
    @Import
    Team team;
    @Import
    float x, y, rotation, health, maxHealth, elevation, drownTime;
    @Import
    boolean dead;

    /** 所有胳膊共用的世界坐标根部。 */
    public Vec2 fixedPos = new Vec2();
    /** 宿主单位的实体 ID；-1 表示机械手没有搭载在任何单位上。 */
    public int hostUnitId = -1;
    /** 宿主单位的运行时指针，通过 {@link #hostUnitId} 在存档和同步后恢复。 */
    public transient Unit hostUnit;
    /** 胳膊根部相对宿主的局部坐标。 */
    public Vec2 hostAnchorOffset = new Vec2();
    /** 手掌相对宿主的局部坐标。 */
    public Vec2 hostPalmOffset = new Vec2();
    /** 胳膊初始方向相对宿主朝向的偏移。 */
    public float hostArmAngleOffset;
    /** 手掌朝向相对宿主朝向的偏移。 */
    public float hostPalmAngleOffset;
    /** 是否同时跟随宿主旋转；关闭后只跟随宿主位置。 */
    public boolean followHostRotation = true;
    /** 单只机械手的最大生命值覆盖；-1 表示继续使用单位类型上的默认值。 */
    public float maxHealthOverride = -1f;
    /** {@link #fixedDirection} 为 true 时，每根胳膊根部保留的初始方向。 */
    public float initialArmAngle;
    /** 是否保留胳膊根部及第一段的初始方向，不跟随手掌旋转。 */
    public boolean fixedDirection = true;
    /** 独立求解的胳膊链数量。 */
    public int armCount = 1;
    /** 每根胳膊链的刚性分段数量。 */
    public int armSegments = 4;
    /** 每段胳膊在世界坐标中的基础长度。 */
    public float armSegmentLength = 16f;
    /** 相邻胳膊根部之间的角度间隔。 */
    public float armSpread = 120f;

    /** 两根手指能够合拢夹持的最大目标尺寸。 */
    public float maxGripSize = 48f;
    /** 抓取敌方单位时每秒造成的伤害。 */
    public float hostileDamagePerSecond = 60f;
    /** {@link #throwGrabbed()} 使用的默认投掷速度。 */
    public float throwSpeed = 9f;
    /** 玩家操控时的手掌最大伸出距离；不大于零时按胳膊总长度自动计算。 */
    public float maxControlReach = -1f;
    /** 玩家操控时手掌每秒钟最多移动的世界单位距离。 */
    public float controlMoveSpeed = 165f;
    /** 玩家操控时手掌速度变化率；加速度与制动共同消除目标突变造成的瞬移感。 */
    public float controlAcceleration = 720f;
    /** 玩家操控时手掌每秒最多旋转的角度。 */
    public float controlRotationSpeed = 180f;

    /** 需要存档的抓取状态；实际指针为 transient，并通过 ID 恢复。 */
    public int grabType = GRAB_NONE;
    public int grabbedUnitId = -1;

    public transient Unit grabbedUnit;
    /** 被抓单位的原版物理刚体状态；抓取期间暂停推挤，释放时恢复。 */
    private transient HandUnitPhysics.Suspension grabbedUnitPhysics;
    /** 抓取单位期间锁住宿主刚体，避免宿主与被抬到飞行层的目标互相推挤。 */
    private transient HandUnitPhysics.Suspension hostGrabPhysics;
    /** 抓取前敌方单位是否已经处于禁火状态，用于释放时恢复原状态。 */
    public transient boolean grabbedUnitWasDisarmed;
    /** 当前抓取是否临时修改过敌方单位的禁火状态。 */
    public transient boolean grabbedUnitDisarmApplied;
    /**
     * 被抓单位在抬离地面前的高度；-1 表示当前没有记录抬升状态。
     *
     * <p>地面单位被写入建筑所在位置时，原版碰撞会把单位判定为落在实心方块上
     * 并直接击杀。因此抓取期间需要记录原高度，释放时再安全恢复。</p>
     */
    @Annotations.NoSync
    public float grabbedUnitOriginalElevation = -1f;
    /**
     * 以完整载荷形式存档，使建筑库存、炮塔配置等状态能够跨存档保留。
     * 不需要每帧同步；当前多人客户端只需要轻量的抓取状态。
     */
    @Annotations.NoSync
    public Payload grabbedBuilding;
    public int grabbedBuildingX = -1, grabbedBuildingY = -1;
    public transient float gripProgress;
    /** 当前实际指间距；独立于抓取目标，释放时会平滑张开。 */
    public transient float currentGripGap;
    /** 本次抓取对应的闭合指间距；释放后仍保留到手指完全张开。 */
    private transient float closedGripGap;
    public transient float grabCooldown;
    public transient Vec2[] armPoints;
    /** 两根手指各自的根部、掌指关节和指尖世界坐标。 */
    public transient Vec2[][] fingerJoints;
    public transient float lastHoldX, lastHoldY;
    /** 宿主暂时不在运行时分组中的持续时间，用于避免读档瞬间错误解绑。 */
    public transient float missingHostTime;
    /** 玩家指针对应的手掌目标位置；手掌按限速平滑追向这里。 */
    private transient float controlTargetX, controlTargetY;
    /** 手掌当前世界速度，用于加速、制动和松手后的自然减速。 */
    private transient float controlVelocityX, controlVelocityY;
    /** 操控目标对应的手掌朝向。 */
    private transient float controlTargetRotation;
    /** 是否存在尚未到达的玩家操控目标。 */
    private transient boolean controlTargetActive;
    /** 上一帧宿主的位姿，用于把宿主的平移连续传递给整只机械手。 */
    private transient float lastHostX, lastHostY, lastHostRotation;
    /** 是否已经记录过宿主位姿；首次挂载时需要直接对齐挂载点。 */
    private transient boolean hostPoseInitialized;
    /** 挂载参数被外部修改后，下一帧需要立即对齐到新的宿主局部位置。 */
    private transient boolean hostAttachmentDirty;
    /** 计算多根胳膊共同可达区域时复用的临时点。 */
    private transient Vec2 reachProjectionPoint;

    @Override
    public void add() {
        HandEntityGroup.add(self());
        keepFlyingState();
        resolveHostUnit();
        keepGrabbedUnitLifted();
        ensureGrabbedUnitPhysicsSuspended();
        applyMaxHealthOverride();
        updateHostAttachment();
        clampPalmToArmReach();
        rebuildArms();
        rebuildFingerJoints();
        initGripAnimation();
        solveArms();
        solveFingers();
    }

    @Override
    public void remove() {
        if (!Vars.net.client()) {
            releaseGrabbedUnit(false);
            tryPlaceGrabbedBuilding(true);
        }
        // 客户端也可能在同步后获得局部刚体暂停状态，因此销毁时必须无条件恢复。
        restoreGrabbedUnitPhysics();
        restoreHostGrabPhysics();
        HandEntityGroup.remove(self());
        hostUnit = null;
        hostUnitId = -1;
        missingHostTime = 0f;
        grabbedUnit = null;
        grabbedUnitOriginalElevation = -1f;
        grabbedBuilding = null;
        armPoints = null;
        fingerJoints = null;
    }

    @Override
    public void afterRead() {
        keepFlyingState();
        resolveGrabbedBuilding();
        resolveGrabbedUnit();
        resolveHostUnit();
        keepGrabbedUnitLifted();
        ensureGrabbedUnitPhysicsSuspended();
        applyMaxHealthOverride();
        hostAttachmentDirty = true;
        updateHostAttachment();
        clampPalmToArmReach();
        rebuildArms();
        rebuildFingerJoints();
        initGripAnimation();
        solveArms();
        solveFingers();
    }

    @Override
    public void afterSync() {
        keepFlyingState();
        resolveGrabbedBuilding();
        resolveGrabbedUnit();
        resolveHostUnit();
        keepGrabbedUnitLifted();
        ensureGrabbedUnitPhysicsSuspended();
        applyMaxHealthOverride();
        hostAttachmentDirty = true;
        updateHostAttachment();
        clampPalmToArmReach();
        rebuildArms();
        rebuildFingerJoints();
        initGripAnimation();
        solveArms();
        solveFingers();
    }

    @Override
    public void update() {
        keepFlyingState();
        resolveGrabbedUnit();
        resolveHostUnit();
        keepGrabbedUnitLifted();
        ensureGrabbedUnitPhysicsSuspended();
        updateHostAttachment();
        updateControlMotion();
        updateGripAnimation();
        rebuildArms();
        solveArms();

        grabCooldown = Math.max(0f, grabCooldown - Time.delta);
        if (grabType == GRAB_UNIT) {
            updateGrabbedUnit();
        } else if (grabType == GRAB_BUILDING) {
            updateGrabbedBuilding();
        }
        solveFingers();
    }

    /**
     * 机械手本身始终作为飞行单位移动。
     *
     * <p>胳膊根部可以固定在地面或建筑上，但手掌承担碰撞和受击判定，不能因为
     * 宿主是地面单位就退回地面高度，否则会被读取成非飞行单位并受到地形影响。</p>
     */
    private void keepFlyingState() {
        elevation = 1f;
        drownTime = 0f;
    }

    /**
     * 移动手掌，同时保留固定的世界坐标胳膊根部。
     *
     * <p>胳膊链和手指会在下一次更新时自动重新求解。需要在一个调用内同时修改
     * 位置和朝向时，请使用 {@link #setPalm(float, float, float)}。</p>
     */
    public void movePalm(float palmX, float palmY) {
        controlTargetActive = false;
        set(palmX, palmY);
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 同时设置手掌的世界坐标和朝向，并立即刷新胳膊、手指姿态。 */
    public void setPalm(float palmX, float palmY, float palmRotation) {
        controlTargetActive = false;
        set(palmX, palmY);
        rotation = palmRotation;
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 仅设置手掌的世界坐标，并立即刷新胳膊和手指姿态。 */
    public void setPalmPosition(float palmX, float palmY) {
        movePalm(palmX, palmY);
    }

    /**
     * 设置搭载状态下手掌相对宿主前向的局部位置。
     *
     * <p>局部 X 轴指向宿主正前方，Y 轴指向宿主右侧。机械手未搭载时该方法不会
     * 修改世界坐标；需要直接控制手掌时请使用 {@link #setPalmPosition(float, float)}。</p>
     */
    public void setAttachedPalmPosition(float localX, float localY) {
        if (!isAttached()) return;
        hostPalmOffset.set(localX, localY);
        hostAttachmentDirty = true;
        updateHostAttachment();
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 设置搭载状态下胳膊根部相对宿主的局部位置。 */
    public void setAttachedArmAnchor(float localX, float localY) {
        if (!isAttached()) return;
        hostAnchorOffset.set(localX, localY);
        hostAttachmentDirty = true;
        updateHostAttachment();
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 设置搭载手掌相对宿主朝向的角度偏移。 */
    public void setAttachedPalmRotationOffset(float angleOffset) {
        hostPalmAngleOffset = angleOffset;
        hostAttachmentDirty = true;
        updateHostAttachment();
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 仅设置手掌朝向；手指随之旋转，胳膊会自动追向新的手掌位置。 */
    public void setPalmRotation(float palmRotation) {
        rotation = palmRotation;
        controlTargetActive = false;
        solveArms();
        solveFingers();
    }

    /**
     * 按玩家瞄准点移动手掌，并自动限制在胳膊可达范围内。
     *
     * <p>搭载在单位上的机械手会换算成宿主局部坐标，因此宿主移动、转向时仍然
     * 保持操控；固定机械手只移动手掌，世界坐标胳膊根部不会改变。</p>
     */
    public void setControlTarget(float targetX, float targetY) {
        float dx = targetX - fixedPos.x;
        float dy = targetY - fixedPos.y;
        float length = Mathf.len(dx, dy);
        float targetRotation = length > 0.0001f
                ? Angles.angle(fixedPos.x, fixedPos.y, targetX, targetY)
                : rotation;

        // 两指中心的识别点在前方一个指节处，因此手掌中心要反向退让该距离。
        float palmX = targetX - Angles.trnsx(targetRotation, FINGER_TIP_FORWARD);
        float palmY = targetY - Angles.trnsy(targetRotation, FINGER_TIP_FORWARD);

        // 固定首节时，手掌只能落在所有剩余胳膊共同可达的交集内。
        ensureReachProjectionPoint();
        reachProjectionPoint.set(palmX, palmY);
        projectIntoArmReach(reachProjectionPoint);

        controlTargetX = reachProjectionPoint.x;
        controlTargetY = reachProjectionPoint.y;
        controlTargetRotation = targetRotation;
        controlTargetActive = true;
    }

    /** 结束玩家操控；搭载手会保留当前相对宿主的局部位置。 */
    public void clearControlTarget() {
        controlTargetActive = false;
    }

    /**
     * 立即结束玩家操控并清除剩余惯性。
     *
     * <p>接管、切手和松开 CapsLock 时不能只清除目标点，否则上一帧的操控速度
     * 仍会继续推动手掌。手掌位置变化又会带动抓取物重新参与物理碰撞，最终让
     * 宿主和整条机械臂来回抖动。</p>
     */
    public void stopControlMotion() {
        controlTargetActive = false;
        controlVelocityX = 0f;
        controlVelocityY = 0f;
    }

    /** 当前配置下玩家能够操控手掌伸出的最大距离，同时受配置上限和胳膊总长限制。 */
    public float controlReach() {
        float armReach = safeArmSegments() * Math.max(1f, armSegmentLength);
        return maxControlReach > 0f
                ? Math.min(maxControlReach, armReach)
                : armReach;
    }

    private void ensureReachProjectionPoint() {
        if (reachProjectionPoint == null) reachProjectionPoint = new Vec2();
    }

    /**
     * 把手掌点投影进所有胳膊的末端可达圆。
     *
     * <p>首节固定时，首关节位置不能跟随手掌转动，因此剩余胳膊围绕首关节形成
     * 一个独立的可达圆。多条胳膊共用一个手掌时，对各圆交替投影即可得到它们
     * 的共同可达点，避免某一根胳膊被视觉拉长或与手掌断开。</p>
     *
     * @return 点是否被移动
     */
    private boolean projectIntoArmReach(Vec2 point) {
        if (point == null) return false;

        int segments = safeArmSegments();
        float segmentLength = Math.max(1f, armSegmentLength);
        boolean moved = false;

        for (int iteration = 0; iteration < ARM_REACH_ITERATIONS; iteration++) {
            boolean iterationMoved = false;

            // 自定义操控半径是额外玩法限制，仍需保留在真实胳膊约束之外。
            if (maxControlReach > 0f) {
                iterationMoved |= clampPointToCircle(
                        point,
                        fixedPos.x,
                        fixedPos.y,
                        maxControlReach);
            }

            for (int arm = 0; arm < safeArmCount(); arm++) {
                float centerX = fixedPos.x;
                float centerY = fixedPos.y;
                int freeSegments = segments;

                if (fixedDirection && segments > 1) {
                    float angle = rootAngle(arm);
                    centerX += Angles.trnsx(angle, segmentLength);
                    centerY += Angles.trnsy(angle, segmentLength);
                    freeSegments = segments - 1;
                }

                iterationMoved |= clampPointToCircle(
                        point,
                        centerX,
                        centerY,
                        Math.max(1f, freeSegments * segmentLength));
            }

            moved |= iterationMoved;
            if (!iterationMoved) break;
        }
        return moved;
    }

    /** 将点限制在圆内；返回点是否发生了移动。 */
    private boolean clampPointToCircle(
            Vec2 point,
            float centerX,
            float centerY,
            float radius) {
        float dx = point.x - centerX;
        float dy = point.y - centerY;
        float distance = Mathf.len(dx, dy);
        if (distance <= radius || distance <= 0.0001f) return false;

        float scale = radius / distance;
        point.set(centerX + dx * scale, centerY + dy * scale);
        return true;
    }

    /** 两根指尖中点的世界 X 坐标，也是主要的物体识别点。 */
    public float gripCenterX() {
        ensureFingerJoints();
        return (fingerJoints[0][2].x + fingerJoints[1][2].x) * 0.5f;
    }

    /** 两根指尖中点的世界 Y 坐标，也是主要的物体识别点。 */
    public float gripCenterY() {
        ensureFingerJoints();
        return (fingerJoints[0][2].y + fingerJoints[1][2].y) * 0.5f;
    }

    /** 两指中点用于目标判定和交互提示的世界 X 坐标。 */
    public float interactionX() {
        return gripCenterX();
    }

    /** 两指中点用于目标判定和交互提示的世界 Y 坐标。 */
    public float interactionY() {
        return gripCenterY();
    }

    /** 设置所有胳膊共用的世界坐标根部，保持当前初始方向和固定方向设置。 */
    public void setArmAnchor(float anchorX, float anchorY) {
        fixedPos.set(anchorX, anchorY);
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /**
     * 设置胳膊根部、初始方向和固定方向开关。
     *
     * @param armAngle 胳膊链中心轴的世界角度
     * @param keepDirection true 时每根胳膊第一段保持该方向
     */
    public void setArmAnchor(
            float anchorX,
            float anchorY,
            float armAngle,
            boolean keepDirection) {
        fixedPos.set(anchorX, anchorY);
        initialArmAngle = armAngle;
        fixedDirection = keepDirection;
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 切换胳膊第一段是否固定为初始方向。 */
    public void setFixedDirection(boolean fixed) {
        fixedDirection = fixed;
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /**
     * 将这只机械手搭载到指定单位。
     *
     * <p>默认让胳膊根部靠近宿主中心，手掌位于宿主前方。每个单位可以独立搭载
     * 多只机械手；机械手不会进入宿主的载荷列表，因此手掌的生命值和碰撞仍然
     * 单独存在。</p>
     *
     * @return 搭载成功时返回 true
     */
    public boolean attachToUnit(Unit host) {
        if (host == null) return false;

        float size = Math.max(1f, host.physicSize());
        float anchorX = -size * 0.25f;
        float palmX = size * 0.7f + 22f;
        float distance = Math.max(1f,
                Mathf.dst(anchorX, 0f, palmX, 0f));
        armSegmentLength = Math.max(armSegmentLength,
                distance / safeArmSegments());

        return attachToUnit(
                host,
                anchorX,
                0f,
                palmX,
                0f,
                0f,
                0f,
                true);
    }

    /**
     * 将机械手搭载到指定单位，并保存宿主局部坐标系中的挂载位置。
     *
     * @param anchorLocalX 胳膊根部相对宿主中心的局部 X 坐标
     * @param anchorLocalY 胳膊根部相对宿主中心的局部 Y 坐标
     * @param palmLocalX 手掌相对宿主中心的局部 X 坐标
     * @param palmLocalY 手掌相对宿主中心的局部 Y 坐标
     * @param armAngleOffset 胳膊初始方向相对宿主朝向的角度
     * @param palmAngleOffset 手掌方向相对宿主朝向的角度
     * @param followRotation 为 true 时随宿主转向，否则只跟随位置
     * @return 搭载成功时返回 true
     */
    public boolean attachToUnit(
            Unit host,
            float anchorLocalX,
            float anchorLocalY,
            float palmLocalX,
            float palmLocalY,
            float armAngleOffset,
            float palmAngleOffset,
            boolean followRotation) {
        if (host == null || host == self() || !host.isAdded() || host.dead) return false;

        if (hostUnit != null && hostUnit != host) detachFromUnit();

        hostUnit = host;
        hostUnitId = host.id;
        hostAnchorOffset.set(anchorLocalX, anchorLocalY);
        hostPalmOffset.set(palmLocalX, palmLocalY);
        hostArmAngleOffset = armAngleOffset;
        hostPalmAngleOffset = palmAngleOffset;
        followHostRotation = followRotation;
        missingHostTime = 0f;
        initialArmAngle = host.rotation + armAngleOffset;
        team = host.team;
        controlTargetActive = false;
        hostPoseInitialized = false;
        hostAttachmentDirty = true;

        updateHostAttachment();
        clampPalmToArmReach();
        solveArms();
        solveFingers();
        return true;
    }

    /** 解除宿主挂载，并保留机械手当前的世界坐标和朝向。 */
    public void detachFromUnit() {
        restoreHostGrabPhysics();
        hostUnit = null;
        hostUnitId = -1;
        missingHostTime = 0f;
        hostPoseInitialized = false;
        hostAttachmentDirty = false;
    }

    /** 返回当前宿主；机械手未搭载或宿主引用尚未恢复时返回 null。 */
    public Unit hostUnit() {
        resolveHostUnit();
        return hostUnit;
    }

    /** 机械手当前是否搭载在有效宿主上。 */
    public boolean isAttached() {
        resolveHostUnit();
        return hostUnit != null;
    }

    /** 设置机械手手掌的实例最大生命值，并按比例保留当前生命值。 */
    public void setMaxHealth(float value) {
        float newMax = Math.max(1f, value);
        float ratio = maxHealth > 0.0001f
                ? Mathf.clamp(health / maxHealth)
                : 1f;
        maxHealthOverride = newMax;
        maxHealth = newMax;
        health = Mathf.clamp(ratio * maxHealth, 0f, maxHealth);
        healthChanged();
    }

    /** 设置机械手手掌的当前生命值。 */
    public void setHealth(float value) {
        health = Mathf.clamp(value, 0f, maxHealth);
        healthChanged();
    }

    /** 将机械手手掌恢复到最大生命值。 */
    public void healToFull() {
        health = maxHealth;
        healthChanged();
    }

    /**
     * 重新配置胳膊链。
     *
     * @param count 独立胳膊链数量
     * @param segments 每条链的刚性分段数量
     * @param segmentLength 每段胳膊长度
     * @param spread 相邻胳膊链根部之间的角度
     */
    public void configureArms(int count, int segments, float segmentLength, float spread) {
        armCount = Math.max(1, count);
        armSegments = Math.max(1, segments);
        armSegmentLength = Math.max(1f, segmentLength);
        armSpread = spread;
        clampPalmToArmReach();
        solveArms();
        solveFingers();
    }

    /** 设置夹持进度：0 为张开，1 为按目标尺寸完全合拢。 */
    public void setGripProgress(float progress) {
        gripProgress = Mathf.clamp(progress);
        float openGap = openGripGap();
        float closedGap = closedGripGap > 0f ? closedGripGap : openGap;
        float smoothProgress = Interp.smoother.apply(gripProgress);
        currentGripGap = Mathf.lerp(
                openGap,
                closedGap,
                smoothProgress);
        solveFingers();
    }

    /** 初始化指关节和指间距；读档后不会出现第一帧手指瞬跳。 */
    protected void initGripAnimation() {
        rebuildFingerJoints();
        gripProgress = isHolding() ? 1f : 0f;
        closedGripGap = isHolding()
                ? Math.max(gripTargetSize() + 2f, 1.5f)
                : openGripGap();
        currentGripGap = isHolding() ? closedGripGap : openGripGap();
        solveFingers();
    }

    /** 平滑更新两根手指的合拢与展开，合拢稍快、松开稍慢。 */
    protected void updateGripAnimation() {
        float target = isHolding() ? 1f : 0f;
        float speed = target > gripProgress ? 0.16f : 0.08f;
        gripProgress = Mathf.lerpDelta(gripProgress, target, speed);
        setGripProgress(gripProgress);
    }

    /** 为新目标记录闭合尺寸，并从完全张开的状态自然合拢。 */
    private void beginGripAnimation() {
        gripProgress = 0f;
        currentGripGap = openGripGap();
        closedGripGap = Math.max(gripTargetSize() + 2f, 1.5f);
        solveFingers();
    }

    /** 完全张开时两指尖的基础间距。 */
    protected float openGripGap() {
        return Math.max(3f, maxGripSize * 0.72f);
    }

    /** 确保手指关节数组存在；绘制或外部读取指尖位置前也可安全调用。 */
    protected void ensureFingerJoints() {
        rebuildFingerJoints();
        solveFingers();
    }

    /**
     * 获取胳膊链上的世界坐标节点。
     *
     * @param armIndex 胳膊链下标，从 0 开始
     * @param segmentIndex 关节下标；0 为根部，{@link #armSegments} 为指尖节点
     * @return 节点坐标；下标无效时返回 null
     */
    public Vec2 armPoint(int armIndex, int segmentIndex) {
        int segments = Math.max(1, armSegments);
        if (armIndex < 0 || armIndex >= Math.max(1, armCount)
                || segmentIndex < 0 || segmentIndex > segments
                || armPoints == null
                || armPoints.length < Math.max(1, armCount) * (segments + 1)) {
            return null;
        }
        return armPoints[armIndex * (segments + 1) + segmentIndex];
    }

    /**
     * 获取手指关节的世界坐标节点。
     *
     * @param fingerIndex 0 为左指，1 为右指
     * @param jointIndex 0 为根部，1 为掌指关节，2 为指尖
     * @return 关节坐标；下标无效时返回 null
     */
    public Vec2 fingerJoint(int fingerIndex, int jointIndex) {
        if (fingerJoints == null
                || fingerIndex < 0 || fingerIndex >= fingerJoints.length
                || jointIndex < 0 || jointIndex >= fingerJoints[fingerIndex].length) {
            return null;
        }
        return fingerJoints[fingerIndex][jointIndex];
    }

    /**
     * 抓取单位但不将其移出世界。敌方单位会被夹住并持续受伤，友方单位会被
     * 携带移动，以便快速调整位置。
     */
    public boolean grabUnit(Unit unit) {
        if (Vars.net.client() || unit == null || unit == self()
                || unit == hostUnit
                || !unit.isAdded() || unit.dead || grabCooldown > 0f
                || unit.physicSize() > maxGripSize) {
            return false;
        }

        if (grabType == GRAB_UNIT && grabbedUnit == unit) return true;

        if (!dropGrabbedBuilding()) return false;
        if (grabbedUnit != null && grabbedUnit != unit) releaseGrabbedUnit(false);

        grabbedUnit = unit;
        grabbedUnitId = unit.id;
        grabType = GRAB_UNIT;
        beginGripAnimation();
        lastHoldX = unit.x;
        lastHoldY = unit.y;
        grabbedUnitWasDisarmed = unit.disarmed;
        grabbedUnitDisarmApplied = false;
        // 地面单位只在抓取期间临时抬到飞行高度，避免被写入建筑方块后触发原版击杀。
        grabbedUnitOriginalElevation = unit.elevation;
        keepGrabbedUnitLifted();
        ensureGrabbedUnitPhysicsSuspended();
        return true;
    }

    /**
     * 使用原版载荷生命周期拾取建筑。建筑在被重新放置前始终由
     * {@link BuildPayload} 表示。
     */
    public boolean grabBuilding(Building build) {
        if (Vars.net.client() || build == null || build.team != team
                || grabbedBuilding != null
                || !build.isValid() || !build.canPickup()
                || build.block.size * Vars.tilesize > maxGripSize) {
            return false;
        }

        releaseGrabbedUnit(false);

        grabbedBuildingX = build.tile.x;
        grabbedBuildingY = build.tile.y;
        build.pickedUp();
        build.tile.remove();
        build.afterPickedUp();
        grabbedBuilding = new BuildPayload(build);
        grabType = GRAB_BUILDING;
        beginGripAnimation();
        return true;
    }

    /** 尝试将持有的建筑放在载荷当前位置、原位置或附近第一个有效地块。 */
    public boolean placeGrabbedBuilding() {
        return tryPlaceGrabbedBuilding(false);
    }

    /** 释放被抓单位；需要投掷时按手掌朝向给敌方单位施加速度。 */
    public void releaseGrabbedUnit(boolean throwIt) {
        Unit released = grabbedUnit;
        if (released != null && released.isAdded() && !released.dead) {
            // 落点被建筑占用时先移到最近的可行地块，再恢复地面高度。
            restoreGrabbedUnitElevation(released, true);
            released.vel.setZero();

            if (throwIt && released.team != team) {
                released.vel.set(
                        Angles.trnsx(rotation, throwSpeed),
                        Angles.trnsy(rotation, throwSpeed));
            }
        }

        restoreGrabbedUnitDisarm();
        grabbedUnit = null;
        grabbedUnitId = -1;
        grabbedUnitOriginalElevation = -1f;
        grabType = GRAB_NONE;
        // 双方暂停状态保持到单位和高度都完成安置后再恢复，避免释放当帧立刻重叠推挤。
        restoreGrabbedUnitPhysics();
        restoreHostGrabPhysics();
        // 保留闭合进度，让手指在后续更新中自然张开。
        grabCooldown = 8f;
    }

    public void throwGrabbed() {
        releaseGrabbedUnit(true);
    }

    public void throwGrabbed(float angle, float speed) {
        Unit released = grabbedUnit;
        if (released != null && released.isAdded() && !released.dead) {
            restoreGrabbedUnitElevation(released, true);
        }

        // 先清理抓取状态，再把调用方指定的速度写回，避免被普通释放清零。
        releaseGrabbedUnit(false);
        if (released != null && released.isAdded() && !released.dead) {
            released.vel.set(Angles.trnsx(angle, speed), Angles.trnsy(angle, speed));
        }
    }

    /**
     * 将抓取单位交给附近的升级工厂。若范围内没有兼容工厂，调用方可以继续
     * 保持抓取状态。
     */
    public boolean deliverGrabbedUnit() {
        if (Vars.net.client() || grabbedUnit == null || !grabbedUnit.isAdded() || grabbedUnit.dead)
            return false;

        Unit unit = grabbedUnit;
        float searchX = gripCenterX();
        float searchY = gripCenterY();
        float radius = Vars.tilesize * 3f;
        Building nearest = null;
        float nearestDst = radius + 1f;

        for (Building build : Groups.build) {
            if (build == null || !build.isValid() || build.team != team) continue;
            if (!acceptsGrabbedUnit(build, unit)) continue;

            float distance = Mathf.dst(searchX, searchY, build.x, build.y);
            if (distance < nearestDst) {
                nearest = build;
                nearestDst = distance;
            }
        }

        if (nearest instanceof MoveUpgradeFactory.MoveUpgradeFactoryBuild factory) {
            if (!factory.deliverHandUnit(unit)) return false;
        } else if (nearest instanceof ReconstructorBuild reconstructor) {
            deliverToVanillaUnitBlock(reconstructor, unit);
        } else if (nearest instanceof UnitAssemblerBuild assembler) {
            deliverToVanillaUnitBlock(assembler, unit);
        } else {
            return false;
        }

        Fx.unitDrop.at(nearest);
        releaseGrabbedUnit(false);
        return true;
    }

    /** 判断建筑当前是否能够接收机械手送来的单位。 */
    private boolean acceptsGrabbedUnit(Building build, Unit unit) {
        if (build instanceof MoveUpgradeFactory.MoveUpgradeFactoryBuild factory) {
            return factory.canAcceptHandUnit(unit);
        }
        if (build instanceof ReconstructorBuild reconstructor) {
            return reconstructor.getPayload() == null
                    && reconstructor.acceptUnitPayload(unit);
        }
        if (build instanceof UnitAssemblerBuild assembler) {
            return assembler.getPayload() == null
                    && assembler.acceptUnitPayload(unit);
        }
        return false;
    }

    /**
     * 按原版载具投送单位的方式把单位交给重构厂或单位装配厂。
     *
     * <p>原版建筑只负责接管载荷，因此必须先撤销机械手施加的禁火、把单位移出
     * 世界，再构造 {@link UnitPayload}。这样建筑后续的升级、模块判定和存档
     * 都会走正常流程。</p>
     */
    private void deliverToVanillaUnitBlock(Building build, Unit unit) {
        // 单位随后会立即移出世界，可以直接恢复原高度而不触发落地碰撞。
        if (grabbedUnitOriginalElevation >= 0f) {
            unit.elevation = grabbedUnitOriginalElevation;
            unit.drownTime = 0f;
        }
        UnitPayload payload = new UnitPayload(unit);
        restoreGrabbedUnitDisarm();
        if (unit.isPlayer()) unit.getPlayer().clearUnit();
        unit.remove();
        // 原版机械手没有建筑载体；单位载荷分支不会读取 source 参数。
        build.handlePayload(build, payload);
    }

    /** 返回当前用于计算指间距的目标尺寸；没有目标时返回零。 */
    public float gripTargetSize() {
        if (grabbedUnit != null) return grabbedUnit.physicSize();
        BuildPayload payload = grabbedBuild();
        if (payload != null) return payload.build.block.size * Vars.tilesize;
        return 0f;
    }

    /** 两根指尖当前的世界坐标间距。 */
    public float gripGap() {
        if (currentGripGap <= 0f) currentGripGap = openGripGap();
        return currentGripGap;
    }

    /** 当前是否抓住单位或建筑。 */
    public boolean isHolding() {
        return grabbedUnit != null || grabbedBuilding != null;
    }

    /** 当前抓住的单位；没有单位目标时返回 null。 */
    public Unit heldUnit() {
        resolveGrabbedUnit();
        return grabbedUnit;
    }

    /** 当前抓住的建筑；没有建筑目标时返回 null。 */
    public Building heldBuilding() {
        BuildPayload payload = grabbedBuild();
        return payload == null ? null : payload.build;
    }

    /**
     * 在原版状态更新之后强制禁火。
     *
     * <p>{@link Statusc} 会在每帧更新开头把 {@code disarmed} 清零，因此该逻辑
     * 必须插入状态更新之后，才能覆盖状态计算得到的结果。</p>
     */
    @Insert(value = "update()", block = Statusc.class)
    protected void keepGrabbedUnitDisarmed() {
        if (grabType != GRAB_UNIT || grabbedUnit == null || grabbedUnit.team == team
                || !grabbedUnit.isAdded() || grabbedUnit.dead) {
            restoreGrabbedUnitDisarm();
            return;
        }

        if (!grabbedUnitDisarmApplied) {
            grabbedUnitDisarmApplied = true;
        }
        grabbedUnit.disarmed = true;
    }

    /** 只撤销机械手施加的禁火，避免覆盖单位原本就有的禁火状态。 */
    private void restoreGrabbedUnitDisarm() {
        if (grabbedUnitDisarmApplied && grabbedUnit != null
                && !grabbedUnit.dead && !grabbedUnitWasDisarmed) {
            grabbedUnit.disarmed = false;
        }
        grabbedUnitWasDisarmed = false;
        grabbedUnitDisarmApplied = false;
    }

    /**
     * 抓取地面单位时临时将其抬到飞行高度，使单位能够越过建筑和深水。
     *
     * <p>该高度由机械手每帧维持，单位自身的控制器即使尝试落地，也不会在
     * 实心方块上被原版碰撞逻辑击杀。</p>
     */
    private void keepGrabbedUnitLifted() {
        if (grabType != GRAB_UNIT || grabbedUnit == null
                || !grabbedUnit.isAdded() || grabbedUnit.dead
                || grabbedUnitOriginalElevation < 0f
                || grabbedUnitOriginalElevation >= 0.09f) {
            return;
        }

        grabbedUnit.elevation = 1f;
        grabbedUnit.drownTime = 0f;
    }

    /**
     * 只在第一次找到被抓单位刚体时修改它，后续帧保持状态。
     *
     * <p>单位刚生成时可能还没加入原版物理列表，因此找不到时会在下一帧继续尝试。</p>
     */
    private void ensureGrabbedUnitPhysicsSuspended() {
        if (grabType != GRAB_UNIT) return;

        if (grabbedUnitPhysics == null && grabbedUnit != null
                && grabbedUnit.isAdded() && !grabbedUnit.dead) {
            grabbedUnitPhysics = HandUnitPhysics.suspend(grabbedUnit);
        }
        if (hostGrabPhysics == null && hostUnit != null
                && hostUnit.isAdded() && !hostUnit.dead) {
            hostGrabPhysics = HandUnitPhysics.immobilize(hostUnit);
        }
    }

    /** 恢复被抓单位的物理刚体；重复调用是安全的。 */
    private void restoreGrabbedUnitPhysics() {
        HandUnitPhysics.restore(grabbedUnitPhysics);
        grabbedUnitPhysics = null;
    }

    /** 恢复宿主的原版物理刚体；重复调用是安全的。 */
    private void restoreHostGrabPhysics() {
        HandUnitPhysics.restore(hostGrabPhysics);
        hostGrabPhysics = null;
    }

    /**
     * 恢复被抓单位原来的地面高度。
     *
     * @param relocateIfBlocked 落点不可通行时，是否移动到最近的可行地块
     * @return 是否已经安全恢复原高度；false 表示单位仍需保持悬空状态
     */
    private boolean restoreGrabbedUnitElevation(Unit unit, boolean relocateIfBlocked) {
        if (unit == null || grabbedUnitOriginalElevation < 0f) return true;

        int tileX = World.toTile(unit.x);
        int tileY = World.toTile(unit.y);
        if (!canGrabbedUnitOccupy(unit, tileX, tileY)) {
            if (relocateIfBlocked && relocateGrabbedUnit(unit)) {
                tileX = unit.tileX();
                tileY = unit.tileY();
            } else {
                // 找不到安全落点时保持悬空，避免单位被建筑碰撞立即击杀。
                unit.elevation = 1f;
                unit.drownTime = 0f;
                return false;
            }
        }

        unit.elevation = grabbedUnitOriginalElevation;
        unit.drownTime = 0f;
        return true;
    }

    /**
     * 使用单位原有的碰撞规则检查以指定地块为中心的完整物理碰撞范围。
     *
     * <p>原版 {@code Unit.canPass()} 只检查中心点，机械手搬运大型单位时可能把
     * 单位边缘压进相邻建筑，随后仍会触发原版“落在实心方块上”的击杀逻辑。</p>
     */
    private boolean canGrabbedUnitOccupy(Unit unit, int tileX, int tileY) {
        float centerX = tileX * Vars.tilesize + Vars.tilesize / 2f;
        float centerY = tileY * Vars.tilesize + Vars.tilesize / 2f;
        float halfSize = unit.physicSize() / 2f;
        int minX = World.toTile(centerX - halfSize);
        int minY = World.toTile(centerY - halfSize);
        int maxX = World.toTile(centerX + halfSize);
        int maxY = World.toTile(centerY + halfSize);

        float currentElevation = unit.elevation;
        unit.elevation = grabbedUnitOriginalElevation;
        boolean passable = true;
        for (int checkX = minX; checkX <= maxX && passable; checkX++) {
            for (int checkY = minY; checkY <= maxY; checkY++) {
                if (!Vars.world.tiles.in(checkX, checkY)
                        || !unit.canPass(checkX, checkY)) {
                    passable = false;
                    break;
                }
            }
        }
        unit.elevation = currentElevation;
        return passable;
    }

    /** 将单位移动到当前建筑外最近的可行地块；搜索半径限制为八个地块。 */
    private boolean relocateGrabbedUnit(Unit unit) {
        int centerX = World.toTile(unit.x);
        int centerY = World.toTile(unit.y);

        for (int radius = 0; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    // 每一圈只检查外沿，避免重复搜索内部地块。
                    if (radius > 0 && Math.max(Math.abs(dx), Math.abs(dy)) != radius) continue;

                    int tileX = centerX + dx;
                    int tileY = centerY + dy;
                    if (!canGrabbedUnitOccupy(unit, tileX, tileY)) continue;

                    unit.set(
                            tileX * Vars.tilesize + Vars.tilesize / 2f,
                            tileY * Vars.tilesize + Vars.tilesize / 2f);
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void draw() {
        float oldZ = Draw.z();
        try {
            // 单位渲染管线可能遗留混合色或特殊混合模式；机械手必须自行恢复
            // 标准绘制状态，否则透明背景和贴图颜色会被前一个单位污染成黑色轮廓。
            Draw.mixcol();
            Draw.blend(Blending.normal);
            Draw.alpha(1f);
            // 每个阶段单独提交批次，避免同一贴图的阴影和本体因批量排序而颠倒覆盖。
            if (!Boolean.getBoolean("crystal.handNoShadow")) {
                Draw.z(HAND_SHADOW_LAYER);
                drawArms(true);
                drawPalm(true);
                drawFingers(true);
                Draw.flush();
            }

            Draw.z(HAND_HELD_LAYER);
            drawHeldBuilding();
            Draw.flush();

            // 实体绘制可能继承前一个单位遗留的自定义 shader。shader 不能在排序期间
            // 直接切换，因此把本体作为独立的延迟绘制请求提交，并在请求内恢复默认
            // shader；请求结束后再还原原 shader，避免污染后续单位。
            Draw.draw(HAND_BODY_LAYER, () -> {
                Shader previousShader = Draw.getShader();
                try {
                    Draw.shader();
                    Draw.mixcol();
                    Draw.blend(Blending.normal);
                    Draw.alpha(1f);
                    drawArms(false);
                    drawPalm(false);
                    drawFingers(false);
                    if (Boolean.getBoolean("crystal.handDiagMarkers")) {
                        Draw.color(1f, 0f, 0f, 1f);
                        Draw.rect(Core.atlas.white(), x + 28f, y, 16f, 16f, 0f);
                        Draw.color();
                    }
                    Draw.flush();
                } finally {
                    Draw.shader(previousShader);
                }
            });
        } finally {
            Draw.reset();
            Draw.z(oldZ);
        }
    }

    private void resolveGrabbedUnit() {
        if (grabType == GRAB_UNIT && grabbedUnitId >= 0
                && (grabbedUnit == null || grabbedUnit.id != grabbedUnitId)) {
            Unit resolved = Groups.unit.getByID(grabbedUnitId);
            if (resolved != grabbedUnit) restoreGrabbedUnitPhysics();
            grabbedUnit = resolved;
        }
    }

    /**
     * 通过存档或同步中的实体 ID 恢复宿主引用。
     *
     * <p>读档和多人同步期间，宿主可能比机械手晚一帧进入单位分组，因此引用暂时
     * 找不到时只累计等待时间。超过短暂容错时间后才真正解除挂载，避免机械手
     * 永久停留在失效状态。</p>
     */
    private void resolveHostUnit() {
        if (hostUnitId < 0) {
            hostUnit = null;
            missingHostTime = 0f;
            return;
        }

        if (hostUnit == null || hostUnit.id != hostUnitId) {
            hostUnit = Groups.unit.getByID(hostUnitId);
        }

        if (hostUnit == null) {
            missingHostTime += Time.delta;
            if (missingHostTime > 60f) detachFromUnit();
            return;
        }

        missingHostTime = 0f;
        if (!hostUnit.isAdded() || hostUnit.dead) {
            detachFromUnit();
        }
    }

    /** 在读档或同步后恢复单只机械手独立设置的最大生命值。 */
    private void applyMaxHealthOverride() {
        if (maxHealthOverride <= 0f) return;

        maxHealth = maxHealthOverride;
        health = Mathf.clamp(health, 0f, maxHealth);
        healthChanged();
    }

    /**
     * 将宿主的局部挂载点转换为世界坐标。
     *
     * <p>未操控时手掌精确贴合宿主挂载点；操控中则把宿主的本帧位移施加到整只
     * 机械手，再交给操控目标平滑追赶。这样宿主移动不会把机械手甩在原地，鼠标
     * 改变目标时也不会让手掌瞬移。</p>
     */
    private void updateHostAttachment() {
        if (hostUnit == null || !hostUnit.isAdded() || hostUnit.dead) {
            hostPoseInitialized = false;
            return;
        }

        // 机械手的队伍始终与宿主保持一致，避免宿主被缴获后手臂仍然保留旧队伍。
        if (team != hostUnit.team) team = hostUnit.team;

        float armX = hostUnit.x
                + Angles.trnsx(hostUnit.rotation, hostAnchorOffset.x, hostAnchorOffset.y);
        float armY = hostUnit.y
                + Angles.trnsy(hostUnit.rotation, hostAnchorOffset.x, hostAnchorOffset.y);
        float palmX = hostUnit.x
                + Angles.trnsx(hostUnit.rotation, hostPalmOffset.x, hostPalmOffset.y);
        float palmY = hostUnit.y
                + Angles.trnsy(hostUnit.rotation, hostPalmOffset.x, hostPalmOffset.y);

        boolean snapToMount = !hostPoseInitialized || hostAttachmentDirty;
        if (snapToMount) {
            x = palmX;
            y = palmY;
            // 新的挂载点需要立即生效，但速度必须清零，否则下一帧仍会继续滑走。
            controlVelocityX = 0f;
            controlVelocityY = 0f;
        } else if (hostPoseInitialized) {
            // 把上一帧的手掌相对旧宿主中心做刚体变换，平移和转向都不会留下瞬移残影。
            float oldX = x - lastHostX;
            float oldY = y - lastHostY;
            if (followHostRotation) {
                float deltaRotation = Angles.angleDist(lastHostRotation, hostUnit.rotation);
                x = hostUnit.x + Angles.trnsx(deltaRotation, oldX, oldY);
                y = hostUnit.y + Angles.trnsy(deltaRotation, oldX, oldY);

                // 操控中的世界速度也随挂载姿态旋转，保持本帧运动连续。
                if (controlTargetActive && Math.abs(deltaRotation) > 0.0001f) {
                    float velocityX = Angles.trnsx(
                            deltaRotation,
                            controlVelocityX,
                            controlVelocityY);
                    float velocityY = Angles.trnsy(
                            deltaRotation,
                            controlVelocityX,
                            controlVelocityY);
                    controlVelocityX = velocityX;
                    controlVelocityY = velocityY;
                }
            } else {
                // 只跟随位置时保留原来的世界朝向和手臂相对排布。
                x += hostUnit.x - lastHostX;
                y += hostUnit.y - lastHostY;
            }
        }

        fixedPos.set(armX, armY);

        if (followHostRotation) {
            initialArmAngle = hostUnit.rotation + hostArmAngleOffset;
            if (snapToMount) {
                rotation = hostUnit.rotation + hostPalmAngleOffset;
            } else if (hostPoseInitialized) {
                rotation += Angles.angleDist(lastHostRotation, hostUnit.rotation);
            }
        }

        lastHostX = hostUnit.x;
        lastHostY = hostUnit.y;
        lastHostRotation = hostUnit.rotation;
        hostPoseInitialized = true;
        hostAttachmentDirty = false;
    }

    /** 按加速度追向玩家目标，并把真实可达范围内的手掌位置换算回宿主局部坐标。 */
    protected void updateControlMotion() {
        float deltaSeconds = Mathf.clamp(Time.delta, 0f, 5f) / 60f;
        float acceleration = Math.max(1f, controlAcceleration);
        float maxSpeed = Math.max(1f, controlMoveSpeed);

        if (controlTargetActive) {
            float dx = controlTargetX - x;
            float dy = controlTargetY - y;
            float distance = Mathf.len(dx, dy);
            float desiredVelocityX = 0f;
            float desiredVelocityY = 0f;

            if (distance > 0.05f) {
                // 接近目标时按制动距离降低期望速度，避免全速冲过目标后再折返。
                float brakingSpeed = Mathf.sqrt(
                        Math.max(0f, 2f * acceleration * Math.max(0f, distance - 0.05f)));
                float desiredSpeed = Math.min(maxSpeed, brakingSpeed);
                desiredVelocityX = dx / distance * desiredSpeed;
                desiredVelocityY = dy / distance * desiredSpeed;
            }

            float maxVelocityChange = acceleration * deltaSeconds;
            controlVelocityX = Mathf.approach(
                    controlVelocityX,
                    desiredVelocityX,
                    maxVelocityChange);
            controlVelocityY = Mathf.approach(
                    controlVelocityY,
                    desiredVelocityY,
                    maxVelocityChange);

            float moveX = controlVelocityX * deltaSeconds;
            float moveY = controlVelocityY * deltaSeconds;
            float moveDistance = Mathf.len(moveX, moveY);
            if (moveDistance >= distance) {
                x = controlTargetX;
                y = controlTargetY;
                controlVelocityX = 0f;
                controlVelocityY = 0f;
            } else {
                x += moveX;
                y += moveY;
            }

            rotation = Angles.moveToward(
                    rotation,
                    controlTargetRotation,
                    Math.max(0.01f, controlRotationSpeed * deltaSeconds));
        } else {
            // 松开操控后保留极短惯性并快速制动，不会继续追随鼠标。
            float maxVelocityChange = acceleration * 1.35f * deltaSeconds;
            controlVelocityX = Mathf.approach(controlVelocityX, 0f, maxVelocityChange);
            controlVelocityY = Mathf.approach(controlVelocityY, 0f, maxVelocityChange);
            x += controlVelocityX * deltaSeconds;
            y += controlVelocityY * deltaSeconds;
        }

        clampPalmToArmReach();

        if (hostUnit != null && hostUnit.isAdded() && !hostUnit.dead) {
            float worldDx = x - hostUnit.x;
            float worldDy = y - hostUnit.y;
            hostPalmOffset.set(
                    Angles.trnsx(-hostUnit.rotation, worldDx, worldDy),
                    Angles.trnsy(-hostUnit.rotation, worldDx, worldDy));
        }
    }

    /** 手掌必须同时位于所有胳膊的真实末端可达区域；胳膊不会为了够到手而伸长。 */
    protected void clampPalmToArmReach() {
        ensureReachProjectionPoint();
        reachProjectionPoint.set(x, y);
        projectIntoArmReach(reachProjectionPoint);
        x = reachProjectionPoint.x;
        y = reachProjectionPoint.y;
    }

    private void resolveGrabbedBuilding() {
        if (grabType == GRAB_BUILDING && grabbedBuilding != null
                && !(grabbedBuilding instanceof BuildPayload)) {
            grabbedBuilding.remove();
            grabbedBuilding = null;
            grabType = GRAB_NONE;
        }
    }

    private BuildPayload grabbedBuild() {
        return grabbedBuilding instanceof BuildPayload payload ? payload : null;
    }

    private void updateGrabbedUnit() {
        if (grabbedUnit == null) {
            resolveGrabbedUnit();
        }

        if (grabbedUnit == null || !grabbedUnit.isAdded() || grabbedUnit.dead) {
            releaseGrabbedUnit(false);
            return;
        }

        if (Vars.net.client()) return;

        // 单位碰撞中心固定在两指之间，而不是手掌前方或鼠标所在位置。
        float holdX = gripCenterX();
        float holdY = gripCenterY();

        grabbedUnit.set(holdX, holdY);
        // 位移由机械手直接写入，清零速度避免单位控制器和刚体修正继续累积。
        grabbedUnit.vel.setZero();
        lastHoldX = holdX;
        lastHoldY = holdY;

        if (grabbedUnit.team != team && hostileDamagePerSecond > 0f) {
            grabbedUnit.damage(hostileDamagePerSecond * gripProgress * Time.delta / 60f);
        }
    }

    private void updateGrabbedBuilding() {
        BuildPayload payload = grabbedBuild();
        if (payload == null) {
            if (Vars.net.client()) return;
            grabbedUnit = null;
            grabType = GRAB_NONE;
            return;
        }

        if (Vars.net.client()) return;

        payload.set(
                gripCenterX(),
                gripCenterY(),
                payload.build.rotation);
        payload.update(self(), null);
    }

    private boolean dropGrabbedBuilding() {
        return grabbedBuilding == null || tryPlaceGrabbedBuilding(false);
    }

    private boolean tryPlaceGrabbedBuilding(boolean removal) {
        BuildPayload payload = grabbedBuild();
        if (payload == null) return grabbedBuilding == null;

        Building build = payload.build;
        if (tryPlaceAt(payload.x(), payload.y(), build.rotation)) return true;

        // 优先尝试原位置，使手被摧毁或地图清理时尽量把建筑放回原处。
        if (tryPlaceAtWorld(grabbedBuildingX * Vars.tilesize + Vars.tilesize / 2f,
                grabbedBuildingY * Vars.tilesize + Vars.tilesize / 2f, build.rotation)) {
            return true;
        }

        for (int ring = 1; ring <= 4; ring++) {
            float radius = ring * Vars.tilesize * 1.5f;
            for (int i = 0; i < 12; i++) {
                float angle = i * 30f + ring * 15f;
                if (tryPlaceAtWorld(x + Angles.trnsx(angle, radius),
                        y + Angles.trnsy(angle, radius), build.rotation)) {
                    return true;
                }
            }
        }

        if (removal) {
            // 指针即将失效。销毁载荷至少会执行正常的清理流程，避免留下脱离世界的建筑。
            payload.destroyed();
            grabbedBuilding = null;
            grabType = GRAB_NONE;
            return true;
        }
        return false;
    }

    private boolean tryPlaceAt(float centerX, float centerY, int rotation) {
        return tryPlaceAtWorld(centerX, centerY, rotation);
    }

    private boolean tryPlaceAtWorld(float centerX, float centerY, int rotation) {
        BuildPayload payload = grabbedBuild();
        if (payload == null) return false;

        Building build = payload.build;
        int tx = World.toTile(centerX - build.block.offset);
        int ty = World.toTile(centerY - build.block.offset);
        Tile tile = Vars.world.tile(tx, ty);

        if (tile == null || !Build.validPlace(build.block, build.team, tx, ty, rotation, false))
            return false;

        payload.place(tile, rotation);
        grabbedBuilding = null;
        grabType = GRAB_NONE;
        return true;
    }

    private void rebuildArms() {
        int arms = safeArmCount();
        int segments = safeArmSegments();
        int count = arms * (segments + 1);
        if (armPoints == null || armPoints.length != count) {
            armPoints = new Vec2[count];
            for (int i = 0; i < count; i++) armPoints[i] = new Vec2();
        }

        float targetAngle = Angles.angle(fixedPos.x, fixedPos.y, x, y);

        for (int arm = 0; arm < arms; arm++) {
            int base = arm * (segments + 1);
            float rootAngle = rootAngle(arm);
            for (int i = 0; i <= segments; i++) {
                float f = i / (float) segments;
                float bend = Angles.angleDist(rootAngle, targetAngle) * f * 0.5f;
                float curve = Mathf.sin(f * Mathf.pi) * (arm % 2 == 0 ? 8f : -8f);
                float angle = rootAngle + bend;
                armPoints[base + i].set(
                        fixedPos.x + Angles.trnsx(angle, armSegmentLength * i)
                                + Angles.trnsx(angle + 90f, curve),
                        fixedPos.y + Angles.trnsy(angle, armSegmentLength * i)
                                + Angles.trnsy(angle + 90f, curve));
            }
        }
    }

    private void solveArms() {
        int segments = safeArmSegments();
        rebuildArms();

        for (int arm = 0; arm < safeArmCount(); arm++) {
            solveArm(arm, segments, Math.max(1f, armSegmentLength));
        }
        logArmDiagnostic(segments);
    }

    private void solveArm(int arm, int segments, float segmentLength) {
        int base = arm * (segments + 1);
        Vec2 root = armPoints[base];
        root.set(fixedPos);

        Vec2 tip = armPoints[base + segments];
        tip.set(x, y);

        if (fixedDirection && segments > 1) {
            // 将第一个实体关节固定在胳膊初始轴线上，然后只求解剩余关节使其靠近手掌。
            float angle = rootAngle(arm);
            Vec2 firstJoint = armPoints[base + 1];
            firstJoint.set(
                    root.x + Angles.trnsx(angle, segmentLength),
                    root.y + Angles.trnsy(angle, segmentLength));

            for (int iteration = 0; iteration < ARM_SOLVE_ITERATIONS; iteration++) {
                tip.set(x, y);

                for (int i = segments - 1; i >= 2; i--) {
                    constrain(armPoints[base + i], armPoints[base + i + 1], segmentLength);
                }

                for (int i = 2; i <= segments; i++) {
                    constrain(armPoints[base + i], armPoints[base + i - 1], segmentLength);
                }
                if (Mathf.dst2(tip.x, tip.y, x, y)
                        <= ARM_SOLVE_EPSILON * ARM_SOLVE_EPSILON) break;
            }
            return;
        }

        for (int iteration = 0; iteration < ARM_SOLVE_ITERATIONS; iteration++) {
            tip.set(x, y);
            for (int i = segments - 1; i >= 0; i--) {
                constrain(armPoints[base + i], armPoints[base + i + 1], segmentLength);
            }

            root.set(fixedPos);
            for (int i = 1; i <= segments; i++) {
                constrain(armPoints[base + i], armPoints[base + i - 1], segmentLength);
            }
            if (Mathf.dst2(tip.x, tip.y, x, y)
                    <= ARM_SOLVE_EPSILON * ARM_SOLVE_EPSILON) break;
        }
    }

    /** 调试模式下检查胳膊分段的长度误差和末端到手掌的误差。 */
    private void logArmDiagnostic(int segments) {
        if (armDiagnosticLogged || !Boolean.getBoolean("crystal.handDebug")
                || armPoints == null) {
            return;
        }

        armDiagnosticLogged = true;
        float maxLengthError = 0f;
        float maxTipError = 0f;
        float segmentLength = Math.max(1f, armSegmentLength);
        for (int arm = 0; arm < safeArmCount(); arm++) {
            int base = arm * (segments + 1);
            for (int i = 0; i < segments; i++) {
                Vec2 from = armPoints[base + i];
                Vec2 to = armPoints[base + i + 1];
                maxLengthError = Math.max(maxLengthError,
                        Math.abs(Mathf.dst(from.x, from.y, to.x, to.y) - segmentLength));
            }
            Vec2 tip = armPoints[base + segments];
            maxTipError = Math.max(maxTipError, Mathf.dst(tip.x, tip.y, x, y));
        }

        Log.info(
                "[机械手胳膊] 胳膊数=@ 分段数=@ 最大分段误差=@ 最大末端误差=@ 固定首段=@",
                safeArmCount(),
                segments,
                maxLengthError,
                maxTipError,
                fixedDirection);
    }

    private void constrain(Vec2 point, Vec2 anchor, float length) {
        float dx = point.x - anchor.x;
        float dy = point.y - anchor.y;
        float len = Mathf.len(dx, dy);

        if (len < 0.0001f) {
            point.set(anchor.x + length, anchor.y);
        } else {
            float scale = length / len;
            point.set(anchor.x + dx * scale, anchor.y + dy * scale);
        }
    }

    private float rootAngle(int arm) {
        float offset = (arm - (safeArmCount() - 1) / 2f) * armSpread;
        if (fixedDirection) return initialArmAngle + offset;

        float current = Angles.angle(fixedPos.x, fixedPos.y, x, y);
        return current + offset * 0.35f;
    }

    private void drawArms(boolean shadow) {
        if (armPoints == null) {
            solveArms();
        }
        HandUnitType handType = handType();
        logDrawDiagnostic(handType);

        applyPartColor(handType);

        int segments = safeArmSegments();
        float armWidth = handType == null ? DEFAULT_ARM_WIDTH : handType.armWidth;
        float jointSize = handType == null
                ? DEFAULT_ARM_JOINT_SIZE
                : handType.armJointSize;
        TextureRegion armRegion = textureOrWhite(handType == null ? null : handType.armRegion);
        TextureRegion jointRegion = textureOrWhite(
                handType == null ? null : handType.armJointRegion);
        for (int arm = 0; arm < safeArmCount(); arm++) {
            int base = arm * (segments + 1);
            for (int i = 0; i < segments; i++) {
                Vec2 from = armPoints[base + i];
                Vec2 to = armPoints[base + i + 1];
                drawSegment(armRegion, from, to, armWidth, shadow);
            }
            for (int i = 0; i <= segments; i++) {
                Vec2 joint = armPoints[base + i];
                float size = i == 0 ? jointSize * 1.18f : jointSize;
                drawRotatedRegion(jointRegion, joint.x, joint.y, size, size, 0f, shadow);
            }
        }
        Draw.color();
    }

    private void drawPalm(boolean shadow) {
        HandUnitType handType = handType();
        logDrawDiagnostic(handType);

        applyPartColor(handType);
        drawRotatedRegion(
                textureOrWhite(handType == null ? null : handType.palmRegion),
                x,
                y,
                handType == null ? DEFAULT_PALM_WIDTH : handType.palmWidth,
                handType == null ? DEFAULT_PALM_HEIGHT : handType.palmHeight,
                rotation,
                shadow);
        Draw.color();
    }

    private void drawFingers(boolean shadow) {
        if (fingerJoints == null) {
            rebuildFingerJoints();
            solveFingers();
        }
        HandUnitType handType = handType();
        logDrawDiagnostic(handType);

        applyPartColor(handType);

        float fingerWidth = handType == null ? DEFAULT_FINGER_WIDTH : handType.fingerWidth;
        float jointSize = handType == null
                ? DEFAULT_FINGER_JOINT_SIZE
                : handType.fingerJointSize;
        TextureRegion fingerRegion = textureOrWhite(
                handType == null ? null : handType.fingerRegion);
        TextureRegion jointRegion = textureOrWhite(
                handType == null ? null : handType.fingerJointRegion);
        for (Vec2[] finger : fingerJoints) {
            Vec2 root = finger[0];
            Vec2 knuckle = finger[1];
            Vec2 tip = finger[2];

            drawSegment(fingerRegion, root, knuckle, fingerWidth, shadow);
            drawSegment(fingerRegion, knuckle, tip, fingerWidth, shadow);
            drawRotatedRegion(jointRegion,
                    root.x, root.y, jointSize * 0.9f,
                    jointSize * 0.9f, 0f, shadow);
            drawRotatedRegion(jointRegion,
                    knuckle.x, knuckle.y, jointSize,
                    jointSize, 0f, shadow);
            drawRotatedRegion(jointRegion,
                    tip.x, tip.y, jointSize * 1.08f,
                    jointSize * 1.08f, 0f, shadow);
        }
        Draw.color();
    }

    /** 在线段中点按线段方向绘制一张贴图。 */
    private void drawSegment(
            arc.graphics.g2d.TextureRegion region,
            Vec2 from,
            Vec2 to,
            float width,
            boolean shadow) {
        float length = Mathf.dst(from.x, from.y, to.x, to.y);
        float angle = Angles.angle(from.x, from.y, to.x, to.y);
        drawRotatedRegion(region,
                (from.x + to.x) * 0.5f,
                (from.y + to.y) * 0.5f,
                length,
                width,
                angle,
                shadow);
    }

    /** 统一处理中心旋转贴图，避免所有部位重复写出坐标计算。 */
    private void drawRotatedRegion(
            arc.graphics.g2d.TextureRegion region,
            float worldX,
            float worldY,
            float width,
            float height,
            float angle,
            boolean shadow) {
        TextureRegion drawRegion = textureOrWhite(region);
        if (shadow) {
            // 所有部件共用原版单位的全局阴影向量，确保阴影方向与宿主及主单位一致。
            UnitType unitType = type;
            float shadowElevation = Mathf.clamp(
                    elevation,
                    unitType == null ? 0f : unitType.shadowElevation,
                    1f);
            if (unitType != null) {
                shadowElevation *= unitType.shadowElevationScl;
            }
            shadowElevation *= 1f - drownTime;
            Drawf.shadow(
                    drawRegion,
                    worldX + UnitType.shadowTX * shadowElevation,
                    worldY + UnitType.shadowTY * shadowElevation,
                    width + 0.35f,
                    height + 0.35f,
                    angle);
            return;
        }

        // Drawf.shadow 会重置颜色，因此本体阶段必须重新应用队伍颜色。
        applyPartColor(handType());
        Draw.rect(drawRegion, worldX, worldY, width, height, angle);
    }

    /**
     * 根据机械手类型设置部件颜色，保证阴影不会覆盖后续主体的队伍着色。
     *
     * <p>队伍色直接与金属灰贴图相乘时，暗色或低亮度队伍会把所有部件压成黑色。
     * 这里先把队伍色调整到统一亮度，再与中性金属色混合：阵营色相仍然清楚，
     * 同时主体的明暗层次和高光在任何队伍中都保持可见。</p>
     */
    private void applyPartColor(HandUnitType handType) {
        if (handType == null || !handType.teamTintTextures) {
            Draw.color();
            return;
        }

        float red = team.color.r;
        float green = team.color.g;
        float blue = team.color.b;
        float brightness = Math.max(red, Math.max(green, blue));
        if (brightness < 0.001f) {
            // 纯黑队伍没有可恢复的色相，使用中性钢灰色保证机械手至少可见。
            Draw.color(1f, 1f, 1f, 1f);
            return;
        }

        float normalize = 1f / brightness;
        float strength = Mathf.clamp(handType.teamTintStrength);
        // 不主动压暗原贴图；暗色队伍只影响色相，金属主体仍保持原始明度。
        float neutral = 1f;
        Draw.color(
                Mathf.lerp(neutral, red * normalize, strength),
                Mathf.lerp(neutral, green * normalize, strength),
                Mathf.lerp(neutral, blue * normalize, strength),
                1f);
        if (Boolean.getBoolean("crystal.handDebug") && !tintDiagnosticLogged) {
            tintDiagnosticLogged = true;
            Log.info(
                    "[机械手着色] 队伍色=(@, @, @) 亮度=@ 强度=@ 结果=(@, @, @)",
                    red,
                    green,
                    blue,
                    brightness,
                    strength,
                    Mathf.lerp(neutral, red * normalize, strength),
                    Mathf.lerp(neutral, green * normalize, strength),
                    Mathf.lerp(neutral, blue * normalize, strength));
        }
    }

    private HandUnitType handType() {
        return type instanceof HandUnitType handType ? handType : null;
    }

    /** 返回可直接提交给 Draw 的有效区域，防止单个缺失部件导致整只手不可见。 */
    private TextureRegion textureOrWhite(TextureRegion region) {
        if (Boolean.getBoolean("crystal.handWhiteTextures")) return Core.atlas.white();
        return region != null && region.found() ? region : Core.atlas.white();
    }

    /** 开启实机诊断时打印一次类型、坐标和贴图状态，便于确认绘制入口确实执行。 */
    private void logDrawDiagnostic(HandUnitType handType) {
        if (drawDiagnosticLogged || !Boolean.getBoolean("crystal.handDebug")) return;

        drawDiagnosticLogged = true;
        Log.info(
                "[机械手绘制] 类型=@ 位置=(@, @) 手掌=@ 胳膊=@ 指关节=@ "
                        + "绘色=(@, @, @, @) 阴影关闭=@ shader=@",
                type == null ? "null" : type.getClass().getName(),
                x,
                y,
                handType != null && handType.palmRegion != null && handType.palmRegion.found(),
                handType != null && handType.armRegion != null && handType.armRegion.found(),
                handType != null
                        && handType.fingerJointRegion != null
                        && handType.fingerJointRegion.found(),
                Draw.getColor().r,
                Draw.getColor().g,
                Draw.getColor().b,
                Draw.getColor().a,
                Boolean.getBoolean("crystal.handNoShadow"),
                Draw.getShader());
    }

    private int safeArmCount() {
        return Math.max(1, armCount);
    }

    private int safeArmSegments() {
        return Math.max(1, armSegments);
    }

    private void rebuildFingerJoints() {
        if (fingerJoints != null && fingerJoints.length == FINGER_COUNT) {
            boolean valid = true;
            for (Vec2[] finger : fingerJoints) {
                valid &= finger != null && finger.length == FINGER_POINTS;
            }
            if (valid) return;
        }

        fingerJoints = new Vec2[FINGER_COUNT][FINGER_POINTS];
        for (int i = 0; i < FINGER_COUNT; i++) {
            for (int j = 0; j < FINGER_POINTS; j++) {
                fingerJoints[i][j] = new Vec2();
            }
        }
    }

    /**
     * 使用两段解析 IK 求解每根手指。
     *
     * <p>指根固定在手掌两侧，指尖目标随抓取尺寸合拢。掌指关节沿手指外侧弯曲，
     * 因此张开时形成夹爪轮廓，抓取时两根手指能够包住目标的物理尺寸。</p>
     */
    private void solveFingers() {
        rebuildFingerJoints();

        float halfGap = Math.max(1.5f, gripGap() * 0.5f);
        float smoothProgress = Interp.smoother.apply(gripProgress);
        float tipForward = FINGER_TIP_FORWARD
                + Mathf.sin(smoothProgress * Mathf.pi) * FINGER_GRIP_ARC;
        for (int i = 0; i < FINGER_COUNT; i++) {
            float side = i == 0 ? -1f : 1f;
            Vec2 root = fingerJoints[i][0];
            Vec2 knuckle = fingerJoints[i][1];
            Vec2 tip = fingerJoints[i][2];

            root.set(
                    x + Angles.trnsx(rotation, FINGER_ROOT_FORWARD)
                            + Angles.trnsx(rotation + 90f, side * FINGER_ROOT_SPACING),
                    y + Angles.trnsy(rotation, FINGER_ROOT_FORWARD)
                            + Angles.trnsy(rotation + 90f, side * FINGER_ROOT_SPACING));
            tip.set(
                    x + Angles.trnsx(rotation, tipForward)
                            + Angles.trnsx(rotation + 90f, side * halfGap),
                    y + Angles.trnsy(rotation, tipForward)
                            + Angles.trnsy(rotation + 90f, side * halfGap));

            solveTwoBone(root, tip, knuckle, FINGER_SEGMENT_LENGTH,
                    FINGER_SEGMENT_LENGTH, -side);
        }
    }

    /** 已知固定根点和指尖目标，求两段等长手指的中间关节位置。 */
    private void solveTwoBone(Vec2 root, Vec2 target, Vec2 joint,
            float firstLength, float secondLength, float bendSign) {
        float dx = target.x - root.x;
        float dy = target.y - root.y;
        float distance = Mathf.len(dx, dy);
        float reach = firstLength + secondLength;
        float minimum = Math.abs(firstLength - secondLength);

        if (distance < 0.0001f) {
            dx = Angles.trnsx(rotation, 1f);
            dy = Angles.trnsy(rotation, 1f);
            distance = 1f;
        }

        float ux = dx / Mathf.len(dx, dy);
        float uy = dy / Mathf.len(dx, dy);
        // 目标超出可达范围时沿原方向收回到极限位置，避免生成断开的指节。
        if (distance > reach || distance < minimum) {
            distance = Mathf.clamp(distance, minimum, reach);
            target.set(root.x + ux * distance, root.y + uy * distance);
        }
        float along = (firstLength * firstLength - secondLength * secondLength
                + distance * distance) / (2f * distance);
        float heightSq = firstLength * firstLength - along * along;
        float height = Mathf.sqrt(Math.max(0f, heightSq));

        joint.set(
                root.x + ux * along - uy * height * bendSign,
                root.y + uy * along + ux * height * bendSign);
    }

    private void drawHeldBuilding() {
        if (grabbedBuilding != null) grabbedBuilding.draw();
    }
}
