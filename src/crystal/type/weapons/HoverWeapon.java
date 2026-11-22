package crystal.type.weapons;

import arc.Events;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.ObjectMap;
import arc.util.Time;
import arc.util.Tmp;
import crystal.graphics.CDrawf;
import crystal.gen.HoverWeaponEntityc;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.ctype.ContentType;
import mindustry.entities.units.WeaponMount;
import mindustry.entities.Sized;
import mindustry.game.EventType.UnitDestroyEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.Weapon;
import mindustry.world.blocks.units.RepairTurret;

/**
 * 中心单位使用的环绕武器控制器。
 *
 * <p>该武器本身不会在中心单位上开火，而是管理一组由 {@link HoverWeaponUnitType}
 * 创建的独立子单位。子单位是正常单位，因此可以被敌人索敌、攻击和摧毁。</p>
 *
 * <p>配置方式：创建 {@link HoverWeapon} 时会自动创建对应的
 * {@link HoverWeaponUnitType}，随后把 HoverWeapon 加入中心单位的 weapons 即可。</p>
 */
public class HoverWeapon extends Weapon {
    private static final ObjectMap<Integer, ObjectMap<HoverWeapon, OwnerState>> ownerStates =
            new ObjectMap<>();

    static {
        Events.on(WorldLoadEvent.class, event -> ownerStates.clear());
        Events.on(UnitDestroyEvent.class, event -> ownerStates.remove(event.unit.id));
    }

    /**
     * 实际生成武器子单位的单位类型，由本武器自动创建。
     */
    public HoverWeaponUnitType hoverUnit;

    /**
     * 环绕半径（世界单位）。
     */
    public float hoverRudius = 56f;
    /**
     * 环绕角速度（度/秒）。
     */
    public float hoverSpeed = 90f;
    /**
     * 以中心单位为原点搜索敌人的半径（世界单位）。
     */
    public float findRudius = 320f;
    /**
     * 完成一次追击后，以悬浮武器自身为原点继续搜索敌人的半径。
     */
    public float selfFindRudius = 160f;
    /**
     * 自主追击和玩家指定攻击时，武器最终保持的目标距离。
     */
    public float attackKeepDistance = 24f;
    /**
     * 按武器射程计算的追击停距比例，避免远程武器近身。
     */
    public float attackKeepDistanceRatio = 0.85f;
    /**
     * 每个武器子单位的最大生命值。
     */
    public float health = 220f;
    /**
     * 武器子单位的移动速度。
     */
    public float moveSpeed = 3f;
    /**
     * 武器子单位的转向速度。
     */
    public float rotateSpeed = 7f;
    /**
     * 初始轨道角度偏移（度）。
     */
    public float cone;
    /**
     * 击毁后重新建造一个子单位所需时间（tick）。
     */
    public float buildTime = 180f;

    /**
     * 同时存在的武器子单位数量。
     */
    public int count = 1;
    /**
     * 关闭自适应时的固定碰撞尺寸；默认值对应 64 像素贴图。
     */
    public float hitSize = 8f;
    /**
     * 是否根据最终加载的武器贴图尺寸计算碰撞尺寸。
     */
    public boolean adaptiveHitSize = true;
    /**
     * 贴图最大边到 hitSize 的换算比例；默认 64 → 8。
     */
    public float hitSizeScale = 0.125f;
    /**
     * 生命值低于该比例时强制返航，0~1。
     */
    public float returnHealthRatio = 0.35f;
    /**
     * 在轨道上恢复到该比例后重新出击，0~1。
     */
    public float resumeHealthRatio = 0.9f;
    /**
     * 轨道治疗速度，按每秒恢复最大生命值的百分比计算。
     */
    public float healPercentPerSecond = 8f;
    /**
     * 重新索敌间隔（tick）。
     */
    public float retargetInterval = 15f;
    /**
     * 是否占用中心队伍的普通单位上限。
     *
     * <p>默认不占人口，避免人口已满时出现“生成即被上限击杀、随后再次重建”
     * 的实体循环。确实需要受人口限制时可以手动开启。</p>
     */
    public boolean useUnitCap = false;

    public HoverWeapon(String name) {
        this(name, null);
    }

    /**
     * @param hoverUnitName explicit unit content name, or null to derive a
     *                      collision-free name from the weapon name.
     */
    public HoverWeapon(String name, String hoverUnitName) {
        super(name);
        // This weapon is a controller for independent orbiting units, not a
        // paired turret. Vanilla mirroring would clone it and register a second
        // controller mount on both the center unit and every weapon unit.
        mirror = false;
        // Suppress the generated stat header/sprite for this controller weapon.
        showStatSprite = false;
        // Use the custom weapon-shaped shadow below instead of the default
        // circular/convex shadow centered on the mount.
        shadow = -1f;
        hoverUnit = new HoverWeaponUnitType(
                hoverUnitName == null ? uniqueHoverUnitName(name) : hoverUnitName, this);
    }

    public HoverWeapon() {
        this("");
    }

    private static String uniqueHoverUnitName(String weaponName) {
        String base = weaponName + "-unit";
        String candidate = base;
        int suffix = 2;
        while (Vars.content != null
                && Vars.content.getByName(ContentType.unit,
                Vars.content.transformName(candidate)) != null) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    /**
     * Returns the explicitly configured orbit radius.
     */
    public float orbitRadius(Unit owner) {
        return Math.max(0f, hoverRudius);
    }

    /**
     * Current orbital angular speed, capped so the weapon can keep station.
     */
    public float orbitSpeedDegrees(Unit owner) {
        float radius = Math.max(1f, orbitRadius(owner));
        float translationSpeed = owner == null ? 0f : owner.vel().len();
        float availableSpeed = Math.max(0f, moveSpeed - translationSpeed);
        float maxAngular = availableSpeed
                * Mathf.radDeg * 60f / radius * 0.45f;
        return Math.min(hoverSpeed, Math.max(1f, maxAngular));
    }

    public float initialOrbitAngle(int slot) {
        float separation = 360f / Math.max(1, count);
        return cone + slot * separation;
    }

    public float orbitAngle(Unit owner, int slot) {
        return initialOrbitAngle(slot);
    }

    public float collisionHitSize() {
        if (!adaptiveHitSize || region == null || !region.found())
            return Math.max(1f, hitSize);

        float textureSize = Math.max(region.width, region.height)
                * Math.max(0.01f, region.scale);
        return Math.max(1f, textureSize * Math.max(0.01f, hitSizeScale));
    }

    public float pursuitDistance(float unitHitSize) {
        float minimum = Math.max(unitHitSize, Math.max(0f, attackKeepDistance));
        float desired = Math.max(1f, range())
                * Mathf.clamp(attackKeepDistanceRatio, 0f, 0.95f);
        return Math.max(minimum, desired);
    }

    /**
     * 中心单位每帧调用。子单位也使用同一个 HoverWeapon 开火，因此需要在这里分流。
     */
    @Override
    public void update(Unit unit, WeaponMount mount) {
        if (unit.type == hoverUnit) {
            super.update(unit, mount);
            return;
        }

        if (Vars.net.client() || unit.dead || hoverUnit == null)
            return;
        hoverUnit.syncFromWeapon(this);

        ObjectMap<HoverWeapon, OwnerState> states = ownerStates.get(unit.id);
        if (states == null) {
            states = new ObjectMap<>();
            ownerStates.put(unit.id, states);
        }

        OwnerState weaponState = states.get(this);
        if (weaponState == null || weaponState.owner != unit) {
            weaponState = new OwnerState(unit, this, Math.max(1, count));
            states.put(this, weaponState);
        }

        weaponState.update();
        weaponState.applyControl(unit, mount);
    }

    @Override
    protected void shoot(Unit unit, WeaponMount mount,
                         float shootX, float shootY, float rotation) {
        // The center mount only produces control state. Physical projectiles are
        // fired by the orbiting child mounts after applyControl() copies it.
        if (unit.type == hoverUnit)
            super.shoot(unit, mount, shootX, shootY, rotation);
    }

    @Override
    public void draw(Unit unit, WeaponMount mount) {
        // 中心单位只负责管理子单位，武器贴图由子单位自己绘制。
        if (unit.type != hoverUnit) {
            ObjectMap<HoverWeapon, OwnerState> states = ownerStates.get(unit.id);
            OwnerState state = states == null ? null : states.get(this);
            if (state != null)
                state.drawConnections();
            return;
        }

        drawWeaponShadow(unit, mount);
        super.draw(unit, mount);
    }

    private void drawWeaponShadow(Unit unit, WeaponMount mount) {
        if (region == null || !region.found())
            return;

        float z = Draw.z();
        float rotation = unit.rotation - 90f;
        float realRecoil = Mathf.pow(mount.recoil, recoilPow) * recoil;
        float weaponRotation = rotation + (rotate ? mount.rotation : baseRotation);
        float wx = unit.x + Angles.trnsx(rotation, x, y)
                + Angles.trnsx(weaponRotation, 0f, -realRecoil);
        float wy = unit.y + Angles.trnsy(rotation, x, y)
                + Angles.trnsy(weaponRotation, 0f, -realRecoil);

        Draw.z(Layer.flyingUnit - 1f);
        Draw.color(0f, 0f, 0f, 0.28f);
        Draw.rect(region, wx + 2f, wy - 2f, weaponRotation);
        Draw.color();
        Draw.z(z);
    }

    @Override
    public void drawOutline(Unit unit, WeaponMount mount) {
        if (unit.type == hoverUnit) {
            super.drawOutline(unit, mount);
        }
    }

    private static final class OwnerState {
        final Unit owner;
        final HoverWeapon weapon;
        final Unit[] children;
        final float[] repairAlpha;
        final Vec2[] repairEnds;
        final Vec2[] repairOffsets;
        final SizedPoint[] repairTargets;
        float buildTimer;
        float buildProgress;
        float constructionAlpha;
        float lastBuildAngle;
        float buildAngle;
        int buildAngleSlot = -1;
        int buildingSlot = -1;
        boolean scanned;

        OwnerState(Unit owner, HoverWeapon weapon, int count) {
            this.owner = owner;
            this.weapon = weapon;
            this.children = new Unit[count];
            this.repairAlpha = new float[count];
            this.repairEnds = new Vec2[count];
            this.repairOffsets = new Vec2[count];
            this.repairTargets = new SizedPoint[count];
            for (int i = 0; i < count; i++) {
                repairEnds[i] = new Vec2();
                repairOffsets[i] = new Vec2();
                repairTargets[i] = new SizedPoint();
            }
        }

        void update() {
            if (!owner.isValid())
                return;

            if (children.length != Math.max(1, weapon.count)) {
                // 配置数量变化时丢弃旧的槽位缓存，下一帧通过扫描重新认领。
                ObjectMap<HoverWeapon, OwnerState> states = ownerStates.get(owner.id);
                if (states != null)
                    states.put(weapon,
                            new OwnerState(owner, weapon, Math.max(1, weapon.count)));
                return;
            }

            for (int i = 0; i < children.length; i++) {
                Unit child = children[i];
                if (child != null && (!child.isValid() || child.team != owner.team))
                    children[i] = null;
                else if (child != null)
                    child.hitSize = weapon.hoverUnit.hitSize;
            }

            if (!scanned) {
                scanned = true;
                claimExistingChildren();

                // 初次生成和读档时立刻补齐，被摧毁后的补建才使用 buildTime。
                for (int i = 0; i < children.length; i++) {
                    if (children[i] == null)
                        spawn(i, false);
                }
                buildingSlot = -1;
                buildProgress = 0f;
                constructionAlpha = 0f;
                return;
            }

            int missingSlot = firstMissingSlot();
            buildingSlot = missingSlot;
            if (missingSlot >= 0) {
                if (buildAngleSlot != missingSlot) {
                    buildAngleSlot = missingSlot;
                    buildAngle = weapon.initialOrbitAngle(missingSlot);
                }
                buildAngle += weapon.orbitSpeedDegrees(owner) * Time.delta / 60f;
                lastBuildAngle = buildAngle;
            } else {
                buildAngleSlot = -1;
            }

            if (missingSlot >= 0 && (weapon.hoverUnit == null || canCreate())) {
                buildTimer += Time.delta * mindustry.Vars.state.rules.unitBuildSpeed(owner.team);
                buildProgress = Mathf.clamp(buildTimer / Math.max(1f, weapon.buildTime));
                if (buildTimer >= Math.max(1f, weapon.buildTime)) {
                    if (spawn(missingSlot, true)) {
                        buildTimer = 0f;
                        buildProgress = 0f;
                        buildingSlot = -1;
                    }
                }
            } else {
                buildTimer = 0f;
                buildProgress = 0f;
            }

            constructionAlpha = Mathf.approachDelta(
                    constructionAlpha, buildingSlot >= 0 ? 1f : 0f, 0.08f);
            for (int i = 0; i < children.length; i++) {
                Unit child = children[i];
                boolean repairing = child != null && child.isValid()
                        && child instanceof HoverWeaponEntityc entity
                        && entity.repairing();
                repairAlpha[i] = Mathf.approachDelta(
                        repairAlpha[i], repairing ? 1f : 0f, 0.1f);
            }
        }

        void applyControl(Unit center, WeaponMount source) {
            Teamc controlledTarget = source.target;
            boolean playerCommand = !center.isAI() && center.isShooting;
            float commandX = controlledTarget != null
                    ? controlledTarget.getX()
                    : (center.aimX != 0f || center.aimY != 0f
                    ? center.aimX : source.aimX);
            float commandY = controlledTarget != null
                    ? controlledTarget.getY()
                    : (center.aimX != 0f || center.aimY != 0f
                    ? center.aimY : source.aimY);
            boolean controlledShoot = center.isShooting;

            if (!playerCommand) {
                source.target = null;
                source.shoot = false;
            }

            for (Unit child : children) {
                if (child == null || !child.isValid())
                    continue;

                if (child instanceof HoverWeaponEntityc entity) {
                    boolean wasCommanded = entity.commanded();
                    entity.commanded(playerCommand);
                    entity.commandShoot(playerCommand && controlledShoot);
                    if (playerCommand) {
                        entity.commandX(commandX);
                        entity.commandY(commandY);
                        entity.target(controlledTarget);
                    } else {
                        entity.commandX(0f);
                        entity.commandY(0f);
                        if (wasCommanded) {
                            entity.target(null);
                            for (WeaponMount mount : child.mounts) {
                                if (mount.weapon == weapon) {
                                    mount.target = null;
                                    mount.shoot = false;
                                }
                            }
                        }
                    }
                }

                if (!playerCommand)
                    continue;

                for (WeaponMount mount : child.mounts) {
                    if (mount.weapon != weapon)
                        continue;
                    mount.target = controlledTarget;
                    mount.aimX = commandX;
                    mount.aimY = commandY;
                    mount.rotate = playerCommand;
                    mount.shoot = playerCommand && controlledShoot;
                }
            }
        }

        int firstMissingSlot() {
            for (int i = 0; i < children.length; i++) {
                if (children[i] == null)
                    return i;
            }
            return -1;
        }

        void claimExistingChildren() {
            // Do not call Groups.unit.each while the main unit loop is already
            // using the same EntityGroup index; that resets the shared iterator.
            for (Unit unit : Groups.unit.copy()) {
                if (unit.team != owner.team || unit.type != weapon.hoverUnit
                        || !(unit instanceof HoverWeaponEntityc child))
                    continue;
                if (child.ownerId() != owner.id)
                    continue;

                int slot = child.slot();
                if (slot >= 0 && slot < children.length && children[slot] == null) {
                    children[slot] = unit;
                }
            }
        }

        boolean spawn(int slot, boolean completedProduction) {
            if (weapon.hoverUnit == null || !canCreate())
                return false;

            // Keep the manager-level check and Unit.add() cap check consistent if
            // useUnitCap was changed after HoverWeaponUnitType construction.
            weapon.hoverUnit.syncFromWeapon(weapon);
            Unit child = weapon.hoverUnit.create(owner.team);
            float angle = completedProduction
                    ? Mathf.mod(lastBuildAngle, 360f)
                    : weapon.initialOrbitAngle(slot);
            float radius = weapon.orbitRadius(owner);
            child.set(
                    owner.x + Angles.trnsx(angle, radius),
                    owner.y + Angles.trnsy(angle, radius));
            child.rotation = angle + 90f;

            if (child instanceof HoverWeaponEntityc entity) {
                entity.ownerId(owner.id);
                entity.slot(slot);
                entity.orbitPhase(angle);
                entity.orbitPhaseInitialized(true);
            }

            child.add();
            mindustry.entities.Units.notifyUnitSpawn(child);
            Events.fire(new mindustry.game.EventType.UnitCreateEvent(child, null, owner));
            if (completedProduction)
                Fx.unitAssemble.at(child.x, child.y, child.rotation, Pal.accent);
            children[slot] = child;
            return true;
        }

        boolean canCreate() {
            return !weapon.useUnitCap || mindustry.entities.Units.canCreate(owner.team, weapon.hoverUnit);
        }

        void drawConnections() {
            float z = Draw.z();
            Draw.z(Layer.flyingUnit + 1f);

            for (int i = 0; i < children.length; i++) {
                Unit child = children[i];
                if (child == null || !child.isValid()
                        || repairAlpha[i] <= 0.01f)
                    continue;

                if (Blocks.repairPoint instanceof RepairTurret repair) {
                    childWeaponPosition(child, repairTargets[i]);
                    Draw.alpha(1f);
                    Tmp.c1.set(repair.laserColor);
                    Tmp.c1.a *= repairAlpha[i];
                    Tmp.c2.set(repair.laserTopColor);
                    Tmp.c2.a *= repairAlpha[i];
                    RepairTurret.drawBeam(
                            owner.x, owner.y,
                            Angles.angle(owner.x, owner.y, child.x, child.y), 0f,
                            child.id, repairTargets[i], owner.team,
                            repairAlpha[i], repair.pulseStroke, repair.pulseRadius,
                            repair.beamWidth, repairEnds[i], repairOffsets[i],
                            Tmp.c1, Tmp.c2,
                            repair.laser, repair.laserEnd,
                            repair.laserTop, repair.laserTopEnd);
                }
            }

            if (constructionAlpha > 0.01f) {
                float angle = lastBuildAngle;
                float radius = weapon.orbitRadius(owner);
                float buildX = owner.x + Angles.trnsx(angle, radius);
                float buildY = owner.y + Angles.trnsy(angle, radius);

                TextureRegion buildRegion = weapon.region != null && weapon.region.found()
                        ? weapon.region : weapon.hoverUnit.fullIcon;
                if (buildingSlot >= 0 && buildRegion != null && buildRegion.found()) {
                    float drawAngle = angle + 90f;
                    float opacity = (0.55f + buildProgress * 0.4f) * constructionAlpha;
                    Draw.draw(Layer.flyingUnit + 2f, () ->
                            Drawf.construct(buildX, buildY, buildRegion, Pal.accent,
                                    drawAngle, buildProgress, opacity, Time.time));
                }

                Draw.color(Pal.accent);
                Draw.alpha(constructionAlpha * 0.4f);
                CDrawf.buildBeam(owner.x, owner.y, buildX, buildY,
                        Math.max(4f, weapon.hitSize * 0.7f));
            }

            Draw.reset();
            Draw.z(z);
        }

        void childWeaponPosition(Unit child, Vec2 out) {
            WeaponMount mount = null;
            for (WeaponMount candidate : child.mounts) {
                if (candidate.weapon == weapon) {
                    mount = candidate;
                    break;
                }
            }

            if (mount == null) {
                out.set(child.x, child.y);
                return;
            }

            float bodyRotation = child.rotation - 90f;
            float realRecoil = Mathf.pow(mount.recoil, weapon.recoilPow) * weapon.recoil;
            float weaponRotation = bodyRotation
                    + (weapon.rotate ? mount.rotation : weapon.baseRotation);
            out.set(
                    child.x + Angles.trnsx(bodyRotation, weapon.x, weapon.y)
                            + Angles.trnsx(weaponRotation, 0f, -realRecoil),
                    child.y + Angles.trnsy(bodyRotation, weapon.x, weapon.y)
                            + Angles.trnsy(weaponRotation, 0f, -realRecoil));
        }
    }

    private static final class SizedPoint extends Vec2 implements Sized {
        @Override
        public float hitSize() {
            return 0f;
        }
    }
}
