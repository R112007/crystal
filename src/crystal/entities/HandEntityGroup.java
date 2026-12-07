package crystal.entities;

import arc.Events;
import crystal.gen.HandEntity;
import mindustry.entities.EntityGroup;
import mindustry.game.EventType.ResetEvent;

/**
 * 物理机械手单位的运行时注册表。
 *
 * <p>机械手仍是普通单位，会保留在 {@code Groups.unit} 中；该分组提供低成本
 * 的机械手遍历方式，并能跨存档恢复。</p>
 */
public final class HandEntityGroup {
    public static EntityGroup<HandEntity> hands;

    private HandEntityGroup() {
    }

    public static void init() {
        if (hands != null) return;

        hands = new EntityGroup<>(HandEntity.class, true, true);
        Events.on(ResetEvent.class, event -> clear());
    }

    public static void add(HandEntity hand) {
        init();
        if (hand != null) hands.add(hand);
    }

    public static void remove(HandEntity hand) {
        if (hands != null && hand != null) hands.remove(hand);
    }

    public static void clear() {
        if (hands != null) hands.clear();
    }
}
