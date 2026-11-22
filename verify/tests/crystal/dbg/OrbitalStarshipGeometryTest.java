package crystal.dbg;

import arc.math.geom.Vec3;
import crystal.aviation.render.OrbitalStarship;

/**
 * Checks that orbit parameters stay instance-local and that a planet-facing
 * starship keeps its model -Y axis aimed at the sphere center while moving.
 */
public class OrbitalStarshipGeometryTest{
    public static void main(String[] args){
        run(args);
    }

    public static void run(String[] args){
        boolean ok = true;
        try{
            ok = runChecks();
        }catch(Throwable error){
            error.printStackTrace();
            ok = false;
        }
        System.out.println("[ORBITAL-GEOMETRY] " + (ok ? "PASS" : "FAIL"));
        System.exit(ok ? 0 : 1);
    }

    private static boolean runChecks(){
        float planetRadius = 100f;
        OrbitalStarship first = new OrbitalStarship(
            "geometry-a", OrbitalStarship.Kind.dreadnought,
            0.03f, 12f, 15f, 7f, 0.2f, 0.1f)
            .setOrbitInclination(31f)
            .setSpin(23f)
            .setPlanetFacing(true);
        OrbitalStarship second = new OrbitalStarship(
            "geometry-b", OrbitalStarship.Kind.carrier,
            0.025f, 20f, -70f, -4f, 0.35f, 0.08f)
            .setOrbitInclination(-17f)
            .setSpin(-41f)
            .setPlanetFacing(true);

        boolean ok = true;
        Vec3 localBottom = new Vec3();
        Vec3 bottomDirection = new Vec3();

        for(int step = 0; step < 120; step++){
            float time = step * 0.5f;
            first.update(time, planetRadius);
            second.update(time, planetRadius);

            ok &= checkPlanetFacing(first, localBottom, bottomDirection, time);
            ok &= checkPlanetFacing(second, localBottom, bottomDirection, time);
            ok &= check("first and second instances keep independent radii",
                first.orbitRadius != second.orbitRadius);
        }

        first.update(0f, planetRadius);
        float before = first.orbitRadius;
        first.setOrbit(15f, 7f, 0.7f, 1f).update(0f, planetRadius);
        ok &= check("orbit height is adjustable per instance",
            before + planetRadius * 0.5f, first.orbitRadius, 0.001f);
        ok &= check("second instance is not changed by first instance configuration",
            planetRadius * (1f + 0.35f + 20f * 0.025f + 0.08f), second.orbitRadius, 0.001f);
        return ok;
    }

    private static boolean checkPlanetFacing(OrbitalStarship ship, Vec3 localBottom,
                                             Vec3 bottomDirection, float time){
        Vec3 radial = new Vec3(ship.position).nor();
        float upDot = ship.up.dot(radial);
        float forwardDot = ship.forward.dot(radial);

        ship.projectLocal(localBottom, 0f, -1f, 0f);
        bottomDirection.set(localBottom).sub(ship.position).nor();

        boolean ok = true;
        ok &= check("time " + time + " keeps local +Y radial", 1f, upDot, 0.0001f);
        ok &= check("time " + time + " keeps local +Z tangent", 0f, forwardDot, 0.0001f);
        ok &= check("time " + time + " points model bottom at planet", -1f,
            bottomDirection.dot(radial), 0.0001f);
        return ok;
    }

    private static boolean check(String message, boolean actual){
        if(!actual){
            System.out.println("FAIL: " + message + " expected=true actual=false");
        }
        return actual;
    }

    private static boolean check(String message, float expected, float actual){
        return check(message, expected, actual, 0.00001f);
    }

    private static boolean check(String message, float expected, float actual, float tolerance){
        boolean ok = Math.abs(expected - actual) <= tolerance;
        if(!ok){
            System.out.println("FAIL: " + message + " expected=" + expected + " actual=" + actual);
        }
        return ok;
    }
}
