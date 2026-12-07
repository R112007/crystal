package crystal.ui;

import arc.Core;
import arc.Events;
import arc.func.Boolp;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.input.InputProcessor;
import arc.input.KeyCode;
import arc.math.Interp;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import crystal.entities.HandEntityGroup;
import crystal.gen.HandEntity;
import mindustry.Vars;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.StateChangeEvent;
import mindustry.game.EventType.TapEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;

/**
 * 机械手统一操控层。
 *
 * <p>玩家不需要预先选择抓敌、搬建筑或升级模式。桌面端按住 CapsLock 后，
 * 左键会根据指针目标自动执行对应动作，右键统一释放、投掷或放置；移动端继续
 * 使用按钮。玩家只能操控当前受控单位搭载的机械手，固定世界锚点机械手自动
 * 运行，但不会被玩家的操控层接管。</p>
 */
public final class HandControlHUD {
    private static final float TARGET_RADIUS = 46f;
    private static final float ACTION_RADIUS = 20f;
    private static final float SELECT_RADIUS = 42f;
    /** 操控面板的状态文字宽度；移动端按钮另用两行布局，避免中文折行。 */
    private static final float PANEL_CONTENT_WIDTH = 360f;
    private static final Color TARGET_COLOR = Color.valueOf("79e58c");
    private static final Color HOSTILE_COLOR = Color.valueOf("ff7b72");
    private static final Color FRIENDLY_COLOR = Color.valueOf("7cc4ff");
    private static final Color BUILDING_COLOR = Color.valueOf("ffd36a");
    private static final Color UNREACHABLE_COLOR = Color.valueOf("9aa4b1");
    /** 切换机械手时的镜头平滑时间，避免视角产生硬跳。 */
    private static final float CAMERA_PAN_DURATION = 0.42f;

    private static final Seq<HandEntity> candidates = new Seq<>();
    /** 按住 CapsLock 期间被拦截的按键，用于吞掉它们稍后到达的抬起事件。 */
    private static final Seq<KeyCode> swallowedKeys = new Seq<>();
    private static final Boolp keyboardInputLock = HandControlHUD::shouldCaptureKeyboard;
    private static final InputProcessor keyboardBlocker = new InputProcessor() {
        @Override
        public boolean keyDown(KeyCode key) {
            if (key == KeyCode.capsLock) {
                capsLockHeld = true;
                return false;
            }
            if (!shouldCaptureKeyboard()) return false;

            // 只把首次按下转换成一次动作，系统按键重复不会连续切手或退出。
            if (!swallowedKeys.contains(key, true)) {
                swallowedKeys.add(key);
                if (key == KeyCode.f) pendingCycle = true;
                if (key == KeyCode.r) pendingStop = true;
            }
            return true;
        }

        @Override
        public boolean keyUp(KeyCode key) {
            if (key == KeyCode.capsLock) {
                capsLockHeld = false;
                return false;
            }

            int index = swallowedKeys.indexOf(key, true);
            if (index >= 0) {
                swallowedKeys.remove(index);
                return true;
            }
            return shouldCaptureKeyboard();
        }

        @Override
        public boolean keyTyped(char character) {
            // CapsLock 操控期间字符输入也不能漏给原版快捷键或聊天输入。
            return shouldCaptureKeyboard();
        }
    };

    private static HandEntity current;
    private static Table panelRoot;
    private static Table panel;
    private static Table activeActions;
    private static Table inactiveActions;
    private static Table inputCatcher;
    private static Label titleLabel;
    private static Label statusLabel;
    private static Unit hoveredUnit;
    private static Building hoveredBuilding;

    private static float aimX;
    private static float aimY;
    private static boolean active;
    private static boolean initialized;
    /** 桌面端刚接管时先锁住当前手掌位置，鼠标真正移动后才开始追靶。 */
    private static boolean controlEngaged;
    private static boolean modifierWasDown;
    private static boolean capsLockHeld;
    private static boolean pendingCycle;
    private static boolean pendingStop;
    private static float takeoverMouseX;
    private static float takeoverMouseY;
    private static float nextDebugLog;
    private static float feedbackUntil;
    private static String lastTitle = "";
    private static String lastStatus = "";
    private static String feedback = "";
    /** 当前镜头过渡的起点、终点和已用时间。 */
    private static float cameraPanFromX, cameraPanFromY;
    private static float cameraPanToX, cameraPanToY;
    private static float cameraPanElapsed;
    private static boolean cameraPanActive;

    private HandControlHUD() {
    }

    public static void init() {
        if (initialized) return;
        initialized = true;

        ensureInputHooks();
        Events.on(ClientLoadEvent.class, event -> buildUI());
        Events.on(TapEvent.class, HandControlHUD::handleWorldTap);
        Events.run(Trigger.update, HandControlHUD::update);
        Events.run(Trigger.draw, HandControlHUD::drawOverlay);
        Events.on(StateChangeEvent.class, event -> stopControl());
        Events.on(WorldLoadEvent.class, event -> stopControl());
    }

    private static void buildUI() {
        panel = new Table(Tex.pane);
        panel.margin(10f);

        titleLabel = new Label("机械手");
        titleLabel.setColor(Pal.accent);
        statusLabel = new Label("");
        statusLabel.setWrap(true);

        panel.add(titleLabel).left().growX().row();
        panel.add(statusLabel)
                .width(Vars.mobile ? 300f : PANEL_CONTENT_WIDTH)
                .left()
                .padTop(4f)
                .padBottom(6f)
                .row();

        activeActions = new Table();
        if (Vars.mobile) {
            float actionWidth = 142f;
            activeActions.button("抓取", HandControlHUD::smartAction)
                    .size(actionWidth, 40f)
                    .padRight(5f);
            activeActions.button("释放/投掷", HandControlHUD::releaseAction)
                    .size(actionWidth, 40f)
                    .row();
            activeActions.button("下一只", HandControlHUD::cycleHand)
                    .size(actionWidth, 40f)
                    .padRight(5f);
            activeActions.button("退出", () -> stopControl())
                    .size(actionWidth, 40f);
        }
        panel.add(activeActions).left().row();

        inactiveActions = new Table();
        if (Vars.mobile) {
            inactiveActions.button("操控最近机械手", () -> {
                selectNearestHand();
                active = current != null;
                if (active) resetAimToHand();
            }).size(289f, 40f);
        }
        panel.add(inactiveActions).left().row();

        // 使用 HUD 标准填充入口，放在屏幕底部中央，避开左侧项目自定义面板。
        Vars.ui.hudGroup.fill(null, table -> {
            panelRoot = table;
            table.touchable = Touchable.childrenOnly;
            table.bottom();
            table.margin(18f);
            table.add(panel).center();
            table.visible = false;
        });

        Vars.ui.hudGroup.fill(null, table -> {
            inputCatcher = table;
            table.touchable = Touchable.disabled;
            table.addListener(new InputListener() {
                private int pointer = -1;

                @Override
                public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (!active || current == null || this.pointer != -1
                            || (!Vars.mobile && !capsLockHeld)) {
                        return false;
                    }
                    this.pointer = pointer;
                    updateAimFromStage(event.stageX, event.stageY);
                    return true;
                }

                @Override
                public void touchDragged(InputEvent event, float x, float y, int pointer) {
                    if (active && pointer == this.pointer) {
                        updateAimFromStage(event.stageX, event.stageY);
                    }
                }

                @Override
                public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (!active || pointer != this.pointer) return;
                    this.pointer = -1;
                    updateAimFromStage(event.stageX, event.stageY);
                    if (button == KeyCode.mouseRight || button == KeyCode.escape) {
                        releaseAction();
                    } else {
                        smartAction();
                    }
                }

                @Override
                public boolean mouseMoved(InputEvent event, float x, float y) {
                    if (active) updateAimFromStage(event.stageX, event.stageY);
                    return false;
                }
            });
        });

        Log.info("[机械手操控] HUD 已初始化。");
    }

    private static void update() {
        ensureInputHooks();
        capsLockHeld = !Vars.mobile && Core.input.keyDown(KeyCode.capsLock);

        if (!canShow()) {
            active = false;
            current = null;
            cameraPanActive = false;
            pendingCycle = false;
            pendingStop = false;
            updateVisibility(false);
            return;
        }

        boolean modifierDown = capsLockHeld;
        if (!modifierDown) {
            modifierWasDown = false;
            controlEngaged = false;
        } else if (!modifierWasDown) {
            // CapsLock 按下的首帧锁住当前指间点，避免旧鼠标位置把手掌拽走。
            modifierWasDown = true;
            controlEngaged = false;
            takeoverMouseX = Core.input.mouseWorldX();
            takeoverMouseY = Core.input.mouseWorldY();
            resetAimToHand();
        }
        if (pendingCycle) {
            pendingCycle = false;
            cycleHand();
        }
        if (pendingStop) {
            pendingStop = false;
            stopControl();
            updateVisibility(true);
            return;
        }

        if (current != null && !isControllableHand(current)) {
            current = null;
            active = false;
        }

        if (active && !ensureCurrent()) {
            active = false;
        }

        if (active && current != null) {
            boolean controlling = Vars.mobile || capsLockHeld;
            if (controlling) {
                if (!Vars.mobile) {
                    float mouseX = Core.input.mouseWorldX();
                    float mouseY = Core.input.mouseWorldY();
                    if (!controlEngaged
                            && Mathf.dst2(mouseX, mouseY, takeoverMouseX, takeoverMouseY)
                            > 16f) {
                        controlEngaged = true;
                    }
                    if (controlEngaged) {
                        aimX = mouseX;
                        aimY = mouseY;
                    } else {
                        // 尚未移动鼠标时持续把目标保持在两指中点，手掌只做惯性制动。
                        resetAimToHand();
                    }
                }
                if (controlEngaged) {
                    current.setControlTarget(aimX, aimY);
                } else {
                    // 首次接管和等待鼠标移动期间不要生成目标，否则指间点换算成
                    // 新手掌位置时会与当前挂载点互相拉扯。
                    current.stopControlMotion();
                }
                updateHoveredTarget();
            } else {
                // 桌面端松开 CapsLock 后立刻结束追靶，普通鼠标移动不会再偷偷拖拽机械手。
                current.stopControlMotion();
                hoveredUnit = null;
                hoveredBuilding = null;
            }
        } else {
            hoveredUnit = null;
            hoveredBuilding = null;
        }

        updateCameraPan();
        updatePanel();
        updateVisibility(true);
    }

    private static void updateVisibility(boolean canShow) {
        boolean hasHands = canShow && hasPlayerHands();
        if (panelRoot != null) {
            panelRoot.visible = hasHands;
            panelRoot.touchable = hasHands ? Touchable.childrenOnly : Touchable.disabled;
        }
        if (inputCatcher != null) {
            boolean catchInput = active && (Vars.mobile || capsLockHeld);
            inputCatcher.touchable = catchInput ? Touchable.enabled : Touchable.disabled;
            if (catchInput) inputCatcher.toFront();
        }
        if (panelRoot != null && hasHands) {
            // 操控触摸层覆盖世界，但 HUD 面板必须始终位于触摸层之上。
            panelRoot.toFront();
        }
        if (Boolean.getBoolean("crystal.handDebug") && Time.time >= nextDebugLog) {
            nextDebugLog = Time.time + 60f;
            Log.info(
                    "[机械手操控] 可显示=@ 有手=@ 候选=@ 面板可见=@ 尺寸=@x@",
                    canShow,
                    hasHands,
                    candidates.size,
                    panelRoot != null && panelRoot.visible,
                    panelRoot == null ? -1f : panelRoot.getWidth(),
                    panelRoot == null ? -1f : panelRoot.getHeight());
        }
    }

    private static void updatePanel() {
        if (panel == null) return;

        boolean hasCurrent = ensureCurrent();
        activeActions.visible = active && hasCurrent;
        inactiveActions.visible = !active || !hasCurrent;

        String title;
        String status;
        if (feedbackUntil > Time.time && !feedback.isBlank()) {
            title = hasCurrent
                    ? "机械手 · 单位搭载"
                    : "机械手";
            status = feedback;
        } else if (!hasCurrent) {
            title = "机械手";
            status = hasPlayerHands()
                    ? (Vars.mobile
                    ? "点击当前单位上的手掌直接操控，或点下方按钮选择。"
                    : "按住 CapsLock + F 选择当前单位搭载的机械手，其他按键会被拦截。")
                    : "当前受控单位没有搭载机械手。";
        } else {
            title = "机械手 · 单位搭载 · 生命 "
                    + Mathf.round(current.health) + "/" + Mathf.round(current.maxHealth);

            Unit heldUnit = current.heldUnit();
            Building heldBuilding = current.heldBuilding();
            if (heldBuilding != null) {
                status = "搬运 " + heldBuilding.block.localizedName
                        + (Vars.mobile
                        ? " · 右键/按钮放置 · 按钮退出"
                        : " · CapsLock+右键放置 · CapsLock+R 退出");
            } else if (heldUnit != null) {
                if (heldUnit.team == current.team) {
                    status = "携带友方 " + unitName(heldUnit)
                            + (Vars.mobile
                            ? " · 左键送入升级设施 · 右键放下"
                            : " · CapsLock+左键送入设施 · CapsLock+右键放下");
                } else {
                    status = "夹住敌方 " + unitName(heldUnit)
                            + (Vars.mobile
                            ? " · 持续伤害 · 右键投掷"
                            : " · 持续伤害 · CapsLock+右键投掷");
                }
            } else if (hoveredUnit != null) {
                if (targetReachable(hoveredUnit)) {
                    status = (hoveredUnit.team == current.team ? "友方 " : "敌方 ")
                            + unitName(hoveredUnit)
                            + (Vars.mobile
                            ? (hoveredUnit.team == current.team
                            ? " · 左键抓取并快速搬运"
                            : " · 左键抓取并持续伤害")
                            : (hoveredUnit.team == current.team
                            ? " · CapsLock+左键抓取并快速搬运"
                            : " · CapsLock+左键抓取并持续伤害"));
                } else {
                    status = (hoveredUnit.team == current.team ? "友方 " : "敌方 ")
                            + unitName(hoveredUnit)
                            + " · 超出可达范围，请把手掌移近目标";
                }
            } else if (hoveredBuilding != null) {
                status = targetReachable(hoveredBuilding)
                        ? "建筑 " + hoveredBuilding.block.localizedName
                        + (Vars.mobile
                        ? " · 左键抓取 · 右键释放后放置"
                        : " · CapsLock+左键抓取 · CapsLock+右键释放后放置")
                        : "建筑 " + hoveredBuilding.block.localizedName
                        + " · 超出可达范围，请把手掌移近目标";
            } else {
                status = Vars.mobile
                        ? "单位搭载：随宿主移动 · 左键抓取 · 右键释放/投掷"
                        : "单位搭载：随宿主移动 · CapsLock+左键抓取 · CapsLock+右键释放/投掷 · CapsLock+F 切换";
            }
        }

        if (!title.equals(lastTitle)) {
            lastTitle = title;
            titleLabel.setText(title);
        }
        if (!status.equals(lastStatus)) {
            lastStatus = status;
            statusLabel.setText(status);
        }
        titleLabel.setColor(active ? Pal.accent : Color.lightGray);
    }

    /**
     * 让镜头平滑靠近当前机械手。
     *
     * <p>原版相机可能同时在跟随玩家单位，因此这里只在切换手时启动一次短过渡，
     * 过渡结束后不再持续抢占相机。玩家自己控制的宿主已经处于镜头中心，不需要
     * 再次移动镜头。</p>
     */
    private static void beginCameraPan(float targetX, float targetY) {
        if (Core.camera == null) return;
        if (Mathf.dst2(Core.camera.position.x, Core.camera.position.y, targetX, targetY) < 1f) {
            cameraPanActive = false;
            return;
        }
        cameraPanFromX = Core.camera.position.x;
        cameraPanFromY = Core.camera.position.y;
        cameraPanToX = targetX;
        cameraPanToY = targetY;
        cameraPanElapsed = 0f;
        cameraPanActive = true;
    }

    /** 根据当前机械手更新镜头的目标点，并在有限时间内完成过渡。 */
    private static void updateCameraPan() {
        if (!cameraPanActive) return;
        if (!canShow() || current == null || !ensureCurrent() || Core.camera == null) {
            cameraPanActive = false;
            return;
        }

        Unit host = current.hostUnit();
        if (host != null && host.isAdded() && !host.dead) {
            cameraPanToX = host.x;
            cameraPanToY = host.y;
        } else {
            cameraPanToX = current.x;
            cameraPanToY = current.y;
        }

        cameraPanElapsed += Mathf.clamp(Time.delta, 0f, 5f) / 60f;
        float progress = Mathf.clamp(cameraPanElapsed / CAMERA_PAN_DURATION);
        float eased = Interp.pow3Out.apply(progress);
        Core.camera.position.set(
                Mathf.lerp(cameraPanFromX, cameraPanToX, eased),
                Mathf.lerp(cameraPanFromY, cameraPanToY, eased));

        if (progress >= 1f) {
            cameraPanActive = false;
        }
    }

    private static void cycleHand() {
        collectPlayerHands();
        if (candidates.isEmpty()) {
            current = null;
            active = false;
            return;
        }

        if (Vars.player != null) {
            aimX = Core.input.mouseWorldX();
            aimY = Core.input.mouseWorldY();
        }
        candidates.sort((a, b) -> Float.compare(selectionScore(a), selectionScore(b)));

        // 空闲时优先选中鼠标或手指正指着的手掌；之后再次按 F 才继续轮换。
        HandEntity pointed = handAt(aimX, aimY);
        if (current == null && pointed != null) {
            current = pointed;
            active = true;
            focusCameraOn(current);
            resetAimToHand();
            suspendControlUntilMouseMoves();
            return;
        }

        int next = 0;
        if (current != null) {
            for (int i = 0; i < candidates.size; i++) {
                if (candidates.get(i) == current) {
                    next = (i + 1) % candidates.size;
                    break;
                }
            }
        }
        current = candidates.get(next);
        active = true;
        focusCameraOn(current);
        resetAimToHand();
        suspendControlUntilMouseMoves();
    }

    private static void selectNearestHand() {
        collectPlayerHands();
        if (candidates.isEmpty()) {
            current = null;
            return;
        }

        if (Vars.player != null) {
            aimX = Core.input.mouseWorldX();
            aimY = Core.input.mouseWorldY();
        }
        candidates.sort((a, b) -> Float.compare(selectionScore(a), selectionScore(b)));
        HandEntity pointed = handAt(aimX, aimY);
        current = pointed == null ? candidates.first() : pointed;
        focusCameraOn(current);
        resetAimToHand();
        suspendControlUntilMouseMoves();
    }

    /** 桌面端只有按住 CapsLock 点击当前受控单位搭载的手掌时才进入操控。 */
    private static void handleWorldTap(TapEvent event) {
        if (active || event == null || event.tile == null || !canShow()) return;
        if (!Vars.mobile && !capsLockHeld) return;

        HandEntity tapped = handAt(event.tile.worldx(), event.tile.worldy());
        if (tapped == null) return;

        current = tapped;
        active = true;
        resetAimToHand();
        suspendControlUntilMouseMoves();
    }

    /** 将当前机械手所在的宿主纳入镜头过渡；宿主已经受控时不抢占原版镜头。 */
    private static void focusCameraOn(HandEntity hand) {
        if (hand == null) return;
        Unit host = hand.hostUnit();
        Unit controlled = Vars.player == null ? null : Vars.player.unit();
        boolean hostAlreadyCentered = hand.isAttached()
                && host != null
                && host.isAdded()
                && !host.dead
                && host == controlled;
        if (hostAlreadyCentered) {
            // 玩家正控制的宿主已经由原版镜头跟随，此时不能再强行定位镜头。
            cameraPanActive = false;
            return;
        }
        float targetX = hand.isAttached() && host != null && host.isAdded() && !host.dead
                ? host.x
                : hand.x;
        float targetY = hand.isAttached() && host != null && host.isAdded() && !host.dead
                ? host.y
                : hand.y;
        beginCameraPan(targetX, targetY);
    }

    private static void collectPlayerHands() {
        candidates.clear();
        if (!canShow() || HandEntityGroup.hands == null || Vars.player == null) return;

        for (HandEntity hand : HandEntityGroup.hands) {
            if (isControllableHand(hand)) {
                candidates.add(hand);
            }
        }
    }

    private static float selectionScore(HandEntity hand) {
        float score = Mathf.dst2(hand.x, hand.y, aimX, aimY);
        Unit controlled = Vars.player == null ? null : Vars.player.unit();
        if (controlled != null && hand.hostUnit() == controlled) {
            // 玩家正在控制的单位所搭载机械手始终优先，便于 F 快速切换左右手。
            score -= 1e12f;
        }
        return score;
    }

    private static boolean ensureCurrent() {
        return isControllableHand(current);
    }

    private static boolean hasPlayerHands() {
        collectPlayerHands();
        return !candidates.isEmpty();
    }

    private static void resetAimToHand() {
        if (current == null) return;
        aimX = current.interactionX();
        aimY = current.interactionY();
    }

    private static void updateAimFromStage(float stageX, float stageY) {
        Vec2 world = Core.camera.unproject(stageX, stageY);
        controlEngaged = true;
        aimX = world.x;
        aimY = world.y;
        if (current != null) {
            current.setControlTarget(aimX, aimY);
            updateHoveredTarget();
        }
    }

    private static void updateHoveredTarget() {
        hoveredUnit = null;
        hoveredBuilding = null;
        if (!ensureCurrent()) return;

        // 物体识别点始终取两根指尖的中点，而不是手掌中心或鼠标所在位置。
        float searchX = current.gripCenterX();
        float searchY = current.gripCenterY();
        final Unit[] nearest = {null};
        final float[] nearestDistance = {TARGET_RADIUS + 1f};
        Groups.unit.intersect(
                searchX - TARGET_RADIUS,
                searchY - TARGET_RADIUS,
                TARGET_RADIUS * 2f,
                TARGET_RADIUS * 2f,
                unit -> {
                    if (!validUnitTarget(unit)) return;
                    float distance = Mathf.dst(searchX, searchY, unit.x, unit.y)
                            - unit.physicSize() * 0.5f;
                    if (distance < nearestDistance[0]) {
                        nearestDistance[0] = distance;
                        nearest[0] = unit;
                    }
                });
        hoveredUnit = nearest[0];

        if (Vars.world != null) {
            // 用中心世界坐标查询可正确命中多格建筑，而不是只检查指针落点所在的小格。
            Building pointedBuilding = Vars.world.buildWorld(searchX, searchY);
            if (validBuildingTarget(pointedBuilding)) {
                hoveredBuilding = pointedBuilding;
            }
        }
    }

    private static boolean validUnitTarget(Unit unit) {
        return unit != null && unit.isAdded() && !unit.dead
                && unit != current && unit != current.hostUnit()
                && unit.team != null
                && unit.physicSize() <= current.maxGripSize;
    }

    private static boolean validBuildingTarget(Building building) {
        return building != null && building.isValid()
                && building.team == current.team
                && building.canPickup()
                && building.block.size * Vars.tilesize <= current.maxGripSize;
    }

    private static void smartAction() {
        if (!ensureCurrent()) return;
        current.setControlTarget(aimX, aimY);
        updateHoveredTarget();

        // 未抓取目标时，点击另一只己方手掌可直接切换，避免反复按 F。
        if (!current.isHolding()) {
            HandEntity pointed = handAt(aimX, aimY);
            if (pointed != null && pointed != current) {
                current = pointed;
                resetAimToHand();
                return;
            }
        }

        Unit heldUnit = current.heldUnit();
        Building heldBuilding = current.heldBuilding();
        if (heldBuilding != null) {
            return;
        }
        if (heldUnit != null) {
            if (heldUnit.team == current.team) {
                if (!current.deliverGrabbedUnit()) {
                    showFeedback("附近没有能够接收该单位的升级厂，右键可先放下。");
                }
            }
            return;
        }

        if (hoveredUnit != null && targetReachable(hoveredUnit)) {
            current.grabUnit(hoveredUnit);
        } else if (hoveredBuilding != null && targetReachable(hoveredBuilding)) {
            current.grabBuilding(hoveredBuilding);
        } else if (hoveredUnit != null || hoveredBuilding != null) {
            showFeedback("目标超出当前可达距离，请先把手掌伸到目标附近。");
        }
    }

    private static void releaseAction() {
        if (!ensureCurrent()) return;
        current.setControlTarget(aimX, aimY);

        if (current.heldBuilding() != null) {
            if (!current.placeGrabbedBuilding()) {
                showFeedback("当前位置不能放置建筑，移动手掌寻找有效地块。");
            }
            return;
        }

        Unit held = current.heldUnit();
        if (held != null) {
            if (held.team == current.team) {
                current.releaseGrabbedUnit(false);
            } else {
                current.throwGrabbed();
            }
        }
    }

    private static boolean targetReachable(Unit unit) {
        float radius = ACTION_RADIUS + Math.max(1f, unit.physicSize()) * 0.5f;
        return Mathf.dst(
                current.gripCenterX(),
                current.gripCenterY(),
                unit.x,
                unit.y) <= radius;
    }

    private static boolean targetReachable(Building building) {
        float size = building.block.size * Vars.tilesize;
        float radius = ACTION_RADIUS + size * 0.5f;
        return Mathf.dst(
                current.gripCenterX(),
                current.gripCenterY(),
                building.x,
                building.y) <= radius;
    }

    /** 查找指针附近最近的、属于当前受控单位的己方手掌。 */
    private static HandEntity handAt(float worldX, float worldY) {
        if (!canShow() || HandEntityGroup.hands == null) return null;

        HandEntity nearest = null;
        float nearestDistance = SELECT_RADIUS;
        for (HandEntity hand : HandEntityGroup.hands) {
            if (!isControllableHand(hand)) continue;

            float palmDistance = Mathf.dst(worldX, worldY, hand.x, hand.y);
            if (palmDistance <= nearestDistance) {
                nearestDistance = palmDistance;
                nearest = hand;
            }
        }
        return nearest;
    }

    /**
     * 只有当前玩家单位搭载的机械手可以进入操控候选。
     *
     * <p>同阵营其他单位的手和固定世界锚点仍然正常模拟，但不会响应玩家的切换、
     * 点击或 CapsLock 操作。</p>
     */
    private static boolean isControllableHand(HandEntity hand) {
        if (hand == null || !hand.isAdded() || hand.dead || Vars.player == null) return false;

        Unit controlled = Vars.player.unit();
        return controlled != null
                && controlled.isAdded()
                && !controlled.dead
                && hand.team == controlled.team
                && hand.hostUnit() == controlled;
    }

    private static boolean controlledUnitHasHand() {
        if (!canShow() || HandEntityGroup.hands == null || Vars.player == null) return false;

        Unit controlled = Vars.player.unit();
        if (controlled == null || !controlled.isAdded() || controlled.dead) return false;
        for (HandEntity hand : HandEntityGroup.hands) {
            if (isControllableHand(hand)) return true;
        }
        return false;
    }

    private static void showFeedback(String message) {
        feedback = message;
        feedbackUntil = Time.time + 150f;
    }

    /** 切换机械手或重新接管后，等待鼠标再次移动，避免沿用切换前的远距离目标。 */
    private static void suspendControlUntilMouseMoves() {
        controlEngaged = false;
        if (current != null) current.stopControlMotion();
        if (!Vars.mobile) {
            takeoverMouseX = Core.input.mouseWorldX();
            takeoverMouseY = Core.input.mouseWorldY();
        }
    }

    private static void drawOverlay() {
        if (!active || !ensureCurrent()) return;

        float oldZ = Draw.z();
        try {
            Draw.z(Layer.flyingUnit + 6f);
            // 显示手腕能达到的范围，玩家可以直观判断机械手的活动半径。
            Draw.color(Pal.accent, 0.28f);
            Lines.stroke(1.2f);
            Lines.circle(current.fixedPos.x, current.fixedPos.y, current.controlReach());

            Lines.stroke(2f, Pal.accent);
            Lines.circle(current.interactionX(), current.interactionY(), 24f);
            Lines.line(current.fixedPos.x, current.fixedPos.y, current.x, current.y);

            // 标出宿主上的实际胳膊连接点。
            Draw.color(current.isAttached() ? FRIENDLY_COLOR : BUILDING_COLOR);
            Lines.stroke(2f);
            Lines.square(current.fixedPos.x, current.fixedPos.y, 6f, 45f);

            Unit heldUnit = current.heldUnit();
            Building heldBuilding = current.heldBuilding();
            if (heldUnit != null) {
                Draw.color(heldUnit.team == current.team ? FRIENDLY_COLOR : HOSTILE_COLOR);
                Lines.stroke(2.5f);
                Lines.circle(heldUnit.x, heldUnit.y, heldUnit.physicSize() * 0.65f + 5f);
            } else if (heldBuilding != null) {
                Draw.color(BUILDING_COLOR);
                Lines.stroke(2.5f);
                Lines.square(
                        heldBuilding.x,
                        heldBuilding.y,
                        heldBuilding.block.size * Vars.tilesize * 0.65f);
            } else if (hoveredUnit != null) {
                Draw.color(targetReachable(hoveredUnit)
                        ? (hoveredUnit.team == current.team ? FRIENDLY_COLOR : HOSTILE_COLOR)
                        : UNREACHABLE_COLOR);
                Lines.stroke(2f);
                Lines.circle(hoveredUnit.x, hoveredUnit.y, hoveredUnit.physicSize() * 0.65f + 4f);
            } else if (hoveredBuilding != null) {
                Draw.color(targetReachable(hoveredBuilding)
                        ? BUILDING_COLOR
                        : UNREACHABLE_COLOR);
                Lines.stroke(2f);
                Lines.square(
                        hoveredBuilding.x,
                        hoveredBuilding.y,
                        hoveredBuilding.block.size * Vars.tilesize * 0.65f);
            }

            float healthFraction = current.maxHealth <= 0f
                    ? 0f
                    : Mathf.clamp(current.health / current.maxHealth);
            float barWidth = 42f;
            float barX = current.x - barWidth * 0.5f;
            float barY = current.y + 25f;
            Draw.color(Color.darkGray);
            Fill.rect(barX, barY, barWidth, 4f);
            Draw.color(healthFraction > 0.35f ? TARGET_COLOR : HOSTILE_COLOR);
            Fill.rect(barX, barY, barWidth * healthFraction, 4f);
            Draw.flush();
        } finally {
            Draw.color(Color.white);
            Draw.z(oldZ);
        }
    }

    private static void stopControl() {
        active = false;
        current = null;
        cameraPanActive = false;
        controlEngaged = false;
        modifierWasDown = false;
        pendingCycle = false;
        pendingStop = false;
        hoveredUnit = null;
        hoveredBuilding = null;
        if (inputCatcher != null) inputCatcher.touchable = Touchable.disabled;
        if (panelRoot != null) panelRoot.visible = false;
    }

    /** 将键盘拦截器和原版输入锁挂到当前输入管线，输入处理器重建时会自动补挂。 */
    private static void ensureInputHooks() {
        if (Vars.headless || Core.input == null) return;

        Seq<InputProcessor> processors = Core.input.getInputProcessors();
        if (!processors.contains(keyboardBlocker, true)) {
            processors.insert(0, keyboardBlocker);
        }

        if (Vars.control != null && Vars.control.input != null
                && !Vars.control.input.inputLocks.contains(keyboardInputLock, true)) {
            Vars.control.input.addLock(keyboardInputLock);
        }
    }

    /**
     * CapsLock 操控期间接管桌面键盘输入；聊天框、对话框和其他模态输入保持可用。
     */
    private static boolean shouldCaptureKeyboard() {
        return !Vars.headless
                && !Vars.mobile
                && capsLockHeld
                && Core.scene != null
                && !Core.scene.hasKeyboard()
                && !Core.scene.hasDialog()
                && controlledUnitHasHand();
    }

    private static boolean canShow() {
        return !Vars.headless
                && Vars.state != null
                && Vars.state.isGame()
                && Vars.state.rules != null
                && !Vars.state.rules.editor
                && Vars.player != null;
    }

    private static String unitName(Unit unit) {
        if (unit.type == null) return "单位";
        return unit.type.localizedName == null || unit.type.localizedName.isBlank()
                ? unit.type.name
                : unit.type.localizedName;
    }
}
