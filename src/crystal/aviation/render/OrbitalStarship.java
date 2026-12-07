package crystal.aviation.render;

import arc.math.Mathf;
import arc.graphics.g3d.*;
import arc.math.geom.*;
import arc.struct.Seq;
import crystal.blender.*;

/**
 * 一艘可配置的轨道星舰。
 *
 * <p>位置和朝向都保存在星球局部坐标系中。每帧根据轨道角度、速度、高度和
 * 模型包围半径更新实例矩阵。模型局部 +Y 是舰背，局部 -Y 是舰底；开启
 * {@link #bottomFacesPlanet} 后，-Y 会随轨道移动持续朝向球心。
 */
public final class OrbitalStarship{
    public enum Kind{
        dreadnought,
        carrier
    }

    /** 可从代码切换的舰体造型；模型路径相对于模组根目录。 */
    public static final class Skin{
        public final String id;
        public final String displayName;
        public final String modelPath;

        public Skin(String id, String displayName, String modelPath){
            this.id = id;
            this.displayName = displayName;
            this.modelPath = modelPath;
        }
    }

    public final String name;
    public final Kind kind;
    public final Mat3D transform = new Mat3D();
    public final Vec3 position = new Vec3();
    public final Vec3 right = new Vec3();
    public final Vec3 up = new Vec3();
    public final Vec3 forward = new Vec3();

    /** Blender 模型相对模组根目录的路径。为空时使用程序化模型。 */
    public String modelPath = "";
    private final Seq<Skin> skins = new Seq<>();
    private String skinId = "";
    /** 轨道角度，单位为度。 */
    public float orbitAngle;
    /** 轨道角速度，单位为度/秒。 */
    public float orbitSpeed;
    /** 相对星球表面的轨道高度，单位为星球半径。 */
    public float orbitHeight;
    /** 轨道半径相对星球半径的额外倍率。 */
    public float orbitRadiusScale = 1f;
    /** 轨道面相对赤道的倾角，单位为度。 */
    public float orbitInclination;
    /** 绕舰体轴线的切向旋转，单位为度。不会破坏底部朝向。 */
    public float spin;
    /** 模型缩放，以星球半径为单位。 */
    public float scale;
    /** 舰体外接球与星球表面之间的额外间隙。 */
    public float clearance;
    /** 是否强制局部 -Y 舰底朝向球心。 */
    public boolean bottomFacesPlanet = true;
    /** 舰底投放/主炮口在模型局部 Y 轴上的位置。 */
    public float emitterLocalY = -5.5f;

    public BlenderModel model;
    public float modelRadius;
    public float orbitRadius;

    public OrbitalStarship(String name, Kind kind, float scale, float modelRadius,
                           float orbitAngle, float orbitSpeed, float orbitHeight, float clearance){
        this.name = name;
        this.kind = kind;
        this.scale = scale;
        this.modelRadius = modelRadius;
        this.orbitAngle = orbitAngle;
        this.orbitSpeed = orbitSpeed;
        this.orbitHeight = orbitHeight;
        this.clearance = clearance;
    }

    public OrbitalStarship setModelPath(String modelPath){
        this.modelPath = modelPath == null ? "" : modelPath;
        return this;
    }

    /**
     * 注册一个可由代码切换的造型。第一个注册项会成为初始造型。
     */
    public OrbitalStarship addSkin(String id, String displayName, String modelPath){
        if(id == null || id.trim().isEmpty()){
            throw new IllegalArgumentException("Ship skin id cannot be empty.");
        }
        if(modelPath == null || modelPath.trim().isEmpty()){
            throw new IllegalArgumentException("Ship skin model path cannot be empty.");
        }
        if(skin(id) != null){
            throw new IllegalArgumentException("Duplicate ship skin id: " + id);
        }

        Skin skin = new Skin(
            id.trim(),
            displayName == null || displayName.trim().isEmpty() ? id.trim() : displayName.trim(),
            modelPath.trim()
        );
        skins.add(skin);
        if(skinId.isEmpty()) setSkin(skin.id);
        return this;
    }

    /** 只修改当前造型选择，不自行加载 GPU 模型。 */
    public OrbitalStarship setSkin(String id){
        Skin selected = skin(id);
        if(selected == null){
            throw new IllegalArgumentException("Unknown skin '" + id + "' for " + name);
        }
        skinId = selected.id;
        modelPath = selected.modelPath;
        return this;
    }

    public Skin skin(String id){
        if(id == null) return null;
        for(Skin skin : skins){
            if(skin.id.equals(id)) return skin;
        }
        return null;
    }

    public Skin currentSkin(){
        return skin(skinId);
    }

    public String getSkinId(){
        return skinId;
    }

    public Seq<Skin> getSkins(){
        return skins;
    }

    public OrbitalStarship setModel(BlenderModel model){
        this.model = model;
        if(model != null){
            modelRadius = model.radius;
        }
        return this;
    }

    /** 原子地切换造型和对应模型，避免一帧内路径与网格不一致。 */
    public OrbitalStarship applySkin(String id, BlenderModel model){
        setSkin(id);
        return setModel(model);
    }

    public OrbitalStarship setOrbit(float angle, float speed, float height, float radiusScale){
        orbitAngle = angle;
        orbitSpeed = speed;
        orbitHeight = height;
        orbitRadiusScale = radiusScale;
        return this;
    }

    public OrbitalStarship setOrbitInclination(float degrees){
        orbitInclination = Mathf.clamp(degrees, -89f, 89f);
        return this;
    }

    public OrbitalStarship setOrbitHeight(float height){
        orbitHeight = Math.max(0f, height);
        return this;
    }

    public OrbitalStarship setOrbitRadiusScale(float radiusScale){
        orbitRadiusScale = Math.max(0f, radiusScale);
        return this;
    }

    public OrbitalStarship setScale(float scale){
        this.scale = Math.max(0.0001f, scale);
        return this;
    }

    public OrbitalStarship setSpin(float degrees){
        spin = degrees;
        return this;
    }

    public OrbitalStarship setPlanetFacing(boolean value){
        bottomFacesPlanet = value;
        return this;
    }

    public OrbitalStarship setEmitter(float localY){
        emitterLocalY = localY;
        return this;
    }

    public void update(float elapsedSeconds, float planetRadius){
        float angle = (orbitAngle + elapsedSeconds * orbitSpeed) * Mathf.degRad;
        float envelope = modelRadius * scale;
        orbitRadius = planetRadius * (orbitRadiusScale + orbitHeight + envelope + clearance);

        float horizontal = Mathf.cosDeg(orbitInclination);
        position.set(
            Mathf.cos(angle) * horizontal,
            Mathf.sinDeg(orbitInclination),
            Mathf.sin(angle) * horizontal
        ).nor().scl(orbitRadius);

        if(bottomFacesPlanet){
            up.set(position).nor();
        }else if(up.isZero()){
            up.set(Vec3.Y);
        }

        // 固定纬度轨道上的速度方向。它始终与径向垂直，因此切向旋转和
        // 轨道移动都不会让舰底离开朝球心的方向。
        forward.set(-Mathf.sin(angle) * horizontal, 0f, Mathf.cos(angle) * horizontal);
        if(forward.isZero()){
            forward.set(up).crs(Vec3.Y);
            if(forward.isZero()) forward.set(Vec3.X);
        }
        forward.nor();
        right.set(up).crs(forward).nor();
        forward.set(right).crs(up).nor();

        if(spin != 0f){
            forward.rotate(up, spin);
            right.set(up).crs(forward).nor();
        }

        rebuildTransform(planetRadius);
    }

    /**
     * Places the ship at an explicit planet-local position and orientation.
     * Used by scripted manoeuvres that temporarily leave the normal orbit.
     */
    public void setPose(Vec3 newPosition, Vec3 newUp, Vec3 forwardHint, float planetRadius){
        position.set(newPosition);
        up.set(newUp);
        if(up.isZero()){
            up.set(position);
            if(up.isZero()) up.set(Vec3.Y);
        }
        up.nor();

        forward.set(forwardHint);
        forward.sub(up, forward.dot(up));
        if(forward.isZero()){
            forward.set(up).crs(Vec3.Y);
            if(forward.isZero()) forward.set(Vec3.X);
        }
        forward.nor();

        right.set(up).crs(forward).nor();
        forward.set(right).crs(up).nor();
        rebuildTransform(planetRadius);
    }

    private void rebuildTransform(float planetRadius){
        float modelScale = planetRadius * scale;
        float[] matrix = transform.val;
        // Mat3D 的公开四向量 set 会把向量写成矩阵行；模型投影按列读取基向量。
        // 这里直接写列，确保局部 X/Y/Z 分别映射到 right/up/forward。
        matrix[0] = right.x * modelScale;
        matrix[1] = right.y * modelScale;
        matrix[2] = right.z * modelScale;
        matrix[3] = 0f;

        matrix[4] = up.x * modelScale;
        matrix[5] = up.y * modelScale;
        matrix[6] = up.z * modelScale;
        matrix[7] = 0f;

        matrix[8] = forward.x * modelScale;
        matrix[9] = forward.y * modelScale;
        matrix[10] = forward.z * modelScale;
        matrix[11] = 0f;

        matrix[12] = position.x;
        matrix[13] = position.y;
        matrix[14] = position.z;
        matrix[15] = 1f;
    }

    public Vec3 projectLocal(Vec3 out, float x, float y, float z){
        out.set(x, y, z);
        return Mat3D.prj(out, transform);
    }

    public void render(BlenderModelRenderer renderer, Camera3D camera, Mat3D planetTransform){
        if(model == null) return;
        renderer.render(camera, planetTransform, transform, model);
    }
}
