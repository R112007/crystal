package crystal.entities.comp;

import arc.func.Boolf;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Time;
import arc.util.Tmp;
import crystal.gen.MindustryXc;
import crystal.gen.HoverWeaponEntityc;
import crystal.type.weapons.HoverWeapon;
import crystal.type.weapons.HoverWeaponUnitType;
import ent.anno.Annotations;
import ent.anno.Annotations.EntityDef;
import ent.anno.Annotations.Import;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.entities.Predict;
import mindustry.entities.Units;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.gen.Unitc;
import mindustry.type.UnitType;

/**
 * 环绕武器子单位的运行逻辑。
 *
 * <p>子单位以 ownerId 绑定中心单位：正常状态下沿轨道旋转并治疗；中心武器
 * 提供目标与开火指令后飞向目标；生命值低于阈值时返航，恢复到安全比例后再次出击。
 * 中心单位销毁后子单位也会一并消失，中心单位存活时则负责补建被毁的子单位。</p>
 */
@EntityDef({HoverWeaponEntityc.class})
@Annotations.EntityComponent
public abstract class HoverWeaponEntityComp implements Unitc, MindustryXc {
    private static final int ORBIT = 0;
    private static final int SORTIE = 1;
    private static final int RETURN = 2;

    @Import
    UnitType type;
    @Import
    float x, y, rotation, health, maxHealth, hitSize;
    @Import
    boolean dead;
    @Import
    Vec2 vel;

    /** 中心单位 ID，随存档保存。 */
    public int ownerId = -1;
    /** 在中心单位控制器中的槽位。 */
    public int slot = -1;

    public transient HoverWeapon weapon;
    public transient Unit owner;
    public transient Teamc target;
    public transient int behaviorState = ORBIT;
    public transient float retargetTimer;
    public transient float healEffectTimer;
    public transient boolean repairing;
    public transient boolean commanded;
    public transient boolean commandShoot;
    public transient float commandX, commandY;
    public transient float orbitPhase;
    public transient boolean orbitPhaseInitialized;
    public transient boolean pursuingOwnTarget;

    @Override
    public void add() {
        resolveOwnerAndWeapon();
    }

    @Override
    public void afterRead() {
        resolveOwnerAndWeapon();
    }

    @Override
    public void afterSync() {
        resolveOwnerAndWeapon();
    }

    @Override
    public void update() {
        resolveOwnerAndWeapon();

        if (owner == null || !owner.isValid() || owner.team != team()) {
            if (!Vars.net.client())
                remove();
            return;
        }

        if (dead || weapon == null || Vars.net.client())
            return;

        if (!orbitPhaseInitialized) {
            orbitPhase = weapon.initialOrbitAngle(slot);
            orbitPhaseInitialized = true;
        }
        orbitPhase = Mathf.mod(
                orbitPhase + weapon.orbitSpeedDegrees(owner) * Time.delta / 60f,
                360f);

        float healthRatio = maxHealth > 0f ? health / maxHealth : 0f;
        if (behaviorState != RETURN && healthRatio <= returnHealthRatio()) {
            behaviorState = RETURN;
            target = null;
            pursuingOwnTarget = false;
        }

        float orbitX = orbitX();
        float orbitY = orbitY();
        float ownerDistance = Mathf.dst(x, y, owner.x, owner.y);
        boolean inHealingZone = ownerDistance
                <= weapon.orbitRadius(owner) + hitSize * 1.5f;

        repairing = false;
        if (inHealingZone && health < maxHealth && weapon.healPercentPerSecond > 0f) {
            repairing = true;
            heal(weapon);
        }

        // Only the no-op HoverWeapon aiController may drive autonomous movement.
        // If a player, logic controller or another mod takes over, yield control
        // so this component cannot overwrite that controller's movement.
        if (!isAI()) {
            target = null;
            return;
        }

        if (commanded && behaviorState != RETURN) {
            updateCommand();
            return;
        }

        switch (behaviorState) {
            case RETURN -> updateReturn(orbitX, orbitY, healthRatio);
            case SORTIE -> updateSortie(orbitX, orbitY, healthRatio);
            default -> updateOrbit(orbitX, orbitY, healthRatio);
        }
    }

    private void updateOrbit(float orbitX, float orbitY, float healthRatio) {
        moveToward(orbitX, orbitY, 2f, orbitVelocityX(), orbitVelocityY());

        if (healthRatio < resumeHealthRatio())
            return;

        updateTarget();
        if (target != null) {
            behaviorState = SORTIE;
            updateCombat();
        }
    }

    private void updateReturn(float orbitX, float orbitY, float healthRatio) {
        moveToward(orbitX, orbitY, 2f, orbitVelocityX(), orbitVelocityY());
        setShooting(false);

        if (healthRatio >= resumeHealthRatio()
                && Mathf.dst(x, y, orbitX, orbitY) <= Math.max(5f, hitSize)) {
            behaviorState = ORBIT;
        }
    }

    private void updateSortie(float orbitX, float orbitY, float healthRatio) {
        if (healthRatio <= returnHealthRatio()) {
            behaviorState = RETURN;
            target = null;
            return;
        }

        updateTarget();
        if (target == null) {
            behaviorState = ORBIT;
            moveToward(orbitX, orbitY, 2f, orbitVelocityX(), orbitVelocityY());
            setShooting(false);
            return;
        }

        float targetX = target.getX();
        float targetY = target.getY();
        float weaponRange = Math.max(1f, weapon.range());
        float distanceToTarget = Mathf.dst(x, y, targetX, targetY);
        float keepDistance = pursuitDistance();
        float targetVX = target instanceof Unit unit ? unit.vel.x : 0f;
        float targetVY = target instanceof Unit unit ? unit.vel.y : 0f;

        if (distanceToTarget > keepDistance) {
            moveToward(targetX, targetY, keepDistance, targetVX, targetVY);
        } else {
            Tmp.v1.set(targetVX, targetVY).limit(speed());
            vel.set(Tmp.v1);
        }

        updateCombat();
    }

    private void updateCommand() {
        float targetX = target != null ? target.getX() : commandX;
        float targetY = target != null ? target.getY() : commandY;
        float weaponRange = Math.max(1f, weapon.range());
        float distanceToTarget = Mathf.dst(x, y, targetX, targetY);
        float keepDistance = pursuitDistance();
        float targetVX = target instanceof Unit unit ? unit.vel.x : 0f;
        float targetVY = target instanceof Unit unit ? unit.vel.y : 0f;

        if (distanceToTarget > keepDistance)
            moveToward(targetX, targetY, keepDistance, targetVX, targetVY);
        else {
            Tmp.v1.set(targetVX, targetVY).limit(speed());
            vel.set(Tmp.v1);
        }

        aimAt(targetX, targetY, commandShoot);
    }

    private void updateTarget() {
        if (target != null && Units.invalidateTarget(target, team(), x, y)) {
            target = null;
            findOwnTarget();
            return;
        }

        if (target != null && pursuingOwnTarget)
            return;

        if (target != null && Mathf.dst(owner.x, owner.y,
                target.getX(), target.getY()) > weapon.findRudius * 1.25f) {
            target = null;
            findOwnTarget();
            return;
        }

        retargetTimer -= Time.delta;
        if (retargetTimer > 0f)
            return;

        retargetTimer = Math.max(1f, weapon.retargetInterval);
        target = findClosestTarget(owner.x, owner.y, weapon.findRudius);
        if (target != null) {
            pursuingOwnTarget = false;
        } else {
            findOwnTarget();
        }

    }

    private void findOwnTarget() {
        target = findClosestTarget(x, y, Math.max(0f, weapon.selfFindRudius));
        pursuingOwnTarget = target != null;
        retargetTimer = Math.max(1f, weapon.retargetInterval);
    }

    private Teamc findClosestTarget(float originX, float originY, float range) {
        Teamc closest = null;
        float closestDistance = range;

        // A snapshot avoids resetting EntityGroup.index while units are updating.
        for (Unit unit : Groups.unit.copy()) {
            if (!unitFilter().get(unit))
                continue;
            float distance = Mathf.dst(originX, originY, unit.x, unit.y)
                    - unit.hitSize * 0.5f;
            if (distance <= closestDistance) {
                closest = unit;
                closestDistance = distance;
            }
        }

        for (Building building : Groups.build.copy()) {
            if (!buildingFilter().get(building))
                continue;
            float distance = Mathf.dst(originX, originY, building.x, building.y)
                    - building.block.size * 4f;
            if (distance <= closestDistance) {
                closest = building;
                closestDistance = distance;
            }
        }
        return closest;
    }

    private Boolf<Unit> unitFilter() {
        return unit -> unit.team != team()
                && unit.isValid()
                && unit.checkTarget(type.targetAir, type.targetGround);
    }

    private Boolf<Building> buildingFilter() {
        return building -> type.targetGround
                && building.team != team()
                && building.isValid();
    }

    private void updateCombat() {
        if (target == null) {
            setShooting(false);
            return;
        }

        float aimX = target.getX();
        float aimY = target.getY();
        if (weapon.bullet != null) {
            Vec2 predicted = Predict.intercept((Unit) (Object) this, target, weapon.bullet);
            aimX = predicted.x;
            aimY = predicted.y;
        }
        aimAt(aimX, aimY,
                ((Unit) (Object) this).within(target, Math.max(1f, weapon.range())));
    }

    private void aimAt(float aimX, float aimY, boolean shoot) {
        Unit self = (Unit) (Object) this;
        self.aimX = aimX;
        self.aimY = aimY;
        self.isShooting = shoot;
        self.rotation = Angles.moveToward(
                self.rotation, Angles.angle(x, y, aimX, aimY),
                Math.max(0.1f, type.rotateSpeed) * Time.delta);

        for (WeaponMount mount : self.mounts) {
            if (mount.weapon != weapon)
                continue;
            mount.rotate = true;
            mount.shoot = shoot;
            mount.aimX = aimX;
            mount.aimY = aimY;
            mount.target = target;
        }
    }

    private void setShooting(boolean shooting) {
        Unit self = (Unit) (Object) this;
        self.isShooting = shooting;
        for (WeaponMount mount : self.mounts) {
            if (mount.weapon != weapon)
                continue;
            mount.shoot = shooting;
        }
    }

    private float pursuitDistance() {
        return weapon.pursuitDistance(hitSize);
    }

    private void moveToward(float targetX, float targetY, float keepDistance,
                            float feedVX, float feedVY) {
        float dx = targetX - x;
        float dy = targetY - y;
        float distance = Mathf.len(dx, dy);
        float maxSpeed = Math.max(0.05f, speed());
        Tmp.v2.set(feedVX, feedVY).limit(maxSpeed);
        float correctionSpeed = Math.max(0f, maxSpeed - Tmp.v2.len());

        if (distance > Math.max(1.5f, keepDistance))
            correctionSpeed = Math.min(correctionSpeed, distance - keepDistance);
        else
            correctionSpeed = 0f;

        Tmp.v1.set(dx, dy).nor().scl(correctionSpeed).add(Tmp.v2);
        Tmp.v1.limit(maxSpeed);
        vel.set(Tmp.v1);
        rotation = Angles.moveToward(
                rotation,
                Angles.angle(x, y, targetX, targetY),
                Math.max(0.1f, type.rotateSpeed) * Time.delta);
    }

    private void heal(HoverWeapon config) {
        if (health >= maxHealth || config.healPercentPerSecond <= 0f)
            return;

        health = Math.min(maxHealth,
                health + maxHealth * config.healPercentPerSecond * 0.01f * Time.delta / 60f);
        healthChanged();

        healEffectTimer -= Time.delta;
        if (healEffectTimer <= 0f) {
            Fx.heal.at(x, y, rotation, owner.team.color);
            healEffectTimer = 10f;
        }
    }

    private float orbitX() {
        return owner.x + Angles.trnsx(orbitAngle(), weapon.orbitRadius(owner));
    }

    private float orbitY() {
        return owner.y + Angles.trnsy(orbitAngle(), weapon.orbitRadius(owner));
    }

    private float orbitAngle() {
        return orbitPhase;
    }

    private float orbitVelocityX() {
        float angle = orbitAngle() * Mathf.degRad;
        float tangential = weapon.orbitRadius(owner)
                * Mathf.degRad * weapon.orbitSpeedDegrees(owner) / 60f;
        return owner.vel.x - Mathf.sin(angle) * tangential * orbitTangentScale(tangential);
    }

    private float orbitVelocityY() {
        float angle = orbitAngle() * Mathf.degRad;
        float tangential = weapon.orbitRadius(owner)
                * Mathf.degRad * weapon.orbitSpeedDegrees(owner) / 60f;
        return owner.vel.y + Mathf.cos(angle) * tangential * orbitTangentScale(tangential);
    }

    private float orbitTangentScale(float tangentialSpeed) {
        if (tangentialSpeed <= 0.0001f)
            return 0f;
        float remaining = Math.max(0f, weapon.moveSpeed - owner.vel.len());
        return Math.min(1f, remaining / tangentialSpeed);
    }

    private float returnHealthRatio() {
        return Mathf.clamp(weapon.returnHealthRatio);
    }

    private float resumeHealthRatio() {
        return Mathf.clamp(Math.max(returnHealthRatio(), weapon.resumeHealthRatio));
    }

    private void resolveOwnerAndWeapon() {
        if (type instanceof HoverWeaponUnitType hoverType)
            weapon = hoverType.hoverWeapon;

        if (owner == null && ownerId >= 0)
            owner = Groups.unit.getByID(ownerId);
    }

}
