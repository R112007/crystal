package crystal.blender;

import arc.files.*;
import arc.util.*;

import java.util.*;

/**
 * Loads Blender models relative to a mod root and caches their GPU meshes.
 *
 * <p>Cache keys use {@code /} separators. Repeated loads of the same normalized
 * path return the same {@link BlenderModel}, avoiding duplicate vertex buffers.
 * The library owns all models it creates and disposes them together.
 */
public final class BlenderModelLibrary implements Disposable{
    private final Fi root;
    private final Map<String, BlenderModel> cache = new LinkedHashMap<>();
    private boolean disposed;

    public BlenderModelLibrary(Fi root){
        if(root == null) throw new IllegalArgumentException("Model root cannot be null.");
        this.root = root;
    }

    /**
     * Loads a model from a path relative to the library root.
     */
    public synchronized BlenderModel load(String relativePath){
        String key = normalizePath(relativePath);
        return loadNormalized(key, resolve(key));
    }

    /**
     * Adds a model from an arbitrary file using an explicit cache key.
     * The key is normalized exactly like a relative path.
     */
    public synchronized BlenderModel add(String cacheKey, Fi file){
        String key = normalizePath(cacheKey);
        if(file == null) throw new IllegalArgumentException("Model file cannot be null.");
        return loadNormalized(key, file);
    }

    public synchronized BlenderModel get(String relativePath){
        requireOpen();
        BlenderModel model = cache.get(normalizePath(relativePath));
        return model == null || model.isDisposed() ? null : model;
    }

    public synchronized boolean contains(String relativePath){
        return get(relativePath) != null;
    }

    public synchronized int size(){
        return cache.size();
    }

    /** Disposes and removes one cached model. */
    public synchronized void remove(String relativePath){
        BlenderModel model = cache.remove(normalizePath(relativePath));
        if(model != null) model.dispose();
    }

    /** Reloads one model from disk, replacing the cached GPU mesh. */
    public synchronized BlenderModel reload(String relativePath){
        remove(relativePath);
        return load(relativePath);
    }

    public synchronized void dispose(){
        if(disposed) return;
        disposed = true;
        for(BlenderModel model : cache.values()){
            model.dispose();
        }
        cache.clear();
    }

    private BlenderModel loadNormalized(String key, Fi file){
        requireOpen();

        BlenderModel existing = cache.get(key);
        if(existing != null){
            if(!existing.isDisposed()) return existing;
            cache.remove(key);
        }

        if(!file.exists()){
            throw new IllegalArgumentException("Missing Blender model: " + file);
        }

        BlenderModelData data = BlenderModelData.parse(file.readBytes(), file.path());
        BlenderModel model = BlenderModel.upload(data);
        cache.put(key, model);
        return model;
    }

    private Fi resolve(String normalizedPath){
        Fi current = root;
        for(String segment : normalizedPath.split("/")){
            current = current.child(segment);
        }
        return current;
    }

    private static String normalizePath(String path){
        if(path == null || path.trim().isEmpty()){
            throw new IllegalArgumentException("Model path cannot be empty.");
        }

        String value = path.trim().replace('\\', '/');
        if(value.startsWith("/") || value.indexOf(':') >= 0){
            throw new IllegalArgumentException("Model path must be relative: " + path);
        }

        StringBuilder result = new StringBuilder(value.length());
        for(String segment : value.split("/")){
            if(segment.isEmpty() || segment.equals(".")) continue;
            if(segment.equals("..")){
                throw new IllegalArgumentException("Model path cannot leave the library root: " + path);
            }
            if(result.length() > 0) result.append('/');
            result.append(segment);
        }

        if(result.length() == 0){
            throw new IllegalArgumentException("Model path cannot be empty.");
        }
        return result.toString();
    }

    private void requireOpen(){
        if(disposed) throw new IllegalStateException("Blender model library has been disposed.");
    }
}
