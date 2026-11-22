package crystal.dbg;

import crystal.gen.HoverWeaponEntityc;
import crystal.gen.HoverWeaponEntity;
import crystal.test.HoverWeaponTest;
import crystal.type.weapons.HoverWeaponUnitType;
import arc.graphics.g2d.TextureRegion;
import arc.math.Angles;
import arc.util.Time;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.core.World;
import mindustry.entities.units.UnitController;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.entities.units.WeaponMount;
import mindustry.graphics.Layer;
import mindustry.type.Weapon;
import mindustry.world.Tile;
import mindustry.world.Tiles;

/**
 * Headless regression for spawning/tracking the hover weapon entity.
 *
 * The test verifies the parent controller creates exactly the configured number
 * of entities, does not duplicate them on subsequent updates, and keeps all
 * owner/slot links serializable.
 */
public class HoverWeaponSimulationTest {
    private static boolean ok = true;

    public static void run(String[] args) {
        try {
            setupWorld();
            check("duplicate weapon names create unique unit types", true,
                    !HoverWeaponTest.orbitingWeapon.hoverUnit.name.equals(
                            HoverWeaponTest.orbitingWeapon1.hoverUnit.name));
            check("center keeps all configured weapons", 3,
                    HoverWeaponTest.centreUnit.weapons.size);
            arc.struct.Seq<Weapon> secondaryWeapons = new arc.struct.Seq<>();
            while (HoverWeaponTest.centreUnit.weapons.size > 1)
                secondaryWeapons.add(HoverWeaponTest.centreUnit.weapons.remove(1));

            boolean previousUnitCap = HoverWeaponTest.orbitingWeapon.useUnitCap;
            HoverWeaponUnitType childType = HoverWeaponTest.orbitingWeapon.hoverUnit;
            boolean previousChildUnitCap = childType.useUnitCap;
            HoverWeaponTest.orbitingWeapon.useUnitCap = false;
            childType.useUnitCap = false;
            Unit center = HoverWeaponTest.centreUnit.spawn(Team.sharded, 128f, 128f);
            center.dead(false);
            center.health(center.maxHealth());
            check("center was added to the unit group", true, center.isAdded());
            check("weapon has a child unit type", true, HoverWeaponTest.orbitingWeapon.hoverUnit != null);
            check("follow test isolates the primary weapon", 1,
                    HoverWeaponTest.centreUnit.weapons.size);
            check("weapon unit is not mirrored", 1,
                    childType.weapons.size);
            check("second weapon unit is not mirrored", 1,
                    HoverWeaponTest.orbitingWeapon1.hoverUnit.weapons.size);
            check("weapon hit size uses collision fallback before the atlas is ready", 8f,
                    HoverWeaponTest.orbitingWeapon.collisionHitSize());
            TextureRegion previousRegion = HoverWeaponTest.orbitingWeapon.region;
            HoverWeaponTest.orbitingWeapon.region = new TextureRegion();
            HoverWeaponTest.orbitingWeapon.region.width = 96;
            HoverWeaponTest.orbitingWeapon.region.height = 80;
            HoverWeaponTest.orbitingWeapon.region.scale = 1f;
            check("weapon hit size adapts to texture dimensions", 12f,
                    HoverWeaponTest.orbitingWeapon.collisionHitSize());
            float pursuitDistance = HoverWeaponTest.orbitingWeapon.pursuitDistance(8f);
            check("long range weapon keeps a ranged pursuit distance", true,
                    pursuitDistance > HoverWeaponTest.orbitingWeapon.attackKeepDistance
                            && pursuitDistance < HoverWeaponTest.orbitingWeapon.range());
            HoverWeaponTest.orbitingWeapon.region = previousRegion;
            check("center is not treated as a child", false,
                    center.type == childType);
            check("headless run is server-authoritative", false, Vars.net.client());
            check("center is alive", false, center.dead);
            WeaponMount hoverMount = null;
            for (WeaponMount mount : center.mounts) {
                if (mount.weapon == HoverWeaponTest.orbitingWeapon)
                    hoverMount = mount;
            }
            check("center has the configured weapon mount", true, hoverMount != null);

            if (hoverMount != null)
                HoverWeaponTest.orbitingWeapon.update(center, hoverMount);

            HoverWeaponEntity spawned = firstSpawned();
            check("child is alive immediately after spawn", false,
                    spawned != null && spawned.dead);
            check("child owner resolved immediately", center,
                    spawned == null ? null : spawned.owner);
            check("child starts on its orbit instead of the spawn point", true,
                    spawned != null
                            && Math.abs(Mathf.dst(center.x, center.y, spawned.x, spawned.y)
                            - HoverWeaponTest.orbitingWeapon.orbitRadius(center)) < 2f);
            float configuredRadius = HoverWeaponTest.orbitingWeapon.hoverRudius;
            HoverWeaponTest.orbitingWeapon.hoverRudius = 15f;
            check("configured orbit radius is authoritative", 15f,
                    HoverWeaponTest.orbitingWeapon.orbitRadius(center));
            HoverWeaponTest.orbitingWeapon.hoverRudius = configuredRadius;
            updateUnits(1);
            spawned = firstSpawned();
            check("child survives its first update", false,
                    spawned != null && spawned.dead);

            updateUnits(5);
            int initial = countChildren();
            check("configured child count", HoverWeaponTest.orbitingWeapon.count, initial);

            updateUnits(30);
            check("children are not duplicated", initial, countChildren());

            HoverWeaponEntityc first = firstChild();
            float idlePhase = first == null ? 0f : first.orbitPhase();
            updateUnits(1);
            float idleStep = first == null ? 0f
                    : Angles.angleDist(first.orbitPhase(), idlePhase);
            center.controller(new ManualController());
            updateUnits(1);
            float movingStep = first == null ? 0f
                    : Angles.angleDist(first.orbitPhase(), idlePhase + idleStep);
            check("orbit phase has no speed-change jump", true,
                    idleStep < 5f && movingStep < 5f);

            center.controller(new ManualController());
            Unit controlledTarget = UnitTypes.dagger.spawn(
                    Team.crux, center.x + 30f, center.y);
            controlledTarget.dead(false);
            hoverMount.target = controlledTarget;
            hoverMount.aimX = controlledTarget.x;
            hoverMount.aimY = controlledTarget.y;
            hoverMount.shoot = true;
            center.isShooting = true;
            HoverWeaponTest.orbitingWeapon.update(center, hoverMount);
            WeaponMount childWeaponMount = null;
            for (WeaponMount mount : ((Unit) first).mounts) {
                if (mount.weapon == HoverWeaponTest.orbitingWeapon)
                    childWeaponMount = mount;
            }
            check("center weapon target is copied to orbiting weapon", controlledTarget,
                    childWeaponMount == null ? null : childWeaponMount.target);
            check("center weapon fire command is copied to orbiting weapon", true,
                    childWeaponMount != null && childWeaponMount.shoot);
            hoverMount.target = null;
            hoverMount.shoot = false;
            center.isShooting = false;
            HoverWeaponTest.orbitingWeapon.update(center, hoverMount);
            check("center weapon can release orbiting command", false,
                    first != null && first.commanded());
            check("released command no longer forces orbiting fire", false,
                    first != null && first.commandShoot());
            check("released command clears the attack position", true,
                    first != null && first.commandX() == 0f && first.commandY() == 0f);
            controlledTarget.remove();

            center.isShooting = true;
            center.aimX = center.x + 90f;
            center.aimY = center.y - 40f;
            HoverWeaponTest.orbitingWeapon.update(center, hoverMount);
            check("player attack position reaches orbiting weapon", true,
                    first != null && first.commanded()
                            && Mathf.dst(first.commandX(), first.commandY(),
                            center.aimX, center.aimY) < 0.01f);
            check("player attack position enables orbiting fire", true,
                    first != null && first.commandShoot());
            center.isShooting = false;
            HoverWeaponTest.orbitingWeapon.update(center, hoverMount);
            check("releasing player attack restores autonomous control", false,
                    first != null && first.commanded());
            ((Unit) first).update();
            check("released attack clears stale mount fire", false,
                    childWeaponMount != null && childWeaponMount.shoot);

            Unit firstVictim = UnitTypes.dagger.spawn(
                    Team.crux,
                    center.x + HoverWeaponTest.orbitingWeapon.findRudius * 0.95f,
                    center.y);
            Groups.unit.updatePhysics();
            Unit chainedWeapon = (Unit) first;
            chainedWeapon.set(center.x - 100f, center.y);
            center.vel.set(0f, 0f);
            float initialTargetDistance = Mathf.dst(
                    chainedWeapon.x, chainedWeapon.y, firstVictim.x, firstVictim.y);
            for (int i = 0; i < 30; i++)
                chainedWeapon.update();
            check("autonomous search starts from center range", firstVictim,
                    first == null ? null : first.target());
            float finalTargetDistance = Mathf.dst(
                    chainedWeapon.x, chainedWeapon.y, firstVictim.x, firstVictim.y);
            check("autonomous target is actively pursued", true,
                    finalTargetDistance < initialTargetDistance - 5f);
            firstVictim.remove();
            chainedWeapon.set(center.x - 100f, center.y);

            float childRadialX = chainedWeapon.x - center.x;
            float childRadialY = chainedWeapon.y - center.y;
            float childRadial = Math.max(1f, Mathf.len(childRadialX, childRadialY));
            float chainedDistance = HoverWeaponTest.orbitingWeapon.findRudius + 30f;
            Unit chainSecond = UnitTypes.dagger.spawn(
                    Team.crux,
                    center.x + childRadialX / childRadial * chainedDistance,
                    center.y + childRadialY / childRadial * chainedDistance);
            Groups.unit.updatePhysics();
            for (int i = 0; i < 30; i++)
                chainedWeapon.update();
            check("killed target chains to the weapon's own search range", chainSecond,
                    first == null ? null : first.target());
            check("chained target may be outside center search range", true,
                    Mathf.dst(center.x, center.y, chainSecond.x, chainSecond.y)
                            > HoverWeaponTest.orbitingWeapon.findRudius);
            chainSecond.remove();

            Unit loneOwnTarget = UnitTypes.dagger.spawn(
                    Team.crux,
                    center.x + childRadialX / childRadial * chainedDistance,
                    center.y + childRadialY / childRadial * chainedDistance);
            Groups.unit.updatePhysics();
            for (int i = 0; i < 30; i++)
                chainedWeapon.update();
            check("weapon finds enemies in its own range without a center target",
                    loneOwnTarget, first == null ? null : first.target());
            loneOwnTarget.remove();

            check("child belongs to center", center.id, first == null ? -1 : first.ownerId());
            check("child has a stable slot", true, first != null && first.slot() >= 0);
            check("child is targetable", true,
                    first != null && ((Unit) first).targetable(Team.crux));
            check("default body textures are disabled", false, childType.drawBody);
            check("default cell textures are disabled", false, childType.drawCell);
            check("weapon draws above its own laser effects", true,
                    childType.flyingLayer > Layer.flyingUnit);
            check("weapon stats sprite and name are hidden", false,
                    HoverWeaponTest.orbitingWeapon.showStatSprite);
            check("default shadows are disabled", false, childType.drawSoftShadow);
            check("execution unit has no engine definitions", 0,
                    childType.engines.size);
            check("execution unit engine size is zero", 0f,
                    childType.engineSize);
            check("execution units do not consume the normal unit cap", false,
                    childType.useUnitCap);

            Unit firstUnit = (Unit) first;
            check("child starts alive", false, firstUnit.dead);
            check("child health is positive", true, firstUnit.health > 0f);
            check("child health is initialized", HoverWeaponTest.orbitingWeapon.health,
                    firstUnit.maxHealth);
            check("child supports the test environment", true,
                    firstUnit.type.supportsEnv(Vars.state.rules.env));
            firstUnit.controller(new ManualController());
            check("manual controller installed", true,
                    firstUnit.controller() instanceof ManualController);
            check("manual controller is non-AI", false, firstUnit.isAI());
            check("manual child is alive", false, firstUnit.dead);
            firstUnit.update();
            check("manual control is not overwritten", 3f, firstUnit.vel().x);

            float previousBuildTime = HoverWeaponTest.orbitingWeapon.buildTime;
            HoverWeaponTest.orbitingWeapon.buildTime = 1f;
            Time.delta = 1f;
            firstUnit.remove();
            center.update();
            check("destroyed child is rebuilt", initial, countChildren());
            HoverWeaponTest.orbitingWeapon.buildTime = previousBuildTime;

            center.controller(new ManualController());
            center.update();
            check("manual center movement is not overwritten", 3f, center.vel().x);

            HoverWeaponEntity rebuilt = firstSpawned();
            if (rebuilt != null) {
                rebuilt.health(rebuilt.maxHealth * 0.5f);
                rebuilt.set(center.x, center.y);
                float beforeRepairHealth = rebuilt.health;
                rebuilt.update();
                check("repair state is exposed for the green beam", true, rebuilt.repairing());
                check("repairing weapon regains health", true,
                        rebuilt.health > beforeRepairHealth);
            }

            float startX = center.x;
            updateUnits(30);
            float maxChildDistance = 0f;
            for (Unit unit : Groups.unit) {
                if (unit.type == childType) {
                    maxChildDistance = Math.max(maxChildDistance,
                            Mathf.dst(center.x, center.y, unit.x, unit.y));
                }
            }
            check("controlled center moves", true, center.x > startX + 20f);
            float stationLimit = HoverWeaponTest.orbitingWeapon.orbitRadius(center) + 45f;
            System.out.println("[HOVER-WEAPON] station distance: "
                    + maxChildDistance + "/" + stationLimit);
            check("orbiting weapons keep station while following", true,
                    maxChildDistance <= stationLimit);

            Unit friendly = UnitTypes.alpha.spawn(Team.sharded, 150f, 150f);
            Unit enemy = UnitTypes.dagger.spawn(Team.crux, 170f, 150f);
            friendly.dead(false);
            enemy.dead(false);
            friendly.health(friendly.maxHealth());
            enemy.health(enemy.maxHealth());
            friendly.controller(new ManualController());
            enemy.controller(new ManualController());
            friendly.update();
            enemy.update();
            check("friendly movement is unaffected", 3f, friendly.vel().x);
            check("enemy movement is unaffected", 3f, enemy.vel().x);

            center.remove();
            updateUnits(3);
            check("children despawn with their center", 0, countChildren());
            HoverWeaponTest.centreUnit.weapons.addAll(secondaryWeapons);
            HoverWeaponTest.orbitingWeapon.useUnitCap = previousUnitCap;
            childType.useUnitCap = previousChildUnitCap;
        } catch (Throwable t) {
            t.printStackTrace();
            ok = false;
        }

        System.out.println("[HOVER-WEAPON] " + (ok ? "PASS" : "FAIL"));
        System.exit(ok ? 0 : 1);
    }

    private static void setupWorld() {
        Vars.state.teams = new Teams();
        Vars.state.set(State.playing);
        Vars.state.rules.defaultTeam = Team.sharded;
        Vars.state.rules.waveTeam = Team.crux;
        Vars.state.rules.infiniteResources = true;
        Vars.world = new World();

        Tiles tiles = new Tiles(48, 48);
        for (int y = 0; y < 48; y++) {
            for (int x = 0; x < 48; x++) {
                tiles.set(x, y, new Tile(x, y, Blocks.stone, Blocks.air, Blocks.air));
            }
        }
        Vars.world.tiles = tiles;
    }

    private static void updateUnits(int frames) {
        for (int i = 0; i < frames; i++) {
            Groups.unit.each(Unit::update);
        }
    }

    private static int countChildren() {
        return Groups.unit.count(unit ->
                unit.type == HoverWeaponTest.orbitingWeapon.hoverUnit);
    }

    private static HoverWeaponEntityc firstChild() {
        for (Unit unit : Groups.unit) {
            if (unit.type == HoverWeaponTest.orbitingWeapon.hoverUnit)
                return (HoverWeaponEntityc) unit;
        }
        return null;
    }

    private static HoverWeaponEntity firstSpawned() {
        for (Unit unit : Groups.unit) {
            if (unit.type == HoverWeaponTest.orbitingWeapon.hoverUnit)
                return (HoverWeaponEntity) unit;
        }
        return null;
    }

    private static void check(String label, Object expected, Object actual) {
        boolean pass = expected == null ? actual == null : expected.equals(actual);
        ok &= pass;
        System.out.println("[HOVER-WEAPON] " + label + ": " + actual + "/" + expected
                + (pass ? " OK" : " FAIL"));
    }

    private static final class ManualController implements UnitController {
        private Unit unit;

        @Override
        public void unit(Unit unit) {
            this.unit = unit;
        }

        @Override
        public Unit unit() {
            return unit;
        }

        @Override
        public boolean isValidController() {
            return true;
        }

        @Override
        public void updateUnit() {
            // Deliberately choose a velocity that the orbit controller would overwrite.
            unit.vel.set(3f, 0f);
        }
    }
}
