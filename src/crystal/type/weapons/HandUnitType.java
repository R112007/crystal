package crystal.type.weapons;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.g2d.TextureRegion;
import arc.util.Log;
import crystal.gen.HandEntity;
import mindustry.Vars;
import mindustry.entities.units.AIController;
import mindustry.graphics.Layer;
import mindustry.type.UnitType;

/**
 * 世界坐标机械手的单位类型。
 *
 * <p>只有手掌是实际物理单位，胳膊和手指由
 * {@link crystal.entities.comp.HandEntityComp} 负责求解及绘制。</p>
 */
public class HandUnitType extends UnitType {
    /**
     * 程序化贴图的轮廓、暗部、主体和高光颜色；绘制时会叠加亮度归一的队伍色。
     */
    private static final int OUTLINE_COLOR = Color.rgba8888(0.10f, 0.12f, 0.15f, 1f);
    private static final int DARK_COLOR = Color.rgba8888(0.25f, 0.29f, 0.35f, 1f);
    private static final int BODY_COLOR = Color.rgba8888(0.69f, 0.75f, 0.82f, 1f);
    private static final int LIGHT_COLOR = Color.rgba8888(0.91f, 0.95f, 1f, 1f);
    private static final int SOCKET_COLOR = Color.rgba8888(0.16f, 0.19f, 0.24f, 1f);

    /**
     * 贴图缺失时使用的纯白区域，配合队伍颜色仍能显示完整机械手。
     */
    public TextureRegion fallbackRegion;
    /**
     * 手掌主体贴图。
     */
    public TextureRegion palmRegion;
    /**
     * 每一段胳膊重复使用的贴图。
     */
    public TextureRegion armRegion;
    /**
     * 胳膊关节贴图。
     */
    public TextureRegion armJointRegion;
    /**
     * 每一节手指重复使用的贴图。
     */
    public TextureRegion fingerRegion;
    /**
     * 手指根部、掌指关节和指尖共同使用的关节贴图。
     */
    public TextureRegion fingerJointRegion;

    /**
     * 手掌贴图绘制宽度。
     */
    public float palmWidth = 22f;
    /**
     * 手掌贴图绘制高度。
     */
    public float palmHeight = 18f;
    /**
     * 胳膊贴图绘制宽度。
     */
    public float armWidth = 4.5f;
    /**
     * 胳膊关节贴图尺寸。
     */
    public float armJointSize = 5.5f;
    /**
     * 手指贴图绘制宽度。
     */
    public float fingerWidth = 4f;
    /**
     * 手指关节贴图尺寸。
     */
    public float fingerJointSize = 4.5f;
    /**
     * 是否使用队伍颜色为贴图着色；若贴图本身已有完整配色，可关闭。
     */
    // 美术贴图已经包含金属明暗和配色，默认按原图显示，避免队伍色再次相乘后整体发暗。
    public boolean teamTintTextures = false;
    /**
     * 队伍色与中性金属色的混合比例；保留阵营辨识度的同时避免暗色队伍压黑主体。
     */
    public float teamTintStrength = 0.62f;
    /**
     * 运行时生成的机械手部件贴图；五个区域共用同一张小纹理以降低显存开销。
     */
    private Texture generatedPartTexture;
    private TextureRegion generatedPalmRegion;
    private TextureRegion generatedArmRegion;
    private TextureRegion generatedArmJointRegion;
    private TextureRegion generatedFingerRegion;
    private TextureRegion generatedFingerJointRegion;

    public HandUnitType(String name) {
        super(name);

        constructor = HandEntity::create;
        aiController = () -> {
            return new AIController() {
                @Override
                public void updateUnit() {
                }
            };
        };

        health = 600f;
        armor = 4f;
        hitSize = 18f;
        speed = 0.05f;
        rotateSpeed = 4f;
        flying = true;
        flyingLayer = Layer.flyingUnit + 1f;
        lowAltitude = true;
        hovering = true;
        canDrown = false;
        targetable = true;
        hittable = true;
        killable = true;
        useUnitCap = false;
        hidden = true;
        internal = true;
        playerControllable = false;
        logicControllable = false;
        controlSelectGlobal = false;
        allowedInPayloads = false;
        pickupUnits = false;
        // 手掌位置由挂载点和胳膊 IK 决定；关闭单位间物理推挤，避免抓住单位后
        // 手掌、被抓单位和宿主在飞行碰撞层里互相修正位置。
        physics = false;
        createWreck = false;
        createScorch = false;
        drawBody = false;
        drawCell = false;
        drawItems = false;
        drawShields = false;
        drawSoftShadow = false;
        drawMinimap = false;
        outlines = false;
        alwaysCreateOutline = false;
        engines.clear();
        engineSize = 0f;
        engineOffset = 0f;
        engineLayer = 0f;
        trailLength = 0;
    }

    /**
     * 绘制带暗边、主体和高光的圆形关节。
     */
    private static void drawJoint(Pixmap pixmap, int x, int y, int size) {
        int centerX = x + size / 2;
        int centerY = y + size / 2;
        pixmap.fillCircle(centerX, centerY, size / 2, OUTLINE_COLOR);
        pixmap.fillCircle(centerX, centerY, size / 2 - 2, DARK_COLOR);
        pixmap.fillCircle(centerX, centerY, size / 2 - 4, BODY_COLOR);
        pixmap.fillCircle(centerX - size / 8, centerY - size / 8,
                Math.max(1, size / 8), LIGHT_COLOR);
        pixmap.fillCircle(centerX, centerY, Math.max(1, size / 10), SOCKET_COLOR);
    }

    /**
     * 使用矩形和四角圆形拼出圆角矩形。
     */
    private static void fillRoundedRect(
            Pixmap pixmap,
            int x,
            int y,
            int width,
            int height,
            int radius,
            int color) {
        int r = Math.min(radius, Math.min(width, height) / 2);
        pixmap.fillRect(x + r, y, width - r * 2, height, color);
        pixmap.fillRect(x, y + r, width, height - r * 2, color);
        pixmap.fillCircle(x + r, y + r, r, color);
        pixmap.fillCircle(x + width - r - 1, y + r, r, color);
        pixmap.fillCircle(x + r, y + height - r - 1, r, color);
        pixmap.fillCircle(x + width - r - 1, y + height - r - 1, r, color);
    }

    @Override
    public void load() {
        super.load();

        // 自定义贴图允许后续直接替换；没有美术资源时生成带轮廓和高光的完整部件。
        fallbackRegion = Core.atlas.find("white");
        if (fallbackRegion == null || !fallbackRegion.found()) {
            // 少数整合包会替换 atlas 内容；直接取运行时白色纹理可避免整只手静默消失。
            fallbackRegion = Core.atlas.white();
        }

        ensureGeneratedPartRegions();
        palmRegion = findPartRegion("crystal-hand-palm", generatedPalmRegion);
        armRegion = findPartRegion("crystal-hand-arm", generatedArmRegion);
        armJointRegion = findPartRegion(
                "crystal-hand-arm-joint",
                generatedArmJointRegion);
        fingerRegion = findPartRegion("crystal-hand-finger", generatedFingerRegion);
        fingerJointRegion = findPartRegion(
                "crystal-hand-finger-joint",
                generatedFingerJointRegion);
    }

    /**
     * 查找机械手部件贴图；优先使用 atlas，其次使用程序化贴图。
     */
    private TextureRegion findPartRegion(String name, TextureRegion generated) {
        TextureRegion found = Core.atlas.find(name);
        if (!Boolean.getBoolean("crystal.handGeneratedTextures")
                && found != null && found.found()) {
            return found;
        }
        if (generated != null && generated.found()) return generated;

        if (fallbackRegion == null || !fallbackRegion.found()) {
            Log.warn("[机械手] 白色回退贴图不可用，绘制阶段将再次使用运行时白色纹理。");
        }
        return fallbackRegion;
    }

    /**
     * 生成透明背景的机械手部件贴图。
     *
     * <p>贴图保持金属灰明暗层次，绘制阶段再叠加亮度归一的队伍颜色，因此既不会
     * 退化成纯色矩形，也不会被接近黑色的队伍色压成纯黑。无图形环境时跳过生成，
     * 避免服务器端创建 OpenGL 纹理。</p>
     */
    private void ensureGeneratedPartRegions() {
        if (generatedPartTexture != null || Vars.headless) return;

        Pixmap pixmap = new Pixmap(256, 64);
        pixmap.fill(0);

        // 手掌朝右，前端两个圆形开口对应两根手指根部。
        fillRoundedRect(pixmap, 0, 0, 64, 48, 11, OUTLINE_COLOR);
        fillRoundedRect(pixmap, 3, 3, 58, 42, 9, DARK_COLOR);
        fillRoundedRect(pixmap, 9, 9, 39, 30, 7, BODY_COLOR);
        fillRoundedRect(pixmap, 15, 12, 25, 5, 2, LIGHT_COLOR);
        fillRoundedRect(pixmap, 14, 36, 28, 3, 1, DARK_COLOR);
        pixmap.fillCircle(53, 15, 7, OUTLINE_COLOR);
        pixmap.fillCircle(53, 33, 7, OUTLINE_COLOR);
        pixmap.fillCircle(53, 15, 4, SOCKET_COLOR);
        pixmap.fillCircle(53, 33, 4, SOCKET_COLOR);

        // 胳膊和手指使用不同宽度，避免远景中两套链条混成同一种细线。
        fillRoundedRect(pixmap, 64, 0, 48, 20, 8, OUTLINE_COLOR);
        fillRoundedRect(pixmap, 66, 2, 44, 16, 6, DARK_COLOR);
        fillRoundedRect(pixmap, 69, 4, 38, 8, 4, BODY_COLOR);
        fillRoundedRect(pixmap, 72, 5, 30, 3, 1, LIGHT_COLOR);

        fillRoundedRect(pixmap, 136, 0, 40, 16, 7, OUTLINE_COLOR);
        fillRoundedRect(pixmap, 138, 2, 36, 12, 5, DARK_COLOR);
        fillRoundedRect(pixmap, 141, 4, 30, 6, 3, BODY_COLOR);
        fillRoundedRect(pixmap, 144, 5, 23, 2, 1, LIGHT_COLOR);

        drawJoint(pixmap, 112, 0, 24);
        drawJoint(pixmap, 176, 0, 20);

        if (Boolean.getBoolean("crystal.handDebug")) {
            Log.info(
                    "[机械手贴图] 手掌主体=@ 手掌高光=@ 胳膊主体=@ 手指主体=@ 背景=@",
                    Integer.toHexString(pixmap.get(20, 20)),
                    Integer.toHexString(pixmap.get(22, 14)),
                    Integer.toHexString(pixmap.get(84, 8)),
                    Integer.toHexString(pixmap.get(156, 7)),
                    Integer.toHexString(pixmap.get(250, 60)));
        }

        generatedPartTexture = new Texture(pixmap);
        pixmap.dispose();
        generatedPalmRegion = new TextureRegion(generatedPartTexture, 0, 0, 64, 48);
        generatedArmRegion = new TextureRegion(generatedPartTexture, 64, 0, 48, 20);
        generatedArmJointRegion = new TextureRegion(generatedPartTexture, 112, 0, 24, 24);
        generatedFingerRegion = new TextureRegion(generatedPartTexture, 136, 0, 40, 16);
        generatedFingerJointRegion = new TextureRegion(generatedPartTexture, 176, 0, 20, 20);
    }

    @Override
    public void drawEngines(mindustry.gen.Unit unit) {
        // 整只机械手由 HandEntityComp 使用 TextureRegion 绘制。
    }

    @Override
    public void drawSoftShadow(mindustry.gen.Unit unit) {
        // 整只机械手由 HandEntityComp 使用 TextureRegion 绘制。
    }

    @Override
    public void drawShadow(mindustry.gen.Unit unit) {
        // 整只机械手由 HandEntityComp 使用 TextureRegion 绘制。
    }
}
