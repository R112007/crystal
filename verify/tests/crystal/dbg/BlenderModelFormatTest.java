package crystal.dbg;

import crystal.blender.BlenderModelData;

import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * CPU-only checks for the shared Blender model format parser.
 */
public class BlenderModelFormatTest{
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
        System.out.println("[BLENDER-MODEL-FORMAT] " + (ok ? "PASS" : "FAIL"));
        System.exit(ok ? 0 : 1);
    }

    private static boolean runChecks() throws Exception{
        boolean ok = true;
        ok &= checkModel(Path.of("assets/models/dreadnought.s3df"));
        ok &= checkModel(Path.of("assets/models/ring-carrier.s3df"));

        BlenderModelData tiny = BlenderModelData.parse(tinyModel(1f, 2f, 3f), "tiny");
        ok &= check("tiny vertex count", 1, tiny.vertexCount);
        ok &= check("tiny minY", 2f, tiny.minY, 0f);
        ok &= check("tiny maxZ", 3f, tiny.maxZ, 0f);

        ok &= rejects("missing header", new byte[15]);
        ok &= rejects("invalid magic", modelHeader(false, BlenderModelData.VERSION, 1, 1f));
        ok &= rejects("unsupported version", modelHeader(true, BlenderModelData.VERSION + 1, 1, 1f));
        ok &= rejects("non-positive vertices", modelHeader(true, BlenderModelData.VERSION, 0, 1f));
        ok &= rejects("negative radius", modelHeader(true, BlenderModelData.VERSION, 1, -1f));

        byte[] truncated = new byte[BlenderModelData.HEADER_BYTES];
        ByteBuffer header = ByteBuffer.wrap(truncated).order(ByteOrder.LITTLE_ENDIAN);
        header.put(new byte[]{'S', '3', 'D', 'F'});
        header.putInt(BlenderModelData.VERSION);
        header.putInt(1);
        header.putFloat(1f);
        ok &= rejects("truncated vertices", truncated);

        byte[] trailing = Arrays.copyOf(tinyModel(1f, 2f, 3f),
            BlenderModelData.HEADER_BYTES + BlenderModelData.FLOATS_PER_VERTEX * Float.BYTES + 1);
        ok &= rejects("trailing bytes", trailing);
        return ok;
    }

    private static boolean checkModel(Path file) throws Exception{
        byte[] bytes = Files.readAllBytes(file);
        BlenderModelData model = BlenderModelData.parse(bytes, file.toString());
        boolean ok = true;
        ok &= check(file + " positive vertex count", model.vertexCount > 0);
        ok &= check(file + " non-negative radius", model.radius >= 0f);
        ok &= check(file + " exact payload size",
            BlenderModelData.HEADER_BYTES
                + (long)model.vertexCount * BlenderModelData.FLOATS_PER_VERTEX * Float.BYTES,
            bytes.length);
        float maxAbs = Math.max(Math.abs(model.minX), Math.max(Math.abs(model.maxX),
            Math.max(Math.abs(model.minY), Math.max(Math.abs(model.maxY),
                Math.max(Math.abs(model.minZ), Math.abs(model.maxZ))))));
        float corner = (float)Math.sqrt(
            Math.max(Math.abs(model.minX), Math.abs(model.maxX)) *
                Math.max(Math.abs(model.minX), Math.abs(model.maxX))
            + Math.max(Math.abs(model.minY), Math.abs(model.maxY)) *
                Math.max(Math.abs(model.minY), Math.abs(model.maxY))
            + Math.max(Math.abs(model.minZ), Math.abs(model.maxZ)) *
                Math.max(Math.abs(model.minZ), Math.abs(model.maxZ))
        );
        ok &= check(file + " radius covers vertices", model.radius + 0.0001f >= maxAbs);
        ok &= check(file + " radius fits bounds", model.radius <= corner + 0.0001f);
        ok &= check(file + " positive Y range", model.minY < model.maxY);
        return ok;
    }

    private static byte[] tinyModel(float x, float y, float z){
        ByteBuffer data = ByteBuffer.allocate(
            BlenderModelData.HEADER_BYTES
                + BlenderModelData.FLOATS_PER_VERTEX * Float.BYTES
        ).order(ByteOrder.LITTLE_ENDIAN);
        data.put(new byte[]{'S', '3', 'D', 'F'});
        data.putInt(BlenderModelData.VERSION);
        data.putInt(1);
        data.putFloat((float)Math.sqrt(x * x + y * y + z * z));
        data.putFloat(x);
        data.putFloat(y);
        data.putFloat(z);
        data.putFloat(0f);
        data.putFloat(1f);
        data.putFloat(0f);
        data.putFloat(1f);
        data.putFloat(1f);
        data.putFloat(1f);
        data.putFloat(1f);
        return data.array();
    }

    private static byte[] modelHeader(boolean validMagic, int version, int vertices, float radius){
        ByteBuffer data = ByteBuffer.allocate(BlenderModelData.HEADER_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN);
        data.put(validMagic ? new byte[]{'S', '3', 'D', 'F'} : new byte[]{'X', '3', 'D', 'F'});
        data.putInt(version);
        data.putInt(vertices);
        data.putFloat(radius);
        return data.array();
    }

    private static boolean rejects(String message, byte[] bytes){
        try{
            BlenderModelData.parse(bytes, message);
            return check(message + " should fail", false);
        }catch(IllegalArgumentException expected){
            return true;
        }
    }

    private static boolean check(String message, boolean actual){
        if(!actual){
            System.out.println("FAIL: " + message + " expected=true actual=false");
        }
        return actual;
    }

    private static boolean check(String message, long expected, long actual){
        boolean ok = expected == actual;
        if(!ok){
            System.out.println("FAIL: " + message + " expected=" + expected + " actual=" + actual);
        }
        return ok;
    }

    private static boolean check(String message, float expected, float actual, float tolerance){
        boolean ok = Math.abs(expected - actual) <= tolerance;
        if(!ok){
            System.out.println("FAIL: " + message + " expected=" + expected + " actual=" + actual);
        }
        return ok;
    }
}
