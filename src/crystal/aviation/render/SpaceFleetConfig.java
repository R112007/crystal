package crystal.aviation.render;

/**
 * 两艘星舰的集中配置。
 *
 * <p>调轨道时通常只需要修改这里：
 * <ul>
 *     <li>{@code setOrbit(角度, 角速度, 相对高度, 距离倍率)}</li>
 *     <li>{@code setOrbitInclination(轨道倾角)}</li>
 *     <li>{@code setSpin(模型绕自身轴线的旋转角度)}</li>
 *     <li>{@code setScale(舰体缩放)}</li>
 *     <li>{@code addSkin(标识, 显示名, 模型路径)} 注册可在代码中切换的造型</li>
 * </ul>
 *
 * <p>角度单位为度，角速度单位为度/秒，高度和距离倍率都以星球半径为单位。
 */
public final class SpaceFleetConfig {
    private SpaceFleetConfig() {
    }

    public static OrbitalStarship createDreadnought() {
        return ship("星舰1", OrbitalStarship.Kind.dreadnought, 17.8f, 0.050f, 0.055f)
                .addSkin("reforged", "重构型", "models/dreadnought.s3df")
                .addSkin("legacy", "旧型", "models/dreadnought-legacy.s3df")
                .setSkin("reforged")
                .setOrbit(-52f, 2.2f, 0.11f, 1f)
                .setOrbitInclination(7f)
                .setSpin(0f)
                .setPlanetFacing(true);
    }

    public static OrbitalStarship createCarrier() {
        return ship("星舰2", OrbitalStarship.Kind.carrier, 30.1f, 0.031f, 0.055f)
                .addSkin("reforged", "重构型", "models/ring-carrier.s3df")
                .addSkin("legacy", "旧型", "models/ring-carrier-legacy.s3df")
                .setSkin("reforged")
                .setOrbit(-136f, 2.2f, 0.17f, 0.9f)
                .setOrbitInclination(-11f)
                .setSpin(45f)
                .setEmitter(-8.33f)
                .setPlanetFacing(true);
    }

    private static OrbitalStarship ship(String name, OrbitalStarship.Kind kind,
                                        float modelRadius, float scale, float clearance) {
        return new OrbitalStarship(name, kind, scale, modelRadius, 0f, 0f, 0f, clearance);
    }
}
