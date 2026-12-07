package crystal.blender;

import arc.graphics.g3d.*;
import arc.math.geom.*;

/**
 * A world-space placement of a shared Blender model.
 * The instance references, but does not own, its model.
 */
public final class BlenderModelInstance{
    public final Mat3D transform = new Mat3D();
    private BlenderModel model;

    public BlenderModelInstance(BlenderModel model){
        setModel(model);
    }

    public BlenderModel model(){
        return model;
    }

    public void setModel(BlenderModel model){
        if(model == null) throw new IllegalArgumentException("Model cannot be null.");
        this.model = model;
    }

    public void render(BlenderModelRenderer renderer, Camera3D camera, Mat3D worldTransform){
        renderer.render(camera, worldTransform, this);
    }
}
