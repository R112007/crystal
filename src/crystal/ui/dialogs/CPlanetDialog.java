package crystal.ui.dialogs;

import arc.*;
import arc.assets.loaders.TextureLoader.*;
import arc.func.*;
import arc.graphics.*;
import arc.graphics.Texture.*;
import arc.graphics.g2d.*;
import arc.graphics.gl.*;
import arc.input.*;
import arc.math.*;
import arc.math.geom.*;
import arc.scene.*;
import arc.scene.event.*;
import arc.scene.style.*;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import crystal.game.UnitInfo;
import crystal.type.CoreUnitType;
import crystal.type.MobileCoreSectorPreset;
import crystal.world.blocks.stroage.MoveCoreSystem;
import crystal.aviation.Satellite;
import crystal.aviation.SatelliteManager;
import crystal.aviation.SatelliteSectorInfo;
import crystal.aviation.SatelliteSectorInfoManager;
import crystal.aviation.render.SpaceFreeCamera;
import crystal.aviation.render.SpaceFleetRenderer;
import crystal.content.CPlanets;
import mindustry.*;
import mindustry.content.*;
import mindustry.content.TechTree.*;
import mindustry.core.*;
import mindustry.ctype.*;
import mindustry.game.EventType.*;
import mindustry.game.Objectives.*;
import mindustry.game.SectorInfo.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.graphics.g3d.PlanetGrid.*;
import mindustry.graphics.g3d.*;
import mindustry.input.*;
import mindustry.io.*;
import mindustry.maps.*;
import mindustry.type.*;
import mindustry.type.Planet.*;
import mindustry.ui.*;
import mindustry.ui.dialogs.*;
import mindustry.world.blocks.storage.*;
import mindustry.world.blocks.storage.CoreBlock.*;
import mindustry.world.meta.StatValues;
import mindustry.world.modules.ItemModule;

import static arc.Core.*;
import static crystal.ui.dialogs.CPlanetDialog.Mode.*;
import static mindustry.Vars.*;
import static mindustry.graphics.g3d.PlanetRenderer.*;

public class CPlanetDialog extends BaseDialog implements PlanetInterfaceRenderer {
    public static boolean lockPlanetReplace = false;
    // if true, enables launching anywhere for testing
    public static boolean debugSelect = false, debugSectorAttackEdit, debugShowNumbers = false;
    public static float sectorShowDuration = 60f * 2.4f;

    public final FrameBuffer buffer = new FrameBuffer(2, 2, true);
    public final MobileCoreLaunchLoadoutDialog loadouts = new MobileCoreLaunchLoadoutDialog();
    public final PlanetRenderer planets = renderer.planets;

    public PlanetParams state = new PlanetParams();
    public float zoom = 1f;
    public @Nullable Sector selected, hovered, launchSector;
    public @Nullable Satellite selectedSatellite;
    /** Must not be null in planet launch mode. */
    public @Nullable Seq<Planet> launchCandidates;
    public Mode mode = look;
    public boolean launching;
    public Cons<Sector> listener = s -> {
    };

    public Seq<Sector> newPresets = new Seq<>();
    public float presetShow = 0f;
    public boolean showed = false, sectorsShown;
    public String searchText = "";

    public Table sectorTop = new Table(), notifs = new Table(), expandTable = new Table();
    public Label hoverLabel = new Label("");
    public final SpaceSpeedControl spaceSpeedControl = new SpaceSpeedControl();
    private final MobileJoystickTouchArea mobileJoystickTouch = new MobileJoystickTouchArea();
    private boolean carrierStrikeIssued;
    private @Nullable Sector carrierStrikeTarget;

    private Texture[] planetTextures;
    private Element mainView;
    private CampaignRulesDialog campaignRules = new CampaignRulesDialog();
    private SectorSelectDialog selectDialog = new SectorSelectDialog();
    public static final float zoomFarMulti = 1.8f;

    public CPlanetDialog() {
        super("", Styles.fullDialog);

        state.renderer = this;
        state.drawUi = true;

        shouldPause = true;
        state.planet = content.getByName(ContentType.planet, Core.settings.getString("lastplanet", "serpulo"));
        if (state.planet == null)
            state.planet = Planets.serpulo;

        clampZoom();

        addListener(new InputListener() {
            @Override
            public boolean keyDown(InputEvent event, KeyCode key) {
                if (carrierStrikeLocked()) {
                    return true;
                }
                if (event.targetActor == CPlanetDialog.this
                        && (key == KeyCode.escape || key == KeyCode.back || key == Binding.planetMap.value.key)) {
                    if (showing() && newPresets.size > 1) {
                        // clear all except first, which is the last sector.
                        newPresets.truncate(1);
                    } else if (selected != null) {
                        selectSector(null);
                    } else {
                        Core.app.post(() -> hide());
                    }
                    return true;
                }
                return false;
            }
        });

        hoverLabel.setStyle(Styles.outlineLabel);
        hoverLabel.setAlignment(Align.center);

        rebuildButtons();

        onResize(this::rebuildButtons);

        dragged((cx, cy) -> {
            if (carrierStrikeLocked())
                return;
            if(SpaceFreeCamera.mobileActive())
                return;

            // no multitouch drag
            if (Core.input.getTouches() > 1)
                return;

            if (showing() && newPresets.peek() != state.planet.getLastSector())
                return;

            newPresets.clear();

            Vec3 pos = state.camPos;

            float upV = pos.angle(Vec3.Y);
            float xscale = 9f, yscale = 10f;
            float margin = 1;

            // scale X speed depending on polar coordinate
            float speed = 1f - Math.abs(upV - 90) / 90f;

            pos.rotate(state.camUp, cx / xscale * speed);

            // prevent user from scrolling all the way up and glitching it out
            float amount = cy / yscale;
            amount = Mathf.clamp(upV + amount, margin, 180f - margin) - upV;

            pos.rotate(Tmp.v31.set(state.camUp).rotate(state.camDir, 90), amount);
        });

        addListener(new InputListener() {
            @Override
            public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY) {
                if (carrierStrikeLocked()) {
                    return true;
                }
                if (event.targetActor == CPlanetDialog.this) {
                    float rawZoom = zoom + amountY / 10f;
                    zoom = Mathf.clamp(rawZoom, state.planet.minZoom * zoomFarMulti, state.planet.maxZoom);
                }
                return true;
            }
        });

        addCaptureListener(new ElementGestureListener() {
            float lastZoom = -1f;

            @Override
            public void zoom(InputEvent event, float initialDistance, float distance) {
                if (carrierStrikeLocked())
                    return;
                if(SpaceFreeCamera.mobileActive())
                    return;

                if (lastZoom < 0) {
                    lastZoom = zoom;
                }
                float rawZoom = initialDistance / distance * lastZoom;
                zoom = Mathf.clamp(rawZoom, state.planet.minZoom * zoomFarMulti, state.planet.maxZoom);

            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (carrierStrikeLocked())
                    return;
                if(SpaceFreeCamera.mobileActive())
                    return;

                lastZoom = zoom;
            }

            @Override
            public void tap(InputEvent event, float x, float y, int count, KeyCode button) {
                if (carrierStrikeLocked())
                    return;
                if(SpaceFreeCamera.mobileActive())
                    return;

                var hovered = getHoverPlanet(x, y);
                if (hovered != null) {
                    var hit = scene.hit(x, y, true);
                    if (hit == mainView) {
                        viewPlanet(hovered, false);
                    }
                }
            }
        });

        shown(this::setup);

        planetTextures = new Texture[2];
        String[] names = { "sprites/planets/serpulo.png", "sprites/planets/erekir.png" };
        for (int i = 0; i < names.length; i++) {
            int fi = i;
            assets.load(names[i], Texture.class, new TextureParameter() {
                {
                    minFilter = magFilter = TextureFilter.linear;
                }
            }).loaded = t -> planetTextures[fi] = t;
            assets.finishLoadingAsset(names[i]);
        }

        // unlock defaults for older campaign saves (TODO move? where to?)
        if (content.planets().contains(p -> p.sectors.contains(Sector::hasBase)) || Blocks.scatter.unlocked()
                || Blocks.router.unlocked()) {
            Seq.with(Blocks.junction, Blocks.mechanicalDrill, Blocks.conveyor, Blocks.duo, Items.copper, Items.lead)
                    .each(UnlockableContent::quietUnlock);
        }
    }

    /** show with no limitations, just as a map. */
    @Override
    public Dialog show() {
        if (net.client()) {
            ui.showInfo("@map.multiplayer");
            return this;
        }

        // view current planet by default
        if (Vars.state.rules.sector != null) {
            state.planet = Vars.state.rules.sector.planet;
            settings.put("lastplanet", state.planet.name);
        }

        if (!selectable(state.planet)) {
            state.planet = Planets.serpulo;
        }

        rebuildButtons();
        mode = look;
        state.otherCamPos = null;
        selected = hovered = launchSector = null;
        selectedSatellite = null;
        launching = false;

        zoom = 1f;
        state.zoom = 1f;
        state.uiAlpha = 0f;
        launchSector = Vars.state.gameOver ? null : Vars.state.getSector();
        presetShow = 0f;
        showed = false;
        listener = s -> {
        };

        newPresets.clear();

        // announce new presets
        for (SectorPreset preset : content.sectors()) {
            if (preset.unlocked() && preset.sector.preset == preset && !preset.alwaysUnlocked
                    && !preset.sector.info.shown && preset.requireUnlock && !preset.sector.hasBase()
                    && preset.planet == state.planet) {
                newPresets.add(preset.sector);
                preset.sector.info.shown = true;
                preset.sector.saveInfo();
            }
        }

        if (newPresets.any()) {
            newPresets.add(state.planet.getLastSector());
        }

        newPresets.reverse();
        updateSelected();

        if (state.planet.getLastSector() != null) {
            lookAt(state.planet.getLastSector());
        }

        return super.show();
    }

    void rebuildButtons() {
        buttons.clearChildren();
        buttons.visible(() -> !carrierStrikeLocked());

        buttons.bottom();
        float buttonWidth = Core.graphics.isPortrait() ? 168f : 200f;

        if (Core.graphics.isPortrait()) {
            buttons.add(sectorTop).colspan(3).fillX().row();
            addBack(buttonWidth);
            addTech(buttonWidth);
            addFreeCamera(buttonWidth);
        } else {
            addBack(buttonWidth);
            buttons.add().growX();
            buttons.add(sectorTop).minWidth(230f);
            buttons.add().growX();
            addFreeCamera(buttonWidth);
            addTech(buttonWidth);
        }
    }

    void addBack(float width) {
        buttons.button("@back", Icon.left, this::hide).size(width, 54f).pad(2).bottom();
    }

    void addTech(float width) {
        buttons.button("@techtree", Icon.tree, () -> ui.research.show()).size(width, 54f).visible(() -> mode == look)
                .pad(2).bottom();
    }

    void addFreeCamera(float width) {
        buttons.button("自由视角", Icon.zoom, SpaceFreeCamera::toggle).size(width, 54f)
                .visible(() -> mode == look).pad(2).bottom()
                .tooltip(Vars.mobile
                        ? "左侧摇杆移动，滑动屏幕转向"
                        : "方向键转向，WASD 移动，Shift 加速，Q/E 升降（快捷键 V）");
    }

    public void showOverview() {
        // TODO implement later if necessary
        /*
         * sectors.captured = Captured Sectors
         * sectors.explored = Explored Sectors
         * sectors.production.total = Total Production
         * sectors.resources.total = Total Resources
         */
        var dialog = new BaseDialog("@overview");
        dialog.addCloseButton();

        dialog.add("@sectors.captured");
    }

    // TODO not fully implemented, cutscene needed
    public void showPlanetLaunch(Sector sector, Seq<Planet> launchCandidates, Cons<Sector> listener) {
        selected = null;
        hovered = null;
        launching = false;
        this.listener = listener;
        this.launchCandidates = (launchCandidates == null ? sector.planet.launchCandidates : launchCandidates);
        launchSector = sector;

        // automatically select next planets;
        if (this.launchCandidates.size == 1) {
            state.planet = this.launchCandidates.first();
            state.otherCamPos = sector.planet.position;
            state.otherCamAlpha = 0f;

            // unlock and highlight sector
            var destSec = state.planet.sectors.get(state.planet.startSector);
            var preset = destSec.preset;
            if (preset != null) {
                preset.unlock();
            }
            selected = destSec;
        }

        // TODO pan over to correct planet

        // update view to sector
        zoom = 1f;
        state.zoom = 1f;
        state.uiAlpha = 0f;

        mode = planetLaunch;

        updateSelected();
        rebuildExpand();

        if (sectorTop != null) {
            sectorTop.color.a = 0f;
        }

        super.show();
    }

    public void showSelect(Sector sector, Cons<Sector> listener) {
        selected = null;
        hovered = null;
        launching = false;
        this.listener = listener;

        // update view to sector
        lookAt(sector);
        zoom = 1f;
        state.zoom = 1f;
        state.uiAlpha = 0f;
        state.otherCamPos = null;
        launchSector = sector;

        mode = select;

        super.show();
    }

    public void lookAt(Sector sector) {
        if (sector.tile == Ptile.empty)
            return;

        // TODO should this even set `state.planet`? the other lookAt() doesn't, so...
        state.planet = sector.planet;
        sector.planet.lookAt(sector, state.camPos);

        clampZoom();
    }

    public void lookAt(Sector sector, float alpha) {
        float len = state.camPos.len();
        state.camPos.slerp(sector.planet.lookAt(sector, Tmp.v33).setLength(len), alpha);
    }

    /** 将视角聚焦到指定卫星（相机置于卫星方向、距离为 camLength 的位置）。 */
    public void lookAt(Satellite satellite) {
        if (satellite == null || satellite.planet != state.planet)
            return;
        selectedSatellite = satellite;
        updateSatelliteCameraPosition(satellite);
    }

    /** 根据卫星当前轨道位置更新相机，使其始终保持在视野中央。 */
    private void updateSatelliteCameraPosition(Satellite satellite) {
        if (satellite == null || satellite.planet != state.planet)
            return;
        float r = satellite.planet.radius * satellite.orbitRadius;
        float sx = Mathf.cos(satellite.orbitAngle) * r;
        float sy = Mathf.sin(satellite.orbitAngle) * r * Mathf.cos(satellite.orbitTilt);
        float sz = Mathf.sin(satellite.orbitAngle) * r * Mathf.sin(satellite.orbitTilt);
        state.camPos.set(sx, sy, sz).setLength(camLength);
    }

    /** 进入当前选中的卫星地图。 */
    public void enterSelectedSatellite() {
        if (selectedSatellite == null)
            return;
        if (SatelliteManager.enterSatelliteMap(selectedSatellite)) {
            hide();
            ui.showInfoFade("已进入卫星 \"" + selectedSatellite.name + "\"");
        }
    }

    /** 从卫星视角返回行星视角。 */
    public void returnToPlanet() {
        selectedSatellite = null;
        if (state.planet != null) {
            Sector last = state.planet.getLastSector();
            if (last != null) {
                lookAt(last);
            } else if (!state.planet.sectors.isEmpty()) {
                lookAt(state.planet.sectors.get(state.planet.startSector));
            }
        }
        updateSelected();
        rebuildExpand();
        spaceSpeedControl.toFront();
        mobileJoystickTouch.toFront();
    }

    void clampZoom() {
        zoom = Mathf.clamp(zoom, state.planet.minZoom * zoomFarMulti, state.planet.maxZoom);
    }

    boolean canSelect(Sector sector) {
        if (mode == select)
            return sector.hasBase() && launchSector != null && sector.planet == launchSector.planet;

        if (mode == planetLaunch && sector.hasBase())
            return false;

        if (sector.planet.generator == null)
            return false;

        if (sector.isShielded())
            return false;

        if (sector.hasBase() || sector.id == sector.planet.startSector)
            return true;

        // preset sectors can only be selected once unlocked
        if (sector.preset != null && sector.preset.requireUnlock) {
            TechNode node = sector.preset.techNode;
            return sector.preset.unlocked() || node == null || node.parent == null || (node.parent.content.unlocked()
                    && (!(node.parent.content instanceof SectorPreset preset) || preset.sector.hasBase()));
        }

        return mode == planetLaunch ? sector.planet.generator.allowAcceleratorLanding(sector)
                : sector.planet.generator.allowLanding(sector);
    }

    @Nullable
    Sector findLauncher(Sector to) {
        if (mode == planetLaunch || to.planet.generator == null)
            return launchSector;

        Sector actualLaunchSector = (launchSector != null && launchSector.planet == to.planet ? launchSector : null);

        Sector candidate = to.planet.generator.findLaunchCandidate(to, actualLaunchSector);
        return candidate == null && actualLaunchSector != null
                && (mode == planetLaunch || !actualLaunchSector.isAttacked()) ? actualLaunchSector : candidate;
    }

    boolean showing() {
        return newPresets.any();
    }

    @Override
    public void renderSectors(Planet planet) {
        if (SpaceFleetRenderer.isCarrierStrikeActive()) {
            return;
        }

        if (state.uiAlpha > 0.01f) {
            for (Sector sec : planet.sectors) {
                if (sec == selected)
                    continue;

                if (canSelect(sec) || sec.unlocked() || debugSelect) {

                    Color color = sec.hasBase()
                            ? Tmp.c2.set(Team.sharded.color).lerp(Team.crux.color, sec.hasEnemyBase() ? 0.5f : 0f)
                            : sec.preset != null && sec.preset.requireUnlock ? sec.preset.unlocked()
                                    ? Tmp.c2.set(Team.derelict.color).lerp(Color.white, Mathf.absin(Time.time, 10f, 1f))
                                    : Color.gray : sec.hasEnemyBase() ? Team.crux.color : null;

                    if (color != null) {
                        var destColor = Tmp.c1.set(color).mul(0.8f).a(state.uiAlpha);
                        if (!sec.isCaptured() && sec.preset != null && sec.preset.showHidden) {
                            planets.drawSpecialSelection(sec, destColor, 0.026f, -0.001f);
                        } else {
                            planets.drawSelection(sec, destColor, 0.026f, -0.001f);
                        }
                    }
                } else {
                    planets.fill(sec, Tmp.c1.set(shadowColor).mul(1, 1, 1, state.uiAlpha), -0.001f);
                }
            }
        }

        Sector current = Vars.state.getSector() != null && Vars.state.getSector().isBeingPlayed()
                && Vars.state.getSector().planet == state.planet ? Vars.state.getSector() : null;

        if (current != null) {
            planets.fill(current, hoverColor.write(Tmp.c1).mulA(state.uiAlpha), -0.001f);
        }

        // draw hover border
        if (hovered != null) {
            planets.fill(hovered, hoverColor.write(Tmp.c1).mulA(state.uiAlpha), -0.003f);
            planets.drawBorders(hovered, borderColor, state.uiAlpha);
        }

        // draw selected borders
        if (selected != null) {
            planets.drawSelection(selected, state.uiAlpha);
            planets.drawBorders(selected, borderColor, state.uiAlpha);
        }

        planets.batch.flush(Gl.triangles);
    }

    @Override
    public void renderOverProjections(Planet planet) {
        if (SpaceFleetRenderer.isCarrierStrikeActive()) {
            return;
        }

        Sector hoverOrSelect = hovered != null ? hovered : selected;
        Sector launchFrom = hoverOrSelect != null && !hoverOrSelect.hasBase() ? findLauncher(hoverOrSelect) : null;

        if (hoverOrSelect != null && !hoverOrSelect.hasBase() && launchFrom != null && hoverOrSelect != launchFrom
                && canSelect(hoverOrSelect)) {
            planets.drawArcLine(planet, launchFrom.tile.v, hoverOrSelect.tile.v);
        }

        if (mode == planetLaunch && launchSector != null && selected != null && hovered == null) {
            planets.drawArcLine(planet, launchSector.tile.v, selected.tile.v);
        }

        if (state.uiAlpha > 0.001f) {
            for (Sector sec : planet.sectors) {

                // draw shield arc
                if (sec.shieldTarget != null && !sec.isCaptured() && !sec.shieldTarget.isCaptured()) {
                    planets.drawArcLine(planet, sec.tile.v, sec.shieldTarget.tile.v,
                            Team.crux.color.write(Tmp.c2).a(state.uiAlpha), Tmp.c3.set(Tmp.c2).mulA(0.5f), 0.15f, 110f,
                            25, 0.006f);
                }

                if (sec.hasBase()) {
                    // draw vulnerable sector attack arc
                    if (planet.campaignRules.sectorInvasion) {
                        for (Sector enemy : sec.near()) {
                            if (enemy.hasEnemyBase() && (enemy.preset == null || !enemy.preset.requireUnlock)) {
                                planets.drawArcLine(planet, enemy.tile.v, sec.tile.v,
                                        Team.crux.color.write(Tmp.c2).a(state.uiAlpha), Color.clear, 0.24f, 110f, 25,
                                        0.005f);
                            }
                        }
                    }

                    if (selected != null && selected != sec && selected.hasBase()) {
                        // imports
                        if (sec.info.destination == selected && sec.info.anyExports()) {
                            planets.drawArc(planet, sec.tile.v, selected.tile.v,
                                    Color.gray.write(Tmp.c2).a(state.uiAlpha),
                                    Pal.accent.write(Tmp.c3).a(state.uiAlpha), 0.4f, 90f, 25);
                        }
                        // exports
                        if (selected.info.destination == sec && selected.info.anyExports()) {
                            planets.drawArc(planet, selected.tile.v, sec.tile.v,
                                    Pal.place.write(Tmp.c2).a(state.uiAlpha), Pal.accent.write(Tmp.c3).a(state.uiAlpha),
                                    0.4f, 90f, 25);
                        }
                    }
                }
            }
        }
    }

    @Override
    public void renderProjections(Planet planet) {
        if (SpaceFleetRenderer.isCarrierStrikeActive()) {
            return;
        }

        float iw = 64f / 4f;

        for (Sector sec : planet.sectors) {
            if (sec != hovered) {
                var preficon = sec.icon();
                var icon = sec.isAttacked() ? Fonts.getLargeIcon("warning")
                        : !sec.hasBase() && sec.preset != null
                                && ((sec.preset.requireUnlock && sec.preset.unlocked())
                                        || (sec.preset.showHidden && mode == planetLaunch))
                                && preficon == null
                                        ? (sec.preset != null && ((sec.preset.requireUnlock && sec.preset.unlocked())
                                                || sec.preset.showHidden) ? sec.preset.uiIcon
                                                        : Fonts.getLargeIcon("terrain"))
                                        : sec.preset != null && sec.preset.requireUnlock && sec.preset.locked()
                                                && sec.preset.techNode != null
                                                && (sec.preset.techNode.parent == null
                                                        || !sec.preset.techNode.parent.content.locked())
                                                                ? Fonts.getLargeIcon("lock")
                                                                : preficon;
                var color = sec.isAttacked() ? Team.sharded.color : Color.white;

                if (icon != null) {
                    planets.drawPlane(sec, () -> {
                        // use white for content icons
                        Draw.color(preficon == icon && sec.info.contentIcon != null ? Color.white : color,
                                state.uiAlpha);
                        Draw.rect(icon, 0, 0, iw * sec.planet.radius,
                                (iw * icon.height / icon.width) * sec.planet.radius);
                    });
                }
            }

            if (debugShowNumbers && (sec.hasEnemyBase() || sec.preset != null)) {
                planets.drawPlane(sec, () -> {
                    Fonts.outline.getData().setScale(0.5f);
                    Fonts.outline.setColor(sec.preset == null ? Color.scarlet : Color.white);

                    Fonts.outline.draw(sec.id + "", 0f, 0f, Align.center);
                    Fonts.outline.setColor(Color.white);
                    Fonts.outline.getData().setScale(1f);
                });
            }
        }

        Draw.reset();

        if (hovered != null && state.uiAlpha > 0.01f) {
            planets.drawPlane(hovered, () -> {
                Draw.color(hovered.isAttacked() ? Pal.remove : Color.white, Pal.accent, Mathf.absin(5f, 1f));
                Draw.alpha(state.uiAlpha);

                var icon = hovered.locked() && !canSelect(hovered) && hovered.planet.generator != null
                        ? hovered.planet.generator.getLockedIcon(hovered)
                        : hovered.isAttacked() ? Fonts.getLargeIcon("warning") : hovered.icon();

                if (icon != null) {
                    Draw.rect(icon, 0, 0, iw, iw * icon.height / icon.width);
                }

                Draw.reset();
            });
        }

        Draw.reset();
    }

    boolean selectable(Planet planet) {
        if (mode == select)
            return planet == state.planet;
        if (mode == planetLaunch)
            return launchSector != null && (launchCandidates.contains(planet)
                    || (planet == launchSector.planet && planet.allowSelfSectorLaunch));
        return (planet.alwaysUnlocked && planet.isLandable()) || planet.sectors.contains(Sector::hasBase)
                || debugSelect;
    }

    void setup() {
        searchText = "";
        zoom = state.zoom = 1f;
        state.uiAlpha = 1f;
        ui.minimapfrag.hide();

        clearChildren();

        margin(0f);

        stack(
                mainView = new Element() {
                    {
                        addListener(new InputListener() {
                            @Override
                            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                                if(SpaceFreeCamera.mobileTouchDown(
                                        event.stageX, event.stageY, pointer, getWidth(), getHeight())){
                                    event.stop();
                                    return true;
                                }
                                return false;
                            }

                            @Override
                            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                                if(SpaceFreeCamera.mobileTouchDragged(
                                        event.stageX, event.stageY, pointer, getWidth(), getHeight())){
                                    event.stop();
                                }
                            }

                            @Override
                            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                                if(SpaceFreeCamera.mobileTouchUp(pointer)){
                                    event.stop();
                                }
                            }
                        });

                        // add listener to the background rect, so it doesn't get unnecessary touch
                        // input
                        addListener(new ElementGestureListener() {
                            @Override
                            public void tap(InputEvent event, float x, float y, int count, KeyCode button) {
                                if(SpaceFreeCamera.mobileActive())
                                    return;

                                if (showing() || button != KeyCode.mouseLeft)
                                    return;

                                if (hovered != null && selected == hovered && count == 2 && canPlaySector(hovered)) {
                                    playSelected();
                                }

                                if (hovered != null && (canSelect(hovered) || debugSelect)) {
                                    selected = hovered;
                                }

                                if (selected != null) {
                                    updateSelected();
                                }
                            }

                            @Override
                            public void touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                                super.touchDown(event, x, y, pointer, button);

                                if(SpaceFreeCamera.mobileActive())
                                    return;

                                var hovered = CPlanetDialog.this.hovered;

                                if (debugSectorAttackEdit && hovered != null) {
                                    if (button == KeyCode.mouseRight) {
                                        if (input.shift()) {
                                            hovered.generateEnemyBase = !hovered.generateEnemyBase;
                                        } else {
                                            selectDialog.show(state.planet, result -> {
                                                for (var other : state.planet.sectors) {
                                                    if (other.preset == result) {
                                                        other.preset = null;
                                                    }
                                                }
                                                hovered.preset = result;
                                            });
                                        }
                                    }
                                }
                            }
                        });
                    }

                    @Override
                    public void act(float delta) {
                        if (scene.getDialog() == CPlanetDialog.this && (scene.getHoverElement() == null
                                || !scene.getHoverElement().isDescendantOf(e -> e instanceof ScrollPane))) {
                            scene.setScrollFocus(CPlanetDialog.this);

                            if (debugSectorAttackEdit) {
                                int timeShift = input.keyDown(KeyCode.rightBracket) ? 1
                                        : input.keyDown(KeyCode.leftBracket) ? -1 : 0;
                                if (timeShift != 0) {
                                    universe.setSeconds(universe.secondsf() + timeShift * Time.delta * 2.5f);
                                }

                                if (input.keyTap(KeyCode.r)) {
                                    state.planet.reloadMeshAsync();
                                }
                            }

                            if (debugSectorAttackEdit && input.ctrl() && input.keyTap(KeyCode.s)) {
                                try {
                                    PlanetData data = new PlanetData();
                                    IntSeq attack = new IntSeq();
                                    for (var sector : state.planet.sectors) {
                                        if ((sector.preset == null || !sector.preset.requireUnlock)
                                                && sector.generateEnemyBase) {
                                            attack.add(sector.id);
                                        }

                                        if (sector.preset != null && sector.preset.requireUnlock) {
                                            data.presets.put(sector.preset.name, sector.id);
                                        }
                                    }
                                    Log.info("Saving sectors for @: @ presets, @ procedural attack sectors",
                                            state.planet.name, data.presets.size, attack.size);
                                    data.attackSectors = attack.toArray();
                                    files.local("planets/" + state.planet.name + ".json")
                                            .writeString(JsonIO.write(data));

                                    ui.showInfoFade("@editor.saved");
                                } catch (Exception e) {
                                    Log.err(e);
                                }
                            }
                        }

                        super.act(delta);
                    }

                    @Override
                    public void draw() {
                        planets.render(state);
                    }
                },
                // info text
                new Table(t -> {
                    t.touchable = Touchable.disabled;
                    t.top();
                    t.label(() -> mode == select ? "@sectors.select"
                            : mode == planetLaunch ? "@sectors.launchselect" : "").style(Styles.outlineLabel)
                            .color(Pal.accent);
                }),
                buttons,

                // planet selection
                new Table(t -> {
                    t.top().left();
                    ScrollPane pane = new ScrollPane(null, Styles.smallPane);
                    t.add(pane).colspan(2).row();
                    t.button("@campaign.difficulty", Icon.bookSmall, () -> {
                        campaignRules.show(state.planet);
                    }).margin(12f).size(208f, 40f).padTop(12f)
                            .visible(() -> state.planet.allowCampaignRules && mode != planetLaunch).row();
                    t.add().height(64f); // padding for close button
                    Table starsTable = new Table(Styles.black);
                    pane.setWidget(starsTable);
                    pane.setScrollingDisabled(true, false);

                    int starCount = 0;
                    for (Planet star : content.planets()) {
                        if (star.solarSystem != star
                                || !content.planets().contains(p -> p.solarSystem == star && selectable(p)))
                            continue;

                        starCount++;
                        if (starCount > 1)
                            starsTable.add(star.localizedName).padLeft(10f).padBottom(10f).padTop(10f).left()
                                    .width(190f).row();
                        Table planetTable = new Table();
                        planetTable.margin(4f); // less padding
                        starsTable.add(planetTable).left().row();
                        for (Planet planet : content.planets()) {
                            if (planet.solarSystem == star && selectable(planet)) {
                                Button planetButton = planetTable.button(planet.localizedName,
                                        Icon.icons.get(planet.icon + "Small",
                                                Icon.icons.get(planet.icon, Icon.commandRallySmall)),
                                        Styles.flatTogglet, () -> {
                                            viewPlanet(planet, false);
                                        }).width(200).height(40).update(bb -> bb.setChecked(state.planet == planet))
                                        .with(w -> w.marginLeft(10f)).get();
                                planetButton.getChildren().get(1).setColor(planet.iconColor);
                                planetButton.setColor(planet.iconColor);
                                planetTable.background(Tex.pane).row();
                            }
                        }
                    }
                }).visible(() -> !carrierStrikeLocked() && !SpaceFreeCamera.mobileActive() && mode != select),

                // 卫星列表（左侧中部）
                new Table(t -> {
                    t.left();
                    rebuildSatelliteList(t);
                }).visible(() -> !carrierStrikeLocked() && !SpaceFreeCamera.mobileActive()
                        && mode == look && SatelliteManager.countForPlanet(state.planet) > 0),

                new Table(c -> expandTable = c)).grow();
        addChild(spaceSpeedControl);
        spaceSpeedControl.toFront();
        spaceSpeedControl.visible(() -> !carrierStrikeLocked());
        addChild(mobileJoystickTouch);
        mobileJoystickTouch.toFront();
        rebuildExpand();
    }

    void rebuildExpand() {
        Table c = expandTable;
        c.clear();
        c.visible(() -> !carrierStrikeLocked() && !SpaceFreeCamera.mobileActive()
                && !(graphics.isPortrait() && mobile) && mode != planetLaunch);
        boolean hasBases = state.planet.sectors.contains(Sector::hasBase);
        boolean hasLaunchablePresets = state.planet.sectors.contains(
                sector -> sector.preset != null && canSelect(sector));
        if (hasBases || hasLaunchablePresets) {
            int attacked = state.planet.sectors.count(Sector::isAttacked);

            // sector notifications & search
            c.top().right();
            c.defaults().width(290f);

            c.button(bundle.get("sectorlist") +
                    (attacked == 0 ? ""
                            : "\n[red]⚠[lightgray] " + bundle.format("sectorlist.attacked", "[red]" + attacked + "[]")),
                    Icon.downOpen, Styles.squareTogglet, () -> sectorsShown = !sectorsShown)
                    .height(60f).checked(b -> {
                        Image image = (Image) b.getCells().first().get();
                        image.setDrawable(sectorsShown ? Icon.upOpen : Icon.downOpen);
                        return sectorsShown;
                    }).with(t -> t.left().margin(7f)).with(t -> t.getLabelCell().grow().left()).row();

            c.collapser(t -> {
                t.background(Styles.black8);

                notifs = t;
                rebuildList();
            }, false, () -> sectorsShown).padBottom(64f).row();
        }
    }

    public void rebuildList() {
        if (notifs == null)
            return;

        notifs.clear();

        var all = state.planet.sectors.select(
                sector -> sector.hasBase()
                        || (sector.preset != null && canSelect(sector)));
        all.sort(Structs.comps(Structs.comparingBool(s -> !s.isAttacked()),
                Structs.comparingInt(s -> s.save == null ? 0 : -(int) s.save.meta.timePlayed)));

        notifs.pane(p -> {
            Runnable[] readd = { null };

            p.table(s -> {
                s.image(Icon.zoom).padRight(4);
                s.field(searchText, t -> {
                    searchText = t;
                    readd[0].run();
                }).growX().height(50f);
            }).growX().row();

            Table con = p.table().growX().get();
            con.touchable = Touchable.enabled;

            readd[0] = () -> {
                con.clearChildren();
                for (Sector sec : all) {
                    if ((sec.hasBase() || (sec.preset != null && canSelect(sec)))
                            && (searchText.isEmpty()
                                    || sec.name().toLowerCase().contains(searchText.toLowerCase()))) {
                        con.button(t -> {
                            t.marginRight(10f);
                            t.left();
                            t.defaults().growX();

                            t.table(head -> {
                                head.left().defaults();

                                if (sec.isAttacked()) {
                                    head.image(Icon.warningSmall).update(i -> {
                                        i.color.set(Pal.accent).lerp(Pal.remove, Mathf.absin(Time.globalTime, 9f, 1f));
                                    }).padRight(4f);
                                } else if (sec.preset != null && sec.preset.requireUnlock) {
                                    head.image(sec.preset.uiIcon).size(iconSmall).padRight(4f);
                                }

                                String ic = sec.iconChar() == null ? "" : sec.iconChar() + " ";

                                head.add(ic + sec.name()).growX().wrap();
                            }).growX().row();

                            if (sec.isAttacked()) {
                                addSurvivedInfo(sec, t, true);
                            }
                        }, Styles.underlineb, () -> {
                            lookAt(sec);
                            selected = sec;
                            updateSelected();
                        }).margin(8f).marginLeft(13f).marginBottom(6f).marginTop(6f).padBottom(3f).padTop(3f).growX()
                                .checked(b -> selected == sec).row();
                        // for resources: .tooltip(sec.info.resources.toString("", u -> u.emoji()))
                    }
                }

                if (con.getChildren().isEmpty()) {
                    con.add("@none.found").pad(10f);
                }
            };

            readd[0].run();
        }).grow().scrollX(false);
    }

    /** 重建当前星球的卫星列表（左侧中部）。 */
    void rebuildSatelliteList(Table parent) {
        parent.clearChildren();
        parent.left();

        // 内层面板带背景，避免父 Table（铺满整个 stack）背景压暗整个界面
        Table panel = new Table(Styles.black6);
        panel.margin(8f);
        panel.defaults().padBottom(4f);

        panel.add("[accent]卫星列表").padBottom(8f).row();

        Table list = new Table();
        ScrollPane pane = new ScrollPane(list, Styles.smallPane);
        pane.setScrollingDisabled(true, false);
        panel.add(pane).width(200f).maxHeight(240f).row();

        for (Satellite s : SatelliteManager.satellites.values()) {
            if (s.planet != state.planet)
                continue;

            list.button(b -> {
                b.left().defaults().growX();
                b.add(s.name).wrap().growX();
            }, Styles.flatTogglet, () -> {
                lookAt(s);
            }).width(190f).height(38f)
                    .update(bb -> bb.setChecked(selectedSatellite != null && selectedSatellite.id == s.id)).row();
        }

        panel.button("进入", Icon.play, () -> {
            enterSelectedSatellite();
        }).size(140f, 46f).padTop(8f).disabled(b -> selectedSatellite == null).row();

        panel.button("返回行星", Icon.left, () -> {
            returnToPlanet();
        }).size(140f, 46f).padTop(6f).disabled(b -> selectedSatellite == null);

        parent.add(panel);
    }

    public Planet getHoverPlanet(float mouseX, float mouseY) {
        Planet hoverPlanet = null;
        float nearest = Float.POSITIVE_INFINITY;

        for (Planet planet : content.planets()) {
            Ray r = planets.cam.getPickRay(mouseX, mouseY);

            // get planet we're hovering over
            Vec3 intersect = planet.intersect(r, outlineRad * planet.radius);

            if (intersect != null && selectable(planet) && intersect.dst(r.origin) < nearest) {
                nearest = intersect.dst(r.origin);
                hoverPlanet = planet;
            }
        }

        return hoverPlanet;
    }

    public void viewPlanet(Planet planet, boolean pan) {
        if (state.planet != planet) {
            selected = null;
            if (pan) {
                state.otherCamPos = state.planet.position;
                state.otherCamAlpha = 0;
            }
            newPresets.clear();
            state.planet = planet;

            clampZoom();

            selected = null;
            selectedSatellite = null;
            updateSelected();
            rebuildExpand();
            settings.put("lastplanet", planet.name);
        }
    }

    @Override
    public void draw() {
        boolean doBuffer = color.a < 0.99f;

        if (doBuffer) {
            buffer.resize(Core.graphics.getWidth(), Core.graphics.getHeight());
            buffer.begin(Color.clear);
        }

        super.draw();
        SpaceFreeCamera.drawMobileControls(width, height);

        if (doBuffer) {
            buffer.end();

            Draw.color(color);
            Draw.rect(Draw.wrap(buffer.getTexture()), width / 2f, height / 2f, width, -height);
            Draw.color();
        }

    }

    @Override
    public void act(float delta) {
        super.act(delta);
        mobileJoystickTouch.visible = SpaceFreeCamera.mobileActive() && !carrierStrikeLocked();
        mobileJoystickTouch.touchable = mobileJoystickTouch.visible ? Touchable.enabled : Touchable.disabled;
        if(mobileJoystickTouch.visible){
            mobileJoystickTouch.setBounds(0f, 0f, getWidth(), getHeight());
        }
        if (updateCarrierStrikeCutscene()) {
            return;
        }

        // update lerp
        if (state.otherCamPos != null) {
            state.otherCamAlpha = Mathf.lerpDelta(state.otherCamAlpha, 1f, 0.05f);
            state.camPos.set(0f, camLength, 0.1f);

            if (Mathf.equal(state.otherCamAlpha, 1f, 0.01f)) {
                // TODO change zoom too
                state.camPos.set(Tmp.v31.set(state.otherCamPos).slerp(state.planet.position, state.otherCamAlpha)
                        .add(state.camPos).sub(state.planet.position));

                state.otherCamPos = null;
                // announce new sector
                if (!state.planet.sectors.isEmpty()) {
                    newPresets.add(state.planet.sectors.get(state.planet.startSector));
                }

            }
        }

        // fade in sector dialog after panning
        if (sectorTop != null && state.otherCamPos == null) {
            sectorTop.color.a = Mathf.lerpDelta(sectorTop.color.a, 1f, 0.1f);
        }

        // 若选中了卫星且处于浏览模式，持续让卫星保持在视野中央
        if (mode == look && selectedSatellite != null && state.otherCamPos == null) {
            updateSatelliteCameraPosition(selectedSatellite);
        }

        if (hovered != null && state.planet.hasGrid()) {
            addChild(hoverLabel);
            hoverLabel.toFront();
            hoverLabel.touchable = Touchable.disabled;
            hoverLabel.color.a = state.uiAlpha;

            Vec3 pos = hovered.planet.project(hovered, planets.cam, Tmp.v31);
            hoverLabel.setPosition(pos.x - Core.scene.marginLeft, pos.y - Core.scene.marginBottom, Align.center);

            hoverLabel.getText().setLength(0);
            if (hovered != null) {
                StringBuilder tx = hoverLabel.getText();
                if (!canSelect(hovered)) {
                    if (!(hovered.preset == null && !hovered.planet.allowLaunchToNumbered)) {
                        if (mode == planetLaunch) {
                            tx.append("[gray]").append(Iconc.cancel);
                        } else if (hovered.planet.generator != null && mode != select) {
                            hovered.planet.generator.getLockedText(hovered, tx);
                        }
                    }
                } else {
                    tx.append("[accent][[ [white]").append(hovered.name()).append("[accent] ]");
                }
            }
            hoverLabel.invalidateHierarchy();
        } else {
            hoverLabel.remove();
        }

        if (launching && selected != null) {
            lookAt(selected, 0.1f);
        }

        if (showing()) {
            Sector to = newPresets.peek();

            presetShow += Time.delta;

            lookAt(to, 0.11f);
            zoom = 0.75f;

            if (presetShow >= 20f && !showed && newPresets.size > 1) {
                showed = true;
                ui.announce(Iconc.lockOpen + " [accent]" + to.name(), 2f);
            }

            if (presetShow > sectorShowDuration) {
                newPresets.pop();
                showed = false;
                presetShow = 0f;
            }
        }

        if (state.planet.hasGrid()) {
            hovered = Core.scene.getDialog() == this
                    ? state.planet.getSector(planets.cam.getMouseRay(), PlanetRenderer.outlineRad * state.planet.radius)
                    : null;
        } else if (state.planet.isLandable()) {
            boolean wasNull = selected == null;
            // always have the first sector selected.
            // TODO better support for multiple sectors in gridless planets?
            hovered = selected = state.planet.sectors.first();

            // autoshow
            if (wasNull) {
                updateSelected();
            }
        } else {
            hovered = selected = null;
        }
        state.zoom = Mathf.lerpDelta(state.zoom, zoom * zoomFarMulti, 0.4f);

        state.uiAlpha = Mathf.lerpDelta(state.uiAlpha, Mathf.num(state.zoom < 1.9f), 0.1f);
    }

    /**
     * 顶层摇杆触控区。它只拦截摇杆热区内的触摸，避免长行星列表抢占输入，
     * 同时不会阻挡热区之外的列表操作。
     */
    private final class MobileJoystickTouchArea extends Element {
        private final Vec2 tmp = new Vec2();

        MobileJoystickTouchArea() {
            touchable = Touchable.disabled;
            visible = false;

            addListener(new InputListener() {
                @Override
                public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (!SpaceFreeCamera.mobileTouchDown(
                            event.stageX, event.stageY, pointer, getWidth(), getHeight())) {
                        return false;
                    }
                    event.stop();
                    return true;
                }

                @Override
                public void touchDragged(InputEvent event, float x, float y, int pointer) {
                    if (SpaceFreeCamera.mobileTouchDragged(
                            event.stageX, event.stageY, pointer, getWidth(), getHeight())) {
                        event.stop();
                    }
                }

                @Override
                public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (SpaceFreeCamera.mobileTouchUp(pointer)) {
                        event.stop();
                    }
                }
            });
        }

        @Override
        public Element hit(float x, float y, boolean touchable) {
            if (!visible || !SpaceFreeCamera.mobileActive())
                return null;

            Vec2 stage = localToStageCoordinates(tmp.set(x, y));
            return SpaceFreeCamera.mobileJoystickContains(
                    stage.x, stage.y, getWidth(), getHeight()) ? this : null;
        }
    }

    private boolean updateCarrierStrikeCutscene() {
        if (SpaceFleetRenderer.isCarrierStrikeActive()) {
            carrierStrikeIssued = true;
            hovered = null;
            hoverLabel.remove();
            return true;
        }
        if (!carrierStrikeIssued)
            return false;

        boolean completed = SpaceFleetRenderer.consumeCarrierStrikeCompletion();
        carrierStrikeIssued = false;
        hovered = null;
        hoverLabel.remove();
        if (carrierStrikeTarget != null) {
            selected = carrierStrikeTarget;
        }
        carrierStrikeTarget = null;
        updateSelected();
        if (completed) {
            playSelected(true);
        }
        return true;
    }

    void displayItems(Table c, ObjectMap<Item, ExportStat> stats, String name) {
        displayItems(c, stats, name, t -> {
        });
    }

    void displayItems(Table c, ObjectMap<Item, ExportStat> stats, String name, Cons<Table> builder) {
        Table t = new Table().left();

        int i = 0;
        for (var item : content.items()) {
            var stat = stats.get(item);
            if (stat == null)
                continue;
            int total = (int) (stat.mean * 60);
            if (total > 1) {
                t.image(item.uiIcon).padRight(3);
                t.add(UI.formatAmount(total) + " " + Core.bundle.get("unit.perminute")).color(Color.lightGray)
                        .padRight(3);
                if (++i % 3 == 0) {
                    t.row();
                }
            }
        }

        if (t.getChildren().any()) {
            c.defaults().left();
            c.add(name).row();
            builder.get(c);
            c.add(t).padLeft(10f).row();
        }
    }

    void displaySatelliteExports(Table c, SatelliteSectorInfo info) {
        if (info == null)
            return;
        boolean any = false;
        for (var entry : info.satelliteItemExports) {
            int satId = entry.key;
            Satellite sat = SatelliteManager.get(satId);
            if (sat == null)
                continue;
            Table items = buildSatelliteItemStatTable(entry.value);
            if (items.getChildren().any()) {
                c.add("[accent]向卫星[] " + sat.name + "[accent]发射: []").left().row();
                c.add(items).padLeft(10f).row();
                any = true;
            }
        }
        for (var entry : info.satelliteLiquidExports) {
            int satId = entry.key;
            Satellite sat = SatelliteManager.get(satId);
            if (sat == null)
                continue;
            Table liquids = buildSatelliteLiquidStatTable(entry.value);
            if (liquids.getChildren().any()) {
                c.add("[accent]向卫星[] " + sat.name + "[accent]发射(液体): []").left().row();
                c.add(liquids).padLeft(10f).row();
                any = true;
            }
        }
        if (any) {
            c.row();
        }
    }

    void displaySatelliteImports(Table c, SatelliteSectorInfo info) {
        if (info == null)
            return;
        boolean any = false;
        for (var entry : info.satelliteItemImports) {
            int satId = entry.key;
            Satellite sat = SatelliteManager.get(satId);
            if (sat == null)
                continue;
            Table items = buildSatelliteItemStatTable(entry.value);
            if (items.getChildren().any()) {
                c.add("[accent]卫星注入: []" + sat.name).left().row();
                c.add(items).padLeft(10f).row();
                any = true;
            }
        }
        for (var entry : info.satelliteLiquidImports) {
            int satId = entry.key;
            Satellite sat = SatelliteManager.get(satId);
            if (sat == null)
                continue;
            Table liquids = buildSatelliteLiquidStatTable(entry.value);
            if (liquids.getChildren().any()) {
                c.add("[accent]卫星注入(液体): []" + sat.name).left().row();
                c.add(liquids).padLeft(10f).row();
                any = true;
            }
        }
        if (any) {
            c.row();
        }
    }

    Table buildSatelliteItemStatTable(ObjectMap<Item, SatelliteSectorInfo.ExportStat> stats) {
        Table t = new Table().left();
        int i = 0;
        for (var item : content.items()) {
            SatelliteSectorInfo.ExportStat stat = stats.get(item);
            if (stat == null)
                continue;
            int total = (int) (stat.mean * 60);
            if (total > 1) {
                t.image(item.uiIcon).padRight(3);
                t.add(UI.formatAmount(total) + " " + Core.bundle.get("unit.perminute")).color(Color.lightGray)
                        .padRight(3);
                if (++i % 3 == 0) {
                    t.row();
                }
            }
        }
        return t;
    }

    Table buildSatelliteLiquidStatTable(ObjectMap<Liquid, SatelliteSectorInfo.ExportStat> stats) {
        Table t = new Table().left();
        int i = 0;
        for (var liquid : content.liquids()) {
            SatelliteSectorInfo.ExportStat stat = stats.get(liquid);
            if (stat == null)
                continue;
            int total = (int) (stat.mean * 60);
            if (total > 1) {
                t.image(liquid.uiIcon).padRight(3);
                t.add(UI.formatAmount(total) + " " + Core.bundle.get("unit.perminute")).color(Color.lightGray)
                        .padRight(3);
                if (++i % 3 == 0) {
                    t.row();
                }
            }
        }
        return t;
    }

    void showUnitInfoStats(Sector sector, Table c) {
        c.defaults().padBottom(5);

        // 卫星向本区块传输资源速率（接收台 + 注入台）
        SatelliteSectorInfo satInfo = SatelliteSectorInfoManager.get(sector);
        if (satInfo != null && satInfo.hasAnyImports()) {
            c.add("[accent]卫星传输[]").left().row();
            c.table(t -> {
                satInfo.satelliteItemImports.each((satId, stats) -> {
                    Satellite sat = SatelliteManager.get(satId);
                    if (sat == null)
                        return;
                    stats.each((item, stat) -> {
                        if (item == null || stat == null)
                            return;
                        int rate = (int) (stat.mean * 60);
                        if (rate > 1) {
                            t.add("  " + sat.name + " " + item.localizedName + " " + UI.formatAmount(rate) + "/min")
                                    .color(Color.lightGray).left().row();
                        }
                    });
                });
                satInfo.satelliteLiquidImports.each((satId, stats) -> {
                    Satellite sat = SatelliteManager.get(satId);
                    if (sat == null)
                        return;
                    stats.each((liquid, stat) -> {
                        if (liquid == null || stat == null)
                            return;
                        int rate = (int) (stat.mean * 60);
                        if (rate > 1) {
                            t.add("  " + sat.name + " " + liquid.localizedName + " " + UI.formatAmount(rate) + "/min")
                                    .color(Color.lightGray).left().row();
                        }
                    });
                });
            }).padLeft(10f).left().row();
        }

        var info = UnitInfo.get(sector);
        if (info == null || info.possessed.isEmpty())
            return;

        c.add(Core.bundle.get("unitinfo.possessed")).left().row();
        c.table(t -> {
            int i = 0;
            info.possessed.sort();
            for (var stack : info.possessed) {
                if (stack.amount != 0) {
                    t.add(StatValues.stack(stack.unit, stack.amount));
                    i++;
                    if (i % 4 == 0) {
                        t.row();
                    }
                }
            }
        });
        c.row();
    }

    void showStats(Sector sector) {
        BaseDialog dialog = new BaseDialog(sector.name());

        dialog.cont.pane(c -> {
            c.defaults().padBottom(5);

            if (sector.preset != null && sector.preset.description != null) {
                c.add(sector.preset.displayDescription()).width(420f).wrap().left().row();
            }

            c.add(Core.bundle.get("sectors.time") + " [accent]" + sector.save.getPlayTime()).left().row();

            if (sector.info.attempts > 0) {
                c.add(Core.bundle.get("sectors.attempts") + " [accent]" + sector.info.attempts).left().row();
            }

            if (sector.info.waves && sector.hasBase()) {
                c.add(Core.bundle.get("sectors.wave") + " [accent]" + sector.info.wave).left().row();
            }

            if (sector.isAttacked() || !sector.hasBase()) {
                c.add(Core.bundle.get("sectors.threat") + " [accent]" + sector.displayThreat()).left().row();
            }

            if (sector.save != null && sector.info.resources.any()) {
                c.add("@sectors.resources").left().row();
                c.table(t -> {
                    for (UnlockableContent uc : sector.info.resources) {
                        if (uc == null)
                            continue;
                        t.image(uc.uiIcon).scaling(Scaling.fit).padRight(3).size(iconSmall);
                    }
                }).padLeft(10f).left().row();
            }

            boolean lockdown = sector.isAttacked() && !sector.isBeingPlayed();

            if (lockdown) {
                c.add(UI.formatIcons(bundle.get("sector.lockdown"))).wrap().fillX().padBottom(10f).row();
            }

            // production
            displayItems(c, sector.info.production, "@sectors.production");

            // export
            displayItems(c, sector.info.export, "@sectors.export", t -> {
                if (sector.info.destination != null && sector.info.destination.hasBase()) {
                    String ic = sector.info.destination.iconChar();
                    t.add(Iconc.rightOpen + " " + (ic == null || ic.isEmpty() ? "" : ic + " ")
                            + sector.info.destination.name()).padLeft(10f).row();
                }
            });

            // import
            if (sector.hasBase()) {
                displayItems(c, sector.info.imports, "@sectors.import", t -> {
                    sector.info.eachImport(sector.planet, other -> {
                        String ic = other.iconChar();
                        t.add(Iconc.rightOpen + " " + (ic == null || ic.isEmpty() ? "" : ic + " ") + other.name())
                                .padLeft(10f).row();
                    });
                });
            }

            // 卫星发射统计（注入统计在 showUnitInfoStats 中按物品列出）
            SatelliteSectorInfo satInfo = SatelliteSectorInfoManager.get(sector);
            if (satInfo != null && satInfo.hasAnyStats()) {
                displaySatelliteExports(c, satInfo);
            }

            ItemSeq items = sector.items();

            // stored resources
            if (sector.hasBase() && items.total > 0) {

                c.add("@sectors.stored").left().row();
                c.table(t -> {
                    t.left();

                    t.table(res -> {

                        int i = 0;
                        for (ItemStack stack : items) {
                            res.image(stack.item.uiIcon).padRight(3);
                            res.add(UI.formatAmount(Math.max(stack.amount, 0))).color(Color.lightGray);
                            if (++i % 4 == 0) {
                                res.row();
                            }
                        }
                    }).padLeft(10f);
                }).left().row();
            }
            showUnitInfoStats(sector, c);
        });

        dialog.addCloseButton();

        if (sector.hasBase()) {
            dialog.buttons.button("@sector.abandon", Icon.cancel, () -> abandonSectorConfirm(sector, dialog::hide));
        }
        dialog.show();
    }

    public void abandonSectorConfirm(Sector sector, Runnable listener) {
        ui.showConfirm("@sector.abandon.confirm", () -> {
            if (listener != null)
                listener.run();

            if (sector.isBeingPlayed()) {
                hide();
                // after dialog is hidden
                Time.runTask(7f, () -> {
                    for (var core : player.team().cores().copy()) {
                        core.kill();
                    }
                    MoveCoreSystem.removeAllCorecs(player.team());
                });
            } else {
                sector.info.items.clear();
                sector.info.hasCore = false;
                sector.info.production.clear();
                sector.saveInfo();
            }
            updateSelected();
            rebuildList();
            Events.fire(new SectorLoseEvent(sector));
        });
    }

    void addSurvivedInfo(Sector sector, Table table, boolean wrap) {
        if (!wrap) {
            table.add("@sectors.underattack").wrapLabel(wrap).row();
        }
    }

    @Override
    public void hide() {
        super.hide();
        Core.app.post(() -> {
            if (hasParent())
                parent.removeChild(this);
        });
    }

    public void selectSector(Sector sector) {
        selected = sector;
        updateSelected();
    }

    public void updateSelected() {
        Sector sector = selected;
        Table stable = sectorTop;

        if (sector == null) {
            stable.clear();
            stable.visible = false;
            return;
        }
        stable.visible = true;

        float x = stable.getX(Align.center), y = stable.getY(Align.center);
        stable.clear();
        stable.background(Styles.black6);

        stable.table(title -> {
            title.add("[accent]" + sector.name()
                    + (debugSelect && (sector.info.name != null || sector.preset != null)
                            ? " [lightgray](" + sector.id + ")"
                            : ""))
                    .padLeft(3);
            if (sector.preset == null) {
                title.add().growX();

                title.button(Icon.pencilSmall, Styles.clearNonei, () -> {
                    ui.showTextInput("@sectors.rename", "@name", 32, sector.name(), v -> {
                        sector.setName(v);
                        updateSelected();
                        rebuildList();
                    });
                }).size(40f).padLeft(4);
            }

            var icon = sector.info.contentIcon != null ? new TextureRegionDrawable(sector.info.contentIcon.uiIcon)
                    : Icon.icons.get(sector.info.icon + "Small");

            title.button(icon == null ? Icon.noneSmall : icon, Styles.clearNonei, iconSmall, () -> {
                // TODO use IconSelectDialog
                new Dialog("") {
                    {
                        closeOnBack();
                        setFillParent(true);

                        Runnable refresh = () -> {
                            sector.saveInfo();
                            hide();
                            updateSelected();
                            rebuildList();
                        };

                        cont.pane(t -> {
                            resized(true, () -> {
                                t.clearChildren();
                                t.marginRight(19f);
                                t.defaults().size(48f);

                                t.button(Icon.none, Styles.squareTogglei, () -> {
                                    sector.info.icon = null;
                                    sector.info.contentIcon = null;
                                    refresh.run();
                                }).checked(sector.info.icon == null && sector.info.contentIcon == null);

                                int cols = (int) Math.min(20, Core.graphics.getWidth() / Scl.scl(52f));

                                int i = 1;
                                for (var key : accessibleIcons) {
                                    var value = Icon.icons.get(key);

                                    t.button(value, Styles.squareTogglei, () -> {
                                        sector.info.icon = key;
                                        sector.info.contentIcon = null;
                                        refresh.run();
                                    }).checked(key.equals(sector.info.icon));

                                    if (++i % cols == 0)
                                        t.row();
                                }

                                for (ContentType ctype : defaultContentIcons) {
                                    t.row();
                                    t.image().colspan(cols).growX().width(Float.NEGATIVE_INFINITY).height(3f)
                                            .color(Pal.accent);
                                    t.row();

                                    i = 0;
                                    for (UnlockableContent u : content.getBy(ctype).<UnlockableContent>as()) {
                                        if (!u.isHidden() && u.unlocked()) {
                                            t.button(new TextureRegionDrawable(u.uiIcon), Styles.squareTogglei, iconMed,
                                                    () -> {
                                                        sector.info.icon = null;
                                                        sector.info.contentIcon = u;
                                                        refresh.run();
                                                    }).checked(sector.info.contentIcon == u);

                                            if (++i % cols == 0)
                                                t.row();
                                        }
                                    }
                                }
                            });
                        });
                        buttons.button("@back", Icon.left, this::hide).size(210f, 64f);
                    }
                }.show();
            }).size(40f).tooltip("@sector.changeicon");
        }).row();

        stable.image().color(Pal.accent).fillX().height(3f).pad(3f).row();

        boolean locked = isLocked(sector);

        if (locked) {
            stable.table(r -> {
                r.add("@complete").colspan(2).left();
                r.row();
                for (Objective o : sector.preset.techNode.objectives) {
                    if (o.complete())
                        continue;

                    r.add("> " + o.display()).color(Color.lightGray).left();
                    r.image(o.complete() ? Icon.ok : Icon.cancel, o.complete() ? Color.lightGray : Color.scarlet)
                            .padLeft(3);
                    r.row();
                }
            }).row();
        } else if (!sector.hasBase()) {
            stable.add(Core.bundle.get("sectors.threat") + " [accent]" + sector.displayThreat()).row();
        }

        if (sector.isAttacked()) {
            addSurvivedInfo(sector, stable, false);
        } else if (sector.hasBase() && sector.planet.campaignRules.sectorInvasion
                && sector.near().contains(s -> s.hasEnemyBase() && (s.preset == null || !s.preset.requireUnlock))) {
            stable.add("@sectors.vulnerable");
            stable.row();
        } else if (!sector.hasBase() && sector.hasEnemyBase()) {
            stable.add("@sectors.enemybase");
            stable.row();
        }

        if (sector.save != null && sector.info.resources.any()) {
            stable.table(t -> {
                t.add("@sectors.resources").padRight(4);
                for (UnlockableContent c : sector.info.resources) {
                    if (c == null)
                        continue; // apparently this is possible.
                    t.image(c.uiIcon).padRight(3).scaling(Scaling.fit).size(iconSmall);
                }
            }).padLeft(10f).fillX().row();
        }

        // 卫星注入提示：显示正在向本区块注入物资的卫星
        SatelliteSectorInfo satInfoTop = SatelliteSectorInfoManager.get(sector);
        if (satInfoTop != null && satInfoTop.hasAnyImports()) {
            stable.table(t -> {
                t.add("[accent]卫星活动[]").padRight(4).row();
                satInfoTop.satelliteItemImports.each((satId, stats) -> {
                    Satellite sat = SatelliteManager.get(satId);
                    if (sat == null)
                        return;
                    stats.each((item, stat) -> {
                        if (item == null || stat == null)
                            return;
                        int rate = (int) (stat.mean * 60);
                        if (rate > 1) {
                            t.add("  " + sat.name + " " + item.localizedName + " " + UI.formatAmount(rate) + "/min")
                                    .color(Color.lightGray).left().row();
                        }
                    });
                });
                satInfoTop.satelliteLiquidImports.each((satId, stats) -> {
                    Satellite sat = SatelliteManager.get(satId);
                    if (sat == null)
                        return;
                    stats.each((liquid, stat) -> {
                        if (liquid == null || stat == null)
                            return;
                        int rate = (int) (stat.mean * 60);
                        if (rate > 1) {
                            t.add("  " + sat.name + " " + liquid.localizedName + " " + UI.formatAmount(rate) + "/min")
                                    .color(Color.lightGray).left().row();
                        }
                    });
                });
            }).padLeft(10f).fillX().row();
        }

        stable.row();

        if (sector.hasBase()) {
            stable.button("@stats", Icon.info, Styles.cleart, () -> showStats(sector)).height(40f).fillX().row();
        }

        if ((sector.hasBase() && mode == look) || canSelect(sector)
                || (sector.preset != null && sector.preset.alwaysUnlocked) || debugSelect) {
            if (Vars.showSectorSubmissions) {
                String link = SectorSubmissions.getSectorThread(sector);
                if (link != null) {
                    stable.button("@sectors.viewsubmission", Icon.link, () -> {
                        Core.app.openURI(link);
                    }).growX().height(54f).minWidth(170f).padTop(2f).row();
                }
            }

            boolean noCandidate = hasNoCandidate(sector);

            if (mode == look && sector.planet == CPlanets.lx && canPlaySector(sector)
                    && !SpaceFleetRenderer.isCarrierStrikeActive()) {
                stable.button("星舰2攻击", Icon.commandAttackSmall, Styles.cleart,
                        () -> beginCarrierStrike(sector))
                        .growX().height(54f).minWidth(170f).padTop(2f).row();
            }

            stable.button(
                    mode == select ? "@sectors.select"
                            : sector.isBeingPlayed() ? "@sectors.resume"
                                    : sector.hasBase() ? "@sectors.go"
                                            : locked ? "@locked"
                                                    : noCandidate ? "@sectors.nolaunchcandidate" : "@sectors.launch",
                    locked ? Icon.lock : Icon.play, this::playSelected).growX().height(54f).minWidth(170f).padTop(4)
                    .disabled(locked || noCandidate);
        }

        stable.pack();
        stable.setPosition(x, y, Align.center);

        stable.act(0f);
        // The detail table is rebuilt after the bottom bar's first layout. Ask
        // the parent to measure its new height so the full action button is
        // inside the cell's hit area, not just the part visible at the edge.
        buttons.invalidateHierarchy();
    }

    boolean hasNoCandidate(Sector sector) {
        if (sector == null || sector.planet == null) {
            return true;
        }
        // Marked sectors are entered directly with their mobile core; no existing
        // launch point or block core is required for the first landing.
        if (MobileCoreSectorPreset.isMarked(sector)) {
            return false;
        }
        return sector != sector.planet.getStartSector() && !sector.hasBase() && findLauncher(sector) == null;
    }

    boolean isLocked(Sector sector) {
        return sector.preset != null && sector.preset.locked() && !sector.hasBase() && sector.preset.techNode != null;
    }

    boolean canPlaySector(Sector sector) {
        return sector != null
                && (canSelect(sector) || MobileCoreSectorPreset.isMarked(sector))
                && !isLocked(sector)
                && !hasNoCandidate(sector);
    }

    boolean carrierStrikeLocked() {
        return carrierStrikeIssued || SpaceFleetRenderer.isCarrierStrikeActive();
    }

    public boolean startCarrierStrikePreview() {
        state.planet = CPlanets.lx;
        mode = look;

        Sector target = selected;
        if(target == null || target.planet != CPlanets.lx || !canPlaySector(target)){
            target = null;
            for(Sector sector : CPlanets.lx.sectors){
                if(sector.tile != null && canPlaySector(sector)){
                    target = sector;
                    break;
                }
            }
        }
        if(target == null)
            return false;

        selected = hovered = target;
        beginCarrierStrike(target);
        return carrierStrikeIssued;
    }

    void beginCarrierStrike(Sector target) {
        if (target == null || mode != look || !canPlaySector(target)
                || carrierStrikeLocked())
            return;

        selected = target;
        hovered = null;
        launching = false;
        newPresets.clear();
        state.otherCamPos = null;
        hoverLabel.remove();

        if (!SpaceFleetRenderer.issueCarrierStrike(target))
            return;

        carrierStrikeTarget = target;
        carrierStrikeIssued = true;
        SpaceFreeCamera.deactivate();
    }

    void playSelected() {
        playSelected(false);
    }

    private void playSelected(boolean directEntry) {
        if (selected == null || !canPlaySector(selected))
            return;
        lockPlanetReplace = true;
        arc.util.Time.runTask(120f, () -> lockPlanetReplace = false);
        // Match vanilla PlanetDialog: keep this view until launch is confirmed.
        Sector sector = selected;

        if (sector.isBeingPlayed()) {
            // already at this sector
            hide();
            return;
        }

        if (sector.preset != null && sector.preset.requireUnlock && sector.preset.locked()
                && sector.preset.techNode != null && !sector.hasBase()) {
            return;
        }

        boolean shouldHide = true;

        // save before launch.
        if (control.saves.getCurrent() != null && Vars.state.isGame() && mode != select) {
            try {
                control.saves.getCurrent().save();
            } catch (Throwable e) {
                e.printStackTrace();
                ui.showException("[accent]" + Core.bundle.get("savefail"), e);
            }
        }

        if (mode == look && !sector.hasBase()) {
            // A carrier strike is the launch sequence itself. Enter the target
            // without opening another loadout dialog after the explosion.
            if (directEntry) {
                // 进入区块的同一帧终止攻击状态，确保新场景首帧不再绘制激光、
                // 冲击波或任何入口后处理。
                SpaceFleetRenderer.cancelCarrierStrike();
                universe.clearLoadoutInfo();
                control.playSector(sector);
            } else {
                shouldHide = false;
            }
            Sector from = findLauncher(sector);

            if (!directEntry && from == null) {
                if (!MobileCoreSectorPreset.isMarked(sector)) {
                    // clear loadout information, so only the basic loadout gets used
                    universe.clearLoadoutInfo();
                    // free launch.
                    control.playSector(sector);
                } else {
                    // A marked sector's first landing still needs the mobile-core
                    // launch UI. Use the destination as a zero-inventory origin.
                    from = sector;
                }
            }

            if (!directEntry && from == null) {
                // Ordinary sectors retain the vanilla free-launch path.
            } else if (!directEntry) {
                Sector launchFrom = from;
                boolean directLanding = launchFrom == sector;
                CoreBlock block = sector.allowLaunchSchematics()
                        ? (launchFrom.info.bestCoreType instanceof CoreBlock b ? b
                                : (CoreBlock) launchFrom.planet.defaultCore)
                        : (CoreBlock) launchFrom.planet.defaultCore;

                loadouts.show(block, launchFrom, sector, () -> {
                    var loadout = universe.getLastLoadout();
                    if (!directLanding) {
                        if (loadouts.isMobileCoreLaunch()) {
                            UnitType selected = loadouts.selectedMobileCore();
                            if (selected instanceof CoreUnitType coreType
                                && !MobileCoreLaunchLoadoutDialog.isFreeStartLaunch(sector)
                                && coreType.requirements != null) {
                                ItemSeq coreCost = new ItemSeq();
                                for (ItemStack stack : coreType.requirements) {
                                    coreCost.add(stack.item, stack.amount);
                                }
                                launchFrom.removeItems(coreCost);
                            }
                        } else {
                            launchFrom.removeItems(loadout.requirements());
                        }
                        launchFrom.removeItems(universe.getLaunchResources());
                        Events.fire(new SectorLaunchLoadoutEvent(sector, launchFrom, loadout));
                    }

                    CoreBuild core = player.team().core();
                    if (directLanding || core == null || settings.getBool("skipcoreanimation")
                            || loadouts.isMobileCoreLaunch()) {
                        // just... go there
                        if (directLanding) {
                            control.playSector(sector);
                        } else {
                            control.playSector(launchFrom, sector);
                        }
                        // hide only after load screen is shown
                        Time.runTask(8f, this::hide);
                    } else {
                        // hide immediately so launch sector is visible
                        hide();

                        // allow planet dialog to finish hiding before actually launching
                        Time.runTask(5f, () -> {
                            Runnable doLaunch = () -> {
                                renderer.showLaunch(core);
                                // run with less delay, as the loading animation is delayed by several frames
                                Time.runTask(core.launchDuration() - 8f,
                                        () -> control.playSector(launchFrom, sector));
                            };

                            // load launchFrom sector right before launching so animation is correct
                            if (!launchFrom.isBeingPlayed()) {
                                // run *after* the loading animation is done
                                Time.runTask(9f, doLaunch);
                                control.playSector(launchFrom);
                            } else {
                                doLaunch.run();
                            }
                        });
                    }
                });
            }
        } else if (mode == select || mode == planetLaunch) {
            listener.get(sector);
        } else {
            // sector should have base here
            control.playSector(sector);
        }

        if (shouldHide)
            hide();
    }

    /**
     * 自由视角移动速度控件。轨道与文字都在同一个 Scene 控件中，
     * 避免行星渲染切换投影后把控件画到视口之外。
     */
    public class SpaceSpeedControl extends WidgetGroup{
        private static final float minMultiplier = 0.1f;
        private static final float maxMultiplier = 10f;
        private final Color accent = Color.valueOf("66d9ff");
        private final Color fillLow = Color.valueOf("174d70");
        private final Color fillHigh = Color.valueOf("d6f6ff");
        private final Label valueLabel = new Label("", Styles.outlineLabel);
        private final Label maxLabel = new Label("10x", Styles.outlineLabel);
        private final Label minLabel = new Label("0.1x", Styles.outlineLabel);
        private int activePointer = -1;

        public SpaceSpeedControl(){
            setTransform(true);
            touchable = Touchable.disabled;

            valueLabel.setAlignment(Align.center);
            valueLabel.setColor(Color.white);
            valueLabel.setFontScale(0.88f);
            valueLabel.touchable = Touchable.disabled;

            maxLabel.setAlignment(Align.center);
            maxLabel.setColor(Color.white);
            maxLabel.setFontScale(0.72f);
            maxLabel.touchable = Touchable.disabled;

            minLabel.setAlignment(Align.center);
            minLabel.setColor(Color.white);
            minLabel.setFontScale(0.72f);
            minLabel.touchable = Touchable.disabled;

            addChild(maxLabel);
            addChild(minLabel);
            addChild(valueLabel);

            addListener(new InputListener(){
                @Override
                public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button){
                    if(!SpaceFreeCamera.active()){
                        return false;
                    }
                    activePointer = pointer;
                    setFromLocalY(y);
                    event.stop();
                    return true;
                }

                @Override
                public void touchDragged(InputEvent event, float x, float y, int pointer){
                    if(pointer != activePointer) return;
                    setFromLocalY(y);
                    event.stop();
                }

                @Override
                public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button){
                    if(pointer == activePointer){
                        activePointer = -1;
                        event.stop();
                    }
                }
            });
        }

        @Override
        public void act(float delta){
            super.act(delta);

            // 保持控件自身可见，否则 arc 会跳过它的 act，退出再进入自由视角时无法恢复。
            visible = true;
            boolean available = SpaceFreeCamera.active();
            touchable = available ? Touchable.enabled : Touchable.disabled;
            if(!available){
                activePointer = -1;
                return;
            }

            Element parent = this.parent;
            if(parent == null || parent.getWidth() <= 0f || parent.getHeight() <= 0f) return;

            float controlWidth = 190f;
            float controlHeight = Mathf.clamp(parent.getHeight() * 0.40f, 300f, 650f);
            // 手机竖屏下，弹窗展开后的布局宽度可能大于实际视口；直接使用
            // parent.getWidth() 会把控件定位到屏幕右侧之外。
            float layoutWidth = mobile
                ? Math.min(parent.getWidth(), Core.scene.root.getWidth())
                : parent.getWidth();
            float rightMargin = mobile
                ? Math.max(72f, Math.min(120f, layoutWidth * 0.14f))
                : Math.max(48f, Math.min(80f, layoutWidth * 0.045f));
            float controlX = Math.max(16f, layoutWidth - controlWidth - rightMargin);
            float controlY = Mathf.clamp(
                (parent.getHeight() - controlHeight) * 0.52f,
                72f,
                Math.max(72f, parent.getHeight() - controlHeight - 72f)
            );
            setBounds(controlX, controlY, controlWidth, controlHeight);

            String value = SpaceFreeCamera.speedMultiplierLabel();
            if(!value.contentEquals(valueLabel.getText())){
                valueLabel.setText(value);
            }

            float trackX = trackX();
            float knobY = knobY();
            valueLabel.setBounds(8f, knobY - 15f, 126f, 30f);
            maxLabel.setBounds(trackX - 30f, getHeight() - 22f, 60f, 18f);
            minLabel.setBounds(trackX - 34f, 2f, 68f, 18f);
        }

        @Override
        public void draw(){
            if(!SpaceFreeCamera.active()) return;
            validate();
            if(transform) applyTransform(computeTransform());

            float trackX = trackX();
            float top = trackTop();
            float bottom = trackBottom();
            float knobY = knobY();
            float active = 1f;

            Draw.color(Color.black, 0.64f);
            Fill.rect(trackX, (top + bottom) * 0.5f, 34f, top - bottom + 22f);

            Draw.color(Color.black, 0.94f);
            Fill.rect(trackX, (top + bottom) * 0.5f, 10f, top - bottom);

            // 填充条由深蓝向上渐变为亮青白，拖动时能直接看出当前倍率层级。
            float fillHeight = Math.max(0f, knobY - bottom);
            int fillSteps = Math.max(1, Mathf.ceil(fillHeight / 4f));
            for(int i = 0; i < fillSteps; i++){
                float low = i / (float)fillSteps;
                float high = (i + 1) / (float)fillSteps;
                float bright = (low + high) * 0.5f;
                Tmp.c1.set(fillLow).lerp(accent, Mathf.clamp(bright * 1.8f));
                Tmp.c1.lerp(fillHigh, Mathf.clamp((bright - 0.54f) * 2.2f));
                Draw.color(Tmp.c1.a(active));
                Fill.rect(
                    trackX,
                    bottom + fillHeight * (low + high) * 0.5f,
                    10f,
                    fillHeight * (high - low) + 0.5f
                );
            }

            Draw.color(accent, active);
            Lines.stroke(1.8f);
            Lines.rect(trackX - 17f, bottom - 11f, 34f, top - bottom + 22f);
            for(int i = 0; i <= 4; i++){
                float tickY = bottom + (top - bottom) * i / 4f;
                Lines.stroke(i == 0 || i == 4 ? 1.8f : 1f);
                Lines.line(trackX - 22f, tickY, trackX - 13f, tickY);
                Lines.line(trackX + 13f, tickY, trackX + 22f, tickY);
            }

            Draw.color(Color.black, 0.96f);
            Fill.rect(trackX, knobY, 30f, 16f);
            Draw.color(accent, active);
            Lines.stroke(2.2f);
            Lines.rect(trackX - 15f, knobY - 8f, 30f, 16f);
            Fill.circle(trackX - 15f, knobY, 5.5f);
            Fill.circle(trackX + 15f, knobY, 5.5f);

            Draw.reset();
            drawChildren();
            if(transform) resetTransform();
        }

        private void setFromLocalY(float y){
            float ratio = Mathf.clamp((y - trackBottom()) / Math.max(1f, trackTop() - trackBottom()));
            SpaceFreeCamera.setSpeedMultiplier(minMultiplier * (float)Math.pow(
                maxMultiplier / minMultiplier, ratio));
        }

        private float trackX(){
            return getWidth() - 38f;
        }

        private float trackTop(){
            return getHeight() - 24f;
        }

        private float trackBottom(){
            return 24f;
        }

        private float knobY(){
            float ratio = (float)(Math.log(SpaceFreeCamera.speedMultiplier() / minMultiplier)
                / Math.log(maxMultiplier / minMultiplier));
            return trackBottom() + (trackTop() - trackBottom()) * ratio;
        }
    }

    public enum Mode {
        /** Look around for existing sectors. Can only deploy. */
        look,
        /** Select a sector for some purpose. */
        select,
        /** Launch between planets. */
        planetLaunch
    }
}
