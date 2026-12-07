package crystal.aviation.render;

import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g3d.Camera3D;
import arc.graphics.g3d.VertexBatch3D;
import arc.math.Interp;
import arc.math.Mathf;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.util.Time;
import arc.util.Tmp;
import crystal.type.SaturnPlanet;
import mindustry.type.Planet;
import mindustry.type.Sector;

/**
 * Scripted main-gun strike performed by 星舰2.
 *
 * <p>The whole sequence is deterministic. Geometry is built from reusable
 * vertices so the effect can run every frame without allocations or random
 * flicker.
 */
final class CarrierStrike {
    /*
     * 星舰2攻击可调参数。
     * 这里的字段刻意不使用 final，便于直接修改数值后重新编译预览。
     * 距离字段若注明“星球半径”，值 1f 表示一颗星球的半径。
     */

    private static final Color hull = Color.valueOf("2a3139");
    private static final Color hullEdge = Color.valueOf("9fb1bd");
    private static final Color petalFace = Color.valueOf("c0ced6");
    private static final Color blue = Color.valueOf("2f7cff");
    private static final Color brightBlue = Color.valueOf("3ebcff");
    private static final Color cyan = Color.valueOf("86e8ff");
    private static final Color white = Color.valueOf("f5ffff");
    private static final Color pale = Color.valueOf("d9fbff");
    private static final Color smoke = Color.valueOf("66615c");
    private static final Color smokeLight = Color.valueOf("c5b4a2");
    private static final Color smokeWarm = Color.valueOf("a17f68");
    private static final Color transparent = Color.valueOf("00000000");
    private static final Color molten = Color.valueOf("ffb052");
    private static final Color shockGold = Color.valueOf("ffe6b5");
    private static final Color ember = Color.valueOf("ffd28a");
    private static final Vec3 startPosition = new Vec3();
    private static final Vec3 targetNormal = new Vec3();
    private static final Vec3 targetPosition = new Vec3();
    private static final Vec3 attackPosition = new Vec3();
    private static final Vec3 attackUp = new Vec3();
    private static final Vec3 attackForward = new Vec3();
    private static final Vec3 stableTangent = new Vec3();
    private static final Vec3 strikeSide = new Vec3();
    private static final Vec3 strikeDepth = new Vec3();
    private static final Vec3 planetLocal = new Vec3();
    private static final Vec3 emitterWorld = new Vec3();
    private static final Vec3 impactWorld = new Vec3();
    private static final Vec3 explosionCenter = new Vec3();
    private static final Vec3 plumeEnd = new Vec3();
    private static final Vec3 effectCenter = new Vec3();
    private static final Vec3 sparkFrom = new Vec3();
    private static final Vec3 sparkTo = new Vec3();
    private static final Vec3 sparkDirection = new Vec3();
    private static final Vec3 cameraLocal = new Vec3();
    private static final Vec3 cameraLookLocal = new Vec3();
    private static final Vec3 cameraLookWorld = new Vec3();
    private static final Vec3 lowerCamera = new Vec3();
    private static final Vec3 lowerLook = new Vec3();
    private static final Vec3 approachCamera = new Vec3();
    private static final Vec3 approachLook = new Vec3();
    private static final Vec3 closeCamera = new Vec3();
    private static final Vec3 closeLook = new Vec3();
    private static final Vec3 wideCamera = new Vec3();
    private static final Vec3 wideLook = new Vec3();
    private static final Vec3 diveCamera = new Vec3();
    private static final Vec3 diveLook = new Vec3();
    private static final Vec3 emitterLocalPosition = new Vec3();
    private static final Vec3 worldSurfaceForward = new Vec3();
    private static final Vec3 cameraOffset = new Vec3();
    private static final Vec3 shipWorld = new Vec3();
    private static final Vec3 workA = new Vec3();
    private static final Vec3 workB = new Vec3();
    private static final Vec3 workC = new Vec3();
    private static final Vec3 workD = new Vec3();
    private static final Vec3 workE = new Vec3();
    private static final Vec3 workF = new Vec3();
    private static final Vec3 cameraRight = new Vec3();
    private static final Vec3 cameraUp = new Vec3();
    private static final Vec3 axisSide = new Vec3();
    private static final Vec3 axisUp = new Vec3();
    private static final Vec3 beamAxis = new Vec3();
    private static final Vec3 beamSide = new Vec3();
    private static final Vec3 beamUp = new Vec3();
    private static final Vec3 beamEnd = new Vec3();
    private static final Vec3 beamCalcAxis = new Vec3();
    private static final Vec3 beamCalcSide = new Vec3();
    private static final Vec3 beamCalcUp = new Vec3();
    private static final Vec3 strandPrev = new Vec3();
    private static final Vec3 strandNext = new Vec3();
    private static final Vec3 ribbonDelta = new Vec3();
    private static final Vec3 ribbonSide = new Vec3();
    private static final Vec3 surfaceSide = new Vec3();
    private static final Vec3 surfaceForward = new Vec3();
    private static final Vec3[] vertices = new Vec3[24];
    /**
     * 整段攻击时长，单位秒；到达后立即结束攻击并进入目标区块。
     */
    static float totalDuration = 13.73f;
    /**
     * 星舰攻击悬停高度，单位为星球半径。
     */
    static float strikeHeight = 2.55f;
    /**
     * 机械花瓣数量，建议使用偶数；过高会增加硬件绘制压力。
     */
    static int petalCount = 12;
    /**
     * 冲击碎片数量；越高越密，性能开销也越大。
     */
    static int debrisCount = 24;
    /**
     * 星舰开始从轨道移动至攻击位的时刻，单位秒。
     */
    static float shipMoveStart = 0.45f;
    /**
     * 星舰抵达攻击悬停位的时刻，单位秒。
     */
    static float shipMoveEnd = 3.20f;
    /**
     * 位移镜头沿星舰外侧抬高的距离，单位为星球半径。
     */
    static float approachCameraOutward = 0.58f;
    /**
     * 位移镜头的侧向偏移，单位为星球半径。
     */
    static float approachCameraSide = 1.18f;
    /**
     * 位移镜头的纵深偏移，单位为星球半径。
     */
    static float approachCameraDepth = 1.42f;
    /**
     * 位移开始时注视点偏向目标区块的程度，范围 0 到 1。
     */
    static float approachLookStartBias = 0.12f;
    /**
     * 星舰抵达时注视点偏向目标区块的程度，范围 0 到 1。
     */
    static float approachLookEndBias = 0.82f;
    /**
     * 星舰悬停摆动速度倍率；设为 0 可完全停止横滚。
     */
    static float shipHoverRollSpeed = 0.22f;
    /**
     * 星舰悬停横滚的最大角度，单位度。
     */
    static float shipHoverRollDegrees = 5f;
    /**
     * 蓄力粒子基础数量；过高会出现碎线感并明显增加绘制开销。
     */
    static int chargeParticleCount = 150;
    /**
     * 蓄力粒子最大展开半径，单位为舰体本地坐标。
     */
    static float chargeParticleRadius = 6.2f;
    /**
     * 蓄力粒子向喷口下方延伸的最大距离，单位为舰体本地坐标。
     */
    static float chargeParticleDrop = 1.35f;
    /**
     * 蓄力粒子线宽倍率；增加会让粒子更明显，过大则重新出现粗硬线条。
     */
    static float chargeParticleWidth = 0.72f;
    /**
     * 蓄力粒子整体不透明度倍率，范围建议 0.2 到 1.2。
     */
    static float chargeParticleOpacity = 1.15f;
    /**
     * 蓄力粒子拖尾长度倍率；提高会让粒子更像连续的柔和流线。
     */
    static float chargeParticleTrail = 1.35f;
    /**
     * 蓄力粒子围绕喷口的旋转速度倍率；设为 0 可冻结旋转。
     */
    static float chargeParticleSpin = 0.62f;
    /**
     * 蓄力粒子向喷口压缩的速度倍率；过高会出现快速抽动的碎线。
     */
    static float chargeParticleCompression = 0.78f;
    /**
     * 蓄力光环和喷口辉光的亮度倍率。
     */
    static float chargeGlowScale = 1.55f;
    /**
     * 蓄力外圈柔光的不透明度倍率；不建议超过 0.8。
     */
    static float chargeRingOpacity = 1f;
    /**
     * 蓄力外圈线宽倍率；增大后会形成更宽的柔光带。
     */
    static float chargeRingWidth = 1.15f;
    /**
     * 舰体本地蓄力环的不透明度倍率；降低可避免盖住机械花瓣。
     */
    static float chargeLocalRingOpacity = 0.62f;
    /**
     * 蓄力喷口与舰体下方的安全间距，单位为舰体本地坐标。
     */
    static float chargeMuzzleSafeGap = 0.82f;
    /**
     * 锁定阶段向内的柔光线数量；建议 3 到 6，过多会像粗糙放射线。
     */
    static int chargeLockLineCount = 4;
    /**
     * 锁定柔光线的不透明度倍率。
     */
    static float chargeLockLineOpacity = 0.50f;
    /**
     * 锁定柔光线的线宽倍率。
     */
    static float chargeLockLineWidth = 1.25f;
    /**
     * 蓄力尾迹开始出现的时刻，单位秒。
     */
    static float chargeWakeStart = 3.25f;
    /**
     * 蓄力尾迹完全显现的时刻，单位秒。
     */
    static float chargeWakeEnd = 4.45f;
    /**
     * 蓄力汇聚流线开始加速的时刻，单位秒。
     */
    static float chargeDrawStart = 4.15f;
    /**
     * 蓄力汇聚流线达到最高速度的时刻，单位秒。
     */
    static float chargeDrawEnd = 5.73f;
    /**
     * 喷口锁定脉冲开始增强的时刻，单位秒。
     */
    static float chargeLockStart = 5.37f;
    /**
     * 喷口锁定脉冲达到最强的时刻，单位秒。
     */
    static float chargeLockEnd = 6.45f;
    /**
     * 蓄力最后向喷口压缩的开始时刻，单位秒。
     */
    static float chargeCompressionStart = 6.41f;
    /**
     * 星舰抵达目标区块后，蓄力正式开始的时刻，单位秒。
     */
    static float chargeStart = 3.25f;
    /**
     * 基础蓄力亮度达到最大的时刻，单位秒。
     */
    static float chargeRampEnd = 6.38f;
    /**
     * 开火前额外亮度脉冲的开始时刻，单位秒。
     */
    static float chargeSurgeStart = 6.05f;
    /**
     * 开火前额外亮度脉冲的强度；提高会让最终蓄力更刺眼。
     */
    static float chargeSurgeBoost = 0.34f;
    /**
     * 蓄力外圈光环初始最大半径，单位为星球半径。
     */
    static float chargeRingMaxRadius = 0.092f;
    /**
     * 蓄力外圈光环收缩后的最小半径，单位为星球半径。
     */
    static float chargeRingMinRadius = 0.018f;
    /**
     * 蓄力外圈光环单次收缩周期，单位秒；数值越大收缩越慢。
     */
    static float chargeRingPeriod = 0.31f;
    /**
     * 蓄力喷口柔光基础半径，单位为星球半径。
     */
    static float chargeGlowRadius = 0.034f;
    /**
     * 蓄力喷口柔光随蓄力进度增加的半径，单位为星球半径。
     */
    static float chargeGlowRadiusGrowth = 0.046f;
    /**
     * 屏幕朝向的收缩波纹层数；每层使用不同相位形成连续吸入感。
     */
    static int chargePulseRingCount = 5;
    /**
     * 屏幕朝向波纹的最大半径，单位为星球半径。
     */
    static float chargePulseRingMaxRadius = 0.105f;
    /**
     * 屏幕朝向波纹收缩后的最小半径，单位为星球半径。
     */
    static float chargePulseRingMinRadius = 0.012f;
    /**
     * 屏幕朝向波纹的线宽倍率。
     */
    static float chargePulseRingWidth = 1.45f;
    /**
     * 屏幕朝向波纹的亮度倍率。
     */
    static float chargePulseRingOpacity = 1.85f;
    /**
     * 屏幕朝向波纹的收缩速度倍率。
     */
    static float chargePulseRingSpeed = 0.82f;
    /**
     * 相邻屏幕波纹的半径错位量，单位为星球半径。
     */
    static float chargePulseRingSpacing = 0.0018f;
    /**
     * 舰体本地收缩波纹的层数。
     */
    static int chargeLocalPulseRingCount = 4;
    /**
     * 舰体本地波纹的最大半径，单位为舰体本地坐标。
     */
    static float chargeLocalPulseRingMaxRadius = 6.10f;
    /**
     * 舰体本地波纹收缩后的最小半径，单位为舰体本地坐标。
     */
    static float chargeLocalPulseRingMinRadius = 0.45f;
    /**
     * 舰体本地波纹的线宽倍率。
     */
    static float chargeLocalPulseRingWidth = 1.20f;
    /**
     * 舰体本地波纹的亮度倍率。
     */
    static float chargeLocalPulseRingOpacity = 1.35f;
    /**
     * 舰体本地波纹的收缩速度倍率。
     */
    static float chargeLocalPulseRingSpeed = 1f;
    /**
     * 相邻本地波纹沿喷口方向的间距，单位为舰体本地坐标。
     */
    static float chargeLocalPulseRingSpacing = 0.035f;
    /**
     * 机械花瓣开始展开的时刻，单位秒。
     */
    static float shutterStart = 3.50f;
    /**
     * 机械花瓣第一阶段展开结束的时刻，单位秒。
     */
    static float shutterFirstStageEnd = 4.66f;
    /**
     * 机械花瓣第二阶段展开开始的时刻，单位秒。
     */
    static float shutterSecondStageStart = 4.96f;
    /**
     * 机械花瓣完全展开的时刻，单位秒。
     */
    static float shutterEnd = 6.13f;
    /**
     * 相邻花瓣展开的时间差，单位秒；用于形成机械错峰。
     */
    static float shutterPetalStagger = 0.028f;
    /**
     * 机械花瓣锁止动作开始的时刻，单位秒。
     */
    static float shutterLockStart = 6.05f;
    /**
     * 机械花瓣锁止动作结束的时刻，单位秒。
     */
    static float shutterLockEnd = 6.51f;
    /**
     * 星舰靠近目标时隐藏行星轨道环的时刻，单位秒；避免轨道环穿过攻击镜头。
     */
    static float orbitalRingHideTime = 3.12f;
    /**
     * 激光开始发射的时刻，单位秒。
     */
    static float fireTime = 6.67f;
    /**
     * 蓄力特效开始快速收束的时刻，单位秒；用于消除开火后的放射线残影。
     */
    static float chargeFadeStart = 6.65f;
    /**
     * 蓄力特效完全消失的时刻，单位秒；应早于激光完全展开。
     */
    static float chargeFadeEnd = 6.75f;
    /**
     * 激光命中星球的时刻，单位秒。
     */
    static float impactTime = 6.87f;
    /**
     * 激光基础半径，单位为星球半径。
     */
    static float beamBaseRadius = 0.052f;
    /**
     * 激光整体半径倍率；五层光束会同步缩放。
     */
    static float beamRadiusScale = 1f;
    /**
     * 最外层蓝色柔光相对激光芯部的半径倍率。
     */
    static float beamSoftOuterScale = 4.20f;
    /**
     * 中间层蓝白柔光相对激光芯部的半径倍率。
     */
    static float beamSoftMiddleScale = 2.82f;
    /**
     * 内层青色柔光相对激光芯部的半径倍率。
     */
    static float beamSoftInnerScale = 1.62f;
    /**
     * 浅蓝主体相对激光芯部的半径倍率。
     */
    static float beamCoreHaloScale = 0.72f;
    /**
     * 白色高温芯相对激光芯部的半径倍率。
     */
    static float beamHotCoreScale = 0.30f;
    /**
     * 最外层蓝色柔光的亮度倍率；降低会让光束边缘更干净。
     */
    static float beamSoftOuterStrength = 0.20f;
    /**
     * 中间层蓝白柔光的亮度倍率。
     */
    static float beamSoftMiddleStrength = 0.24f;
    /**
     * 内层青色柔光的亮度倍率。
     */
    static float beamSoftInnerStrength = 0.30f;
    /**
     * 浅蓝主体的不透明度倍率。
     */
    static float beamCoreHaloStrength = 0.33f;
    /**
     * 激光端口轮廓柔和长度，范围 0 到 0.12；主体仍保持等径。
     */
    static float beamPortFade = 0.025f;
    /**
     * 激光亮度脉动幅度，范围建议 0 到 0.15。
     */
    static float beamPulse = 0.055f;
    /**
     * 激光从喷口延伸到命中点所需时间，单位秒。
     */
    static float beamReachDuration = 0.19f;
    /**
     * 激光开始收束的时刻，单位秒。
     */
    static float beamFadeStart = 8.17f;
    /**
     * 激光完全消失的时刻，单位秒。
     */
    static float beamFadeEnd = 8.57f;
    /**
     * 光束外层能量绳数量；减少可让主体更干净，增加则更有体积感。
     */
    static int beamStrandCount = 5;
    /**
     * 能量绳距光束轴线的半径倍率。
     */
    static float beamStrandRadius = 0.88f;
    /**
     * 能量绳宽度倍率。
     */
    static float beamStrandWidth = 0.72f;
    /**
     * 能量绳不透明度倍率。
     */
    static float beamStrandOpacity = 0.58f;
    /**
     * 能量绳两端收束强度，范围 0 到 1。
     * 默认 0 表示整根光束等径；只有需要少量端口收束时才提高。
     */
    static float beamStrandEnvelope = 0f;
    /**
     * 能量绳沿光束方向的扭曲倍率。
     */
    static float beamStrandTwist = 0.72f;
    /**
     * 每根外层能量绳沿光束方向的分段数；越高越平滑，绘制也越重。
     */
    static int beamStrandSegments = 14;
    /**
     * 能量绳横向噪声倍率；设为 0 可得到更稳定、更干净的直光束。
     */
    static float beamStrandNoise = 1f;
    /**
     * 贴近白色芯部的内层能量线数量。
     */
    static int beamInnerStrandCount = 3;
    /**
     * 内层能量线的基础环绕半径倍率。
     */
    static float beamInnerStrandRadius = 1f;
    /**
     * 内层能量线不透明度倍率。
     */
    static float beamInnerStrandOpacity = 0.62f;
    /**
     * 激光外层蓝色柔光的不透明度倍率。
     */
    static float beamOuterGlowOpacity = 1f;
    /**
     * 激光芯部亮度倍率。
     */
    static float beamCoreOpacity = 1f;
    /**
     * 激光喷口与命中端光斑的亮度倍率。
     */
    static float beamEndpointGlowOpacity = 1f;
    /**
     * 沿光束向下运动的能量环数量；建议 0 到 8。
     */
    static int beamBandCount = 3;
    /**
     * 能量环沿光束运动的速度倍率。
     */
    static float beamBandSpeed = 1.18f;
    /**
     * 沿光束向下运动的能量环亮度倍率。
     */
    static float beamBandOpacity = 0.62f;
    /**
     * 激光外层柔光的横向渐变集中度。
     * 数值越大，亮芯越窄、边缘越柔和；建议范围 0.8 到 2.4。
     */
    static float beamGlowFalloff = 1.45f;
    /**
     * 激光外层柔光横向分段数；越高越平滑，绘制开销也越大。
     */
    static int beamGlowWidthSegments = 12;
    /**
     * 激光外层柔光沿光束方向的分段数；建议 16 到 40。
     */
    static int beamGlowLengthSegments = 28;
    /**
     * 激光外层柔光边缘的残留不透明度倍率。
     * 默认 0 表示边缘完全淡出；提高后会形成更清晰的能量边界。
     */
    static float beamGlowEdgeOpacity = 0f;
    /**
     * 激光外层柔光在光束两端的纵向淡出比例，范围 0 到 0.20。
     * 它只改变透明度、不改变半径，用于消除柔光面两端的矩形截断。
     */
    static float beamGlowPortFade = 0.045f;
    /**
     * 发射广角镜头相对目标法线的高度，单位为星球半径。
     */
    static float fireCameraHeight = 2.24f;
    /**
     * 发射广角镜头侧向偏移，单位为星球半径。
     */
    static float fireCameraSide = 2.06f;
    /**
     * 发射广角镜头沿光束方向的偏移，单位为星球半径。
     */
    static float fireCameraDepth = 1.04f;
    /**
     * 发射广角镜头注视点高度，单位为星球半径；提高后星舰更容易入画。
     */
    static float fireLookHeight = 1.68f;
    /**
     * 发射广角镜头注视点侧向偏移，单位为星球半径。
     */
    static float fireLookSide = 0.06f;
    /**
     * 发射广角镜头注视点纵深偏移，单位为星球半径。
     */
    static float fireLookDepth = 0.02f;
    /**
     * 发射镜头在星舰方向额外后撤的距离，单位为星球半径。
     */
    static float fireShipFramePullback = 0.10f;
    /**
     * 镜头环境漂移强度倍率；设为 0 可保持完全静止的广角构图。
     */
    static float cameraDriftScale = 1f;
    /**
     * 发射前镜头震动强度倍率；设为 0 可关闭发射前震动。
     */
    static float preFireShakeScale = 0f;
    /**
     * 命中镜头震动强度倍率；设为 0 可关闭命中震动。
     */
    static float impactShakeScale = 0f;
    /**
     * 命中震动的持续时间，单位秒。
     */
    static float impactShakeDuration = 1.25f;
    /**
     * 命中后镜头推近强度倍率；设为 0 可禁用命中推镜。
     */
    static float impactPushScale = 1f;
    /**
     * 命中推镜保持最强效果的时间，单位秒。
     */
    static float impactPushHoldDuration = 0.88f;
    /**
     * 命中推镜从最强效果缓慢回退的时间，单位秒。
     */
    static float impactPushReleaseDuration = 1.60f;
    /**
     * 镜头开始俯冲目标区块的时刻，单位秒。
     */
    static float diveStart = 10.30f;
    /**
     * 镜头抵达目标区块并结束攻击的时刻，单位秒。
     */
    static float diveEnd = 13.73f;
    /**
     * 俯冲路径中段向星球外侧抬起的距离，单位为星球半径，用于绕开地表与烟尘。
     */
    static float divePathArc = 0.12f;
    /**
     * 俯冲结束镜头高度，单位为星球半径。
     */
    static float diveCameraHeight = 1.37f;
    /**
     * 俯冲结束镜头侧向偏移，单位为星球半径。
     */
    static float diveCameraSide = 0.26f;
    /**
     * 俯冲结束镜头纵深偏移，单位为星球半径。
     */
    static float diveCameraDepth = 0.12f;
    /**
     * 俯冲镜头注视点高度，单位为星球半径。
     */
    static float diveLookHeight = 1.026f;
    /**
     * 发射后镜头与星舰包络的最小距离倍率，用于防止穿过舰体。
     */
    static float cameraShipClearance = 1.20f;
    /**
     * 俯冲镜头最低离地高度，单位为星球半径，用于防止穿入星球。
     */
    static float diveMinimumClearance = 1.14f;
    /**
     * 冲击波沿地表扩散半径倍率；只改变贴地范围，不改变垂直高度。
     */
    static float impactRingRadius = 0.70f;
    /**
     * 冲击点相对星球表面的高度，单位为星球半径；保持极小才能贴地。
     */
    static float impactSurfaceOffset = 0.0015f;
    /**
     * 冲击波中心离地高度倍率，单位为星球半径；建议保持很小。
     */
    static float impactRingLift = 0.0005f;
    /**
     * 贴地冲击环的亮度倍率，范围建议 0.2 到 0.8。
     */
    static float impactRingOpacity = 0.48f;
    /**
     * 贴地冲击环的带宽倍率；增大后更宽更柔和。
     */
    static float impactRingWidth = 0.76f;
    /**
     * 冲击环扩散速度倍率；1 为默认速度。
     */
    static float impactRingSpeed = 1f;
    /**
     * 冲击环缺口强度倍率；提高可进一步消除完整圆环感。
     */
    static float impactRingBreakup = 1.35f;
    /**
     * 冲击环边缘起伏强度倍率；设为 0 可得到更规整的球面圆弧。
     */
    static float impactRingWave = 1f;
    /**
     * 冲击波初期扩张曲线指数；越大，初期越猛烈、后段越平缓。
     */
    static float impactRingExpansionPower = 4.1f;
    /**
     * 第一道高温冲击波的最大地表半径倍率。
     */
    static float impactRingInnerMaxRadius = 0.46f;
    /**
     * 第二道主压力波的最大地表半径倍率。
     */
    static float impactRingMiddleMaxRadius = 0.78f;
    /**
     * 第三道外围尘浪的最大地表半径倍率。
     */
    static float impactRingOuterMaxRadius = 1.08f;
    /**
     * 第一道高温冲击波的持续时间，单位秒；建议保持很短。
     */
    static float impactRingInnerLife = 0.58f;
    /**
     * 第二道主压力波的持续时间，单位秒。
     */
    static float impactRingMiddleLife = 1.05f;
    /**
     * 第三道外围尘浪的持续时间，单位秒。
     */
    static float impactRingOuterLife = 1.65f;
    /**
     * 火球最大高度倍率，用于压低中心火球。
     */
    static float impactFireballHeight = 0.30f;
    /**
     * 火球不透明度倍率。
     */
    static float impactFireballOpacity = 0.82f;
    /**
     * 火球横向扩散倍率。
     */
    static float impactFireballSpread = 1f;
    /**
     * 火球开始衰减的时刻，单位秒。
     */
    static float impactFireballFadeStart = 0.28f;
    /**
     * 火球完全消失的时刻，单位秒。
     */
    static float impactFireballFadeEnd = 1.22f;
    /**
     * 命中白闪亮度倍率；设为 0 可去掉强白闪。
     */
    static float impactFlashOpacity = 1f;
    /**
     * 命中白闪范围倍率。
     */
    static float impactFlashScale = 1f;
    /**
     * 抛射碎片的横向散布倍率。
     */
    static float impactDebrisSpread = 1f;
    /**
     * 抛射碎片的抬升高度倍率。
     */
    static float impactDebrisLift = 1f;
    /**
     * 抛射碎片寿命倍率；数值越大飞得越久。
     */
    static float impactDebrisLife = 1f;
    /**
     * 地面烟浪最大高度倍率，用于让烟尘贴地扩散。
     */
    static float impactSmokeHeight = 0.23f;
    /**
     * 地面烟浪横向扩散倍率。
     */
    static float impactSmokeSpread = 0.82f;
    /**
     * 地面烟浪不透明度倍率，范围建议 0 到 1.2。
     */
    static float impactSmokeOpacity = 0.82f;
    /**
     * 地面烟团尺寸倍率。
     */
    static float impactSmokeSize = 1f;
    /**
     * 地面烟团随时间漂移的幅度倍率；设为 0 会显得更静止。
     */
    static float impactSmokeDrift = 1f;
    /**
     * 中心烟柱尺寸倍率；配合 impactColumnHeight 控制喷涌体积。
     */
    static float impactColumnSize = 1f;
    /**
     * 低空横向烟团尺寸倍率。
     */
    static float impactHorizontalSmokeSize = 1f;
    /**
     * 中心烟柱最大高度，单位为星球半径；过大就会形成明显蘑菇云。
     */
    static float impactColumnHeight = 0.055f;
    /**
     * 中心烟柱不透明度倍率；设为 0 可完全隐藏竖直烟柱。
     */
    static float impactColumnOpacity = 0.34f;
    /**
     * 贴地烟浪开始明显消散的时刻，单位秒。
     */
    static float impactSmokeFadeStart = 2.80f;
    /**
     * 贴地烟浪完全消失的时刻，单位秒；应在俯冲前结束，避免镜头进入烟体。
     */
    static float impactSmokeFadeEnd = 5.40f;
    /**
     * 沿球面铺开的烟团数量；过高会增加绘制压力。
     */
    static int impactSmokePuffCount = 72;
    /**
     * 冲击中心近距离烟团数量。
     */
    static int impactCenterSmokeCount = 20;
    /**
     * 低空横向烟团数量。
     */
    static int impactHorizontalSmokeCount = 10;
    /**
     * 冲击火球层数量。
     */
    static int impactFireballCount = 9;
    /**
     * 高速喷出的炽热碎片线条数量。
     */
    static int impactEjectaCount = 26;
    /**
     * 贴地飞散火星数量；过高会形成烟花感。
     */
    static int impactEmberCount = 28;
    /**
     * 贴地飞散火星的横向散布倍率。
     */
    static float impactEmberSpread = 1f;
    /**
     * 贴地飞散火星的抬升高度倍率。
     */
    static float impactEmberLift = 1f;
    /**
     * 焦痕辉光的不透明度倍率；设为 0 可只保留暗色焦痕。
     */
    static float impactScorchGlowOpacity = 1f;
    /**
     * 焦痕范围倍率。
     */
    static float impactScorchGlowScale = 1f;
    private static Sector sector;
    private static Planet strikePlanet;
    private static OrbitalStarship carrier;
    private static float startTime;
    private static float planetRadius;
    private static float startRadius;
    private static boolean running;
    private static boolean completionPending;
    private static boolean strikeRingHidden;

    static {
        for (int i = 0; i < vertices.length; i++) {
            vertices[i] = new Vec3();
        }
    }

    private CarrierStrike() {
    }

    static boolean begin(Sector target, Planet planet, OrbitalStarship ship) {
        if (target == null || planet == null || ship == null || target.tile == null
                || target.tile.v == null || target.tile.v.isZero()) {
            return false;
        }

        sector = target;
        strikePlanet = planet;
        carrier = ship;
        planetRadius = planet.radius;
        targetNormal.set(target.tile.v).nor();
        targetPosition.set(targetNormal).scl(planetRadius * strikeHeight);

        startPosition.set(ship.position);
        if (startPosition.isZero()) {
            startPosition.set(
                    Mathf.cos(ship.orbitAngle * Mathf.degRad),
                    Mathf.sinDeg(ship.orbitInclination),
                    Mathf.sin(ship.orbitAngle * Mathf.degRad)
            ).nor().scl(planetRadius * 1.18f);
        }
        startRadius = startPosition.len();

        stableTangent.set(targetNormal).crs(Vec3.Y);
        if (stableTangent.isZero()) {
            stableTangent.set(Vec3.X);
        }
        stableTangent.nor();
        strikeSide.set(stableTangent);
        strikeDepth.set(targetNormal).crs(strikeSide).nor();

        startTime = Time.globalTime / 60f;
        running = true;
        completionPending = false;
        return true;
    }

    static void abort() {
        restoreOrbitalRing();
        running = false;
        completionPending = false;
        sector = null;
        strikePlanet = null;
        carrier = null;
    }

    static boolean active() {
        if (!running) return false;
        if (rawElapsed() >= totalDuration) {
            running = false;
            completionPending = true;
            restoreOrbitalRing();
            return false;
        }
        return true;
    }

    static boolean consumeCompletion() {
        if (!completionPending) return false;
        completionPending = false;
        return true;
    }

    static boolean targets(Sector value) {
        return running && sector != null && sector == value;
    }

    static float elapsed() {
        return rawElapsed();
    }

    static void applyCamera(Camera3D camera, Mat3D planetTransform) {
        if (!active() || camera == null || carrier == null || strikePlanet == null) {
            return;
        }

        updatePose(carrier);
        strikePlanet.getTransform(planetTransform);
        Mat3D.prj(shipWorld.set(carrier.position), planetTransform);

        float t = rawElapsed();
        Vec3 radial = workA.set(carrier.position).nor();
        Vec3 side = workB.set(strikeSide);
        side.sub(radial, side.dot(radial));
        if (side.isZero()) {
            side.set(radial).crs(Vec3.Y);
            if (side.isZero()) side.set(radial).crs(Vec3.X);
        }
        side.nor();
        Vec3 depth = workC.set(radial).crs(side).nor();

        float envelope = Math.max(planetRadius * 0.2f,
                carrier.modelRadius * carrier.scale * planetRadius);
        float drift = Mathf.sin(t * 0.34f) * envelope * 0.035f * cameraDriftScale;
        carrier.projectLocal(emitterLocalPosition, 0f, carrier.emitterLocalY - 0.06f, 0f);

        // 星舰到位前使用位移镜头。镜头始终跟住舰体外侧，并逐步把注视点
        // 从星舰移向目标区块，保证整段移动完整可见，而不是在移动中就开始蓄力。
        float move = smoothStep(shipMoveStart, shipMoveEnd, t);
        float lookBias = Mathf.lerp(approachLookStartBias,
                approachLookEndBias, move);
        approachCamera.set(carrier.position)
                .add(radial, planetRadius * approachCameraOutward)
                .add(side, planetRadius * approachCameraSide + drift)
                .add(depth, planetRadius * approachCameraDepth);
        approachLook.set(carrier.position).lerp(targetPosition, lookBias);

        // 到位后才切换到喷口近景，再从展开机械花瓣、蓄力和波纹开始攻击表演。
        // 近景以喷口为基准，而不是以舰体包围球为基准，可以避开主体舰体。
        float open = shutterOpen(t);
        float cameraPush = 1f
                + smoothStep(shutterStart, chargeCompressionStart, t) * 0.10f;
        closeCamera.set(emitterLocalPosition)
                .add(radial, -envelope * (0.49f + open * 0.16f))
                .add(side, envelope * (0.82f + open * 0.18f) * cameraPush + drift * 0.16f)
                .add(depth, envelope * (0.54f + open * 0.14f) * cameraPush);
        closeLook.set(emitterLocalPosition)
                .add(radial, envelope * (0.20f + open * 0.065f))
                .add(side, envelope * (0.045f + open * 0.035f) + drift * 0.05f)
                .add(depth, envelope * (0.035f + open * 0.030f));

        if (t < shipMoveEnd) {
            cameraLocal.set(approachCamera);
            cameraLookLocal.set(approachLook);
        } else {
            // 到位镜头硬切，避开追拍镜头扫过舰体内部；切换发生时蓄力尚未开始。
            cameraLocal.set(closeCamera);
            cameraLookLocal.set(closeLook);
        }

        // Reference framing: the carrier stays in the upper third while the
        // beam, impact and curved planetary limb share the lower two thirds.
        // The lens sits farther around the side than the previous cut so both
        // the unfolded underside and the target remain inside one shot.
        wideCamera.set(targetNormal).scl(planetRadius * fireCameraHeight)
                .add(strikeSide, planetRadius * fireCameraSide)
                .add(strikeDepth, planetRadius * fireCameraDepth)
                .add(targetNormal, planetRadius * fireShipFramePullback);
        wideLook.set(targetNormal).scl(planetRadius * fireLookHeight)
                .add(strikeSide, planetRadius * fireLookSide)
                .add(strikeDepth, planetRadius * fireLookDepth);

        // Leave enough altitude in the descent shot for the burning impact
        // point, smoke wall and curved surface to remain on-screen. The old
        // near-surface lens eventually filled the frame with only a dark limb.
        diveCamera.set(targetNormal).scl(planetRadius * diveCameraHeight)
                .add(strikeSide, planetRadius * diveCameraSide)
                .add(strikeDepth, planetRadius * diveCameraDepth);
        // Keep the fresh crater at the optical centre for the whole descent.
        // The old look point sat above the surface and let the impact slide off
        // frame while the camera dropped.
        diveLook.set(targetNormal).scl(planetRadius * diveLookHeight)
                .add(strikeSide, planetRadius * 0.018f)
                .add(strikeDepth, planetRadius * 0.010f);

        // Hard cut on ignition. Interpolating this move swept the camera through
        // the planet ring and filled the frame with opaque beam/ring geometry.
        if (t >= fireTime) {
            cameraLocal.set(wideCamera);
            cameraLookLocal.set(wideLook);
        }

        // Lock the hurtling smoke column in the centre before moving the lens
        // down from the wide shot. The previous simultaneous interpolation let
        // the camera descend while still aiming above the fresh impact.
        float diveLookBlend = smoothStep(diveStart, diveStart + 0.34f, t);
        if (diveLookBlend > 0f) {
            cameraLookLocal.lerp(diveLook, diveLookBlend);
        }

        float dive = smoothStep(diveStart + 0.20f, diveEnd, t);
        if (dive > 0f) {
            cameraLocal.lerp(diveCamera, Interp.pow3In.apply(dive));
            // 俯冲时先沿星球外侧走一段弧线，避免镜头贴着地表烟层或舰体边缘穿过。
            float pathRadius = cameraLocal.len();
            if (pathRadius > 0.0001f) {
                float arc = planetRadius * divePathArc
                        * Mathf.sin(Mathf.clamp(dive) * Mathf.pi);
                cameraLocal.scl((pathRadius + arc) / pathRadius);
            }
        }

        float preFire = smoothStep(chargeSurgeStart, fireTime, t)
                * (1f - smoothStep(fireTime, fireTime + 0.12f, t));
        if (preFire > 0f && t < fireTime) {
            float tremor = preFire * planetRadius * (0.0018f + preFire * 0.0012f)
                    * preFireShakeScale;
            cameraLocal.add(side, Mathf.sin(t * 214f) * tremor);
            cameraLocal.add(depth, Mathf.cos(t * 187f) * tremor);
            cameraLookLocal.add(side, Mathf.sin(t * 173f + 0.4f) * tremor * 0.35f);
        }

        float impactShake = smoothStep(impactTime, impactTime + 0.004f, t)
                * (1f - smoothStep(impactTime + 0.070f,
                impactTime + impactShakeDuration, t));
        if (impactShake > 0f) {
            float kick = planetRadius * 0.155f * impactShake * impactShakeScale;
            cameraLocal.add(side, Mathf.sin(t * 147f) * kick);
            cameraLocal.add(depth, Mathf.sin(t * 211f + 1.7f) * kick * 0.76f);
            cameraLocal.add(workA.set(cameraLookWorld).sub(cameraLocal).nor(),
                    planetRadius * 0.075f * impactShake);
            cameraLookLocal.add(side, Mathf.sin(t * 113f + 0.6f) * kick * 1.44f);
            cameraLookLocal.add(depth, Mathf.cos(t * 179f + 0.2f) * kick * 0.58f);
        }

        float rebound = smoothStep(impactTime + 0.22f, impactTime + 0.36f, t)
                * (1f - smoothStep(impactTime + 0.38f, impactTime + 0.74f, t));
        if (rebound > 0f) {
            cameraLocal.add(side, Mathf.sin(t * 91f) * planetRadius * 0.0042f * rebound);
        }

        // A short impact dolly makes the hit land with weight while retaining
        // the reference wide composition. It eases back out before the descent.
        float impactPushHoldEnd = impactTime + impactPushHoldDuration;
        float impactPush = smoothStep(impactTime, impactTime + 0.055f, t)
                * (1f - smoothStep(impactPushHoldEnd,
                impactPushHoldEnd + impactPushReleaseDuration, t));
        if (impactPush > 0f) {
            cameraLocal.lerp(cameraLookLocal, impactPush * 0.135f * impactPushScale);
            cameraLookLocal.add(side, Mathf.sin(t * 47f) * planetRadius * 0.0015f
                    * impactPush * impactPushScale);
        }

        // The muzzle cone is much narrower than the carrier's wing span. Keep
        // the close lens below that cone without applying the huge hull radius.
        if (t < fireTime) {
            cameraOffset.set(cameraLocal).sub(emitterLocalPosition);
            float safeEmitterDistance = envelope * 0.195f;
            if (cameraOffset.len2() < safeEmitterDistance * safeEmitterDistance) {
                if (cameraOffset.isZero()) cameraOffset.set(side).add(radial, -1f);
                cameraOffset.nor().scl(safeEmitterDistance);
                cameraLocal.set(emitterLocalPosition).add(cameraOffset);
            }
        }
        // The close inspection lens deliberately sits below the emitter and is
        // closer than the carrier's whole-model bounding sphere. Only enforce
        // that coarse safety radius after the ignition cut, where the wide shot
        // must never pass through the superstructure.
        if (t >= fireTime) {
            cameraOffset.set(cameraLocal).sub(workA.set(carrier.position));
            float minShipDistance = envelope * cameraShipClearance;
            if (cameraOffset.len2() < minShipDistance * minShipDistance) {
                if (cameraOffset.isZero()) cameraOffset.set(side).add(radial, -1f);
                cameraOffset.nor().scl(minShipDistance);
                cameraLocal.set(carrier.position).add(cameraOffset);
            }
        }
        float minimumCameraRadius = planetRadius * diveMinimumClearance;
        if (cameraLocal.len2() < minimumCameraRadius * minimumCameraRadius) {
            cameraLocal.nor().scl(minimumCameraRadius);
        }

        Mat3D.prj(workD.set(targetNormal)
                .scl(planetRadius * (1f + impactSurfaceOffset)), planetTransform);
        impactWorld.set(workD);

        Mat3D.prj(camera.position.set(cameraLocal), planetTransform);
        Mat3D.prj(cameraLookWorld.set(cameraLookLocal), planetTransform);

        Vec3 worldNormal = Mat3D.prj(Tmp.v31.set(targetNormal), planetTransform).sub(strikePlanet.position).nor();
        Vec3 shipNormal = Tmp.v32.set(shipWorld).sub(strikePlanet.position).nor();
        Mat3D.prj(worldSurfaceForward.set(strikeDepth), planetTransform);
        worldSurfaceForward.sub(strikePlanet.position).nor();
        Vec3 up = Tmp.v33.set(shipNormal).lerp(worldSurfaceForward,
                smoothStep(diveStart + 0.35f, diveEnd - 0.2f, t)).nor();
        if (Math.abs(up.dot(cameraOffset.set(cameraLookWorld).sub(camera.position).nor())) > 0.965f) {
            up.set(worldSurfaceForward);
        }
        if (Math.abs(up.dot(cameraOffset.set(cameraLookWorld).sub(camera.position).nor())) > 0.985f) {
            up.set(cameraLookWorld).sub(camera.position).crs(worldNormal).nor();
        }
        if (up.isZero()) up.set(Vec3.Y);

        camera.up.set(up);
        camera.lookAt(cameraLookWorld);
        camera.normalizeUp();
        if (impactShake > 0f) {
            camera.up.rotate(camera.direction,
                    Mathf.sin(t * 127f + 0.35f) * 0.025f * impactShake);
            camera.normalizeUp();
        }
        camera.update();
    }

    static void drawHardware(VertexBatch3D batch, Camera3D camera, OrbitalStarship ship,
                             Mat3D planetTransform, Mat3D shipTransform) {
        if (!active() || batch == null || ship != carrier) return;

        float t = rawElapsed();
        float open = shutterOpen(t);
        updatePose(ship);

        batch.flush(Gl.triangles);
        batch.proj().set(camera.combined).mul(planetTransform).mul(shipTransform);
        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
        Gl.disable(Gl.blend);
        Gl.disable(Gl.cullFace);

        float hingeY = ship.emitterLocalY + 4.48f;
        float charge = chargeAmount(t);
        drawLocalRing(batch, ship, hingeY + 0.10f, 4.64f + open * 0.16f,
                0.34f, rgba(hullEdge, 0.98f), 36);
        drawLocalRing(batch, ship, hingeY - 0.10f, 4.36f + open * 0.43f,
                0.13f, rgba(cyan, 0.34f + charge * 0.52f), 36);
        drawLocalRing(batch, ship, ship.emitterLocalY + 1.10f,
                5.15f + open * 4.55f, 0.12f + open * 0.18f,
                rgba(petalFace, open * 0.68f), 48);
        drawLocalRing(batch, ship, ship.emitterLocalY - 0.18f,
                1.54f + open * 0.36f, 0.18f,
                rgba(hullEdge, 0.88f), 28);
        float jawRadius = Mathf.lerp(3.35f, 34.80f, open);
        float jawY = Mathf.lerp(ship.emitterLocalY + 0.22f,
                ship.emitterLocalY - 7.55f, open);
        drawLocalRing(batch, ship, jawY, jawRadius,
                0.055f + open * 0.055f, rgba(hullEdge, open * 0.64f), 48);

        for (int i = 0; i < petalCount; i++) {
            drawPetal(batch, ship, i, open);
        }

        // The luminous muzzle is part of the opaque pass so the existing bloom
        // pass catches it naturally.
        drawLocalDisk(batch, ship, 0f, ship.emitterLocalY - 0.13f, 0f,
                0.92f + open * 0.24f, rgba(cyan, 0.15f + charge * 0.42f), 24);
        drawLocalDisk(batch, ship, 0f, ship.emitterLocalY - 0.16f, 0f,
                0.32f + charge * 0.24f, rgba(white, 0.26f + charge * 0.58f), 20);
        batch.flush(Gl.triangles);

        // A second additive pass makes the unfolded mechanical rim readable
        // against the almost black underside without changing the armour fill.
        Gl.enable(Gl.blend);
        arc.graphics.Blending.additive.apply();
        Gl.depthMask(false);
        drawLocalRing(batch, ship, jawY - 0.055f, jawRadius,
                0.025f + open * 0.030f,
                rgba(cyan, open * (0.12f + charge * 0.32f)), 48);
        drawLocalRing(batch, ship, hingeY - 0.08f, 4.44f + open * 0.48f,
                0.035f + open * 0.035f,
                rgba(brightBlue, 0.18f + open * 0.38f + charge * 0.26f), 40);
        drawLocalDisk(batch, ship, 0f, ship.emitterLocalY - 0.20f, 0f,
                1.02f + charge * 0.52f,
                rgba(brightBlue, charge * 0.032f * chargeGlowScale), 30);
        batch.flush(Gl.triangles);
        Gl.depthMask(true);
    }

    static void drawEffects(VertexBatch3D batch, Camera3D camera, Planet planet,
                            Mat3D planetTransform, OrbitalStarship ship) {
        if (!active() || batch == null || ship != carrier || planet != strikePlanet) {
            return;
        }

        float t = rawElapsed();
        updatePose(ship);
        planet.getTransform(planetTransform);

        batch.flush(Gl.triangles);
        // 蓄力粒子也必须遵守深度缓冲，否则会透过舰体，形成明显的穿模光斑。
        // 所有粒子都限制在喷口下方，因此启用深度不会遮住有效的蓄力主体。
        Gl.enable(Gl.depthTest);
        Gl.depthMask(false);
        Gl.disable(Gl.cullFace);
        arc.graphics.Blending.additive.apply();
        drawChargeParticles(batch, camera, ship, planetTransform, t);
        batch.flush(Gl.triangles);

        Gl.enable(Gl.depthTest);
        batch.proj(camera.combined);
        ship.projectLocal(planetLocal, 0f, ship.emitterLocalY - 0.18f, 0f);
        Mat3D.prj(emitterWorld.set(planetLocal), planetTransform);
        Mat3D.prj(impactWorld.set(targetNormal)
                .scl(planetRadius * (1f + impactSurfaceOffset)), planetTransform);
        beamAxis.set(impactWorld).sub(emitterWorld).nor();
        beamSide.set(beamAxis).crs(Vec3.Y);
        if (beamSide.isZero()) beamSide.set(beamAxis).crs(Vec3.X);
        beamSide.nor();
        beamUp.set(beamSide).crs(beamAxis).nor();

        float beamAlpha = smoothStep(fireTime, fireTime + 0.045f, t)
                * (1f - smoothStep(beamFadeStart, beamFadeEnd, t));
        if (beamAlpha > 0f) {
            float length = smoothStep(fireTime, fireTime + beamReachDuration, t);
            // 光束终点使用独立缓存。线带、辉光和能量绳的绘制辅助函数还会
            // 使用 workA，若复用会让后续分段错误地连向世界原点。
            beamEnd.set(emitterWorld).lerp(impactWorld, length);
            float pulse = 1f + Mathf.sin(t * 61f) * beamPulse
                    + Mathf.sin(t * 27f) * beamPulse * 0.47f
                    + Mathf.sin(t * 113f + 0.8f) * beamPulse * 0.23f;
            // 激光主体保持近似等径，粗细变化只交给亮度辉光和命中端光斑。
            float beamScale = planetRadius * beamBaseRadius * beamRadiusScale * pulse;
            float outer = beamScale * 3.95f;
            float ignition = smoothStep(fireTime, fireTime + 0.12f, t)
                    * (1f - smoothStep(fireTime + 0.12f, fireTime + 0.34f, t));

            // 外层采用屏幕朝向的渐变柔光带，边缘自然淡出；仅保留内芯为
            // 圆柱网格。这样既保持整根激光等宽，也不会出现硬直矩形轮廓。
            softBeam(batch, camera, emitterWorld, beamEnd,
                    beamScale * beamSoftOuterScale,
                    rgba(blue, beamAlpha * beamSoftOuterStrength * beamOuterGlowOpacity));
            batch.flush(Gl.triangles);
            softBeam(batch, camera, emitterWorld, beamEnd,
                    beamScale * beamSoftMiddleScale,
                    rgba(brightBlue, beamAlpha * beamSoftMiddleStrength));
            batch.flush(Gl.triangles);
            softBeam(batch, camera, emitterWorld, beamEnd,
                    beamScale * beamSoftInnerScale,
                    rgba(cyan, beamAlpha * beamSoftInnerStrength));
            batch.flush(Gl.triangles);
            variableBeam(batch, emitterWorld, beamEnd,
                    beamScale * beamCoreHaloScale,
                    rgba(pale, beamAlpha * beamCoreHaloStrength), 32, 24);
            batch.flush(Gl.triangles);
            variableBeam(batch, emitterWorld, beamEnd,
                    beamScale * beamHotCoreScale,
                    rgba(white, beamAlpha * 0.58f * beamCoreOpacity), 20, 22);
            batch.flush(Gl.triangles);

            // 能量绳只围绕轴线轻微脉动，不再使用中段膨胀包络；从喷口到
            // 命中点的外轮廓因此保持等宽，只会产生细小亮度起伏。
            int outerStrandCount = Mathf.clamp(beamStrandCount, 0, 12);
            for (int i = 0; i < outerStrandCount; i++) {
                float seed = fract(i * 0.754877f + 0.13f);
                float baseAngle = i * 2.399963f
                        + t * (1.25f + seed * 0.80f) * beamStrandTwist;
                int strandSegments = Mathf.clamp(beamStrandSegments, 2, 64);
                for (int s = 0; s < strandSegments; s++) {
                    float u0 = s / (float) strandSegments;
                    float u1 = (s + 1f) / strandSegments;
                    energyStrandPoint(strandPrev, emitterWorld, beamEnd, beamSide, beamUp,
                            u0, baseAngle, outer, seed, t);
                    energyStrandPoint(strandNext, emitterWorld, beamEnd, beamSide, beamUp,
                            u1, baseAngle, outer, seed, t);
                    float shimmer = 0.94f + 0.06f * Mathf.sin(
                            u0 * 17f + t * 7f + seed * 11f);
                    ribbon(batch, camera, strandPrev, strandNext,
                            planetRadius * beamStrandWidth
                                    * (0.0022f + seed * 0.0030f) * shimmer,
                            rgba(i % 3 == 0 ? cyan : brightBlue,
                                    beamAlpha * beamStrandOpacity
                                            * (0.24f + seed * 0.32f)));
                }
            }

            // Keep a few coarse inner filaments close to the white core. They
            // move with the volume so the beam reads as contained plasma.
            int innerStrandCount = Mathf.clamp(beamInnerStrandCount, 0, 8);
            for (int i = 0; i < innerStrandCount; i++) {
                float seed = fract(i * 0.618034f + 0.31f);
                float angle = i * 2.399963f
                        + t * (0.58f + seed * 0.34f) * beamStrandTwist;
                float r = outer * (0.085f + seed * 0.080f)
                        * beamInnerStrandRadius * (1f + Mathf.sin(t * 17f + i) * 0.22f);
                Vec3 from = sparkFrom.set(emitterWorld)
                        .add(beamSide, Mathf.cos(angle) * r)
                        .add(beamUp, Mathf.sin(angle) * r);
                Vec3 to = sparkTo.set(emitterWorld).lerp(impactWorld, length)
                        .add(beamSide, Mathf.cos(angle + 0.58f + seed) * r * 0.78f)
                        .add(beamUp, Mathf.sin(angle + 0.58f + seed) * r * 0.78f);
                ribbon(batch, camera, from, to,
                        planetRadius * (0.0020f + seed * 0.0024f),
                        rgba(i % 3 == 0 ? white : cyan,
                                beamAlpha * beamInnerStrandOpacity
                                        * (0.20f + seed * 0.24f)));
            }

            // Energy bands travel down the shaft and make the beam read as a
            // sustained weapon rather than a static translucent tube.
            if (length > 0.995f) {
                int bandCount = Mathf.clamp(beamBandCount, 0, 12);
                for (int i = 0; i < bandCount; i++) {
                    float phase = fract(t * beamBandSpeed + i * 0.19f);
                    float bandAt = 0.08f + phase * 0.86f;
                    Vec3 bandCenter = workE.set(emitterWorld)
                            .lerp(impactWorld, bandAt);
                    ring(batch, bandCenter, beamSide, beamUp,
                            beamProfile(beamScale, bandAt) * 1.28f,
                            beamScale * (0.045f + (1f - phase) * 0.028f),
                            rgba(i % 2 == 0 ? white : cyan,
                                    beamAlpha * beamBandOpacity
                                            * (0.18f + (1f - phase) * 0.30f)), 38);
                }
            }

            glow(batch, camera, emitterWorld,
                    planetRadius * (0.078f + ignition * 0.045f + 0.006f * pulse),
                    rgba(brightBlue, beamAlpha * (0.24f + ignition * 0.34f)
                            * beamEndpointGlowOpacity), 36);
            glow(batch, camera, emitterWorld, planetRadius * (0.032f + ignition * 0.030f),
                    rgba(white, beamAlpha * 0.84f * beamCoreOpacity
                            * beamEndpointGlowOpacity), 22);
            glow(batch, camera, beamEnd,
                    planetRadius * (0.055f + ignition * 0.052f),
                    rgba(cyan, beamAlpha * 0.36f * beamEndpointGlowOpacity), 26);
            glow(batch, camera, beamEnd,
                    planetRadius * (0.020f + ignition * 0.026f),
                    rgba(white, beamAlpha * 0.78f * beamCoreOpacity
                            * beamEndpointGlowOpacity), 18);

            float contact = smoothStep(0.985f, 1f, length);
            if (contact > 0f) {
                float contactPulse = 1f + Mathf.sin(t * 73f) * 0.08f;
                softGlow(batch, camera, impactWorld,
                        planetRadius * 0.145f * contactPulse,
                        rgba(cyan, beamAlpha * contact * 0.24f
                                * beamEndpointGlowOpacity), transparent, 40);
                glow(batch, camera, impactWorld,
                        planetRadius * 0.105f * contactPulse,
                        rgba(brightBlue, beamAlpha * contact * 0.38f
                                * beamEndpointGlowOpacity), 34);
                glow(batch, camera, impactWorld,
                        planetRadius * 0.048f * contactPulse,
                        rgba(shockGold, beamAlpha * contact * 0.82f
                                * beamEndpointGlowOpacity), 24);
                glow(batch, camera, impactWorld,
                        planetRadius * 0.019f,
                        rgba(white, beamAlpha * contact * beamCoreOpacity
                                * beamEndpointGlowOpacity), 18);
            }
        }

        float impactAge = t - impactTime;
        if (impactAge >= 0f) {
            Vec3 worldNormal = Mat3D.prj(Tmp.v31.set(targetNormal), planetTransform)
                    .sub(planet.position).nor();
            drawImpact(batch, camera, planet, planetTransform, impactAge, worldNormal);
        }

        batch.flush(Gl.triangles);
    }

    private static void updatePose(OrbitalStarship ship) {
        float t = rawElapsed();
        updateOrbitalRing(t);
        float move = smoothStep(shipMoveStart, shipMoveEnd, t);
        attackPosition.set(startPosition).slerp(targetPosition, move);
        float currentRadius = Mathf.lerp(startRadius, planetRadius * strikeHeight, move);
        if (attackPosition.isZero()) {
            attackPosition.set(targetNormal);
        }
        attackPosition.nor().scl(currentRadius);
        attackUp.set(attackPosition).nor();

        attackForward.set(stableTangent);
        float roll = Mathf.sin(t * shipHoverRollSpeed) * shipHoverRollDegrees * Mathf.degRad;
        attackForward.rotate(attackUp, roll);
        ship.setPose(attackPosition, attackUp, attackForward, planetRadius);
    }

    private static void updateOrbitalRing(float t) {
        if (!(strikePlanet instanceof SaturnPlanet)) return;
        boolean hide = t >= orbitalRingHideTime;
        if (hide == strikeRingHidden) return;
        strikeRingHidden = hide;
        ((SaturnPlanet) strikePlanet).setOrbitalRingVisible(!hide);
    }

    private static void restoreOrbitalRing() {
        if (strikePlanet instanceof SaturnPlanet) {
            ((SaturnPlanet) strikePlanet).setOrbitalRingVisible(true);
        }
        strikeRingHidden = false;
    }

    private static void drawChargeParticles(VertexBatch3D batch, Camera3D camera,
                                            OrbitalStarship ship, Mat3D planetTransform, float t) {
        float charge = chargeAmount(t);
        if (charge <= 0.001f) return;

        float emitterY = ship.emitterLocalY;
        float muzzleY = emitterY - chargeMuzzleSafeGap;
        float wake = smoothStep(chargeWakeStart, chargeWakeEnd, t);
        float draw = smoothStep(chargeDrawStart, chargeDrawEnd, t);
        float lock = smoothStep(chargeLockStart, chargeLockEnd, t);
        float compression = smoothStep(chargeCompressionStart, fireTime, t);

        // 多层屏幕波纹使用不同相位连续向喷口收缩，断开的小段避免看起来像 UI 圆环。
        ship.projectLocal(planetLocal, 0f, muzzleY - 0.08f, 0f);
        Mat3D.prj(emitterWorld.set(planetLocal), planetTransform);
        batch.proj(camera.combined);
        int pulseRingCount = Mathf.clamp(chargePulseRingCount, 0, 10);
        for (int i = 0; i < pulseRingCount; i++) {
            float phase = fract(t / Math.max(chargeRingPeriod, 0.01f)
                    * chargePulseRingSpeed
                    * (0.92f + lock * 0.20f)
                    + (i + 0.35f) / Math.max(pulseRingCount, 1));
            float shrink = Interp.pow2In.apply(phase);
            float spacing = planetRadius * chargePulseRingSpacing
                    * (i - (pulseRingCount - 1f) * 0.5f);
            float ringRadius = Mathf.lerp(planetRadius * chargePulseRingMaxRadius,
                    planetRadius * chargePulseRingMinRadius, shrink) + spacing;
            float ringAlpha = charge * Mathf.sin(phase * Mathf.pi)
                    * 0.095f * (0.64f + lock * 0.36f)
                    * chargeRingOpacity * chargePulseRingOpacity;
            float ringThickness = planetRadius
                    * (0.0024f + (1f - phase) * 0.0042f)
                    * chargePulseRingWidth;
            billboardBrokenRing(batch, camera, emitterWorld, ringRadius,
                    ringThickness,
                    rgba(i % 3 == 0 ? pale : i % 3 == 1 ? cyan : brightBlue,
                            ringAlpha), 88, phase + i * 0.137f);

            // 每隔一层增加更宽、更淡的柔光底纹，让波纹具有能量厚度而非细线感。
            if ((i & 1) == 0) {
                billboardBrokenRing(batch, camera, emitterWorld,
                        ringRadius + planetRadius * 0.0015f,
                        ringThickness * 3.2f,
                        rgba(blue, ringAlpha * 0.20f),
                        72, phase + 0.31f + i * 0.113f);
            }
        }
        softGlow(batch, camera, emitterWorld,
                planetRadius * (chargeGlowRadius + charge * chargeGlowRadiusGrowth
                        + compression * 0.012f),
                rgba(cyan, charge * (0.12f + lock * 0.060f) * chargeGlowScale),
                transparent, 48);
        softGlow(batch, camera, emitterWorld,
                planetRadius * (chargeGlowRadius * 1.85f
                        + charge * chargeGlowRadiusGrowth * 0.72f),
                rgba(blue, charge * (0.045f + lock * 0.030f)
                        * chargeGlowScale), transparent, 40);

        // 锁定阶段只保留少量宽而低的柔光线，不再绘制硬直放射线。
        if (lock > 0.001f) {
            cameraRight.set(camera.direction).crs(camera.up);
            if (cameraRight.isZero()) cameraRight.set(Vec3.X);
            cameraRight.nor();
            cameraUp.set(cameraRight).crs(camera.direction).nor();
            int lockLines = Mathf.clamp(chargeLockLineCount, 0, 12);
            for (int i = 0; i < lockLines; i++) {
                float seed = fract(i * 0.618034f + 0.19f);
                float angle = i * Mathf.PI2 / Math.max(lockLines, 1)
                        + t * 0.10f;
                float inner = planetRadius * (0.020f + compression * 0.008f);
                float outer = planetRadius * (0.064f + seed * 0.024f)
                        * (1f - compression * 0.34f);
                sparkFrom.set(emitterWorld)
                        .add(cameraRight, Mathf.cos(angle) * outer)
                        .add(cameraUp, Mathf.sin(angle) * outer);
                sparkTo.set(emitterWorld)
                        .add(cameraRight, Mathf.cos(angle + 0.10f) * inner)
                        .add(cameraUp, Mathf.sin(angle + 0.10f) * inner);
                float width = planetRadius * 0.0012f
                        * chargeLockLineWidth;
                ribbon(batch, camera, sparkFrom, sparkTo,
                        width * 2.8f,
                        rgba(brightBlue, lock * 0.030f * chargeLockLineOpacity));
                ribbon(batch, camera, sparkFrom, sparkTo, width,
                        rgba(cyan, lock * 0.11f * chargeLockLineOpacity));
            }
        }
        batch.flush(Gl.triangles);

        batch.proj().set(camera.combined).mul(planetTransform).mul(ship.transform);

        // 本地波纹沿喷口法线分层收缩，高度略微错开，避免多层圆环重叠闪烁。
        int localPulseRingCount = Mathf.clamp(chargeLocalPulseRingCount, 0, 10);
        for (int i = 0; i < localPulseRingCount; i++) {
            float phase = fract(t / Math.max(chargeRingPeriod * 1.25f, 0.08f)
                    * chargeLocalPulseRingSpeed
                    * (0.94f + lock * 0.18f)
                    + i / Math.max(localPulseRingCount, 1f));
            float radius = Mathf.lerp(chargeLocalPulseRingMaxRadius,
                    chargeLocalPulseRingMinRadius, Interp.pow2In.apply(phase));
            float alpha = charge * Mathf.sin(phase * Mathf.pi)
                    * 0.090f * (0.66f + lock * 0.34f)
                    * chargeLocalRingOpacity * chargeLocalPulseRingOpacity;
            drawLocalRing(batch, ship,
                    muzzleY - 0.045f - i * chargeLocalPulseRingSpacing
                            - phase * 0.22f,
                    radius,
                    (0.045f + (1f - phase) * 0.095f)
                            * chargeLocalPulseRingWidth,
                    rgba(i % 3 == 0 ? pale : i % 3 == 1 ? cyan : brightBlue,
                            alpha), 72);
        }

        for (int i = 0; i < chargeParticleCount; i++) {
            float seed = fract(i * 0.618034f + 0.17f);
            float phase = fract(t * (0.48f + seed * 0.31f + lock * 0.40f) + seed);
            float inward = Interp.pow3In.apply(phase) * chargeParticleCompression
                    + phase * (1f - chargeParticleCompression);
            float radius = Mathf.lerp(
                    chargeParticleRadius * (0.92f + seed * 0.14f), 0.32f, inward);
            float spinTime = t * chargeParticleSpin;
            float angle = i * 2.399963f - phase * (2.1f + seed * 2.1f)
                    + spinTime * (0.42f + seed * 0.28f);
            float y = muzzleY - 0.08f - (1f - phase)
                    * chargeParticleDrop * (0.20f + seed * 0.80f)
                    * (1f - compression * 0.30f);
            float x = Mathf.cos(angle) * radius;
            float z = Mathf.sin(angle) * radius;
            float alpha = Mathf.sin(phase * Mathf.pi) * charge
                    * (0.18f + seed * 0.22f) * (0.58f + lock * 0.42f)
                    * chargeParticleOpacity;
            float trail = (0.18f + seed * 0.24f) * chargeParticleTrail;
            float midRadius = Math.min(chargeParticleRadius * 1.12f,
                    radius + (0.36f + seed * 0.46f) * chargeParticleTrail);
            float oldRadius = Math.min(chargeParticleRadius * 1.22f,
                    radius + (0.72f + seed * 0.84f) * chargeParticleTrail
                            + lock * 0.24f);
            float midAngle = angle + 0.035f + seed * 0.055f;
            float oldAngle = angle + 0.075f + seed * 0.105f;
            float width = (0.016f + seed * 0.030f) * chargeParticleWidth;
            Color core = i % 5 == 0 ? rgba(white, alpha)
                    : rgba(brightBlue, alpha * 0.84f);
            Color soft = rgba(cyan, alpha * 0.16f);

            localSegment(batch, ship, x, y, z,
                    Mathf.cos(midAngle) * midRadius, y - trail * 0.34f,
                    Mathf.sin(midAngle) * midRadius, width * 2.7f, soft);
            localSegment(batch, ship,
                    Mathf.cos(midAngle) * midRadius, y - trail * 0.34f,
                    Mathf.sin(midAngle) * midRadius,
                    Mathf.cos(oldAngle) * oldRadius, y - trail * 0.82f,
                    Mathf.sin(oldAngle) * oldRadius, width * 2.1f,
                    rgba(cyan, alpha * 0.10f));
            localSegment(batch, ship, x, y, z,
                    Mathf.cos(midAngle) * midRadius, y - trail * 0.34f,
                    Mathf.sin(midAngle) * midRadius, width, core);
            localSegment(batch, ship,
                    Mathf.cos(midAngle) * midRadius, y - trail * 0.34f,
                    Mathf.sin(midAngle) * midRadius,
                    Mathf.cos(oldAngle) * oldRadius, y - trail * 0.82f,
                    Mathf.sin(oldAngle) * oldRadius, width * 0.72f,
                    rgba(brightBlue, alpha * 0.52f));
        }

        // 锁定阶段使用两道低亮柔光环和四条弧形汇聚线，避免粗硬放射线。
        if (lock > 0.001f) {
            float lockPulse = 0.82f + 0.18f * Mathf.sin(t * 24f);
            drawLocalRing(batch, ship, muzzleY, 0.62f + lock * 0.16f,
                    0.055f + lock * 0.050f,
                    rgba(pale, lock * lockPulse * 0.15f * chargeLocalRingOpacity), 48);
            drawLocalRing(batch, ship, muzzleY - 0.05f, 2.28f - lock * 0.72f,
                    0.050f + lock * 0.055f,
                    rgba(cyan, lock * 0.10f * chargeLocalRingOpacity), 56);
            int feedLines = Mathf.clamp(chargeLockLineCount, 0, 8);
            for (int i = 0; i < feedLines; i++) {
                float seed = fract(i * 0.754877f + 0.31f);
                float angle = i * Mathf.PI2 / Math.max(feedLines, 1) + t * 0.11f;
                float outer = Mathf.lerp(3.20f, 1.46f, lock);
                float mid = Mathf.lerp(2.02f, 0.82f, lock);
                float inner = Mathf.lerp(1.06f, 0.42f, lock);
                float width = (0.010f + seed * 0.012f)
                        * chargeLockLineWidth;
                localSegment(batch, ship,
                        Mathf.cos(angle) * outer, muzzleY - seed * 0.14f,
                        Mathf.sin(angle) * outer,
                        Mathf.cos(angle + 0.12f) * mid, muzzleY - 0.10f,
                        Mathf.sin(angle + 0.12f) * mid, width * 2.2f,
                        rgba(brightBlue, lock * 0.025f * chargeLockLineOpacity));
                localSegment(batch, ship,
                        Mathf.cos(angle + 0.12f) * mid, muzzleY - 0.10f,
                        Mathf.sin(angle + 0.12f) * mid,
                        Mathf.cos(angle + 0.25f) * inner, muzzleY - 0.18f,
                        Mathf.sin(angle + 0.25f) * inner, width,
                        rgba(cyan, lock * 0.11f * chargeLockLineOpacity));
            }
        }

        drawLocalDisk(batch, ship, 0f, muzzleY, 0f,
                0.22f + charge * 0.18f,
                rgba(brightBlue, charge * 0.16f * chargeGlowScale), 40);
        drawLocalDisk(batch, ship, 0f, muzzleY - 0.025f, 0f,
                0.065f + charge * 0.075f,
                rgba(white, charge * 0.50f * chargeGlowScale), 32);
        drawLocalDisk(batch, ship, 0f, muzzleY - 0.05f, 0f,
                wake * (1.28f + draw * 0.38f + lock * 0.28f + compression * 0.12f),
                rgba(brightBlue, charge * (0.022f + lock * 0.026f)
                        * chargeGlowScale), 44);
    }

    private static void drawPetal(VertexBatch3D batch, OrbitalStarship ship, int index, float open) {
        float angle = index * Mathf.PI2 / petalCount;
        float half = Mathf.PI2 / petalCount * 0.43f;
        float hingeY = ship.emitterLocalY + 4.48f;
        float emitterY = ship.emitterLocalY;
        float t = rawElapsed();
        float stagger = (index % 6) * shutterPetalStagger;
        float unlock = smoothStep(shutterStart - 0.05f + stagger,
                shutterStart + 0.51f + stagger * 0.35f, t);
        float first = smoothStep(shutterStart + 0.39f + stagger,
                shutterFirstStageEnd + stagger * 0.35f, t) * 0.78f;
        float second = smoothStep(shutterSecondStageStart + stagger,
                shutterEnd + stagger * 0.35f, t) * 0.22f;
        open = Mathf.clamp(unlock * 0.022f + first + second, 0f, 1f);
        float lockSnap = smoothStep(shutterLockStart + stagger * 0.20f,
                shutterLockEnd, t);

        // Closed, the two-stage leaf hugs the original nozzle cone. Open, the
        // elbow and tip move beyond the cone radius and below the muzzle, so
        // the silhouette changes clearly instead of hiding inside the hull.
        float rootRadius = 4.72f;
        float elbowRadius = Mathf.lerp(3.44f, 17.80f, open);
        float tipRadius = Mathf.lerp(2.38f, 43.20f, open)
                + Mathf.sin(open * Mathf.pi) * 0.82f;
        float elbowY = Mathf.lerp(emitterY + 0.92f, emitterY + 0.62f, open);
        float tipY = Mathf.lerp(emitterY + 0.18f, emitterY - 9.85f, open);
        float elbowHalf = half * Mathf.lerp(0.96f, 0.80f, open);
        float tipHalf = half * Mathf.lerp(0.72f, 0.98f, open);
        float faceDrop = 0.16f + open * 0.30f;
        float shoeOpen = smoothStep(shutterSecondStageStart - 0.02f + stagger,
                shutterEnd + 0.18f + stagger * 0.35f, t);

        // Hinge shoe remains attached to the chassis while the two armour
        // leaves rotate away from it.
        drawArmorSegment(batch, ship, angle - half * 1.12f, angle + half * 1.12f,
                rootRadius - 0.06f, hingeY + 0.24f,
                rootRadius + 0.54f, hingeY - 0.29f, 0.33f,
                rgba(index % 3 == 0 ? petalFace : hullEdge, 0.99f));

        // The lock shoe visibly releases before the long leaf moves. Its
        // brighter top face and dark lower face make the first mechanical beat
        // readable even before the aperture has travelled far.
        drawArmorSegment(batch, ship, angle - half * 0.42f, angle + half * 0.42f,
                rootRadius + 0.08f, hingeY + 0.34f,
                rootRadius + 0.72f + open * 0.62f, hingeY - 0.56f - open * 0.22f,
                0.50f, rgba(lockSnap > 0f ? pale : petalFace, 0.99f));

        drawArmorSegment(batch, ship, angle - half, angle + half,
                rootRadius, hingeY, elbowRadius, elbowY, 0.34f,
                rgba(index % 2 == 0 ? petalFace : hullEdge, 0.99f));
        drawArmorSegment(batch, ship, angle - elbowHalf, angle + elbowHalf,
                elbowRadius, elbowY, tipRadius, tipY, 0.29f,
                rgba(index % 3 == 0 ? petalFace : hullEdge, 0.99f));
        // A broad distal shoe gives the aperture a clear second stage. It
        // rotates down and outward after the inner leaves have cleared the
        // nozzle, so the motion is readable even from a nearly axial angle.
        drawArmorSegment(batch, ship, angle - tipHalf * 1.08f, angle + tipHalf * 1.08f,
                tipRadius + 0.20f, tipY + 0.30f,
                tipRadius + Mathf.lerp(0.52f, 5.65f, shoeOpen),
                tipY - 0.46f - shoeOpen * 2.08f, 0.40f,
                rgba(index % 2 == 0 ? hullEdge : petalFace, 0.99f));

        // Exposed elbow knuckles bridge the two armour leaves. They remain
        // visible at the oblique underside angle and give each stage a clear
        // pivot instead of making the petals look like flat sliding plates.
        drawArmorSegment(batch, ship, angle - half * 0.33f, angle + half * 0.33f,
                elbowRadius - 0.18f, elbowY + 0.46f,
                elbowRadius + 0.78f, elbowY - 0.42f,
                0.58f, rgba(index % 2 == 0 ? pale : hullEdge, 0.99f));

        // Lower, brighter inset plates face the underside camera. The spine and
        // paired ribs give each leaf a readable mechanical hinge and taper.
        drawArmorSegment(batch, ship, angle - half * 0.67f, angle + half * 0.67f,
                rootRadius - 0.14f, hingeY - faceDrop,
                elbowRadius - 0.10f, elbowY - faceDrop, 0.10f,
                rgba(index % 3 == 0 ? white : pale, 0.92f));
        drawArmorSegment(batch, ship, angle - tipHalf * 0.77f, angle + tipHalf * 0.77f,
                elbowRadius - 0.09f, elbowY - faceDrop,
                tipRadius - 0.10f, tipY - faceDrop, 0.085f,
                rgba(index % 2 == 0 ? petalFace : hullEdge, 0.96f));

        localSegment(batch, ship,
                Mathf.cos(angle) * (rootRadius - 0.16f), hingeY - faceDrop - 0.05f,
                Mathf.sin(angle) * (rootRadius - 0.16f),
                Mathf.cos(angle) * (tipRadius + 0.22f + shoeOpen * 3.15f),
                tipY - faceDrop - 0.05f - shoeOpen * 0.72f,
                Mathf.sin(angle) * (tipRadius + 0.22f + shoeOpen * 3.15f),
                0.145f + open * 0.070f, rgba(pale, 0.98f));

        // Bright outer edges make the fully unfolded wing silhouette readable
        // against the black hull and the star field.
        for (int side = -1; side <= 1; side += 2) {
            float edgeAngle = angle + side * tipHalf * 0.94f;
            localSegment(batch, ship,
                    Mathf.cos(edgeAngle) * (elbowRadius - 0.08f), elbowY + 0.05f,
                    Mathf.sin(edgeAngle) * (elbowRadius - 0.08f),
                    Mathf.cos(edgeAngle) * (tipRadius + shoeOpen * 2.25f),
                    tipY + 0.02f - shoeOpen * 0.50f,
                    Mathf.sin(edgeAngle) * (tipRadius + shoeOpen * 2.25f),
                    0.060f + open * 0.045f, rgba(white, 0.58f + open * 0.42f));
        }

        float charge = chargeAmount(rawElapsed());
        float energyAlpha = 0.20f + open * 0.24f + charge * 0.48f;
        for (int side = -1; side <= 1; side += 2) {
            float stripAngle = angle + side * tipHalf * 0.72f;
            localSegment(batch, ship,
                    Mathf.cos(stripAngle) * (elbowRadius - 0.15f), elbowY - faceDrop - 0.075f,
                    Mathf.sin(stripAngle) * (elbowRadius - 0.15f),
                    Mathf.cos(stripAngle) * (tipRadius - 0.12f), tipY - faceDrop - 0.075f,
                    Mathf.sin(stripAngle) * (tipRadius - 0.12f),
                    0.050f + open * 0.035f, rgba(cyan, energyAlpha));
        }

        // Twin exposed actuators make the unfolding motion legible even when
        // the shot is moving and the panels are seen from below.
        for (int side = -1; side <= 1; side += 2) {
            float actuatorAngle = angle + side * half * 0.91f;
            localSegment(batch, ship,
                    Mathf.cos(actuatorAngle) * (rootRadius - 0.04f), hingeY - 0.05f,
                    Mathf.sin(actuatorAngle) * (rootRadius - 0.04f),
                    Mathf.cos(actuatorAngle) * (elbowRadius + 0.28f), elbowY + 0.06f,
                    Mathf.sin(actuatorAngle) * (elbowRadius + 0.28f),
                    0.20f, rgba(hullEdge, 0.99f));
            localSegment(batch, ship,
                    Mathf.cos(actuatorAngle) * (rootRadius + 0.015f), hingeY - 0.14f,
                    Mathf.sin(actuatorAngle) * (rootRadius + 0.015f),
                    Mathf.cos(actuatorAngle) * (elbowRadius + 0.28f), elbowY - 0.05f,
                    Mathf.sin(actuatorAngle) * (elbowRadius + 0.28f),
                    0.075f, rgba(cyan, 0.36f + open * 0.58f + lockSnap * 0.32f));
        }

        // A bright transverse jaw closes the open silhouette against the dark
        // hull, so every unfolded leaf reads as a distinct mechanical part.
        localSegment(batch, ship,
                Mathf.cos(angle - tipHalf * 0.90f) * (tipRadius - 0.20f), tipY + 0.15f,
                Mathf.sin(angle - tipHalf * 0.90f) * (tipRadius - 0.20f),
                Mathf.cos(angle + tipHalf * 0.90f) * (tipRadius - 0.20f), tipY + 0.15f,
                Mathf.sin(angle + tipHalf * 0.90f) * (tipRadius - 0.20f),
                0.115f + open * 0.055f, rgba(white, open * 0.94f));
    }

    private static void drawArmorSegment(VertexBatch3D batch, OrbitalStarship ship,
                                         float angle0, float angle1,
                                         float radius0, float y0,
                                         float radius1, float y1,
                                         float thickness, Color color) {
        Vec3 a = vertices[0], b = vertices[1], c = vertices[2], d = vertices[3];
        Vec3 e = vertices[4], f = vertices[5], g = vertices[6], h = vertices[7];

        localPoint(ship, a, Mathf.cos(angle0) * radius0, y0, Mathf.sin(angle0) * radius0);
        localPoint(ship, b, Mathf.cos(angle1) * radius0, y0, Mathf.sin(angle1) * radius0);
        localPoint(ship, c, Mathf.cos(angle1) * radius1, y1, Mathf.sin(angle1) * radius1);
        localPoint(ship, d, Mathf.cos(angle0) * radius1, y1, Mathf.sin(angle0) * radius1);
        localPoint(ship, e, Mathf.cos(angle0) * radius0, y0 - thickness,
                Mathf.sin(angle0) * radius0);
        localPoint(ship, f, Mathf.cos(angle1) * radius0, y0 - thickness,
                Mathf.sin(angle1) * radius0);
        localPoint(ship, g, Mathf.cos(angle1) * radius1, y1 - thickness,
                Mathf.sin(angle1) * radius1);
        localPoint(ship, h, Mathf.cos(angle0) * radius1, y1 - thickness,
                Mathf.sin(angle0) * radius1);

        batch.quad(a, d, c, b, color);
        batch.quad(e, f, g, h, rgba(color, color.a * 0.84f));
        batch.quad(a, e, h, d, rgba(hullEdge, color.a * 0.78f));
        batch.quad(b, c, g, f, rgba(hull, color.a * 0.90f));
        batch.quad(a, b, f, e, rgba(hullEdge, color.a * 0.72f));
        batch.quad(d, h, g, c, rgba(hullEdge, color.a * 0.86f));
    }

    private static void drawExplosion(VertexBatch3D batch, Camera3D camera, Planet planet,
                                      Mat3D planetTransform, float age, Vec3 worldNormal) {
        surfaceSide.set(worldNormal).crs(Vec3.Y);
        if (surfaceSide.isZero()) surfaceSide.set(Vec3.X).crs(worldNormal);
        surfaceSide.nor();
        surfaceForward.set(worldNormal).crs(surfaceSide).nor();

        // The contact is a hard, compact hit. Keep the hottest pixels on the
        // surface and let the smoke and pressure front carry the scale.
        float burst = smoothStep(0f, 0.008f, age)
                * (1f - smoothStep(0.14f, 0.78f, age));
        float hitFlash = smoothStep(0f, 0.006f, age)
                * (1f - smoothStep(0.025f, 0.13f, age));
        float coreRadius = planetRadius * (0.006f + Math.min(age, 0.72f) * 0.013f);
        glow(batch, camera, impactWorld, coreRadius * 3.2f,
                rgba(brightBlue, burst * 0.12f), 34);
        glow(batch, camera, impactWorld, coreRadius * 1.55f,
                rgba(cyan, burst * 0.50f), 28);
        glow(batch, camera, impactWorld, coreRadius * 0.70f,
                rgba(white, burst * 0.98f), 22);
        glow(batch, camera, impactWorld, planetRadius * (0.012f + hitFlash * 0.023f),
                rgba(white, hitFlash * 0.88f), 24);
        glow(batch, camera, impactWorld, planetRadius * (0.018f + hitFlash * 0.028f),
                rgba(ember, hitFlash * 0.40f), 26);

        Vec3 lift = workA.set(worldNormal).scl(planetRadius * 0.006f);
        Vec3 ringCenter = explosionCenter.set(impactWorld).add(lift);

        // A short white pressure cap and two broken surface fronts read as one
        // physical blow instead of unrelated neon rings.
        float capLife = 1f - smoothStep(0.04f, 0.28f, age);
        if (capLife > 0f) {
            billboardRing(batch, camera, ringCenter,
                    planetRadius * (0.030f + Interp.pow2Out.apply(Math.min(age / 0.25f, 1f)) * 0.090f),
                    planetRadius * (0.008f - age * 0.014f),
                    rgba(white, capLife * 0.72f), 44);
            billboardRing(batch, camera, ringCenter,
                    planetRadius * (0.050f + Math.min(age, 0.30f) * 0.32f),
                    planetRadius * 0.0042f, rgba(cyan, capLife * 0.36f), 48);
        }

        blastRing(batch, ringCenter, surfaceSide, surfaceForward,
                age, 0.003f, 0.34f, 0.105f, 0.46f, 0.0045f,
                white, 72, 0.11f);
        blastRing(batch, ringCenter, surfaceSide, surfaceForward,
                age, 0.016f, 0.58f, 0.19f, 0.58f, 0.0042f,
                cyan, 92, 0.37f);
        blastRing(batch, ringCenter, surfaceSide, surfaceForward,
                age, 0.075f, 0.90f, 0.30f, 0.76f, 0.0028f,
                brightBlue, 96, 0.73f);

        // The beam continues as a short white-hot ejection column for the first
        // instant, then collapses into glowing vapor.
        float plume = smoothStep(0f, 0.012f, age)
                * (1f - smoothStep(0.32f, 0.92f, age));
        plumeEnd.set(ringCenter).add(worldNormal,
                planetRadius * (0.014f + Interp.pow2Out.apply(Mathf.clamp(age / 0.72f)) * 0.095f));
        beam(batch, ringCenter, plumeEnd,
                planetRadius * (0.013f + 0.0045f * Mathf.sin(age * 23f)),
                rgba(brightBlue, plume * 0.20f), 16);
        beam(batch, ringCenter, plumeEnd, planetRadius * 0.0062f,
                rgba(white, plume * 0.86f), 12);

        // Impact debris is a small number of compact hot fragments. Long
        // screen-facing spokes read as a firework and destroy the sense of a
        // heavy weapon striking a solid surface.
        for (int i = 0; i < debrisCount; i++) {
            float seed = fract(i * 0.618034f + 0.29f);
            float life = Mathf.clamp(age / (0.42f + seed * 1.55f));
            if (life >= 1f) continue;

            float angle = i * 2.399963f + seed * 2f;
            float horizontal = planetRadius * (0.018f
                    + Interp.pow2Out.apply(life) * (0.10f + seed * 0.22f));
            float liftAmount = planetRadius * Mathf.sin(life * Mathf.pi)
                    * (0.022f + seed * 0.095f);
            Vec3 from = sparkFrom.set(ringCenter)
                    .add(surfaceSide, Mathf.cos(angle) * horizontal)
                    .add(surfaceForward, Mathf.sin(angle) * horizontal)
                    .add(worldNormal, liftAmount);
            Vec3 dir = sparkDirection.set(surfaceSide).scl(Mathf.cos(angle))
                    .add(workE.set(surfaceForward).scl(Mathf.sin(angle)))
                    .add(workF.set(worldNormal).scl(0.38f + seed * 0.48f))
                    .nor();
            float pointRadius = planetRadius * (0.0015f + seed * 0.0018f)
                    * (1f - life * 0.62f);
            float debrisAlpha = (1f - life) * (0.30f + seed * 0.48f);
            glow(batch, camera, from, pointRadius * 2.6f,
                    rgba(i % 5 == 0 ? brightBlue : cyan, debrisAlpha * 0.18f), 10);
            glow(batch, camera, from, pointRadius,
                    rgba(i % 6 == 0 ? white : i % 4 == 0 ? ember : pale,
                            debrisAlpha * 0.82f), 8);

            if (i % 3 == 0) {
                float length = planetRadius * (0.003f + seed * 0.007f) * (1f - life);
                Vec3 to = sparkTo.set(from).add(dir, length);
                ribbon(batch, camera, from, to, pointRadius * 0.62f,
                        rgba(cyan, debrisAlpha * 0.32f));
            }
        }

        // Commit the additive pass before smoke changes the blend mode. Without
        // this flush the grey puffs and hot core are submitted as one giant
        // translucent card, which was the source of the unpleasant blue-grey
        // flower in earlier captures.
        batch.flush(Gl.triangles);
        arc.graphics.Blending.normal.apply();

        // A dark, broken scorch ring anchors the blast to the planet instead of
        // letting the light rings float above the surface.
        float scorchLife = smoothStep(0.005f, 0.055f, age)
                * (1f - smoothStep(2.6f, 5.2f, age));
        if (scorchLife > 0f) {
            blastRing(batch, ringCenter, surfaceSide, surfaceForward,
                    age, 0.0f, 1.1f, 0.132f, 0.022f, 0.43f,
                    rgba(smoke, scorchLife * 0.44f), 72, 0.18f);
            blastRing(batch, ringCenter, surfaceSide, surfaceForward,
                    age, 0.015f, 0.82f, 0.078f, 0.015f, 0.36f,
                    rgba(ember, scorchLife * 0.16f), 58, 0.51f);
        }

        // Coarse low puffs spread along the surface while a tighter central
        // column rolls upward under its own pressure. Fewer, larger cards avoid
        // the dotted particle-cloud look.
        float smokeLife = smoothStep(0.035f, 0.20f, age)
                * (1f - smoothStep(impactSmokeFadeStart,
                impactSmokeFadeEnd, age));
        if (smokeLife > 0f) {
            for (int i = 0; i < 32; i++) {
                float seed = fract(i * 0.381966f + 0.23f);
                float delay = seed * 0.24f;
                float local = Mathf.clamp((age - delay) / (1.65f + seed * 1.55f));
                if (local <= 0f || local >= 1f) continue;

                float angle = i * 2.399963f + seed * 1.9f;
                float spread = planetRadius * Interp.pow2Out.apply(local)
                        * (0.10f + seed * 0.34f);
                float rise = planetRadius * Mathf.sin(Mathf.clamp(local * 1.16f) * Mathf.pi * 0.68f)
                        * (0.018f + seed * 0.085f);
                Vec3 puff = sparkFrom.set(ringCenter)
                        .add(surfaceSide, Mathf.cos(angle) * spread)
                        .add(surfaceForward, Mathf.sin(angle) * spread * 0.72f)
                        .add(worldNormal, planetRadius * 0.007f + rise);
                float radius = planetRadius * (0.022f + seed * 0.032f)
                        * (0.78f + local * 0.86f);
                float alpha = smokeLife * Mathf.sin(local * Mathf.pi)
                        * (0.13f + seed * 0.14f);
                Color inner = i % 6 == 0
                        ? rgba(smokeLight, alpha * 1.10f) : rgba(smoke, alpha);
                softGlow(batch, camera, puff, radius, inner, transparent, 12);
            }

            for (int i = 0; i < 10; i++) {
                float seed = fract(i * 0.754877f + 0.12f);
                float local = Mathf.clamp((age - 0.075f - seed * 0.11f)
                        / (1.45f + seed * 0.95f));
                if (local <= 0f || local >= 1f) continue;

                float angle = i * Mathf.PI2 / 10f + seed * 0.62f;
                float spread = planetRadius * local * (0.012f + seed * 0.045f);
                Vec3 puff = sparkFrom.set(ringCenter)
                        .add(surfaceSide, Mathf.cos(angle) * spread)
                        .add(surfaceForward, Mathf.sin(angle) * spread)
                        .add(worldNormal, planetRadius * (0.018f
                                + Interp.pow2Out.apply(local) * (0.17f + seed * 0.055f)));
                float radius = planetRadius * (0.020f + seed * 0.025f)
                        * (0.82f + local * 0.78f);
                float alpha = smokeLife * Mathf.sin(local * Mathf.pi)
                        * (0.10f + seed * 0.13f);
                Color inner = i % 3 == 0
                        ? rgba(smokeLight, alpha * 1.16f) : rgba(smoke, alpha);
                softGlow(batch, camera, puff, radius, inner, transparent, 12);
            }

        }
        batch.flush(Gl.triangles);
        arc.graphics.Blending.additive.apply();

        // Warm embers are points of metal and molten dust, not ribbons. They
        // punch through the smoke without rebuilding the firework silhouette.
        float emberLife = smoothStep(0.02f, 0.08f, age)
                * (1f - smoothStep(0.54f, 1.72f, age));
        if (emberLife > 0f) {
            for (int i = 0; i < 18; i++) {
                float seed = fract(i * 0.754877f + 0.41f);
                float angle = i * 2.399963f + seed;
                float reach = planetRadius * (0.025f + seed * 0.12f);
                float rise = planetRadius * Mathf.sin(Math.min(age, 1.5f) * 2.3f)
                        * (0.018f + seed * 0.030f);
                Vec3 emberPoint = sparkFrom.set(ringCenter)
                        .add(surfaceSide, Mathf.cos(angle) * reach * 0.55f)
                        .add(surfaceForward, Mathf.sin(angle) * reach * 0.55f)
                        .add(worldNormal, planetRadius * (0.012f + seed * 0.035f) + rise);
                float radius = planetRadius * (0.0018f + seed * 0.0018f);
                glow(batch, camera, emberPoint, radius * 2.2f,
                        rgba(ember, emberLife * (0.14f + seed * 0.12f)), 8);
                glow(batch, camera, emberPoint, radius,
                        rgba(i % 4 == 0 ? white : ember,
                                emberLife * (0.46f + seed * 0.42f)), 8);
            }
        }

        float contact = smoothStep(0.02f, 0.10f, age)
                * (1f - smoothStep(1.35f, 3.15f, age));
        glow(batch, camera, ringCenter, planetRadius * (0.015f + 0.010f * Math.min(age, 1f)),
                rgba(cyan, contact * 0.19f), 22);
        glow(batch, camera, ringCenter, planetRadius * (0.006f + 0.004f * Math.min(age, 0.8f)),
                rgba(white, contact * 0.42f), 16);
        batch.flush(Gl.triangles);
    }

    private static void drawImpact(VertexBatch3D batch, Camera3D camera, Planet planet,
                                   Mat3D planetTransform, float age, Vec3 worldNormal) {
        surfaceSide.set(worldNormal).crs(Vec3.Y);
        if (surfaceSide.isZero()) surfaceSide.set(Vec3.X).crs(worldNormal);
        surfaceSide.nor();
        surfaceForward.set(worldNormal).crs(surfaceSide).nor();

        // The first strike is deliberately broad enough to register in the
        // wide shot. After the white contact flash, the expanding dust wall and
        // travelling pressure front carry the scale of the impact.
        float hit = smoothStep(0f, 0.003f, age)
                * (1f - smoothStep(0.055f, 0.52f, age));
        float contactFlash = smoothStep(0f, 0.002f, age)
                * (1f - smoothStep(0.030f, 0.24f, age));
        float afterglow = smoothStep(0f, 0.015f, age)
                * (1f - smoothStep(0.48f, 1.85f, age));
        float coreRadius = planetRadius * (0.0095f + Math.min(age, 0.92f) * 0.018f)
                * impactFlashScale;
        float impactLobe = smoothStep(0f, 0.006f, age)
                * (1f - smoothStep(0.16f, 1.18f, age));
        softGlow(batch, camera, impactWorld,
                planetRadius * (0.105f + Math.min(age, 0.85f) * 0.24f),
                rgba(brightBlue, impactLobe * 0.090f), transparent, 42);
        softGlow(batch, camera, impactWorld,
                planetRadius * (0.038f + Math.min(age, 0.65f) * 0.095f),
                rgba(shockGold, impactLobe * 0.120f), transparent, 34);
        glow(batch, camera, impactWorld, coreRadius * 6.2f,
                rgba(brightBlue, (hit * 0.30f + afterglow * 0.055f)
                        * impactFlashOpacity), 42);
        glow(batch, camera, impactWorld, coreRadius * 3.30f,
                rgba(shockGold, (hit * 0.62f + afterglow * 0.075f)
                        * impactFlashOpacity), 38);
        glow(batch, camera, impactWorld, coreRadius * 1.55f,
                rgba(ember, (hit * 0.78f + afterglow * 0.12f)
                        * impactFlashOpacity), 32);
        glow(batch, camera, impactWorld, coreRadius * 0.62f,
                rgba(white, (hit + afterglow * 0.20f) * impactFlashOpacity), 24);
        glow(batch, camera, impactWorld, planetRadius * (0.026f + hit * 0.036f),
                rgba(white, hit * 0.86f * impactFlashOpacity), 28);
        glow(batch, camera, impactWorld, planetRadius * (0.050f + hit * 0.054f),
                rgba(cyan, hit * 0.38f * impactFlashOpacity), 34);
        softGlow(batch, camera, impactWorld,
                planetRadius * (0.105f + Math.min(age, 0.32f) * 0.42f)
                        * impactFlashScale,
                rgba(white, contactFlash * 0.42f * impactFlashOpacity),
                transparent, 44);

        Vec3 lift = workA.set(worldNormal).scl(planetRadius * impactRingLift);
        Vec3 ringCenter = explosionCenter.set(impactWorld).add(lift);

        // Several irregular, overlapping fire lobes make the first contact
        // read as a volumetric blast instead of a flat circular glow.
        float fireballLife = smoothStep(0f, 0.014f, age)
                * (1f - smoothStep(impactFireballFadeStart, impactFireballFadeEnd, age));
        if (fireballLife > 0f) {
            int fireballCount = Mathf.clamp(impactFireballCount, 0, 24);
            for (int i = 0; i < fireballCount; i++) {
                float seed = fract(i * 0.618034f + 0.17f);
                float seed2 = fract(i * 0.754877f + 0.43f);
                float angle = i * 2.399963f + seed * 1.6f;
                float outward = planetRadius
                        * (0.012f + smoothStep(0f, 0.55f, age)
                        * (0.020f + seed * 0.075f)) * impactFireballSpread;
                float height = planetRadius
                        * (0.018f + smoothStep(0f, 0.68f, age)
                        * (0.018f + seed2 * 0.105f)) * impactFireballHeight;
                Vec3 lobe = sparkFrom.set(ringCenter)
                        .add(surfaceSide, Mathf.cos(angle) * outward)
                        .add(surfaceForward, Mathf.sin(angle) * outward)
                        .add(worldNormal, height);
                float size = planetRadius * (0.062f + seed * 0.062f)
                        * (0.78f + smoothStep(0f, 0.72f, age) * 1.92f);
                float alpha = fireballLife * (0.28f + seed2 * 0.34f)
                        * impactFireballOpacity;
                softGlow(batch, camera, lobe, size,
                        rgba(i % 3 == 0 ? pale : i % 2 == 0 ? ember : white,
                                alpha * 1.12f),
                        transparent, 18);
            }
        }

        // Uneven pressure fronts carry the scale. Screen-facing complete
        // circles were deliberately removed because they read as UI graphics
        // rather than a blast wrapping over the curved surface.
        pressureRing(batch, ringCenter, worldNormal, surfaceSide, surfaceForward, age,
                0.001f, impactRingInnerLife, 0.045f,
                impactRingInnerMaxRadius * impactRingRadius, 0.072f,
                rgba(shockGold, 0.54f), 72, 0.17f);
        pressureRing(batch, ringCenter, worldNormal, surfaceSide, surfaceForward, age,
                0.020f, impactRingMiddleLife, 0.060f,
                impactRingMiddleMaxRadius * impactRingRadius, 0.066f,
                rgba(smokeLight, 0.25f), 68, 0.53f);
        pressureRing(batch, ringCenter, worldNormal, surfaceSide, surfaceForward, age,
                0.075f, impactRingOuterLife, 0.095f,
                impactRingOuterMaxRadius * impactRingRadius, 0.052f,
                rgba(smokeWarm, 0.16f), 64, 0.81f);

        // The beam terminates in a short ejection column instead of extending
        // through the surface as a second full-length beam.
        float plume = smoothStep(0f, 0.008f, age)
                * (1f - smoothStep(0.22f, 0.74f, age));
        plumeEnd.set(ringCenter).add(worldNormal,
                planetRadius * (0.014f
                        + Interp.pow2Out.apply(Mathf.clamp(age / 0.74f))
                        * impactColumnHeight * 0.42f));
        beam(batch, ringCenter, plumeEnd,
                planetRadius * (0.0135f + 0.0042f * Mathf.sin(age * 23f)),
                rgba(cyan, plume * 0.24f), 18);
        beam(batch, ringCenter, plumeEnd, planetRadius * 0.0058f,
                rgba(white, plume * 0.86f), 12);

        // Only a handful of unequal ballistic fragments leave the contact.
        // There must never be enough evenly-spaced spokes to read as fireworks.
        for (int i = 0; i < debrisCount; i++) {
            float seed = fract(i * 0.618034f + 0.29f);
            float life = Mathf.clamp(age
                    / ((0.30f + seed * 0.92f) * Math.max(impactDebrisLife, 0.01f)));
            if (life >= 1f) continue;

            float angle = i * 2.399963f + seed * 2f;
            float horizontal = planetRadius * (0.010f
                    + Interp.pow2Out.apply(life) * (0.045f + seed * 0.105f))
                    * impactDebrisSpread;
            float liftAmount = planetRadius * Mathf.sin(life * Mathf.pi)
                    * (0.010f + seed * 0.040f) * impactDebrisLift;
            Vec3 from = sparkFrom.set(ringCenter)
                    .add(surfaceSide, Mathf.cos(angle) * horizontal)
                    .add(surfaceForward, Mathf.sin(angle) * horizontal)
                    .add(worldNormal, liftAmount);
            Vec3 dir = sparkDirection.set(surfaceSide).scl(Mathf.cos(angle))
                    .add(workE.set(surfaceForward).scl(Mathf.sin(angle)))
                    .add(workF.set(worldNormal).scl(0.38f + seed * 0.48f))
                    .nor();
            float pointRadius = planetRadius * (0.0015f + seed * 0.0018f)
                    * (1f - life * 0.62f);
            float debrisAlpha = (1f - life) * (0.30f + seed * 0.48f);
            glow(batch, camera, from, pointRadius * 2.6f,
                    rgba(i % 5 == 0 ? brightBlue : ember, debrisAlpha * 0.14f), 10);
            glow(batch, camera, from, pointRadius,
                    rgba(i % 6 == 0 ? white : i % 4 == 0 ? ember : pale,
                            debrisAlpha * 0.82f), 8);

            if (i % 4 == 0) {
                float length = planetRadius * (0.002f + seed * 0.004f) * (1f - life);
                Vec3 to = sparkTo.set(from).add(dir, length);
                ribbon(batch, camera, from, to, pointRadius * 0.62f,
                        rgba(ember, debrisAlpha * 0.22f));
            }
        }

        // High-velocity ejecta is the percussive first read on the planet.
        // Broad blue flame shreds and shorter orange sparks share the same
        // contact instead of forming a symmetrical ring graphic.
        float ejectaLife = smoothStep(0f, 0.005f, age)
                * (1f - smoothStep(0.11f, 0.72f, age));
        if (ejectaLife > 0f) {
            int ejectaCount = Mathf.clamp(impactEjectaCount, 0, 64);
            for (int i = 0; i < ejectaCount; i++) {
                float seed = fract(i * 0.618034f + 0.11f);
                float angle = i * 2.399963f + seed * 1.4f;
                float length = planetRadius * (0.045f + seed * 0.125f)
                        * (0.55f + smoothStep(0f, 0.12f, age) * 0.70f);
                Vec3 from = sparkFrom.set(ringCenter)
                        .add(surfaceSide, Mathf.cos(angle) * planetRadius * 0.006f)
                        .add(surfaceForward, Mathf.sin(angle) * planetRadius * 0.006f)
                        .add(worldNormal, planetRadius * (0.004f + seed * 0.005f));
                Vec3 to = sparkTo.set(from)
                        .add(surfaceSide, Mathf.cos(angle) * length)
                        .add(surfaceForward, Mathf.sin(angle) * length * 0.72f)
                        .add(worldNormal, planetRadius * (0.012f + seed * 0.046f));
                ribbon(batch, camera, from, to,
                        planetRadius * (0.0016f + seed * 0.0038f) * ejectaLife,
                        rgba(i % 5 == 0 ? white : i % 3 == 0 ? ember : brightBlue,
                                ejectaLife * (0.18f + seed * 0.34f)));
            }
        }

        batch.flush(Gl.triangles);
        arc.graphics.Blending.normal.apply();

        // A broad, continuous scorch disc anchors the light effects to the
        // planet. It reads as displaced regolith, not as a graphic outline.
        float scorchLife = smoothStep(0.004f, 0.040f, age)
                * (1f - smoothStep(3.4f, 6.2f, age));
        if (scorchLife > 0f) {
            softGlow(batch, camera, ringCenter,
                    planetRadius * (0.045f + Math.min(age, 2.4f) * 0.055f)
                            * impactScorchGlowScale,
                    rgba(smoke, scorchLife * 0.40f * impactScorchGlowOpacity),
                    transparent, 32);
            pressureRing(batch, ringCenter, worldNormal, surfaceSide, surfaceForward, age,
                    -0.01f, 9.0f, 0.040f, 0.14f, 0.030f,
                    rgba(smoke, scorchLife * 0.30f * impactScorchGlowOpacity),
                    44, 0.34f);
        }

        // The ground-hugging dust wall is intentionally dense. Overlapping
        // volumes create a continuous expanding front rather than dotted puffs.
        float smokeLife = smoothStep(0.018f, 0.085f, age)
                * (1f - smoothStep(impactSmokeFadeStart, impactSmokeFadeEnd, age));
        if (smokeLife > 0f) {
            // Regolith volumes grow from the impact point toward the camera.
            // 深度测试保持开启，烟浪只能沿可见地表抬起，不能透过星球形成
            // 整屏灰雾；高度倍率同时把烟尘压在球面附近。
            int surfacePuffCount = Mathf.clamp(impactSmokePuffCount, 0, 180);
            for (int i = 0; i < surfacePuffCount; i++) {
                float seed = fract(i * 0.381966f + 0.23f);
                float delay = seed * 0.055f;
                float local = Mathf.clamp((age - delay) / (1.85f + seed * 1.75f));
                if (local <= 0f || local >= 1f) continue;

                float angle = i * Mathf.PI2 / Math.max(surfacePuffCount, 1)
                        + Mathf.sin(i * 2.71f) * 0.025f
                        + Mathf.sin(age * 1.15f + seed * 8f) * 0.040f * impactSmokeDrift;
                float spread = planetRadius * Interp.pow3Out.apply(local)
                        * (0.135f + seed * 0.66f) * impactSmokeSpread;
                float rise = planetRadius * Mathf.sin(Mathf.clamp(local * 1.18f) * Mathf.pi * 0.72f)
                        * (0.026f + seed * 0.115f) * impactSmokeHeight;
                float theta = spread / planetRadius;
                float sin = Mathf.sin(theta);
                sparkDirection.set(worldNormal).scl(Mathf.cos(theta))
                        .add(workE.set(surfaceSide).scl(Mathf.cos(angle) * sin))
                        .add(workF.set(surfaceForward).scl(Mathf.sin(angle) * sin * 0.82f))
                        .nor();
                Vec3 puff = sparkFrom.set(planet.position)
                        .add(sparkDirection, planetRadius * 1.007f + rise);
                float radius = planetRadius * (0.056f + seed * 0.052f)
                        * (0.96f + local * 1.70f) * impactSmokeSize;
                float alpha = smokeLife * Mathf.sin(Math.min(local * 1.28f, 1f) * Mathf.pi)
                        * (0.305f + seed * 0.250f) * impactSmokeOpacity;
                Color inner = i % 7 == 0
                        ? rgba(smokeLight, alpha * 1.22f)
                        : i % 4 == 0 ? rgba(smokeWarm, alpha * 1.14f) : rgba(smoke, alpha);
                softGlow(batch, camera, puff, radius, inner, transparent, 14);
            }

            // 中心烟柱只保留很低的喷涌，不再形成高于镜头视线的高蘑菇云。
            int columnPuffCount = Mathf.clamp(impactCenterSmokeCount, 0, 64);
            for (int i = 0; i < columnPuffCount; i++) {
                float seed = fract(i * 0.754877f + 0.12f);
                float local = Mathf.clamp((age - 0.035f - seed * 0.13f)
                        / (1.65f + seed * 1.10f));
                if (local <= 0f || local >= 1f) continue;

                float angle = i * Mathf.PI2 / Math.max(columnPuffCount, 1)
                        + seed * 0.62f;
                float spread = planetRadius * local * (0.022f + seed * 0.078f);
                float theta = spread / planetRadius;
                float sin = Mathf.sin(theta);
                sparkDirection.set(worldNormal).scl(Mathf.cos(theta))
                        .add(workE.set(surfaceSide).scl(Mathf.cos(angle) * sin))
                        .add(workF.set(surfaceForward).scl(Mathf.sin(angle) * sin))
                        .nor();
                Vec3 puff = sparkFrom.set(planet.position)
                        .add(sparkDirection, planetRadius * (1.007f
                                + Interp.pow2Out.apply(local)
                                * impactColumnHeight * (0.58f + seed * 0.42f)));
                float radius = planetRadius * (0.052f + seed * 0.058f)
                        * (0.92f + local * 1.38f) * impactColumnSize;
                float alpha = smokeLife * Mathf.sin(local * Mathf.pi)
                        * (0.275f + seed * 0.255f)
                        * impactSmokeOpacity * impactColumnOpacity;
                Color inner = i % 3 == 0
                        ? rgba(smokeLight, alpha * 1.26f)
                        : i % 4 == 0 ? rgba(smokeWarm, alpha * 1.12f) : rgba(smoke, alpha);
                softGlow(batch, camera, puff, radius, inner, transparent, 14);
            }

            // 用少量低空横向烟团代替蘑菇帽，让烟尘继续贴着球面铺开。
            int horizontalPuffCount = Mathf.clamp(impactHorizontalSmokeCount, 0, 40);
            for (int i = 0; i < horizontalPuffCount; i++) {
                float seed = fract(i * 0.414213f + 0.37f);
                float local = Mathf.clamp((age - 0.22f - seed * 0.16f)
                        / (1.35f + seed * 0.95f));
                if (local <= 0f || local >= 1f) continue;

                float angle = i * Mathf.PI2 / Math.max(horizontalPuffCount, 1)
                        + seed * 0.83f
                        + Mathf.sin(age * 1.45f + seed * 11f) * 0.055f * impactSmokeDrift;
                float spread = planetRadius * Interp.pow2Out.apply(local)
                        * (0.085f + seed * 0.220f) * impactSmokeSpread;
                float theta = spread / planetRadius;
                float sin = Mathf.sin(theta);
                sparkDirection.set(worldNormal).scl(Mathf.cos(theta))
                        .add(workE.set(surfaceSide).scl(Mathf.cos(angle) * sin))
                        .add(workF.set(surfaceForward).scl(Mathf.sin(angle) * sin))
                        .nor();
                float lowRise = planetRadius * impactSmokeHeight
                        * (0.04f + local * (0.09f + seed * 0.06f))
                        * impactSmokeDrift;
                Vec3 puff = sparkFrom.set(planet.position)
                        .add(sparkDirection, planetRadius * 1.007f + lowRise);
                float radius = planetRadius * (0.055f + seed * 0.055f)
                        * (0.90f + local * 1.05f) * impactHorizontalSmokeSize;
                float alpha = smokeLife * Mathf.sin(local * Mathf.pi)
                        * (0.18f + seed * 0.17f) * impactSmokeOpacity;
                Color inner = i % 3 == 0
                        ? rgba(smokeLight, alpha * 1.16f)
                        : i % 4 == 0 ? rgba(smokeWarm, alpha) : rgba(smoke, alpha * 0.92f);
                softGlow(batch, camera, puff, radius, inner, transparent, 14);
            }
        }
        batch.flush(Gl.triangles);
        Gl.enable(Gl.depthTest);
        arc.graphics.Blending.additive.apply();

        // Molten points punch through the dust without rebuilding a radial
        // firework silhouette.
        float emberLife = smoothStep(0.02f, 0.08f, age)
                * (1f - smoothStep(0.62f, 2.10f, age));
        if (emberLife > 0f) {
            int emberCount = Mathf.clamp(impactEmberCount, 0, 64);
            for (int i = 0; i < emberCount; i++) {
                float seed = fract(i * 0.754877f + 0.41f);
                float angle = i * 2.399963f + seed;
                float reach = planetRadius * (0.025f + seed * 0.105f)
                        * impactEmberSpread;
                float rise = planetRadius * Mathf.sin(Math.min(age, 1.5f) * 2.3f)
                        * (0.012f + seed * 0.024f) * impactEmberLift;
                Vec3 emberPoint = sparkFrom.set(ringCenter)
                        .add(surfaceSide, Mathf.cos(angle) * reach * 0.55f)
                        .add(surfaceForward, Mathf.sin(angle) * reach * 0.55f)
                        .add(worldNormal, planetRadius * (0.008f + seed * 0.025f) + rise);
                float radius = planetRadius * (0.0022f + seed * 0.0023f);
                glow(batch, camera, emberPoint, radius * 2.2f,
                        rgba(ember, emberLife * (0.18f + seed * 0.16f)), 8);
                glow(batch, camera, emberPoint, radius,
                        rgba(i % 4 == 0 ? white : ember,
                                emberLife * (0.36f + seed * 0.36f)), 8);
            }
        }

        float contact = smoothStep(0.018f, 0.10f, age)
                * (1f - smoothStep(1.55f, 3.45f, age));
        glow(batch, camera, ringCenter, planetRadius * (0.022f + 0.014f * Math.min(age, 1f)),
                rgba(ember, contact * 0.18f), 24);
        glow(batch, camera, ringCenter, planetRadius * (0.009f + 0.006f * Math.min(age, 0.8f)),
                rgba(white, contact * 0.40f), 18);
        batch.flush(Gl.triangles);
    }

    private static void pressureRing(VertexBatch3D batch, Vec3 center, Vec3 normal,
                                     Vec3 side, Vec3 forward,
                                     float age, float delay, float life,
                                     float minRadius, float maxRadius, float thickness,
                                     Color color, int segments, float phase) {
        float local = Mathf.clamp((age - delay)
                / (Math.max(life, 0.0001f) / Math.max(impactRingSpeed, 0.01f)));
        if (local <= 0f || local >= 1f) return;

        // The leading edge kicks outward immediately, then slows as the wave
        // loses pressure. This gives the impact a percussive first 100 ms.
        float expansion = 1f - Mathf.pow(1f - local,
                Mathf.clamp(impactRingExpansionPower, 0.20f, 10f));
        float envelope = smoothStep(0f, 0.035f, local)
                * (1f - smoothStep(0.58f, 1f, local));
        float radius = planetRadius * Mathf.lerp(minRadius, maxRadius, expansion);
        float width = planetRadius * thickness * (1.48f - local * 0.92f)
                * impactRingWidth;

        for (int i = 0; i < segments; i++) {
            float segmentSeed = fract((i + 1f) * 0.618034f + phase * 1.37f);
            float gapNoise = 0.5f + 0.5f * Mathf.sin(i * 2.17f + phase * 23f);
            if (segmentSeed < (0.055f + local * 0.25f) * gapNoise
                    * impactRingBreakup) {
                continue;
            }

            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1f) * Mathf.PI2 / segments;
            float wave0 = 1f + (Mathf.sin(a0 * 3f + phase * 9f + local * 2.2f) * 0.030f
                    + Mathf.sin(a0 * 7f - phase * 13f) * 0.016f
                    + Mathf.sin(a0 * 13f + phase * 19f) * 0.007f
                    + Mathf.sin(a0 * 23f + local * 12f) * 0.004f) * impactRingWave;
            float wave1 = 1f + (Mathf.sin(a1 * 3f + phase * 9f + local * 2.2f) * 0.030f
                    + Mathf.sin(a1 * 7f - phase * 13f) * 0.016f
                    + Mathf.sin(a1 * 13f + phase * 19f) * 0.007f
                    + Mathf.sin(a1 * 23f + local * 12f) * 0.004f) * impactRingWave;
            float r0 = radius * wave0;
            float r1 = radius * wave1;
            float h0 = width * (0.48f + 0.52f * (0.5f + 0.5f
                    * Mathf.sin(a0 * 5f + phase * 11f + local * 9f)));
            float h1 = width * (0.48f + 0.52f * (0.5f + 0.5f
                    * Mathf.sin(a1 * 5f + phase * 11f + local * 9f)));
            float grain = 0.58f + 0.42f * (0.5f + 0.5f
                    * Mathf.sin(a0 * 17f + phase * 29f + local * 15f));
            float segmentAlpha = color.a * envelope * grain * impactRingOpacity;

            surfaceArcPoint(vertices[0], center, normal, side, forward, a0,
                    Math.max(0f, r0 - h0), 0f);
            surfaceArcPoint(vertices[1], center, normal, side, forward, a0,
                    r0 + h0, 0f);
            surfaceArcPoint(vertices[2], center, normal, side, forward, a1,
                    r1 + h1, 0f);
            surfaceArcPoint(vertices[3], center, normal, side, forward, a1,
                    Math.max(0f, r1 - h1), 0f);
            batch.quad(vertices[0], vertices[1], vertices[2], vertices[3],
                    rgba(color, segmentAlpha));
        }
    }

    private static void surfaceArcPoint(Vec3 out, Vec3 center, Vec3 normal,
                                        Vec3 side, Vec3 forward, float angle,
                                        float arcRadius, float lift) {
        float theta = arcRadius / Math.max(planetRadius, 0.0001f);
        float sin = Mathf.sin(theta);
        float cos = Mathf.cos(theta);
        out.set(center)
                .add(normal, planetRadius * (cos - 1f) + lift)
                .add(side, Mathf.cos(angle) * sin * planetRadius)
                .add(forward, Mathf.sin(angle) * sin * planetRadius);
    }

    private static void blastRing(VertexBatch3D batch, Vec3 center, Vec3 side, Vec3 forward,
                                  float age, float delay, float life, float maxRadius,
                                  float thicknessScale, float breakup,
                                  Color color, int segments, float phase) {
        float local = life <= 0f ? 1f : Mathf.clamp((age - delay) / life);
        if (local <= 0f || local >= 1f) return;

        float expansion = Interp.pow3Out.apply(local);
        float envelope = smoothStep(0f, 0.055f, local)
                * (1f - smoothStep(0.62f, 1f, local));
        float radius = planetRadius * maxRadius
                * (0.018f + expansion * (0.982f + 0.028f * Mathf.sin(phase * 17f)));
        float halfThickness = Math.max(planetRadius * 0.00045f,
                planetRadius * thicknessScale * (1.12f - local * 0.74f)
                        * (0.82f + 0.18f * Mathf.sin(local * 19f + phase * 11f)));

        for (int i = 0; i < segments; i++) {
            float seed = fract((i + 1) * 0.618034f + phase);
            float seed2 = fract(seed * 2.731f + phase * 0.73f);
            float noise = Mathf.sin(i * 2.13f + phase * 31f)
                    * Mathf.sin(i * 0.37f + phase * 7f);
            float gap = (noise * 0.5f + 0.5f) * breakup;
            if (seed < gap || (seed2 > 0.975f && local > 0.2f)) continue;

            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1f) * Mathf.PI2 / segments;
            float inset = (a1 - a0) * (0.055f + seed2 * 0.20f);
            a0 += inset;
            a1 -= inset * (0.42f + seed * 0.75f);
            if (a1 <= a0) continue;

            float wave = (1f + Mathf.sin(i * 1.71f + local * 28f + phase * 9f) * 0.095f)
                    * (0.94f + seed * 0.12f);
            float innerRadius = radius * (1f - halfThickness / Math.max(radius, 0.0001f) * wave);
            float outerRadius = radius * (1f + halfThickness / Math.max(radius, 0.0001f)
                    * (0.72f + seed2 * 0.48f));
            float alpha = envelope * color.a
                    * (0.34f + seed2 * 0.52f)
                    * (0.44f + (1f - local) * 0.56f);

            Vec3 in0 = vertices[0].set(center)
                    .add(side, Mathf.cos(a0) * innerRadius)
                    .add(forward, Mathf.sin(a0) * innerRadius);
            Vec3 out0 = vertices[1].set(center)
                    .add(side, Mathf.cos(a0) * outerRadius)
                    .add(forward, Mathf.sin(a0) * outerRadius);
            Vec3 out1 = vertices[2].set(center)
                    .add(side, Mathf.cos(a1) * outerRadius)
                    .add(forward, Mathf.sin(a1) * outerRadius);
            Vec3 in1 = vertices[3].set(center)
                    .add(side, Mathf.cos(a1) * innerRadius)
                    .add(forward, Mathf.sin(a1) * innerRadius);
            batch.quad(in0, out0, out1, in1, rgba(color, alpha));
        }
    }

    private static void ring(VertexBatch3D batch, Vec3 center, Vec3 side, Vec3 forward,
                             float radius, float thickness, Color color, int segments) {
        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            Vec3 in0 = vertices[0].set(center)
                    .add(side, Mathf.cos(a0) * (radius - thickness * 0.5f))
                    .add(forward, Mathf.sin(a0) * (radius - thickness * 0.5f));
            Vec3 in1 = vertices[1].set(center)
                    .add(side, Mathf.cos(a1) * (radius - thickness * 0.5f))
                    .add(forward, Mathf.sin(a1) * (radius - thickness * 0.5f));
            Vec3 out1 = vertices[2].set(center)
                    .add(side, Mathf.cos(a1) * (radius + thickness * 0.5f))
                    .add(forward, Mathf.sin(a1) * (radius + thickness * 0.5f));
            Vec3 out0 = vertices[3].set(center)
                    .add(side, Mathf.cos(a0) * (radius + thickness * 0.5f))
                    .add(forward, Mathf.sin(a0) * (radius + thickness * 0.5f));
            batch.quad(in0, in1, out1, out0, color);
        }
    }

    private static void billboardRing(VertexBatch3D batch, Camera3D camera, Vec3 center,
                                      float radius, float thickness, Color color, int segments) {
        cameraRight.set(camera.direction).crs(camera.up);
        if (cameraRight.isZero()) cameraRight.set(Vec3.X);
        cameraRight.nor();
        cameraUp.set(cameraRight).crs(camera.direction).nor();
        float inner = Math.max(0f, radius - thickness * 0.5f);
        float outer = radius + thickness * 0.5f;

        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1f) * Mathf.PI2 / segments;
            Vec3 in0 = vertices[0].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a0) * inner))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a0) * inner));
            Vec3 out0 = vertices[1].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a0) * outer))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a0) * outer));
            Vec3 out1 = vertices[2].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a1) * outer))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a1) * outer));
            Vec3 in1 = vertices[3].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a1) * inner))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a1) * inner));
            batch.quad(in0, out0, out1, in1, color);
        }
    }

    /**
     * Screen-facing ring with large, deterministic gaps. Charge and pressure
     * effects use this instead of complete circles so they read as interrupted
     * plasma rather than UI rings drawn over the planet.
     */
    private static void billboardBrokenRing(VertexBatch3D batch, Camera3D camera, Vec3 center,
                                            float radius, float thickness, Color color,
                                            int segments, float phase) {
        cameraRight.set(camera.direction).crs(camera.up);
        if (cameraRight.isZero()) cameraRight.set(Vec3.X);
        cameraRight.nor();
        cameraUp.set(cameraRight).crs(camera.direction).nor();
        float inner = Math.max(0f, radius - thickness * 0.5f);
        float outer = radius + thickness * 0.5f;

        for (int i = 0; i < segments; i++) {
            float seed = fract((i + 1f) * 0.618034f + phase * 1.71f);
            float breakNoise = 0.5f + 0.5f
                    * Mathf.sin(i * 2.399963f + phase * 31f);
            if (seed < 0.08f + breakNoise * 0.34f) continue;

            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1f) * Mathf.PI2 / segments;
            float inset = (a1 - a0) * (0.04f + seed * 0.16f);
            a0 += inset;
            a1 -= inset * (0.35f + seed * 0.80f);
            if (a1 <= a0) continue;

            float segmentAlpha = color.a * (0.42f + seed * 0.58f);
            Vec3 in0 = vertices[0].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a0) * inner))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a0) * inner));
            Vec3 out0 = vertices[1].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a0) * outer))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a0) * outer));
            Vec3 out1 = vertices[2].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a1) * outer))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a1) * outer));
            Vec3 in1 = vertices[3].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a1) * inner))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a1) * inner));
            batch.quad(in0, out0, out1, in1, rgba(color, segmentAlpha));
        }
    }

    /**
     * Builds a segmented beam with one shared, almost perfectly cylindrical
     * silhouette. The end faces are covered by dedicated glow billboards, so
     * the shaft does not need a middle swell or a pinched waist.
     */
    private static void variableBeam(VertexBatch3D batch, Vec3 from, Vec3 to,
                                     float amplitude, Color color,
                                     int segments, int slices) {
        if (amplitude <= 0f || segments < 3 || slices < 1) return;

        beamCalcAxis.set(to).sub(from);
        if (beamCalcAxis.isZero()) return;
        beamCalcAxis.nor();
        beamCalcSide.set(beamCalcAxis).crs(Vec3.Y);
        if (beamCalcSide.isZero()) beamCalcSide.set(beamCalcAxis).crs(Vec3.X);
        beamCalcSide.nor();
        beamCalcUp.set(beamCalcSide).crs(beamCalcAxis).nor();

        for (int slice = 0; slice < slices; slice++) {
            float u0 = slice / (float) slices;
            float u1 = (slice + 1f) / slices;
            float r0 = beamProfile(amplitude, u0);
            float r1 = beamProfile(amplitude, u1);

            for (int i = 0; i < segments; i++) {
                float a0 = i * Mathf.PI2 / segments;
                float a1 = (i + 1f) * Mathf.PI2 / segments;
                Vec3 f0 = vertices[0].set(from).lerp(to, u0)
                        .add(beamCalcSide, Mathf.cos(a0) * r0)
                        .add(beamCalcUp, Mathf.sin(a0) * r0);
                Vec3 f1 = vertices[1].set(from).lerp(to, u0)
                        .add(beamCalcSide, Mathf.cos(a1) * r0)
                        .add(beamCalcUp, Mathf.sin(a1) * r0);
                Vec3 t1 = vertices[2].set(from).lerp(to, u1)
                        .add(beamCalcSide, Mathf.cos(a1) * r1)
                        .add(beamCalcUp, Mathf.sin(a1) * r1);
                Vec3 t0 = vertices[3].set(from).lerp(to, u1)
                        .add(beamCalcSide, Mathf.cos(a0) * r1)
                        .add(beamCalcUp, Mathf.sin(a0) * r1);
                batch.quad(f0, f1, t1, t0, color);
            }
        }
    }

    /**
     * 绘制始终朝向镜头的柔光光束。半径沿轴线保持恒定，只在横向从亮芯
     * 渐变到透明边缘，因此不会因圆柱侧壁叠色而出现硬边或中段鼓包。
     */
    private static void softBeam(VertexBatch3D batch, Camera3D camera,
                                 Vec3 from, Vec3 to, float radius, Color color) {
        if (radius <= 0f || color.a <= 0f) return;

        beamCalcAxis.set(to).sub(from);
        if (beamCalcAxis.isZero()) return;
        beamCalcAxis.nor();
        beamCalcSide.set(beamCalcAxis).crs(camera.direction);
        if (beamCalcSide.isZero()) {
            beamCalcSide.set(beamCalcAxis).crs(Vec3.Y);
            if (beamCalcSide.isZero()) beamCalcSide.set(Vec3.X);
        }
        beamCalcSide.nor();

        int lengthSegments = Mathf.clamp(beamGlowLengthSegments, 2, 64);
        int widthSegments = Mathf.clamp(beamGlowWidthSegments, 2, 16);
        float falloff = Math.max(beamGlowFalloff, 0.05f);
        float edgeAlpha = Mathf.clamp(beamGlowEdgeOpacity, 0f, 1f);
        float portFade = Mathf.clamp(beamGlowPortFade, 0f, 0.20f);
        float red = color.r, green = color.g, blueChannel = color.b;
        float baseAlpha = color.a;

        Vec3 a = vertices[0], b = vertices[1], c = vertices[2], d = vertices[3];
        for (int slice = 0; slice < lengthSegments; slice++) {
            float u0 = slice / (float) lengthSegments;
            float u1 = (slice + 1f) / lengthSegments;
            // 两端只在透明度上淡出，外轮廓宽度仍保持恒定。
            float longitudinal0 = portFade <= 0f ? 1f
                    : Math.min(smoothStep(0f, portFade, u0),
                    smoothStep(0f, portFade, 1f - u0));
            float longitudinal1 = portFade <= 0f ? 1f
                    : Math.min(smoothStep(0f, portFade, u1),
                    smoothStep(0f, portFade, 1f - u1));
            for (int i = 0; i < widthSegments; i++) {
                float x0 = -1f + 2f * i / widthSegments;
                float x1 = -1f + 2f * (i + 1f) / widthSegments;
                float p0 = (float) Math.pow(1f - Math.abs(x0), falloff);
                float p1 = (float) Math.pow(1f - Math.abs(x1), falloff);
                float a0 = baseAlpha * longitudinal0
                        * (edgeAlpha + (1f - edgeAlpha) * p0);
                float a1 = baseAlpha * longitudinal1
                        * (edgeAlpha + (1f - edgeAlpha) * p1);

                a.set(from).lerp(to, u0).add(beamCalcSide, x0 * radius);
                b.set(from).lerp(to, u0).add(beamCalcSide, x1 * radius);
                c.set(from).lerp(to, u1).add(beamCalcSide, x1 * radius);
                d.set(from).lerp(to, u1).add(beamCalcSide, x0 * radius);
                beamGlowVertex(batch, a, red, green, blueChannel, a0);
                beamGlowVertex(batch, b, red, green, blueChannel, a1);
                beamGlowVertex(batch, c, red, green, blueChannel, a1);
                beamGlowVertex(batch, a, red, green, blueChannel, a0);
                beamGlowVertex(batch, c, red, green, blueChannel, a1);
                beamGlowVertex(batch, d, red, green, blueChannel, a0);
            }
        }
    }

    private static void beamGlowVertex(VertexBatch3D batch, Vec3 point,
                                       float red, float green, float blue,
                                       float alpha) {
        batch.vertex(point, Tmp.c1.set(red, green, blue, Mathf.clamp(alpha, 0f, 1f)));
    }

    private static void energyStrandPoint(Vec3 out, Vec3 from, Vec3 to,
                                          Vec3 side, Vec3 up,
                                          float u, float baseAngle, float outer,
                                          float seed, float t) {
        u = Mathf.clamp(u);
        float twist = baseAngle + u * (3.8f + seed * 2.6f) * beamStrandTwist
                + Mathf.sin(u * 8.7f + t * (1.7f + seed * 1.3f))
                * 0.18f * beamStrandNoise;

        // 默认包络为 0，整根能量绳半径保持恒定；只有用户主动提高
        // beamStrandEnvelope 时，端口才会轻微收束。
        float envelope = Mathf.clamp(beamStrandEnvelope, 0f, 1f);
        float endTaper = 1f + envelope * (Mathf.sin(u * Mathf.pi) - 1f);
        float radial = outer * beamStrandRadius * (0.84f + seed * 0.12f) * endTaper
                + outer * Mathf.sin(t * (5.3f + seed * 2.8f) + u * 12f + seed * 7f)
                * 0.012f * beamStrandNoise;
        float squash = 0.78f + seed * 0.28f
                + Mathf.sin(u * 11f + seed * 9f) * 0.035f;
        out.set(from).lerp(to, u)
                .add(side, Mathf.cos(twist) * radial)
                .add(up, Mathf.sin(twist) * radial * squash);
    }

    private static float beamProfile(float amplitude, float u) {
        u = Mathf.clamp(u);
        float fade = Mathf.clamp(beamPortFade, 0f, 0.12f);
        if (fade <= 0f) return amplitude;

        // 只柔和最末端极短的一圈，主体半径在全长范围内保持一致。
        float port = Math.min(smoothStep(0f, fade, u),
                smoothStep(0f, fade, 1f - u));
        return amplitude * (0.98f + port * 0.02f);
    }

    private static void beam(VertexBatch3D batch, Vec3 from, Vec3 to, float radius,
                             Color color, int segments) {
        Vec3 axis = beamCalcAxis.set(to).sub(from);
        if (axis.isZero() || radius <= 0f) return;
        axis.nor();
        beamCalcSide.set(axis).crs(Vec3.Y);
        if (beamCalcSide.isZero()) beamCalcSide.set(axis).crs(Vec3.X);
        beamCalcSide.nor();
        beamCalcUp.set(beamCalcSide).crs(axis).nor();

        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            Vec3 f0 = vertices[0].set(from)
                    .add(workB.set(beamCalcSide).scl(Mathf.cos(a0) * radius))
                    .add(workC.set(beamCalcUp).scl(Mathf.sin(a0) * radius));
            Vec3 f1 = vertices[1].set(from)
                    .add(workB.set(beamCalcSide).scl(Mathf.cos(a1) * radius))
                    .add(workC.set(beamCalcUp).scl(Mathf.sin(a1) * radius));
            Vec3 t1 = vertices[2].set(to)
                    .add(workB.set(beamCalcSide).scl(Mathf.cos(a1) * radius))
                    .add(workC.set(beamCalcUp).scl(Mathf.sin(a1) * radius));
            Vec3 t0 = vertices[3].set(to)
                    .add(workB.set(beamCalcSide).scl(Mathf.cos(a0) * radius))
                    .add(workC.set(beamCalcUp).scl(Mathf.sin(a0) * radius));
            batch.quad(f0, f1, t1, t0, color);
        }
    }

    private static void ribbon(VertexBatch3D batch, Camera3D camera, Vec3 from, Vec3 to,
                               float width, Color color) {
        // 独立缓存避免调用方传入 workA 或其他共享向量时，被这里的计算
        // 反向覆盖，导致下一段能量线跳到错误位置。
        Vec3 along = ribbonDelta.set(to).sub(from);
        if (along.isZero()) return;
        cameraRight.set(camera.direction).crs(camera.up);
        if (cameraRight.isZero()) cameraRight.set(Vec3.X);
        cameraRight.nor();
        Vec3 side = ribbonSide.set(along).crs(camera.direction);
        if (side.isZero()) side.set(cameraRight);
        side.nor().scl(width);

        Vec3 a = vertices[0].set(from).sub(side);
        Vec3 b = vertices[1].set(from).add(side);
        Vec3 c = vertices[2].set(to).add(side);
        Vec3 d = vertices[3].set(to).sub(side);
        batch.quad(a, b, c, d, color);
    }

    private static void glow(VertexBatch3D batch, Camera3D camera, Vec3 center,
                             float radius, Color color, int segments) {
        cameraRight.set(camera.direction).crs(camera.up);
        if (cameraRight.isZero()) cameraRight.set(Vec3.X);
        cameraRight.nor();
        cameraUp.set(cameraRight).crs(camera.direction).nor();
        Vec3 c = vertices[0].set(center);

        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            Vec3 p0 = vertices[1].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a0) * radius))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a0) * radius));
            Vec3 p1 = vertices[2].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a1) * radius))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a1) * radius));
            batch.tri2(c, p0, p1, color);
        }
    }

    private static void softGlow(VertexBatch3D batch, Camera3D camera, Vec3 center,
                                 float radius, Color centerColor, Color edgeColor,
                                 int segments) {
        cameraRight.set(camera.direction).crs(camera.up);
        if (cameraRight.isZero()) cameraRight.set(Vec3.X);
        cameraRight.nor();
        cameraUp.set(cameraRight).crs(camera.direction).nor();
        Vec3 c = vertices[0].set(center);

        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            Vec3 p0 = vertices[1].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a0) * radius))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a0) * radius));
            Vec3 p1 = vertices[2].set(center)
                    .add(workA.set(cameraRight).scl(Mathf.cos(a1) * radius))
                    .add(workB.set(cameraUp).scl(Mathf.sin(a1) * radius));
            batch.vertex(c, centerColor);
            batch.vertex(p0, edgeColor);
            batch.vertex(p1, edgeColor);
        }
    }

    private static void localSegment(VertexBatch3D batch, OrbitalStarship ship,
                                     float x0, float y0, float z0,
                                     float x1, float y1, float z1,
                                     float width, Color color) {
        Vec3 from = vertices[0];
        ship.projectLocal(from, x0, y0, z0);
        Vec3 to = vertices[1];
        ship.projectLocal(to, x1, y1, z1);
        Vec3 side = workA.set(to).sub(from).crs(Vec3.Y);
        if (side.isZero()) side.set(Vec3.X);
        side.nor().scl(width);
        Vec3 a = vertices[2].set(from).sub(side);
        Vec3 b = vertices[3].set(from).add(side);
        Vec3 c = vertices[4].set(to).add(side);
        Vec3 d = vertices[5].set(to).sub(side);
        batch.quad(a, b, c, d, color);
    }

    private static void drawLocalDisk(VertexBatch3D batch, OrbitalStarship ship,
                                      float x, float y, float z, float radius,
                                      Color color, int segments) {
        Vec3 center = vertices[0];
        ship.projectLocal(center, x, y, z);
        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            Vec3 p0 = vertices[1];
            Vec3 p1 = vertices[2];
            ship.projectLocal(p0, x + Mathf.cos(a0) * radius, y, z + Mathf.sin(a0) * radius);
            ship.projectLocal(p1, x + Mathf.cos(a1) * radius, y, z + Mathf.sin(a1) * radius);
            batch.tri2(center, p0, p1, color);
        }
    }

    private static void drawLocalRing(VertexBatch3D batch, OrbitalStarship ship,
                                      float y, float radius, float thickness,
                                      Color color, int segments) {
        float inner = Math.max(0f, radius - thickness * 0.5f);
        float outer = radius + thickness * 0.5f;
        for (int i = 0; i < segments; i++) {
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            Vec3 in0 = vertices[0];
            Vec3 out0 = vertices[1];
            Vec3 out1 = vertices[2];
            Vec3 in1 = vertices[3];
            localPoint(ship, in0, Mathf.cos(a0) * inner, y, Mathf.sin(a0) * inner);
            localPoint(ship, out0, Mathf.cos(a0) * outer, y, Mathf.sin(a0) * outer);
            localPoint(ship, out1, Mathf.cos(a1) * outer, y, Mathf.sin(a1) * outer);
            localPoint(ship, in1, Mathf.cos(a1) * inner, y, Mathf.sin(a1) * inner);
            batch.quad(in0, out0, out1, in1, color);
        }
    }

    private static void localPoint(OrbitalStarship ship, Vec3 out, float x, float y, float z) {
        ship.projectLocal(out, x, y, z);
    }

    private static float shutterOpen(float t) {
        float first = smoothStep(shutterStart, shutterFirstStageEnd, t) * 0.74f;
        float second = smoothStep(shutterSecondStageStart, shutterEnd, t) * 0.26f;
        return Mathf.clamp(first + second, 0f, 1f);
    }

    private static float chargeAmount(float t) {
        float buildup = smoothStep(chargeStart, chargeRampEnd, t);
        float finalSurge = smoothStep(chargeSurgeStart, fireTime, t)
                * chargeSurgeBoost;
        return Mathf.clamp(buildup + finalSurge, 0f, 1f)
                * (1f - smoothStep(chargeFadeStart, chargeFadeEnd, t));
    }

    private static float rawElapsed() {
        return running ? Math.max(0f, Time.globalTime / 60f - startTime) : totalDuration;
    }

    private static float smoothStep(float from, float to, float value) {
        if (to <= from) return value >= to ? 1f : 0f;
        float t = Mathf.clamp((value - from) / (to - from));
        return t * t * (3f - 2f * t);
    }

    private static float fract(float value) {
        return value - (float) Math.floor(value);
    }

    private static Color rgba(Color color, float alpha) {
        return Tmp.c1.set(color.r, color.g, color.b, Mathf.clamp(alpha, 0f, 1f));
    }
}
