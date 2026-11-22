package crystal.test;

import arc.graphics.Color;
import crystal.content.CFx;
import crystal.graphics.CPal;
import crystal.type.weapons.HoverWeapon;
import mindustry.content.Fx;
import mindustry.content.StatusEffects;
import mindustry.content.UnitTypes;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.LaserBulletType;
import mindustry.entities.bullet.LightningBulletType;
import mindustry.gen.UnitEntity;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;

import static crystal.Crystal.name;

public class HoverWeaponTest {
    public static UnitType centreUnit;
    public static HoverWeapon orbitingWeapon, orbitingWeapon1, orbitingWeapon2;

    public static void load() {
        orbitingWeapon = new HoverWeapon(name("move1")) {{
            this.reload = 10f;
            this.recoil = 2f;
            bullet = new BasicBulletType(6f, 25f) {
                {
                    this.width = 8;
                    this.height = 12;
                    this.lifetime = 30;
                    this.shootEffect = Fx.shootSmallSmoke;
                    this.frontColor = CPal.light_blue1;
                    this.hitEffect = CFx.airmisslesmall;
                    this.despawnEffect = CFx.airmisslesmall;
                }
            };
            count = 3;
            hoverRudius = 100f;
            findRudius = 200f;
            returnHealthRatio = 0.35f;
            resumeHealthRatio = 0.9f;
        }};
        orbitingWeapon2 = new HoverWeapon(name("move2")) {{
            this.reload = 10f;
            this.recoil = 2f;
            bullet = new LaserBulletType() {{
                damage = 45f;
                recoil = 0f;
                sideAngle = 45f;
                sideWidth = 1f;
                sideLength = 70f;
                healPercent = 10f;
                collidesTeam = true;
                length = 150f;
                colors = new Color[]{Pal.heal.cpy().a(0.4f), CPal.light_blue1, Color.white};
            }};
            count = 4;
            hoverRudius = 180f;
            findRudius = 300f;
            returnHealthRatio = 0.35f;
            resumeHealthRatio = 0.9f;
            hoverSpeed = -50;
        }};
        orbitingWeapon1 = new HoverWeapon(name("move1")) {{
            this.reload = 10f;
            this.recoil = 2f;
            bullet = new LightningBulletType() {{
                lightningColor = hitColor = CPal.light_blue1;
                damage = 15f;
                lightningLength = 8;
                lightningLengthRand = 7;
                shootEffect = Fx.shootHeal;
                healPercent = 2f;

                lightningType = new BulletType(0.0001f, 0f) {{
                    lifetime = Fx.lightning.lifetime;
                    hitEffect = Fx.hitLancer;
                    despawnEffect = Fx.none;
                    status = StatusEffects.shocked;
                    statusDuration = 10f;
                    hittable = false;
                    healPercent = 1.6f;
                    collidesTeam = true;
                }};
            }};
            count = 4;
            hoverRudius = 130f;
            findRudius = 250f;
            returnHealthRatio = 0.35f;
            resumeHealthRatio = 0.9f;
        }};
        centreUnit = new UnitType("move") {{
            this.hitSize = 11f;
            this.rotateSpeed = 5f;
            this.itemCapacity = 30;
            this.constructor = UnitEntity::create;
            this.controller = UnitTypes.flare.controller;
            this.canDrown = false;
            this.circleTarget = false;
            this.forceMultiTarget = true;
            this.buildSpeed = 0f;
            this.flying = true;
            this.speed = 1.3f;
            this.health = 1150;
            this.engineSize = 2.5f;
            this.engineOffset = 7.2f;
            this.armor = 5;
            weapons.add(orbitingWeapon, orbitingWeapon1, orbitingWeapon2);
        }};
    }
}
