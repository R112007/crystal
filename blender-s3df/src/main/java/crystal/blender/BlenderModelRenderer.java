package crystal.blender;

import arc.graphics.g3d.*;
import arc.math.geom.*;
import arc.util.*;

/**
 * Renders Blender models with one shared shader.
 *
 * <p>The renderer does not change depth, blend or culling state; the caller
 * decides which states are appropriate for the surrounding scene.
 */
public final class BlenderModelRenderer implements Disposable{
    private final BlenderModelShader shader = new BlenderModelShader();
    private boolean disposed;

    public BlenderModelShader shader(){
        return shader;
    }

    public void render(Camera3D camera, Mat3D worldTransform, Mat3D modelTransform,
                       BlenderModel model){
        if(disposed) throw new IllegalStateException("Blender model renderer has been disposed.");
        if(camera == null || worldTransform == null || modelTransform == null){
            throw new IllegalArgumentException("Camera and transforms cannot be null.");
        }
        if(model == null || model.isDisposed()){
            throw new IllegalArgumentException("Cannot render a null or disposed Blender model.");
        }

        shader.projection.set(camera.combined);
        shader.model.set(worldTransform).mul(modelTransform);
        shader.eye.set(camera.position);
        shader.time = Time.globalTime / 60f;
        shader.bind();
        shader.apply();
        model.render(shader);
    }

    public void render(Camera3D camera, Mat3D worldTransform, BlenderModelInstance instance){
        if(instance == null) throw new IllegalArgumentException("Model instance cannot be null.");
        render(camera, worldTransform, instance.transform, instance.model());
    }

    @Override
    public void dispose(){
        if(!disposed){
            disposed = true;
            shader.dispose();
        }
    }
}
