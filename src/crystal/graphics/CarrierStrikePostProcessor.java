package crystal.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Gl;
import arc.graphics.Texture;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.Texture.TextureWrap;
import arc.graphics.g2d.Draw;
import arc.util.Time;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.type.Sector;

import java.util.Locale;

/**
 * Runs the post-entry impact exposure after the planet cutscene has handed
 * control to the selected sector. The effect samples the real game frame.
 */
public final class CarrierStrikePostProcessor{
    private static final float entryDelay = 0.10f;
    private static final float duration = 3.65f;
    private static final float pendingTimeout = 30f;
    private static final int requiredEntryFrames = 7;

    private static CarrierStrikeShader shader;
    private static Sector requestedSector;
    private static boolean awaitingEntry;
    private static boolean worldReady;
    private static boolean running;
    private static float requestedAt;
    private static float startedAt;
    private static int readyFrames;
    private static int captureIndex;
    private static Texture sceneTexture;
    private static final float[] captureTimes = {
        0.16f, 0.22f, 0.30f, 0.42f, 0.58f, 0.78f, 1.02f,
        1.30f, 1.62f, 1.98f, 2.34f
    };

    private CarrierStrikePostProcessor(){
    }

    public static void init(){
        if(shader != null) return;
        shader = new CarrierStrikeShader();
        Events.run(EventType.Trigger.postDraw, CarrierStrikePostProcessor::renderFrame);
        Events.on(EventType.WorldLoadEndEvent.class, event -> {
            if(awaitingEntry && Vars.state.isGame()
                && Vars.state.rules.sector == requestedSector){
                worldReady = true;
                readyFrames = 0;
            }
        });
    }

    /**
     * Arms the effect for the next direct sector entry. The shader does not run
     * while the planet view is still open, or while another sector is loaded.
     */
    public static void requestEntry(Sector sector){
        requestedSector = sector;
        requestedAt = Time.time;
        awaitingEntry = sector != null;
        worldReady = false;
        running = false;
        readyFrames = 0;
        captureIndex = 0;
    }

    public static void cancel(){
        requestedSector = null;
        awaitingEntry = false;
        worldReady = false;
        running = false;
        readyFrames = 0;
    }

    private static void renderFrame(){
        if(shader == null) return;

        if(awaitingEntry){
            float waited = (Time.time - requestedAt) / 60f;
            if(waited > pendingTimeout){
                cancel();
                return;
            }
            boolean sectorReady = Vars.state.isGame()
                && Vars.state.rules.sector == requestedSector
                && Vars.world.tiles != null
                && Vars.world.tiles.width > 0
                && Vars.world.tiles.height > 0;
            if(!sectorReady){
                readyFrames = 0;
                return;
            }
            // WorldLoadEndEvent is not guaranteed to reach a render-only
            // listener in every direct-entry path. Treat it as an early hint,
            // while the live sector/world state remains the authoritative gate.
            worldReady = true;
            if(Vars.renderer.isCutscene() || Vars.renderer.isLaunching()
                || Vars.ui.loadfrag.shown()){
                readyFrames = 0;
                return;
            }

            // Loading overlays can disappear around the time the map first
            // renders. Wait for several complete frames so the shader starts
            // over visible terrain instead of the blue-black load screen.
            if(++readyFrames < requiredEntryFrames){
                return;
            }

            awaitingEntry = false;
            running = true;
            startedAt = Time.time;
        }

        if(!running) return;

        float elapsed = (Time.time - startedAt) / 60f;
        if(elapsed >= duration){
            cancel();
            return;
        }
        if(elapsed < entryDelay) return;

        float progress = (elapsed - entryDelay) / (duration - entryDelay);
        // Hold the real sector frame long enough to establish the new
        // viewpoint, then let the impact front travel outward from the centre.
        // The white peak is intentionally brief; blue exposure is what carries
        // the transition after contact.
        float rise = smoothStep(0.06f, 0.17f, progress);
        float whiteHold = 1f - smoothStep(0.13f, 0.235f, progress);
        float blueTail = 1f - smoothStep(0.23f, 0.92f, progress);
        float pulse = 0.965f + 0.035f * (float)Math.sin(elapsed * 37f);

        shader.center.set(
            0.5f + (float)Math.sin(elapsed * 31f) * 0.005f,
            0.52f + (float)Math.cos(elapsed * 37f) * 0.004f
        );
        shader.time = elapsed;
        shader.progress = progress;
        shader.flash = Math.max(0f, rise * blueTail * pulse);
        shader.white = Math.max(0f, rise * whiteHold * pulse);

        captureScene();
        if(sceneTexture != null){
            Draw.blit(sceneTexture, shader);
        }
        captureFrame(elapsed);
    }

    /**
     * Copies the already completed game/UI frame. The renderer's shared
     * effect buffer usually no longer contains the sector at Trigger.postDraw,
     * which previously made the shader operate on an empty black texture.
     */
    private static void captureScene(){
        int width = Math.max(1, Core.graphics.getBackBufferWidth());
        int height = Math.max(1, Core.graphics.getBackBufferHeight());

        if(sceneTexture == null || sceneTexture.isDisposed()
            || sceneTexture.width != width || sceneTexture.height != height){
            if(sceneTexture != null) sceneTexture.dispose();
            sceneTexture = new Texture(width, height);
            sceneTexture.setFilter(TextureFilter.linear);
            sceneTexture.setWrap(TextureWrap.clampToEdge);
        }

        sceneTexture.bind();
        Gl.copyTexImage2D(Gl.texture2d, 0, Gl.rgba, 0, 0, width, height, 0);
    }

    private static void captureFrame(float elapsed){
        if(!Boolean.getBoolean("crystal.carrier-strike-capture")
            || captureIndex >= captureTimes.length || elapsed < captureTimes[captureIndex]){
            return;
        }

        String path = Core.files.local("crystal-strike-preview").absolutePath().replace('\\', '/')
            + "/entry_" + String.format(Locale.ROOT, "%05.2f", elapsed) + ".png";
        arc.files.Fi output = new arc.files.Fi(path);
        output.parent().mkdirs();
        arc.util.ScreenUtils.saveScreenshot(output);
        captureIndex++;
    }

    private static float smoothStep(float from, float to, float value){
        if(to <= from) return value >= to ? 1f : 0f;
        float t = Math.max(0f, Math.min(1f, (value - from) / (to - from)));
        return t * t * (3f - 2f * t);
    }
}
