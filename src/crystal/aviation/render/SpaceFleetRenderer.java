package crystal.aviation.render;

import arc.*;
import arc.graphics.*;
import arc.graphics.g3d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import crystal.CVars;
import crystal.Crystal;
import crystal.blender.*;
import crystal.content.CPlanets;
import crystal.ui.dialogs.CPlanetDialog;
import mindustry.game.EventType.Trigger;
import mindustry.graphics.g3d.*;
import mindustry.mod.Mods.LoadedMod;
import mindustry.type.Planet;

import static mindustry.Vars.*;

/**
 * 宇宙界面中的轨道星舰。
 *
 * <p>舰体在星球局部坐标系中绘制，最终左乘 {@code camera * planetTransform}。
 * 星球表面不绘制戴森构件；场景只保留可配置的星舰实例及其引擎、窗口和导航灯。
 */
public final class SpaceFleetRenderer{
    private static final OrbitalStarship dreadnought = SpaceFleetConfig.createDreadnought();
    private static final OrbitalStarship carrier = SpaceFleetConfig.createCarrier();
    private static final OrbitalStarship[] ships = {dreadnought, carrier};

    private static final Color hullBlack = Color.valueOf("080a0d");
    private static final Color hullDark = Color.valueOf("1b2026");
    private static final Color hullMid = Color.valueOf("41484f");
    private static final Color hullLight = Color.valueOf("a6abb0");
    private static final Color hullBlue = Color.valueOf("38444d");
    private static final Color trim = Color.valueOf("0d1014");
    private static final Color warmLight = Color.valueOf("ffe4ae");
    private static final Color hotLight = Color.valueOf("fffaf0");
    private static final Color engineBlue = Color.valueOf("58bfff");
    private static final Color engineCyan = Color.valueOf("8bdcff");
    private static final Color engineCore = Color.valueOf("efffff");

    private static final Mat3D planetTransform = new Mat3D();

    private static final Vec3 camLocal = new Vec3();
    private static final Vec3 camFront = new Vec3();
    private static final Vec3 orbitSide = new Vec3();
    private static final Vec3 orbitUp = new Vec3();
    private static final Vec3 sceneFront = new Vec3();
    private static final Vec3 sceneSide = new Vec3();
    private static final Vec3 sceneUp = new Vec3();
    private static final Vec3 lightPoint = new Vec3();
    private static final Vec3 beamFrom = new Vec3();
    private static final Vec3 flameStart = new Vec3();
    private static final Vec3 flameMid = new Vec3();
    private static final Vec3 flameEnd = new Vec3();
    private static final Vec3 flameDir = new Vec3();
    private static final Vec3 flameSideA = new Vec3();
    private static final Vec3 flameSideB = new Vec3();
    private static final Vec3 flameP0 = new Vec3();
    private static final Vec3 flameP1 = new Vec3();
    private static final Vec3 flameP2 = new Vec3();
    private static final Vec3 flameP3 = new Vec3();

    private static final Vec3 axisX = new Vec3();
    private static final Vec3 workA = new Vec3();
    private static final Vec3 workB = new Vec3();
    private static final Vec3 workC = new Vec3();
    private static final Vec3 workD = new Vec3();
    private static final Vec3 workE = new Vec3();
    private static final Vec3 workF = new Vec3();
    private static final Vec3 workG = new Vec3();
    private static final Vec3 workH = new Vec3();

    private static final Vec3[] boxVerts = new Vec3[8];

    private static VertexBatch3D batch;
    private static BlenderModelLibrary blenderModels;
    private static BlenderModelRenderer blenderRenderer;
    private static Planet scenePlanet;
    private static float sequenceStart;
    private static boolean initialized;

    static{
        for(int i = 0; i < boxVerts.length; i++){
            boxVerts[i] = new Vec3();
        }
    }

    private SpaceFleetRenderer(){
    }

    public static void init(){
        if(initialized) return;
        initialized = true;
        // 必须在行星绘制之前提交不透明舰体，之后行星才能依靠深度缓冲正确遮挡。
        Events.run(Trigger.universeDraw, SpaceFleetRenderer::render);
        Events.on(mindustry.game.EventType.DisposeEvent.class, event -> dispose());
        SpaceFreeCamera.init();
        loadBlenderModels();

        // 仅开发截图时使用：-Dcrystal.space-render-preview=true 直接打开宇宙视图。
        if(Boolean.getBoolean("crystal.space-render-preview")){
            Timer.schedule(() -> {
                if(CVars.cui != null && CVars.cui.cplanet != null){
                    CVars.cui.cplanet.state.planet = CPlanets.lx;
                    CVars.cui.cplanet.show();
                }
            }, 2f);
        }
    }

    private static void render(){
        if(renderer == null || renderer.planets == null) return;

        Planet planet = activePlanet();
        if(planet == null || !planet.hasGrid() || planet.grid == null) return;

        if(batch == null){
            // 与卫星渲染共用同一个动态批次，减少额外 VBO 和 shader 切换。
            batch = renderer.planets.batch;
        }

        Camera3D camera = renderer.planets.cam;
        prepareScene(planet, camera);

        Gl.enable(Gl.depthTest);
        Gl.depthMask(true);
        // 戴森构件和动态效果仍允许双面绘制；Blender 舰体在 drawShips 中单独开启
        // 背面剔除，避免从相交装甲内部看到背面。
        Gl.disable(Gl.cullFace);
        Gl.disable(Gl.blend);

        planet.getTransform(planetTransform);
        setPlanetProjection(camera);

        float elapsed = (Time.globalTime - sequenceStart) / 60f;
        if(elapsed < 0f){
            sequenceStart = Time.globalTime;
            elapsed = 0f;
        }

        boolean showFleet = planet == CPlanets.lx;
        if(showFleet){
            drawShips(camera, planet.radius, elapsed);
        }

        batch.flush(Gl.triangles);

        drawEffects(planet.radius, elapsed, showFleet);

        // 接下来 PlanetRenderer 会继续绘制行星，必须恢复不透明 3D 状态。
        Gl.depthMask(true);
        Gl.enable(Gl.depthTest);
        Gl.enable(Gl.cullFace);
        Gl.cullFace(Gl.back);
        Blending.normal.apply();
    }

    private static Planet activePlanet(){
        if(CVars.cui == null) return null;
        CPlanetDialog dialog = CVars.cui.cplanet;
        if(dialog == null || !dialog.isShown() || dialog.state == null) return null;
        return dialog.state.planet;
    }

    private static void prepareScene(Planet planet, Camera3D camera){
        float rotation = planet.getRotation();

        // Mat3D.rotate 与 Vec3.rotate 的 Y 轴方向相反；getTransform 使用 Mat3D，
        // 因此世界向量转回星球局部坐标时要使用正角度。
        camLocal.set(camera.position).sub(planet.position).rotate(Vec3.Y, rotation);
        if(camLocal.isZero()){
            camLocal.set(0f, 0f, 1f);
        }
        camFront.set(camLocal).nor();

        orbitSide.set(Vec3.Y).crs(camFront);
        if(orbitSide.isZero()){
            orbitSide.set(Vec3.X);
        }else{
            orbitSide.nor();
        }
        orbitUp.set(camFront).crs(orbitSide).nor();

        // 舰体锚定在星球局部坐标中。拖动行星只改变观察相机，不应让舰体
        // 为了追逐镜头而重新定向；切换行星时才重建一次可读的初始锚点。
        if(scenePlanet != planet || sceneFront.isZero()){
            scenePlanet = planet;
            sceneFront.set(camFront);
            sceneSide.set(orbitSide);
            sceneUp.set(orbitUp);
        }
    }

    private static void drawShips(Camera3D camera, float radius, float elapsed){
        for(OrbitalStarship ship : ships){
            ship.update(elapsed, radius);
        }

        drawStarship(camera, dreadnought, elapsed, 0f);
        drawStarship(camera, carrier, elapsed, 0f);
    }

    private static void drawStarship(Camera3D camera, OrbitalStarship ship,
                                     float elapsed, float cargoOpen){
        if(ship.model != null && blenderRenderer != null){
            batch.flush(Gl.triangles);
            Gl.enable(Gl.cullFace);
            Gl.cullFace(Gl.back);
            ship.render(blenderRenderer, camera, planetTransform);
            Gl.disable(Gl.cullFace);
            return;
        }

        batch.proj().set(camera.combined).mul(planetTransform).mul(ship.transform);
        if(ship.kind == OrbitalStarship.Kind.dreadnought){
            drawDreadnought(batch, elapsed, cargoOpen);
        }else{
            drawRingCarrier(batch, elapsed);
        }
        batch.flush(Gl.triangles);
    }

    private static void setPlanetProjection(Camera3D camera){
        batch.proj().set(camera.combined).mul(planetTransform);
    }

    private static void loadBlenderModels(){
        LoadedMod mod = mods.getMod(Crystal.class);
        if(mod == null){
            Log.warn("[SpaceFleet] Crystal mod root not found; using procedural fleet fallback.");
            return;
        }

        BlenderModelLibrary library = null;
        BlenderModelRenderer renderer = null;
        disposeBlenderModels();
        try{
            renderer = new BlenderModelRenderer();
            library = new BlenderModelLibrary(mod.root);
            for(OrbitalStarship ship : ships){
                if(ship.modelPath.isEmpty()) continue;
                BlenderModel model = library.load(ship.modelPath);
                ship.setModel(model);
                Log.info("[SpaceFleet] Loaded @ model: @ vertices", ship.name,
                    model.vertexCount);
            }
            blenderModels = library;
            blenderRenderer = renderer;
        }catch(Throwable error){
            Log.err("[SpaceFleet] Failed to load Blender models; using procedural fallback.", error);
            for(OrbitalStarship ship : ships){
                ship.setModel(null);
            }
            if(renderer != null) renderer.dispose();
            if(library != null) library.dispose();
        }
    }

    public static void dispose(){
        disposeBlenderModels();
    }

    private static void disposeBlenderModels(){
        for(OrbitalStarship ship : ships){
            ship.setModel(null);
        }
        if(blenderRenderer != null){
            blenderRenderer.dispose();
            blenderRenderer = null;
        }
        if(blenderModels != null){
            blenderModels.dispose();
            blenderModels = null;
        }
    }

    private static void drawDreadnought(VertexBatch3D b, float time, float cargoOpen){
        // 长轴主舰体：中段最宽，向舰首收束，外形参考星舰1。
        frustumZ(b, -10.8f, -5.0f, 1.35f, 2.15f, 0.48f, 0.62f, -0.1f, 0.05f, hullDark);
        frustumZ(b, -5.0f, 5.2f, 2.15f, 2.45f, 0.62f, 0.72f, 0.05f, 0.12f, hullMid);
        frustumZ(b, 5.2f, 11.9f, 2.45f, 0.28f, 0.72f, 0.08f, 0.12f, 0.2f, hullLight);
        box(b, 0f, -0.66f, -1.8f, 2.2f, 0.34f, 10.8f, hullBlack);
        box(b, 0f, 0.86f, 0.8f, 1.4f, 0.25f, 9.2f, hullLight);

        // 两侧飞行甲板和装甲肋条。
        for(float side : new float[]{-1f, 1f}){
            box(b, side * 3.05f, 0.14f, -1.2f, 1.55f, 0.5f, 9.8f, hullBlue);
            box(b, side * 3.82f, 0.05f, 0.8f, 0.55f, 0.36f, 7.2f, hullDark);
            box(b, side * 2.95f, 0.5f, 1.2f, 1.0f, 0.34f, 5.4f, hullLight);

            for(int i = 0; i < 7; i++){
                float z = -5.6f + i * 1.62f;
                box(b, side * 3.88f, 0.24f, z, 0.72f, 0.22f, 0.36f, i % 2 == 0 ? trim : hullMid);
            }

            // 侧舷炮组和蓝色航标。
            for(int i = 0; i < 5; i++){
                float z = -4.2f + i * 2.25f;
                box(b, side * 1.85f, 0.86f, z, 0.58f, 0.28f, 0.8f, hullDark);
                box(b, side * 1.86f, 1.02f, z + 0.62f, 0.15f, 0.15f, 1.05f, hullLight);
                box(b, side * 3.3f, 0.43f, z, 0.08f, 0.08f, 0.52f, engineCyan);
            }

            // 外侧大翼片。
            box(b, side * 5.05f, -0.02f, -3.0f, 1.8f, 0.15f, 3.1f, hullDark);
            box(b, side * 5.78f, -0.02f, -3.6f, 0.65f, 0.12f, 1.9f, hullMid);
        }

        // 舰桥、雷达和上层建筑。
        box(b, 0f, 1.25f, 2.7f, 1.5f, 0.72f, 2.7f, hullDark);
        box(b, 0f, 1.72f, 2.2f, 1.05f, 0.45f, 1.5f, hullLight);
        box(b, 0f, 1.84f, 3.12f, 0.86f, 0.12f, 0.22f, warmLight);
        box(b, 0f, 2.22f, 3.0f, 0.1f, 1.0f, 0.1f, hullLight);
        box(b, 0f, 2.7f, 3.0f, 0.32f, 0.08f, 0.32f, hotLight);

        for(int i = 0; i < 9; i++){
            float z = -5.2f + i * 1.35f;
            box(b, 0f, 1.05f, z, 0.62f, 0.18f, 0.52f, i % 3 == 0 ? hullDark : hullMid);
        }

        // 舰首双叉结构。
        box(b, -0.7f, 0.25f, 10.8f, 0.28f, 0.28f, 3.0f, hullLight);
        box(b, 0.7f, 0.25f, 10.8f, 0.28f, 0.28f, 3.0f, hullLight);
        box(b, 0f, 0.26f, 12.25f, 1.45f, 0.12f, 0.28f, hotLight);

        // 下方货舱舰门。
        box(b, 0f, -1.02f, -3.9f, 1.35f, 0.28f, 4.4f, hullBlack);
        box(b, 0f, -1.22f, -4.7f, 1.02f, 0.15f, 0.32f, warmLight);
        float door = cargoOpen * 1.02f;
        box(b, -0.58f - door, -1.2f, -3.5f, 0.48f, 0.18f, 2.8f, hullDark);
        box(b, 0.58f + door, -1.2f, -3.5f, 0.48f, 0.18f, 2.8f, hullDark);

        // 四台主引擎。
        for(float side : new float[]{-1f, 1f}){
            for(float y : new float[]{-0.38f, 0.42f}){
                frustumZ(b, -12.65f, -10.55f, 0.52f, 0.76f, 0.38f, 0.56f, y, y, hullBlack);
                box(b, side * 1.35f, y, -12.78f, 0.74f, 0.54f, 0.12f, engineCyan);
                box(b, side * 1.35f, y, -12.86f, 0.3f, 0.28f, 0.08f, engineCore);
            }
        }

        // 少量甲板灯，依靠 Bloom 形成连续灯带。
        for(int i = 0; i < 13; i++){
            box(b, -2.35f, 0.67f, -6.8f + i * 1.08f, 0.07f, 0.07f, 0.24f, warmLight);
            box(b, 2.35f, 0.67f, -6.8f + i * 1.08f, 0.07f, 0.07f, 0.24f, warmLight);
        }
    }

    private static void drawRingCarrier(VertexBatch3D b, float time){
        float slowSpin = time * 16f;

        // 中央纵向核心与上下环桅。
        cylinderY(b, 0f, 2.0f, 8.4f, 10, hullDark, hullMid);
        cylinderY(b, 2.2f, 2.65f, 1.0f, 12, hullLight, trim);
        cylinderY(b, -2.4f, 2.45f, 0.85f, 12, hullMid, hullDark);
        cylinderY(b, -4.6f, 1.5f, 1.8f, 10, hullDark, trim);
        box(b, 0f, 5.2f, 0f, 0.45f, 3.2f, 0.45f, hullLight);
        box(b, 0f, 6.9f, 0f, 0.9f, 0.18f, 0.9f, hotLight);

        // 环形结构。
        ringY(b, 0.2f, 4.8f, 6.5f, 0.55f, 40, hullDark, hullMid);
        ringY(b, 0.2f, 6.7f, 7.15f, 0.2f, 40, trim, engineCyan);
        ringY(b, -2.55f, 3.6f, 4.35f, 0.32f, 32, hullMid, warmLight);

        // 十字形超长挂架，四臂按段拼装，避免看起来只是四根方条。
        for(int arm = 0; arm < 4; arm++){
            float angle = arm * Mathf.PI2 / 4f;
            float dx = Mathf.cos(angle);
            float dz = Mathf.sin(angle);

            for(int segment = 0; segment < 7; segment++){
                float dist = 5.2f + segment * 2.35f;
                float width = 1.7f - segment * 0.11f;
                box(b, dx * dist, 0.1f + Mathf.sin(segment) * 0.15f, dz * dist,
                    Math.abs(dx) * 1.9f + Math.abs(dz) * width,
                    width * 0.58f,
                    Math.abs(dz) * 1.9f + Math.abs(dx) * width,
                    segment % 2 == 0 ? hullDark : hullMid);
                box(b, dx * (dist + 0.72f), 0.48f, dz * (dist + 0.72f),
                    Math.abs(dx) * 0.42f + Math.abs(dz) * width * 0.7f,
                    0.1f,
                    Math.abs(dz) * 0.42f + Math.abs(dx) * width * 0.7f,
                    warmLight);
            }

            float tip = 20.2f;
            box(b, dx * tip, 0f, dz * tip,
                Math.abs(dx) * 1.2f + Math.abs(dz) * 1.2f,
                0.7f,
                Math.abs(dz) * 1.2f + Math.abs(dx) * 1.2f,
                hullLight);
            box(b, dx * (tip + 1.05f), 0.2f, dz * (tip + 1.05f), 0.34f, 0.34f, 0.34f, engineCyan);
        }

        // 主炮发射器与环上的窗口。
        frustumY(b, -6.1f, -8.0f, 0.65f, 1.35f, 8, hullLight, hullDark);
        box(b, 0f, -8.25f, 0f, 1.5f, 0.18f, 1.5f, engineCore);
        for(int i = 0; i < 24; i++){
            float angle = i * Mathf.PI2 / 24f + slowSpin * Mathf.degRad * 0.08f;
            box(b, Mathf.cos(angle) * 6.85f, 0.58f, Mathf.sin(angle) * 6.85f,
                0.18f, 0.12f, 0.18f, i % 3 == 0 ? hotLight : warmLight);
        }
    }

    private static void drawEffects(float radius, float elapsed, boolean showFleet){
        setPlanetProjection(renderer.planets.cam);
        Gl.depthMask(false);
        Gl.disable(Gl.cullFace);
        Blending.additive.apply();

        if(showFleet){
            drawDreadnoughtEngineFlames(radius, elapsed);

            drawDreadnoughtLights(radius, elapsed);
            drawCarrierLights(radius, elapsed);
        }

        batch.flush(Gl.triangles);
        Gl.depthMask(true);
        Gl.enable(Gl.cullFace);
        Gl.cullFace(Gl.back);
        Blending.normal.apply();
    }

    private static void drawDreadnoughtEngineFlames(float radius, float elapsed){
        // Blender 模型在无畏惧舰集合上应用了 (1.26, 1.08, 1.2) 非等比缩放，
        // 因此尾焰必须从缩放后的四个喷口中心开始，而不是旧的模型内坐标。
        float unit = radius * dreadnought.scale;
        float nozzleZ = -21.06f;
        int engine = 0;
        for(float side : new float[]{-1f, 1f}){
            for(float y : new float[]{-0.4968f, 0.3672f}){
                float x = side * 2.898f;
                float phase = elapsed * 19.4f + engine * 1.73f;
                float flare = 0.91f + Mathf.sin(phase) * 0.075f
                    + Mathf.sin(phase * 1.83f + 0.8f) * 0.035f;
                float sway = 0.2f + Mathf.sin(phase * 0.47f + engine) * 0.13f;
                float strength = 0.88f + Mathf.sin(phase * 1.37f) * 0.08f;

                dreadnought.projectLocal(flameStart, x, y, nozzleZ);
                drawGlowDisc(flameStart, unit * 1.05f,
                    tone(engineCore, 0.88f * strength));
                drawGlowDisc(flameStart, unit * 3.25f,
                    tone(engineBlue, 0.24f * strength));

                drawEngineFlame(unit, x, y, nozzleZ, 11.9f * flare, 0.94f,
                    sway, phase, engineBlue, 0.34f);
                drawEngineFlame(unit, x, y, nozzleZ, 8.6f * flare, 0.62f,
                    sway * 0.72f, phase + 0.7f, engineCyan, 0.63f);
                drawEngineFlame(unit, x, y, nozzleZ, 5.8f * flare, 0.31f,
                    sway * 0.38f, phase + 1.4f, engineCore, 0.92f);

                dreadnought.projectLocal(flameEnd,
                    x + Mathf.sin(phase * 0.53f) * sway * 0.35f,
                    y + Mathf.cos(phase * 0.61f) * sway * 0.2f,
                    nozzleZ - 12.6f * flare);
                drawGlowDisc(flameEnd, unit * (0.18f + strength * 0.24f),
                    tone(engineCyan, 0.36f * strength));
                engine++;
            }
        }
    }

    private static void drawEngineFlame(float unit, float x, float y, float z,
                                        float length, float width,
                                        float sway, float phase,
                                        Color color, float intensity){
        float midSway = Mathf.sin(phase * 0.91f) * sway;
        float tailSway = Mathf.cos(phase * 0.57f + 0.6f) * sway * 0.72f;
        float midY = Mathf.cos(phase * 0.73f) * sway * 0.22f;

        dreadnought.projectLocal(flameStart, x, y, z);
        dreadnought.projectLocal(flameMid, x + midSway, y + midY,
            z - length * 0.42f);
        dreadnought.projectLocal(flameEnd, x - tailSway, y - midY * 0.45f,
            z - length);

        drawFlameSegment(flameStart, flameMid, width * unit,
            width * unit * 0.62f, color, intensity);
        drawFlameSegment(flameMid, flameEnd, width * unit * 0.62f,
            width * unit * 0.055f, color, intensity * 0.72f);
    }

    private static void drawFlameSegment(Vec3 from, Vec3 to,
                                         float width0, float width1,
                                         Color color, float intensity){
        flameDir.set(to).sub(from);
        if(flameDir.isZero()) return;
        flameDir.nor();

        flameSideA.set(flameDir).crs(camFront);
        if(flameSideA.isZero()){
            flameSideA.set(flameDir).crs(axisX);
            if(flameSideA.isZero()) flameSideA.set(Vec3.Y).crs(flameDir);
        }
        flameSideA.nor();
        flameSideB.set(flameDir).crs(flameSideA).nor();

        flameP0.set(from.x + flameSideA.x * width0,
            from.y + flameSideA.y * width0,
            from.z + flameSideA.z * width0);
        flameP1.set(from.x - flameSideA.x * width0,
            from.y - flameSideA.y * width0,
            from.z - flameSideA.z * width0);
        flameP2.set(to.x - flameSideA.x * width1,
            to.y - flameSideA.y * width1,
            to.z - flameSideA.z * width1);
        flameP3.set(to.x + flameSideA.x * width1,
            to.y + flameSideA.y * width1,
            to.z + flameSideA.z * width1);
        batch.quad(flameP0, flameP1, flameP2, flameP3, tone(color, intensity));

        flameP0.set(from.x + flameSideB.x * width0,
            from.y + flameSideB.y * width0,
            from.z + flameSideB.z * width0);
        flameP1.set(from.x - flameSideB.x * width0,
            from.y - flameSideB.y * width0,
            from.z - flameSideB.z * width0);
        flameP2.set(to.x - flameSideB.x * width1,
            to.y - flameSideB.y * width1,
            to.z - flameSideB.z * width1);
        flameP3.set(to.x + flameSideB.x * width1,
            to.y + flameSideB.y * width1,
            to.z + flameSideB.z * width1);
        batch.quad(flameP0, flameP1, flameP2, flameP3,
            tone(color, intensity * 0.58f));
    }

    private static void drawDreadnoughtLights(float radius, float elapsed){
        for(int i = 0; i < 8; i++){
            float z = -11.2f + i * 3.35f;
            float pulse = 0.78f + Mathf.sin(elapsed * 2.1f + i * 0.85f) * 0.12f;
            drawShipPointLight(dreadnought, -5.12f, 0.78f, z,
                radius * 0.0052f, radius * 0.015f, warmLight, pulse);
            drawShipPointLight(dreadnought, 5.12f, 0.78f, z,
                radius * 0.0052f, radius * 0.015f, warmLight, pulse);
            drawShipPointLight(dreadnought, -4.05f, -1.38f, z + 0.65f,
                radius * 0.0042f, radius * 0.012f, warmLight, pulse * 0.9f);
            drawShipPointLight(dreadnought, 4.05f, -1.38f, z + 0.65f,
                radius * 0.0042f, radius * 0.012f, warmLight, pulse * 0.9f);
        }
        for(float side : new float[]{-1f, 1f}){
            drawShipPointLight(dreadnought, side * 2.38f, 2.82f, 2.8f,
                radius * 0.0055f, radius * 0.017f, hotLight,
                0.75f + Mathf.sin(elapsed * 2.5f + side) * 0.12f);
            drawShipPointLight(dreadnought, side * 2.42f, 0.55f, 12.2f,
                radius * 0.0045f, radius * 0.014f, hotLight, 0.72f);
        }
        drawShipPointLight(dreadnought, 0f, 5.5f, 2.8f,
            radius * 0.007f, radius * 0.022f, hotLight,
            0.8f + Mathf.sin(elapsed * 2.8f) * 0.12f);
        drawShipPointLight(dreadnought, 0f, 2.58f, 10.7f,
            radius * 0.0055f, radius * 0.017f, engineCyan, 0.75f);
    }

    private static void drawCarrierLights(float radius, float elapsed){
        // 主环窗口与十字臂导航灯。尺寸与模型局部尺度匹配，远近都会保持可读。
        for(int i = 0; i < 12; i++){
            float angle = i * Mathf.PI2 / 12f;
            float pulse = 0.72f + Mathf.sin(elapsed * 2.8f + i * 0.74f) * 0.18f;
            drawShipPointLight(carrier,
                Mathf.cos(angle) * 8.55f, 0.2f, Mathf.sin(angle) * 8.55f,
                radius * 0.0058f, radius * 0.017f,
                i % 3 == 0 ? hotLight : warmLight, pulse);
        }

        for(int arm = 0; arm < 4; arm++){
            float angle = arm * Mathf.PI2 / 4f;
            float dx = Mathf.cos(angle);
            float dz = Mathf.sin(angle);
            for(int step = 0; step < 5; step++){
                float distance = 11.5f + step * 3.7f;
                float pulse = 0.7f + Mathf.sin(elapsed * 2.3f + arm * 1.2f + step * 0.63f) * 0.18f;
                drawShipPointLight(carrier, dx * distance, 0.38f, dz * distance,
                    radius * 0.0049f, radius * 0.014f,
                    step == 4 ? hotLight : warmLight, pulse);
            }
            drawShipPointLight(carrier, dx * 28.9f, 0.18f, dz * 28.9f,
                radius * 0.0075f, radius * 0.024f, engineCyan,
                0.68f + Mathf.sin(elapsed * 3.1f + arm) * 0.22f);
        }

        // 底部环形灯光强化“舰底朝向行星”的轮廓。
        for(int i = 0; i < 8; i++){
            float angle = i * Mathf.PI2 / 8f;
            float pulse = 0.7f + Mathf.sin(elapsed * 2.7f + i * 0.9f) * 0.2f;
            drawShipPointLight(carrier,
                Mathf.cos(angle) * 5.15f, -3.25f, Mathf.sin(angle) * 5.15f,
                radius * 0.005f, radius * 0.015f, warmLight, pulse);
        }

        carrier.projectLocal(beamFrom, 0f, carrier.emitterLocalY, 0f);
        float emitterPulse = 0.72f + Mathf.sin(elapsed * 4.2f) * 0.12f;
        drawGlowDisc(beamFrom, radius * 0.018f, tone(hotLight, emitterPulse));
        drawGlowDisc(beamFrom, radius * 0.052f, tone(warmLight, 0.3f * emitterPulse));
    }

    private static void drawShipPointLight(OrbitalStarship ship, float x, float y, float z,
                                           float coreSize, float haloSize,
                                           Color color, float intensity){
        ship.projectLocal(lightPoint, x, y, z);
        float strength = Mathf.clamp(intensity, 0.2f, 1f);
        drawGlowDisc(lightPoint, coreSize * 1.35f, tone(color, strength));
        drawGlowDisc(lightPoint, haloSize * 1.65f, tone(color, strength * 0.24f));
    }

    private static void drawGlowDisc(Vec3 center, float size, Color color){
        workA.set(camFront).crs(Vec3.Y);
        if(workA.isZero()) workA.set(Vec3.X);
        workA.nor();
        workB.set(camFront).crs(workA).nor();

        int segments = 10;
        for(int i = 0; i < segments; i++){
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            workC.set(center).add(workD.set(workA).scl(Mathf.cos(a0) * size))
                .add(workE.set(workB).scl(Mathf.sin(a0) * size));
            workF.set(center).add(workD.set(workA).scl(Mathf.cos(a1) * size))
                .add(workE.set(workB).scl(Mathf.sin(a1) * size));
            batch.tri(center, workC, workF, color);
        }
    }

    private static void frustumZ(VertexBatch3D b, float z0, float z1, float w0, float w1,
                                 float h0, float h1, float y0, float y1, Color color){
        boxVerts[0].set(-w0, y0 - h0, z0);
        boxVerts[1].set(w0, y0 - h0, z0);
        boxVerts[2].set(w0, y0 + h0, z0);
        boxVerts[3].set(-w0, y0 + h0, z0);
        boxVerts[4].set(-w1, y1 - h1, z1);
        boxVerts[5].set(w1, y1 - h1, z1);
        boxVerts[6].set(w1, y1 + h1, z1);
        boxVerts[7].set(-w1, y1 + h1, z1);

        b.quad(boxVerts[4], boxVerts[5], boxVerts[6], boxVerts[7], tone(color, 0.95f));
        b.quad(boxVerts[1], boxVerts[0], boxVerts[3], boxVerts[2], tone(color, 0.7f));
        b.quad(boxVerts[0], boxVerts[4], boxVerts[7], boxVerts[3], tone(color, 0.82f));
        b.quad(boxVerts[5], boxVerts[1], boxVerts[2], boxVerts[6], tone(color, 1.02f));
        b.quad(boxVerts[3], boxVerts[7], boxVerts[6], boxVerts[2], tone(color, 1.12f));
        b.quad(boxVerts[0], boxVerts[1], boxVerts[5], boxVerts[4], tone(color, 0.58f));
    }

    private static void box(VertexBatch3D b, float x, float y, float z, float width, float height, float depth, Color color){
        float hw = width * 0.5f;
        float hh = height * 0.5f;
        float hd = depth * 0.5f;

        boxVerts[0].set(x - hw, y - hh, z - hd);
        boxVerts[1].set(x + hw, y - hh, z - hd);
        boxVerts[2].set(x + hw, y + hh, z - hd);
        boxVerts[3].set(x - hw, y + hh, z - hd);
        boxVerts[4].set(x - hw, y - hh, z + hd);
        boxVerts[5].set(x + hw, y - hh, z + hd);
        boxVerts[6].set(x + hw, y + hh, z + hd);
        boxVerts[7].set(x - hw, y + hh, z + hd);

        b.quad(boxVerts[4], boxVerts[5], boxVerts[6], boxVerts[7], tone(color, 0.95f));
        b.quad(boxVerts[1], boxVerts[0], boxVerts[3], boxVerts[2], tone(color, 0.7f));
        b.quad(boxVerts[0], boxVerts[4], boxVerts[7], boxVerts[3], tone(color, 0.82f));
        b.quad(boxVerts[5], boxVerts[1], boxVerts[2], boxVerts[6], tone(color, 1.02f));
        b.quad(boxVerts[3], boxVerts[7], boxVerts[6], boxVerts[2], tone(color, 1.12f));
        b.quad(boxVerts[0], boxVerts[1], boxVerts[5], boxVerts[4], tone(color, 0.58f));
    }

    private static void cylinderY(VertexBatch3D b, float centerY, float radius, float height,
                                  int segments, Color side, Color cap){
        float bottom = centerY - height * 0.5f;
        float top = centerY + height * 0.5f;
        for(int i = 0; i < segments; i++){
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            workA.set(Mathf.cos(a0) * radius, bottom, Mathf.sin(a0) * radius);
            workB.set(Mathf.cos(a1) * radius, bottom, Mathf.sin(a1) * radius);
            workC.set(Mathf.cos(a1) * radius, top, Mathf.sin(a1) * radius);
            workD.set(Mathf.cos(a0) * radius, top, Mathf.sin(a0) * radius);
            b.quad(workA, workB, workC, workD, tone(side, 0.78f + 0.22f * Mathf.cos(a0)));
            b.tri2(workE.set(0f, top, 0f), workD, workC, cap);
            b.tri2(workF.set(0f, bottom, 0f), workA, workB, tone(cap, 0.7f));
        }
    }

    private static void frustumY(VertexBatch3D b, float y0, float y1, float r0, float r1,
                                 int segments, Color side, Color cap){
        for(int i = 0; i < segments; i++){
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            workA.set(Mathf.cos(a0) * r0, y0, Mathf.sin(a0) * r0);
            workB.set(Mathf.cos(a1) * r0, y0, Mathf.sin(a1) * r0);
            workC.set(Mathf.cos(a1) * r1, y1, Mathf.sin(a1) * r1);
            workD.set(Mathf.cos(a0) * r1, y1, Mathf.sin(a0) * r1);
            b.quad(workA, workB, workC, workD, tone(side, 0.8f + 0.2f * Mathf.cos(a0)));
            b.tri2(workE.set(0f, y1, 0f), workD, workC, cap);
        }
    }

    private static void ringY(VertexBatch3D b, float y, float inner, float outer, float thickness,
                              int segments, Color bottomColor, Color topColor){
        for(int i = 0; i < segments; i++){
            float a0 = i * Mathf.PI2 / segments;
            float a1 = (i + 1) * Mathf.PI2 / segments;
            float c0 = Mathf.cos(a0), s0 = Mathf.sin(a0);
            float c1 = Mathf.cos(a1), s1 = Mathf.sin(a1);

            workA.set(c0 * inner, y + thickness * 0.5f, s0 * inner);
            workB.set(c1 * inner, y + thickness * 0.5f, s1 * inner);
            workC.set(c1 * outer, y + thickness * 0.5f, s1 * outer);
            workD.set(c0 * outer, y + thickness * 0.5f, s0 * outer);
            b.quad(workA, workB, workC, workD, tone(topColor, 0.82f + 0.18f * c0));

            workE.set(c0 * inner, y - thickness * 0.5f, s0 * inner);
            workF.set(c1 * inner, y - thickness * 0.5f, s1 * inner);
            workG.set(c1 * outer, y - thickness * 0.5f, s1 * outer);
            workH.set(c0 * outer, y - thickness * 0.5f, s0 * outer);
            b.quad(workA, workD, workH, workE, tone(bottomColor, 0.9f));
            b.quad(workD, workC, workG, workH, tone(bottomColor, 0.7f));
            b.quad(workB, workA, workE, workF, tone(bottomColor, 0.58f));
        }
    }

    private static Color tone(Color color, float factor){
        return Tmp.c1.set(color).mul(factor, factor, factor, 1f);
    }

}
