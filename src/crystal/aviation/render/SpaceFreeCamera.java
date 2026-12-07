package crystal.aviation.render;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.graphics.g3d.*;
import arc.input.*;
import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import crystal.CVars;
import crystal.ui.dialogs.CPlanetDialog;
import mindustry.game.EventType.Trigger;
import mindustry.graphics.Pal;

import static mindustry.Vars.*;

/**
 * 宇宙视图自由相机。
 *
 * <p>桌面端使用方向键转向、WASD 平移。手机端使用左侧摇杆移动，
 * 另一根手指滑动屏幕转向。
 */
public final class SpaceFreeCamera{
    private static final float turnSpeed = 90f;
    private static final float mobileDeadZone = 0.12f;
    private static final float mobileLookSensitivity = 0.18f;
    private static final float minSpeedMultiplier = 0.1f;
    private static final float maxSpeedMultiplier = 10f;

    private static final Vec3 position = new Vec3();
    private static final Vec3 direction = new Vec3(0f, 0f, 1f);
    private static final Vec3 right = new Vec3();
    private static final Vec3 up = new Vec3();
    private static final Vec3 movement = new Vec3();
    private static final Mat uiTransform = new Mat().idt();

    private static boolean active;
    private static float yaw;
    private static float pitch;
    private static boolean initialized;

    private static int joystickPointer = -1;
    private static int lookPointer = -1;
    private static float joystickVisualX, joystickVisualY;
    private static float joystickMoveX, joystickMoveY;
    private static float lookLastX, lookLastY;
    private static float speedMultiplier = 1f;

    private SpaceFreeCamera(){
    }

    public static void init(){
        if(initialized) return;
        initialized = true;
        Events.run(Trigger.update, SpaceFreeCamera::update);
        Events.run(Trigger.universeDrawBegin, SpaceFreeCamera::apply);
        if(Boolean.getBoolean("crystal.space-free-camera-preview")){
            Timer.schedule(() -> {
                if(activeDialog() != null){
                    setActive(true);
                    yaw -= 18f;
                    pitch += 4f;
                    updateDirection();
                }
            }, 4f);
        }
    }

    public static boolean active(){
        return active;
    }

    public static boolean mobileActive(){
        return mobile && active;
    }

    public static float speedMultiplier(){
        return speedMultiplier;
    }

    public static String speedMultiplierLabel(){
        return String.format(java.util.Locale.ROOT, "%.2fx", speedMultiplier);
    }

    public static void setSpeedMultiplier(float value){
        speedMultiplier = Mathf.clamp(value, minSpeedMultiplier, maxSpeedMultiplier);
    }

    private static void update(){
        if(SpaceFleetRenderer.isCarrierStrikeActive()){
            deactivate();
            return;
        }

        CPlanetDialog dialog = activeDialog();
        if(dialog == null){
            if(active) setActive(false);
            return;
        }
        if(Core.input.keyTap(KeyCode.v)){
            toggle();
        }
        if(!active) return;

        float dt = Math.min(Core.graphics.getDeltaTime(), 0.05f);
        float rotation = turnSpeed * dt;
        boolean fast = Core.input.keyDown(KeyCode.shiftLeft) || Core.input.keyDown(KeyCode.shiftRight);
        if(fast) rotation *= 2.2f;

        if(Core.input.keyDown(KeyCode.left)) yaw += rotation;
        if(Core.input.keyDown(KeyCode.right)) yaw -= rotation;
        if(Core.input.keyDown(KeyCode.up)) pitch += rotation;
        if(Core.input.keyDown(KeyCode.down)) pitch -= rotation;
        pitch = Mathf.clamp(pitch, -88f, 88f);
        updateDirection();

        right.set(direction).crs(Vec3.Y);
        if(right.isZero()){
            right.set(1f, 0f, 0f);
        }else{
            right.nor();
        }
        up.set(right).crs(direction).nor();
        movement.setZero();

        if(joystickPointer >= 0){
            movement.add(direction, joystickMoveY);
            movement.add(right, joystickMoveX);
        }

        if(Core.input.keyDown(KeyCode.w)) movement.add(direction);
        if(Core.input.keyDown(KeyCode.s)) movement.sub(direction);
        if(Core.input.keyDown(KeyCode.d)) movement.add(right);
        if(Core.input.keyDown(KeyCode.a)) movement.sub(right);
        if(Core.input.keyDown(KeyCode.e)) movement.add(up);
        if(Core.input.keyDown(KeyCode.q)) movement.sub(up);

        if(!movement.isZero()){
            float speed = Math.max(0.8f, dialog.state.planet.radius * 0.9f);
            speed *= speedMultiplier;
            if(fast) speed *= 3.2f;
            float movementAmount = Math.min(1f, movement.len());
            position.add(movement.nor().scl(speed * dt * movementAmount));

            // 不允许直接穿过星球主体，否则会瞬间失去整个宇宙场景。
            movement.set(position).sub(dialog.state.planet.position);
            float minimumDistance = dialog.state.planet.radius * 1.045f;
            if(movement.len2() < minimumDistance * minimumDistance){
                position.set(dialog.state.planet.position)
                    .add(movement.nor().scl(minimumDistance));
            }
        }
    }

    private static void setActive(boolean value){
        active = value;
        resetMobileInput();
        Log.info("[SpaceFreeCamera] @", value ? "enabled" : "disabled");
        if(!value) return;

        Camera3D camera = renderer.planets.cam;
        position.set(camera.position);
        direction.set(camera.direction).nor();
        yaw = (float)Math.atan2(direction.x, direction.z) * Mathf.radDeg;
        pitch = Mathf.clamp((float)Math.asin(direction.y) * Mathf.radDeg, -88f, 88f);
        updateDirection();
    }

    public static void toggle(){
        if(SpaceFleetRenderer.isCarrierStrikeActive() || activeDialog() == null) return;
        setActive(!active);
        if(ui != null){
            ui.showInfoFade(active
                ? mobile
                    ? "宇宙自由视角：左侧摇杆移动，滑动屏幕转向"
                    : "宇宙自由视角：方向键转向，WASD 移动，Q/E 升降，Shift 加速，V 退出"
                : "已退出宇宙自由视角", 1.5f);
        }
    }

    /** Exits free-camera mode without consuming the current input frame. */
    public static void deactivate(){
        if(active){
            setActive(false);
        }else{
            resetMobileInput();
        }
    }

    private static void updateDirection(){
        float yawRad = yaw * Mathf.degRad;
        float pitchRad = pitch * Mathf.degRad;
        float cosPitch = Mathf.cos(pitchRad);
        direction.set(cosPitch * Mathf.sin(yawRad), Mathf.sin(pitchRad), cosPitch * Mathf.cos(yawRad)).nor();
    }

    /**
     * Handles one pointer that starts on the mobile joystick or planet view.
     *
     * @return whether this camera consumed the pointer
     */
    public static boolean mobileTouchDown(float stageX, float stageY, int pointer, float width, float height){
        if(SpaceFleetRenderer.isCarrierStrikeActive()
            || !active || width <= 0f || height <= 0f){
            return false;
        }

        if(!mobileActive()) return false;

        if(joystickPointer < 0 && mobileJoystickContains(stageX, stageY, width, height)){
            joystickPointer = pointer;
            updateJoystick(stageX, stageY, width, height);
            return true;
        }

        if(pointer != joystickPointer && lookPointer < 0){
            lookPointer = pointer;
            lookLastX = stageX;
            lookLastY = stageY;
            return true;
        }

        return false;
    }

    public static boolean mobileTouchDragged(float stageX, float stageY, int pointer, float width, float height){
        if(SpaceFleetRenderer.isCarrierStrikeActive() || !mobileActive()) return false;

        if(pointer == joystickPointer){
            updateJoystick(stageX, stageY, width, height);
            return true;
        }

        if(pointer == lookPointer){
            float deltaX = stageX - lookLastX;
            float deltaY = stageY - lookLastY;
            lookLastX = stageX;
            lookLastY = stageY;

            yaw -= deltaX * mobileLookSensitivity;
            pitch = Mathf.clamp(pitch + deltaY * mobileLookSensitivity, -88f, 88f);
            updateDirection();
            return true;
        }

        return false;
    }

    public static boolean mobileTouchUp(int pointer){
        boolean handled = false;
        if(pointer == joystickPointer){
            joystickPointer = -1;
            joystickVisualX = joystickVisualY = 0f;
            joystickMoveX = joystickMoveY = 0f;
            handled = true;
        }
        if(pointer == lookPointer){
            lookPointer = -1;
            handled = true;
        }
        return handled;
    }

    private static void updateJoystick(float stageX, float stageY, float width, float height){
        float radius = joystickRadius(width, height);
        float x = (stageX - joystickCenterX(width, height)) / radius;
        float y = (stageY - joystickCenterY(width, height)) / radius;
        float length = Mathf.sqrt(x * x + y * y);
        if(length > 1f){
            x /= length;
            y /= length;
            length = 1f;
        }

        joystickVisualX = x;
        joystickVisualY = y;
        float amount = length <= mobileDeadZone
            ? 0f
            : Math.min(1f, (length - mobileDeadZone) / (1f - mobileDeadZone));
        joystickMoveX = x * amount;
        joystickMoveY = y * amount;
    }

    private static void resetMobileInput(){
        joystickPointer = lookPointer = -1;
        joystickVisualX = joystickVisualY = 0f;
        joystickMoveX = joystickMoveY = 0f;
    }

    public static void drawMobileControls(float width, float height){
        if(!mobileActive() || width <= 0f || height <= 0f) return;

        // CPlanetDialog restores the planet projection while drawing its
        // contents. Reset both matrices before drawing the mobile joystick.
        Draw.flush();
        Draw.proj(Core.scene.getCamera());
        Draw.trans(uiTransform);
        drawJoystick(width, height);
    }

    private static void drawJoystick(float width, float height){

        float radius = joystickRadius(width, height);
        float centerX = joystickCenterX(width, height);
        float centerY = joystickCenterY(width, height);
        float travel = radius * 0.52f;
        float knobRadius = radius * 0.34f;
        float knobX = centerX + joystickVisualX * travel;
        float knobY = centerY + joystickVisualY * travel;

        Draw.color(Color.black, 0.38f);
        Fill.circle(centerX, centerY, radius);
        Draw.color(Pal.accent, 0.58f);
        Lines.stroke(2.5f);
        Lines.circle(centerX, centerY, radius);
        Lines.stroke(1f);
        Lines.circle(centerX, centerY, radius * 0.62f);

        Draw.color(Pal.accent, 0.72f);
        drawJoystickArrow(centerX, centerY, 90f, radius, radius * 0.08f);
        drawJoystickArrow(centerX, centerY, -90f, radius, radius * 0.08f);
        drawJoystickArrow(centerX, centerY, 0f, radius, radius * 0.08f);
        drawJoystickArrow(centerX, centerY, 180f, radius, radius * 0.08f);

        Draw.color(Color.black, 0.56f);
        Fill.circle(knobX, knobY, knobRadius);
        Draw.color(joystickPointer >= 0 ? Pal.accent : Color.white, joystickPointer >= 0 ? 0.95f : 0.72f);
        Lines.stroke(2.2f);
        Lines.circle(knobX, knobY, knobRadius);
        Draw.color(joystickPointer >= 0 ? Pal.accent : Color.lightGray, 0.55f);
        Fill.circle(knobX, knobY, knobRadius * 0.46f);
        Draw.reset();
    }

    private static void drawJoystickArrow(float centerX, float centerY, float angle, float radius, float halfWidth){
        float cos = Mathf.cosDeg(angle);
        float sin = Mathf.sinDeg(angle);
        float tipX = centerX + cos * (radius - 10f);
        float tipY = centerY + sin * (radius - 10f);
        float backX = centerX + cos * (radius - 27f);
        float backY = centerY + sin * (radius - 27f);
        Fill.tri(
            tipX, tipY,
            backX - sin * halfWidth, backY + cos * halfWidth,
            backX + sin * halfWidth, backY - cos * halfWidth
        );
    }

    private static float joystickRadius(float width, float height){
        return Math.max(62f, Math.min(88f, Math.min(width, height) * 0.14f));
    }

    private static float joystickCenterX(float width, float height){
        return Math.max(joystickRadius(width, height) + 42f, width * 0.17f);
    }

    private static float joystickCenterY(float width, float height){
        float radius = joystickRadius(width, height);
        return Math.max(radius + 76f, height * 0.28f);
    }

    public static boolean mobileJoystickContains(float stageX, float stageY, float width, float height){
        if(!mobileActive() || width <= 0f || height <= 0f) return false;

        float radius = joystickRadius(width, height);
        return stageX <= width * 0.42f
            && stageY <= height * 0.58f
            && Mathf.dst(stageX, stageY, joystickCenterX(width, height), joystickCenterY(width, height))
                <= radius * 2.35f;
    }

    private static void apply(){
        if(SpaceFleetRenderer.isCarrierStrikeActive() || !active || activeDialog() == null) return;

        Camera3D camera = renderer.planets.cam;
        camera.position.set(position);
        camera.up.set(Vec3.Y);
        camera.lookAt(position.x + direction.x, position.y + direction.y, position.z + direction.z);
        camera.update();
        renderer.planets.batch.proj(camera.combined);
        renderer.planets.projector.proj(camera.combined);
    }

    private static CPlanetDialog activeDialog(){
        if(CVars.cui == null) return null;
        CPlanetDialog dialog = CVars.cui.cplanet;
        return dialog != null && dialog.isShown() ? dialog : null;
    }
}
