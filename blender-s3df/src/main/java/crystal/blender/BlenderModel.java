package crystal.blender;

import arc.graphics.*;
import arc.graphics.g3d.*;
import arc.graphics.gl.*;
import arc.util.*;

/**
 * An uploaded Blender mesh shared by one or more model instances.
 *
 * <p>A model owns its GPU {@link Mesh}. Applications should normally obtain
 * models from {@link BlenderModelLibrary}, which also owns and disposes the
 * cached resources.
 */
public final class BlenderModel implements Disposable{
    public final int vertexCount;
    public final float radius;
    public final float minX, minY, minZ;
    public final float maxX, maxY, maxZ;

    private final Mesh mesh;
    private final String source;

    private BlenderModel(BlenderModelData data, Mesh mesh){
        this.source = data.source;
        this.vertexCount = data.vertexCount;
        this.radius = data.radius;
        this.minX = data.minX;
        this.minY = data.minY;
        this.minZ = data.minZ;
        this.maxX = data.maxX;
        this.maxY = data.maxY;
        this.maxZ = data.maxZ;
        this.mesh = mesh;
    }

    /**
     * Uploads validated model data to the active OpenGL context.
     * The caller becomes the owner of the returned model.
     */
    public static BlenderModel upload(BlenderModelData data){
        if(data == null) throw new IllegalArgumentException("Model data cannot be null.");

        Mesh mesh = new Mesh(true, data.vertexCount, 0,
            VertexAttribute.position3,
            VertexAttribute.normal,
            new VertexAttribute(4, Shader.colorAttribute));
        mesh.setVertices(data.vertices());
        return new BlenderModel(data, mesh);
    }

    public String source(){
        return source;
    }

    public boolean isDisposed(){
        return mesh.isDisposed();
    }

    void render(BlenderModelShader shader){
        mesh.render(shader, Gl.triangles);
    }

    @Override
    public void dispose(){
        if(!mesh.isDisposed()){
            mesh.dispose();
        }
    }
}
