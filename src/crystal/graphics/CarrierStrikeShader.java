package crystal.graphics;

import arc.Core;
import arc.graphics.gl.Shader;
import arc.math.geom.Vec2;
import mindustry.Vars;

/**
 * Samples the completed game frame and applies the blue-white impact exposure
 * without replacing the scene with an opaque colour wash.
 */
public class CarrierStrikeShader extends Shader{
    public final Vec2 center = new Vec2(0.5f, 0.54f);
    public float time;
    public float flash;
    public float white;
    public float progress;

    public CarrierStrikeShader(){
        super(Vars.tree.get("shaders/carrier-strike.vert"),
            Vars.tree.get("shaders/carrier-strike.frag"));
    }

    @Override
    public void apply(){
        setUniformf("u_resolution",
            Core.graphics.getBackBufferWidth(), Core.graphics.getBackBufferHeight());
        setUniformf("u_time", time);
        setUniformf("u_center", center);
        setUniformf("u_flash", flash);
        setUniformf("u_white", white);
        setUniformf("u_progress", progress);
    }
}
