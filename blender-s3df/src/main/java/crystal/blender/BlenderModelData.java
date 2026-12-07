package crystal.blender;

import java.nio.*;
import java.util.*;

/**
 * Validated CPU-side data decoded from a Blender-exported {@code S3DF} model.
 *
 * <p>Version 1 consists of a 16-byte little-endian header followed by ten
 * floats per vertex: position XYZ, normal XYZ and RGBA. This class has no GPU
 * dependency, so model files can be inspected or validated before upload.
 */
public final class BlenderModelData{
    /** ASCII {@code S3DF} interpreted as a little-endian integer. */
    public static final int MAGIC = 0x46443353;
    public static final int VERSION = 1;
    public static final int FLOATS_PER_VERTEX = 10;
    public static final int HEADER_BYTES = 16;

    public final String source;
    public final int vertexCount;
    public final float radius;
    public final float minX, minY, minZ;
    public final float maxX, maxY, maxZ;

    private final float[] vertices;

    private BlenderModelData(String source, int vertexCount, float radius, float[] vertices,
                             float minX, float minY, float minZ,
                             float maxX, float maxY, float maxZ){
        this.source = source;
        this.vertexCount = vertexCount;
        this.radius = radius;
        this.vertices = vertices;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public static BlenderModelData parse(byte[] bytes){
        return parse(bytes, "<memory>");
    }

    public static BlenderModelData parse(byte[] bytes, String source){
        Objects.requireNonNull(bytes, "bytes");
        String label = source == null || source.isEmpty() ? "<memory>" : source;
        if(bytes.length < HEADER_BYTES){
            throw invalid(label, "file is shorter than the " + HEADER_BYTES + "-byte header");
        }

        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int magic = data.getInt();
        if(magic != MAGIC){
            throw invalid(label, "expected magic S3DF");
        }

        int version = data.getInt();
        if(version != VERSION){
            throw invalid(label, "unsupported version " + version + " (expected " + VERSION + ")");
        }

        int vertexCount = data.getInt();
        if(vertexCount <= 0){
            throw invalid(label, "vertex count must be positive, got " + vertexCount);
        }

        float radius = data.getFloat();
        if(!Float.isFinite(radius) || radius < 0f){
            throw invalid(label, "invalid bounding radius " + radius);
        }

        long vertexBytes = (long)vertexCount * FLOATS_PER_VERTEX * Float.BYTES;
        long expectedBytes = HEADER_BYTES + vertexBytes;
        if(expectedBytes > bytes.length){
            throw invalid(label, "truncated mesh: expected " + expectedBytes
                + " bytes, found " + bytes.length);
        }
        if(expectedBytes < bytes.length){
            throw invalid(label, "unexpected trailing data: expected " + expectedBytes
                + " bytes, found " + bytes.length);
        }

        float[] vertices = new float[vertexCount * FLOATS_PER_VERTEX];
        data.asFloatBuffer().get(vertices);

        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;

        for(int i = 0; i < vertices.length; i += FLOATS_PER_VERTEX){
            for(int component = 0; component < FLOATS_PER_VERTEX; component++){
                if(!Float.isFinite(vertices[i + component])){
                    throw invalid(label, "vertex " + (i / FLOATS_PER_VERTEX)
                        + " contains a non-finite value at component " + component);
                }
            }

            float x = vertices[i];
            float y = vertices[i + 1];
            float z = vertices[i + 2];
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }

        return new BlenderModelData(label, vertexCount, radius, vertices,
            minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Internal upload buffer. Callers must not mutate or retain this array. */
    float[] vertices(){
        return vertices;
    }

    private static IllegalArgumentException invalid(String source, String reason){
        return new IllegalArgumentException("Invalid Blender model '" + source + "': " + reason);
    }
}
