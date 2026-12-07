package crystal.entities;

import arc.struct.Seq;
import arc.util.Log;
import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import mindustry.Vars;
import mindustry.gen.Unit;

/**
 * 机械手抓取期间的单位物理控制。
 *
 * <p>原版物理系统只会在单位首次加入时检查 {@code UnitType.physics}，之后不会
 * 因为该字段改变而移除已经存在的刚体。抓取地面单位时机械手又会临时把单位抬到
 * 飞行层，因此被抓单位可能与宿主持续互相推挤。</p>
 *
 * <p>这里不修改所有同类型单位的 {@code UnitType}，只临时调整目标单位自身的
 * 刚体参数。被抓单位使用零质量和零半径，尽量不推动其他单位；承载它的宿主则
 * 使用极大质量和零半径，避免被抓单位把自己推开。释放时恢复原始刚体参数。</p>
 *
 * <p>原版物理每帧都会重新写入刚体的 {@code local} 标记，因此不能只依赖该标记
 * 暂停碰撞。质量和半径会一直保留到释放，才能真正阻止机械手搬运期间的推挤。</p>
 */
public final class HandUnitPhysics {
    /**
     * 宿主抓取期间使用的等效无穷质量。
     *
     * <p>使用有限值而不是 {@link Float#POSITIVE_INFINITY}，避免原版碰撞公式在
     * 计算质量比例时产生 NaN。该值远大于游戏内常规单位质量。</p>
     */
    private static final float IMMOVABLE_MASS = 1_000_000_000f;
    private static boolean fieldsInitialized;
    private static boolean unavailable;
    private static Field refsField;
    private static Field refEntityField;
    private static Field refBodyField;
    private static Field bodyMassField;
    private static Field bodyRadiusField;
    private static Field bodyLocalField;
    /** 同一刚体可能被多只机械手同时使用，按原版单位实例共享暂停状态。 */
    private static final IdentityHashMap<Unit, SuspensionState> activeStates =
            new IdentityHashMap<>();

    private HandUnitPhysics() {
    }

    /**
     * 让被抓单位不再推动其他单位。
     *
     * @return 用于释放时恢复的刚体状态；单位没有物理刚体或当前版本无法适配时返回
     *         null
     */
    public static Suspension suspend(Unit unit) {
        return acquire(unit, false);
    }

    /**
     * 让承载机械手的单位在搬运期间不能被其他刚体推开。
     *
     * <p>宿主和被抓单位通常会被机械手同时放进飞行碰撞层。仅暂停被抓单位仍可能
     * 让宿主受到其他重叠刚体的修正，因此宿主还需要一个不可推移状态。</p>
     *
     * @return 用于释放时恢复的刚体状态；单位没有物理刚体时返回 null
     */
    public static Suspension immobilize(Unit unit) {
        return acquire(unit, true);
    }

    private static Suspension acquire(Unit unit, boolean immovable) {
        if (unit == null || Vars.unitPhysics == null || !ensureFields()) return null;

        synchronized (activeStates) {
            SuspensionState state = activeStates.get(unit);
            if (state == null) {
                Object body = findBody(unit);
                if (body == null) return null;

                try {
                    state = new SuspensionState(
                            unit,
                            body,
                            bodyMassField.getFloat(body),
                            bodyRadiusField.getFloat(body),
                            bodyLocalField.getBoolean(body));
                } catch (ReflectiveOperationException | RuntimeException exception) {
                    markUnavailable(exception);
                    return null;
                }
                activeStates.put(unit, state);
            }

            state.acquire(immovable);
            return new Suspension(state, immovable);
        }
    }

    /** 恢复单位在抓取前的物理刚体参数；重复调用是安全的。 */
    public static void restore(Suspension suspension) {
        if (suspension == null) return;

        synchronized (activeStates) {
            if (!suspension.active) return;
            suspension.active = false;
            suspension.state.release(suspension.immovable);
        }
    }

    /** 返回指定单位当前是否因机械手抓取而暂停或锁定物理。 */
    public static boolean isSuspended(Unit unit) {
        if (unit == null) return false;
        synchronized (activeStates) {
            return activeStates.containsKey(unit);
        }
    }

    /** 查找单位当前对应的原版物理刚体。 */
    private static Object findBody(Unit unit) {
        try {
            @SuppressWarnings("unchecked")
            Seq<Object> refs = (Seq<Object>) refsField.get(Vars.unitPhysics);
            if (refs == null) return null;

            for (int i = 0; i < refs.size; i++) {
                Object ref = refs.items[i];
                if (ref == null || refEntityField.get(ref) != unit) continue;
                return refBodyField.get(ref);
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            markUnavailable(exception);
        }
        return null;
    }

    private static boolean ensureFields() {
        if (fieldsInitialized) return !unavailable;
        fieldsInitialized = true;

        try {
            refsField = findField(Vars.unitPhysics.getClass(), "refs");
            Class<?> refType = findRefType(refsField);
            refEntityField = findField(refType, "entity");
            refBodyField = findField(refType, "body");
            Class<?> bodyType = refBodyField.getType();
            bodyMassField = findField(bodyType, "mass");
            bodyRadiusField = findField(bodyType, "radius");
            bodyLocalField = findField(bodyType, "local");
            return true;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            unavailable = true;
            if (Boolean.getBoolean("crystal.handDebug")) {
                Log.err("[机械手物理] 无法连接原版单位物理系统，抓取时将跳过刚体暂停：@",
                        exception.toString());
            }
            return false;
        }
    }

    /**
     * 通过泛型签名取得私有的物理引用类型。
     *
     * <p>{@code refs} 是 {@code Seq<PhysicRef>}，运行时擦除后仍保留在字段的泛型
     * 类型中，可避免依赖混淆后的内部类二进制名称。</p>
     */
    private static Class<?> findRefType(Field refs) throws ClassNotFoundException {
        String genericType = refs.getGenericType().getTypeName();
        int start = genericType.indexOf('<');
        int end = genericType.lastIndexOf('>');
        if (start < 0 || end <= start) {
            throw new ClassNotFoundException("无法读取原版物理引用的泛型类型");
        }
        return Class.forName(genericType.substring(start + 1, end));
    }

    private static Field findField(Class<?> type, String name)
            throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void markUnavailable(Exception exception) {
        unavailable = true;
        if (Boolean.getBoolean("crystal.handDebug")) {
            Log.err("[机械手物理] 暂停被抓单位刚体失败，抓取时仍可能出现物理推挤：@",
                    exception.toString());
        }
    }

    /** 一次抓取持有的刚体暂停凭据。 */
    public static final class Suspension {
        private final SuspensionState state;
        private final boolean immovable;
        private boolean active = true;

        private Suspension(SuspensionState state, boolean immovable) {
            this.state = state;
            this.immovable = immovable;
        }
    }

    /** 同一刚体在所有机械手之间共享的原始状态和引用计数。 */
    private static final class SuspensionState {
        private final Unit unit;
        private final Object body;
        private final float mass;
        private final float radius;
        private final boolean local;
        private int grabbedHolds;
        private int hostHolds;

        private SuspensionState(
                Unit unit,
                Object body,
                float mass,
                float radius,
                boolean local) {
            this.unit = unit;
            this.body = body;
            this.mass = mass;
            this.radius = radius;
            this.local = local;
        }

        private void acquire(boolean immovable) {
            if (immovable) {
                hostHolds++;
            } else {
                grabbedHolds++;
            }
            apply();
        }

        private void release(boolean immovable) {
            if (immovable) {
                hostHolds = Math.max(0, hostHolds - 1);
            } else {
                grabbedHolds = Math.max(0, grabbedHolds - 1);
            }

            if (hostHolds == 0 && grabbedHolds == 0) {
                restore();
                activeStates.remove(unit);
            } else {
                apply();
            }
        }

        /**
         * 宿主锁定优先于普通抓取暂停。
         *
         * <p>如果宿主本身也被另一只手抓住，它仍应保持不可推移。零半径不会形成
         * 大范围碰撞圈，但仍能阻止双方刚体把宿主中心来回修正。</p>
         */
        private void apply() {
            try {
                bodyMassField.setFloat(body, hostHolds > 0 ? IMMOVABLE_MASS : 0f);
                bodyRadiusField.setFloat(body, 0f);
                bodyLocalField.setBoolean(body, false);
            } catch (ReflectiveOperationException | RuntimeException exception) {
                markUnavailable(exception);
            }
        }

        private void restore() {
            try {
                bodyMassField.setFloat(body, mass);
                bodyRadiusField.setFloat(body, radius);
                bodyLocalField.setBoolean(body, local);
            } catch (ReflectiveOperationException | RuntimeException exception) {
                markUnavailable(exception);
            }
        }
    }
}
