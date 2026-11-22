package crystal.type.weapons;

import crystal.gen.HoverWeaponEntity;
import mindustry.gen.Unit;
import mindustry.entities.units.AIController;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;

/**
 * 由 {@link HoverWeapon} 生成的独立武器单位类型。
 *
 * <p>该类型由 {@link HoverWeapon} 自动创建并注册。构造时会把 HoverWeapon
 * 放入自身武器列表，因此中心单位和武器子单位共用同一套子弹、冷却、特效参数。</p>
 */
public class HoverWeaponUnitType extends UnitType {
    public final HoverWeapon hoverWeapon;

    public HoverWeaponUnitType(String name, HoverWeapon hoverWeapon) {
        super(name);
        if (hoverWeapon == null)
            throw new IllegalArgumentException("hoverWeapon must not be null");

        this.hoverWeapon = hoverWeapon;
        hoverWeapon.hoverUnit = this;

        constructor = HoverWeaponEntity::create;
        aiController = () -> new AIController() {
            @Override
            public void updateUnit() {
                // 全部移动、索敌和返航逻辑由 HoverWeaponEntityComp 执行。
            }
        };

        syncFromWeapon(hoverWeapon);
        flying = true;
        flyingLayer = Layer.flyingUnit + 2f;
        hovering = true;
        lowAltitude = true;
        targetAir = true;
        targetGround = true;
        targetable = true;
        hittable = true;
        createWreck = false;
        createScorch = false;
        playerControllable = false;
        logicControllable = false;
        controlSelectGlobal = false;
        allowedInPayloads = false;
        pickupUnits = false;
        hidden = true;

        // The weapon entity only needs the weapon layer. Disabling the default
        // unit body/cell/shadow layers prevents missing or duplicate sprites.
        drawBody = false;
        drawCell = false;
        drawItems = false;
        drawShields = false;
        drawSoftShadow = false;
        drawMinimap = false;
        outlines = false;
        alwaysCreateOutline = false;
        engines.clear();
        engineSize = 0f;
        engineOffset = 0f;
        engineLayer = 0f;
        trailLength = 0;

        weapons.add(hoverWeapon);
    }

    /** Applies weapon settings that may be assigned after the constructor returns. */
    public void syncFromWeapon(HoverWeapon weapon) {
        health = Math.max(1f, weapon.health);
        speed = Math.max(0.1f, weapon.moveSpeed);
        rotateSpeed = weapon.rotateSpeed;
        hitSize = weapon.collisionHitSize();
        useUnitCap = weapon.useUnitCap;
    }

    @Override
    public void drawEngines(Unit unit) {
        // Weapon execution units must not render unit engine flames or trails.
    }

    @Override
    public void drawSoftShadow(Unit unit) {
        // The weapon draws its own shape-matched shadow.
    }

    @Override
    public void drawShadow(Unit unit) {
        // UnitType.draw() also renders the hard unit shadow for flying units.
        // With no regular unit body this falls back to a rectangular atlas
        // region, which is the square shadow users see. The weapon region is
        // rendered separately by HoverWeapon.draw().
    }
}
