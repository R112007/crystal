package crystal.entities.bullet;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Angles;
import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Time;
import arc.util.Tmp;
import crystal.content.CFx;
import mindustry.content.Fx;
import mindustry.entities.Units;
import mindustry.entities.bullet.ContinuousBulletType;
import mindustry.gen.Bullet;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;

import static mindustry.Vars.indexer;
import static mindustry.Vars.tilesize;

/**
 * A non-colliding continuous tornado that pulls enemies along an independent,
 * continuously updating spiral and damages hostile buildings in its footprint.
 */
public class TornadoBulletType extends ContinuousBulletType {
    public float maxRadius = 135f;
    public float radialSpeed = 23f;
    public float closingSpeedScale = 1f;
    public float maxClosingBoost = 120f;
    public float outerAngularSpeed = 14f;
    public float innerAngularSpeed = 70f;
    public float angularFalloff = 1.35f;
    public float releaseRadius = 6f;
    public float centerDamageMultiplier = 2f;
    public float growFraction = 0.15f;
    public float shrinkFraction = 0.10f;
    public float formationDelay = 58f;
    public float activeLifetime = 450f;

    public int mainArms = 3;
    public int armSegments = 58;
    public float armTurns = 1.7f;
    public float visualSpinSpeed = 40f;

    public TornadoBulletType() {
        damage = 7f;
        damageInterval = 5f;
        lifetime = formationDelay + activeLifetime;
        speed = 1.5f;
        drawSize = maxRadius * 2f + 120f;
        layer = Layer.effect + 0.15f;

        collides = false;
        collidesTiles = false;
        collideTerrain = false;
        collideFloor = false;
        hittable = false;
        absorbable = false;
        reflectable = false;
        keepVelocity = false;
        impact = false;

        hitEffect = Fx.none;
        despawnEffect = Fx.none;
        shootEffect = Fx.none;
        smokeEffect = Fx.none;
        trailEffect = Fx.none;
        hitColor = CFx.tornadoWindMuted;

        collidesAir = true;
        collidesGround = true;
        hitSize = maxRadius;
    }

    @Override
    public void init(Bullet b) {
        super.init(b);
        TornadoData data = new TornadoData();
        data.spawnX = b.x;
        data.spawnY = b.y;
        b.vel.setZero();
        b.data = data;
    }

    @Override
    public void update(Bullet b) {
        TornadoData data = data(b);

        // Keep the wind-gathering effect and the tornado body strictly sequential.
        // During formation the bullet remains anchored at the muzzle with no radius.
        if (b.time < formationDelay) {
            b.set(data.spawnX, data.spawnY);
            b.vel.setZero();
            super.update(b);
            return;
        }

        if (!data.formationComplete) {
            data.formationComplete = true;
            b.vel.trns(b.rotation(), speed);
        }

        super.update(b);
        updateSuction(b);
    }

    protected TornadoData data(Bullet b) {
        if (b.data instanceof TornadoData existing) {
            return existing;
        }
        TornadoData created = new TornadoData();
        b.data = created;
        return created;
    }

    protected void updateSuction(Bullet b) {
        TornadoData data = data(b);
        float radius = currentRadius(b);
        float deltaSeconds = Time.delta / 60f;

        data.units.each((unit, state) -> {
            if (!validTarget(b, unit)) {
                data.remove.add(unit);
                return;
            }

            if (state.radius <= releaseRadius) {
                unit.vel.setZero();
                data.remove.add(unit);
                return;
            }

            float distance = Mathf.dst(b.x, b.y, unit.x, unit.y);
            float outwardX = distance > 0.001f ? (unit.x - b.x) / distance : 0f;
            float outwardY = distance > 0.001f ? (unit.y - b.y) / distance : 0f;

            // Closing speed is measured on the center-to-unit axis. The tornado
            // moving toward the unit and the unit moving toward the center both
            // contribute; tangential motion and retreating do not.
            float projectedClosing = (b.vel.x - unit.vel.x) * outwardX
                + (b.vel.y - unit.vel.y) * outwardY;
            float closingBoost = projectedClosing > 0f
                ? Math.min(projectedClosing * 60f, maxClosingBoost) * closingSpeedScale
                : 0f;
            float inwardSpeed = radialSpeed + closingBoost;

            state.radius = Math.max(0f, state.radius - inwardSpeed * deltaSeconds);
            // World Y points down, so decreasing the angle is counter-clockwise
            // on screen. Keep the simulated spiral and all visual layers aligned.
            state.angle -= angularSpeed(state.radius, this.maxRadius) * deltaSeconds;
            state.angle = Mathf.mod(state.angle, 360f);

            unit.set(
                b.x + Angles.trnsx(state.angle, state.radius),
                b.y + Angles.trnsy(state.angle, state.radius)
            );
        });

        for (Unit unit : data.remove) {
            data.units.remove(unit);
        }
        data.remove.clear();

        if (!canCapture(b) || radius <= releaseRadius) return;

        Units.nearbyEnemies(b.team, b.x, b.y, radius, unit -> {
            if (!validTarget(b, unit) || data.units.containsKey(unit)) return;

            float distance = Mathf.dst(b.x, b.y, unit.x, unit.y);
            if (distance > radius || distance <= releaseRadius) return;

            SpiralState state = new SpiralState();
            state.radius = distance;
            state.angle = Angles.angle(b.x, b.y, unit.x, unit.y);
            data.units.put(unit, state);
        });
    }

    protected boolean validTarget(Bullet b, Unit unit) {
        return unit != null
            && unit.isAdded()
            && !unit.dead()
            && unit.team != b.team
            && unit.checkTarget(collidesAir, collidesGround);
    }

    protected boolean canCapture(Bullet b) {
        float activeTime = b.time - formationDelay;
        float activeDuration = Math.max(activeLifetime, 1f);
        return activeTime >= 0f && activeTime < activeDuration * (1f - shrinkFraction);
    }

    protected float angularSpeed(float distance, float tornadoRadius) {
        float closeness = 1f - Mathf.clamp(distance / Math.max(tornadoRadius, 1f));
        return Mathf.lerp(outerAngularSpeed, innerAngularSpeed,
            (float)Math.pow(closeness, angularFalloff));
    }

    public float currentRadius(Bullet b) {
        if (b.time < formationDelay) return 0f;

        float duration = Math.max(activeLifetime, 1f);
        float activeTime = Math.max(0f, b.time - formationDelay);
        float life = Mathf.clamp(activeTime / duration);
        float grow = growFraction <= 0f ? 1f : Mathf.clamp(life / growFraction);
        float shrink = shrinkFraction <= 0f ? 1f
            : Mathf.clamp((1f - life) / shrinkFraction);

        grow = grow * grow * (3f - 2f * grow);
        shrink = shrink * shrink * (3f - 2f * shrink);
        return maxRadius * Math.min(grow, shrink);
    }

    @Override
    public void applyDamage(Bullet b) {
        float radius = currentRadius(b);
        if (radius <= 0.1f) return;

        float baseDamage = b.damage * b.buildingDamageMultiplier;
        indexer.eachBlock(null, b.x, b.y, radius,
            build -> build.team != b.team && !build.dead(),
            build -> {
                float blockRadius = build.block.size * tilesize * 0.5f;
                float distance = Math.max(0f,
                    Mathf.dst(b.x, b.y, build.x, build.y) - blockRadius);
                if (distance > radius) return;

                float closeness = 1f - Mathf.clamp(distance / Math.max(radius, 0.001f));
                float multiplier = Mathf.lerp(1f, centerDamageMultiplier, closeness);
                build.damage(b, b.team, baseDamage * multiplier);
            });

        Units.nearbyEnemies(b.team, b.x, b.y, radius, unit -> {
            if (!validTarget(b, unit)) return;

            float distance = Mathf.dst(b.x, b.y, unit.x, unit.y);
            if (distance > radius) return;

            float closeness = 1f - Mathf.clamp(distance / Math.max(radius, 0.001f));
            float multiplier = Mathf.lerp(1f, centerDamageMultiplier, closeness);
            unit.damage(b.damage * multiplier);
        });
    }

    @Override
    public void draw(Bullet b) {
        float radius = currentRadius(b);
        if (radius <= 0.5f) return;

        Draw.blend(Blending.normal);
        drawGround(b, radius);

        Draw.z(layer);
        drawHeavyVignette(b, radius);
        drawMainArms(b, radius);
        drawFlowTracers(b, radius);
        drawOrbitingDust(b, radius);
        drawRotationWisps(b, radius);
        drawBrokenOuterWind(b, radius);
        drawSpiralingDebris(b, radius);
        drawCore(b, radius);

        Draw.blend();
        Draw.reset();
    }

    protected void drawGround(Bullet b, float radius) {
        Draw.z(Layer.floor + 0.2f);

        float sway = Mathf.sin(Time.time / 60f * 0.75f + b.id * 0.17f) * radius * 0.025f;
        float shadowX = b.x + sway + 3f;
        float shadowY = b.y + 5f + Mathf.sin(Time.time / 60f * 0.53f + b.id) * radius * 0.012f;
        float fade = Mathf.clamp(radius / Math.max(maxRadius * 0.6f, 1f));

        // Keep the displaced shadow localized around the eye. Large translucent
        // disks read as a flat gray plate over the terrain.
        Draw.color(CFx.tornadoCoreDark, 0.012f * fade);
        Fill.circle(shadowX, shadowY, radius * 0.34f);
        Draw.color(CFx.tornadoCoreDark, 0.019f * fade);
        Fill.circle(shadowX, shadowY, radius * 0.20f);

        for (int i = 0; i < 52; i++) {
            float randRadius = Mathf.randomSeed(b.id * 101L + i * 17L, 0.16f, 1.12f);
            float randAngle = Mathf.randomSeed(b.id * 109L + i * 29L, 0f, 360f)
                + Time.time / 60f * (2.5f + randRadius * 2f);
            float rr = radius * randRadius;
            float px = b.x + Angles.trnsx(randAngle, rr);
            float py = b.y + 2f + Angles.trnsy(randAngle, rr) * 0.32f;
            float grain = Mathf.randomSeed(b.id * 113L + i * 31L, 0.45f, 2.1f);
            float inner = 1f - Mathf.clamp(randRadius / 1.12f);
            float alpha = (0.018f + inner * 0.078f) * fade;

            Tmp.c1.set(CFx.tornadoDustOuter).lerp(CFx.tornadoDustInner, inner * 0.8f);
            Draw.color(Tmp.c1, alpha);
            Fill.circle(px, py, grain * Mathf.lerp(0.55f, 1.2f, inner));
        }

        // Moving dust stretches backward instead of behaving like a rigid ring.
        float velocity = b.vel.len();
        if (velocity > 0.08f) {
            float dirX = b.vel.x / velocity;
            float dirY = b.vel.y / velocity;
            float perpX = -dirY;
            float perpY = dirX;
            float motion = Mathf.clamp(velocity * 2.8f);

            for (int i = 0; i < 18; i++) {
                float phase = (Time.time / 60f * 0.22f
                    + Mathf.randomSeed(b.id * 127L + i * 19L, 0f, 1f)) % 1f;
                float back = (radius * 0.10f + phase * radius * 0.52f) * motion;
                float bend = Mathf.sin(phase * Mathf.PI) * radius * 0.12f
                    * Mathf.randomSeed(b.id * 131L + i * 23L, -1f, 1f);
                float px = b.x - dirX * back + perpX * bend;
                float py = b.y + 2f - dirY * back * 0.32f + perpY * bend * 0.32f;
                float alpha = (1f - phase) * 0.042f * fade;

                Draw.color(CFx.tornadoDustOuter, alpha);
                Fill.circle(px, py, Mathf.lerp(1.5f, 0.55f, phase));
            }
        }
    }

    protected void drawHeavyVignette(Bullet b, float radius) {
        // A gradient whose edge is fully transparent avoids the hard gray disk
        // produced by overlapping filled circles.
        Tmp.c1.set(CFx.tornadoCore).a(0.026f);
        Tmp.c2.set(CFx.tornadoCore).a(0f);
        Fill.light(b.x, b.y, 40, radius * 0.46f, Tmp.c1, Tmp.c2);

        Tmp.c1.set(CFx.tornadoCoreDark).a(0.038f);
        Tmp.c2.set(CFx.tornadoCoreDark).a(0f);
        Fill.light(b.x, b.y, 32, radius * 0.22f, Tmp.c1, Tmp.c2);
    }

    protected void drawMainArms(Bullet b, float radius) {
        float rotation = -Time.time / 60f * visualSpinSpeed;
        float pulse = 1f + Mathf.absin(Time.time / 60f * 0.9f + b.id, 7f, 0.025f);
        float strength = Mathf.clamp(radius / Math.max(maxRadius * 0.72f, 1f), 0.45f, 1f);

        for (int arm = 0; arm < mainArms; arm++) {
            float base = arm * (360f / mainArms);
            // Deliberately uneven arm lengths keep the low-speed rotation from
            // reading as a nearly rotation-invariant, three-pointed shape.
            float reach = arm % 3 == 0 ? 1f : arm % 3 == 1 ? 0.86f : 0.93f;
            float start = arm % 3 == 0 ? 0f : arm % 3 == 1 ? 0.035f : 0.018f;
            float layerStrength = arm % 3 == 1 ? 0.84f : 1f;
            float twist = arm % 3 == 0 ? -1.8f : arm % 3 == 1 ? 2.4f : 0.8f;

            drawSpiralBand(b, radius * pulse, base + twist, rotation, 0.17f + start,
                0.98f * reach, 5.8f, 0.72f, CFx.tornadoCoreDark,
                0.190f * strength * layerStrength);
            drawSpiralBand(b, radius * pulse, base - 1.4f + twist, rotation,
                0.11f + start, 0.70f * reach, 4.0f, 0.86f, CFx.tornadoCore,
                0.225f * strength * layerStrength);
            drawSpiralBand(b, radius * pulse, base + 1.8f + twist, rotation,
                0.22f + start, 0.93f * reach, 1.25f, 0.30f,
                CFx.tornadoWindMuted, 0.115f * strength * layerStrength);
        }
    }

    protected void drawFlowTracers(Bullet b, float radius) {
        // A handful of asymmetric comet-like bands provide a readable rotation
        // target. They stay muted and semi-transparent, but are more defined than
        // the broad spiral layers that carry the overall silhouette.
        float rotation = -Time.time / 60f * visualSpinSpeed;
        float strength = Mathf.clamp(radius / Math.max(maxRadius * 0.70f, 1f), 0.55f, 1f);

        for (int i = 0; i < 6; i++) {
            long seed = b.id * 257L + i * 61L;
            float base = Mathf.randomSeed(seed, 0f, 360f)
                + i * 60f + Mathf.randomSeed(seed + 1, -9f, 9f);
            float headT = Mathf.randomSeed(seed + 2, 0.25f, 0.91f);
            float length = Mathf.randomSeed(seed + 3, 0.075f, 0.16f);
            float tailT = headT - length;
            float alpha = Mathf.randomSeed(seed + 4, 0.11f, 0.19f) * strength;

            Tmp.c1.set(CFx.tornadoWindMuted)
                .lerp(CFx.tornadoCore, 0.42f + headT * 0.36f);

            float previousX = 0f;
            float previousY = 0f;
            int segments = 9;
            for (int segment = 0; segment <= segments; segment++) {
                float progress = segment / (float)segments;
                float t = Mathf.lerp(tailT, headT, progress);
                float rr = radius * (0.018f + t * 0.982f);
                float angle = base + rotation - t * armTurns * 360f;
                float x = b.x + Angles.trnsx(angle, rr);
                float y = b.y + Angles.trnsy(angle, rr);

                if (segment > 0) {
                    float envelope = (0.08f + progress * progress * 0.92f)
                        * (1f - t * 0.24f);

                    // A wide charcoal underlay keeps the tracer legible over
                    // bright terrain without introducing a white outer rim.
                    Draw.color(CFx.tornadoCoreDark, alpha * envelope * 0.72f);
                    Lines.stroke(Mathf.lerp(5.2f, 2.0f, t));
                    Lines.line(previousX, previousY, x, y);

                    Draw.color(Tmp.c1, alpha * envelope);
                    Lines.stroke(Mathf.lerp(1.75f, 0.72f, t));
                    Lines.line(previousX, previousY, x, y);
                }

                previousX = x;
                previousY = y;
            }

            Draw.color(Tmp.c1, alpha * 1.05f);
            Fill.circle(previousX, previousY, Mathf.lerp(2.1f, 1.15f, headT));
        }
    }

    protected void drawOrbitingDust(Bullet b, float radius) {
        // A few larger, unequal dust heads give the eye a persistent object to
        // follow while the translucent main arms turn at a deliberately low speed.
        float rotation = -Time.time / 60f * visualSpinSpeed;
        for (int i = 0; i < 5; i++) {
            long seed = b.id * 239L + i * 53L;
            float base = Mathf.randomSeed(seed, 0f, 360f);
            float distance = Mathf.randomSeed(seed + 1, 0.28f, 0.66f);
            float trail = Mathf.randomSeed(seed + 2, 12f, 26f);
            float tailDistance = distance * Mathf.randomSeed(seed + 3, 0.82f, 0.94f);
            float alpha = Mathf.randomSeed(seed + 4, 0.115f, 0.185f);
            float bend = Mathf.randomSeed(seed + 5, -4f, 4f);
            float headAngle = base + rotation - distance * armTurns * 72f;
            float tailAngle = headAngle - trail;
            float headX = b.x + Angles.trnsx(headAngle, radius * distance);
            float headY = b.y + Angles.trnsy(headAngle, radius * distance);

            Tmp.c1.set(CFx.tornadoDustInner)
                .lerp(CFx.tornadoCoreDark, distance * 0.45f);
            Draw.color(Tmp.c1, alpha * 0.72f);
            Lines.stroke(Mathf.lerp(2.25f, 0.95f, distance));
            Lines.beginLine();
            for (int point = 0; point <= 5; point++) {
                float t = point / 5f;
                float angle = Mathf.lerp(tailAngle, headAngle, t) + Mathf.sin(t * Mathf.PI) * bend;
                float rr = Mathf.lerp(tailDistance, distance, t);
                Lines.linePoint(
                    b.x + Angles.trnsx(angle, radius * rr),
                    b.y + Angles.trnsy(angle, radius * rr)
                );
            }
            Lines.endLine(false);

            Draw.color(Tmp.c1, alpha);
            Fill.circle(headX, headY, Mathf.lerp(1.8f, 2.8f, 1f - distance));
        }
    }

    protected void drawSpiralBand(Bullet b, float radius, float baseAngle, float rotation,
                                  float innerT, float outerT, float innerWidth,
                                  float outerWidth, Color color, float alpha) {
        if (radius <= 1f || alpha <= 0f) return;

        int steps = Math.max(18, armSegments);
        float previousX = 0f;
        float previousY = 0f;

        for (int i = 0; i <= steps; i++) {
            float progress = i / (float)steps;
            float t = Mathf.lerp(innerT, outerT, progress);
            float rr = Math.max(1.8f, radius * (0.018f + t * 0.982f));
            float angle = baseAngle + rotation - t * armTurns * 360f
                + Mathf.sin(t * 13f + baseAngle) * (1.2f + t * 1.8f);
            float x = b.x + Angles.trnsx(angle, rr);
            float y = b.y + Angles.trnsy(angle, rr);

            if (i > 0) {
                float fadeIn = Mathf.clamp(progress / 0.10f);
                fadeIn = fadeIn * fadeIn * (3f - 2f * fadeIn);
                float fadeOut = 1f - Mathf.clamp((progress - 0.58f) / 0.42f);
                float outerFade = Mathf.lerp(1f, 0.42f, progress);
                float segmentAlpha = alpha * fadeIn * (0.07f + fadeOut * 0.93f)
                    * outerFade;
                float width = Mathf.lerp(innerWidth, outerWidth, progress);

                Draw.color(color, segmentAlpha);
                Lines.stroke(width);
                Lines.line(previousX, previousY, x, y);
            }

            previousX = x;
            previousY = y;
        }
    }

    protected void drawRotationWisps(Bullet b, float radius) {
        // Symmetric arms can visually cancel their own movement. Uneven short
        // arcs make the still-slow rotation legible without adding a bright ring.
        float rotation = -Time.time / 60f * visualSpinSpeed;
        for (int i = 0; i < 7; i++) {
            long seed = b.id * 223L + i * 47L;
            float base = Mathf.randomSeed(seed, 0f, 360f);
            float start = Mathf.randomSeed(seed + 1, 0.16f, 0.74f);
            float length = Mathf.randomSeed(seed + 2, 0.055f, 0.135f);
            float bend = Mathf.randomSeed(seed + 3, 24f, 46f);
            float alpha = Mathf.randomSeed(seed + 4, 0.115f, 0.195f);

            Tmp.c1.set(CFx.tornadoWindMuted)
                .lerp(CFx.tornadoCore, 0.28f + start * 0.38f);
            Draw.color(Tmp.c1, alpha);
            Lines.stroke(Mathf.lerp(1.75f, 0.72f, start));
            Lines.beginLine();

            float endX = 0f;
            float endY = 0f;
            for (int point = 0; point <= 7; point++) {
                float progress = point / 7f;
                float t = Mathf.lerp(start, Math.min(0.98f, start + length),
                    progress);
                float rr = radius * (0.018f + t * 0.982f);
                float angle = base + rotation - t * armTurns * 360f
                    - progress * bend;
                endX = b.x + Angles.trnsx(angle, rr);
                endY = b.y + Angles.trnsy(angle, rr);
                Lines.linePoint(endX, endY);
            }

            Lines.endLine(false);
            Draw.color(Tmp.c1, alpha * 1.15f);
            Fill.circle(endX, endY, Mathf.lerp(1.1f, 0.7f, start));
        }
    }

    protected void drawBrokenOuterWind(Bullet b, float radius) {
        float rotation = -Time.time / 60f * visualSpinSpeed;
        for (int arm = 0; arm < mainArms; arm++) {
            float base = arm * (360f / mainArms);

            for (int fragment = 0; fragment < 3; fragment++) {
                long seed = b.id * 151L + arm * 43L + fragment * 17L;
                float start = Mathf.randomSeed(seed, 0.63f, 0.94f);
                float length = Mathf.randomSeed(seed + 1, 0.014f, 0.055f);
                float alpha = Mathf.randomSeed(seed + 2, 0.038f, 0.082f);

                Draw.color(CFx.tornadoWindMuted, alpha);
                Lines.stroke(Mathf.lerp(0.78f, 0.30f, start));
                Lines.beginLine();

                for (int i = 0; i <= 7; i++) {
                    float t = Mathf.lerp(start, Math.min(0.99f, start + length),
                        i / 7f);
                    float rr = radius * (0.018f + t * 0.982f);
                    float angle = base + rotation - t * armTurns * 360f
                        + Mathf.sin(t * 13f + base) * (1.2f + t * 1.8f);
                    Lines.linePoint(
                        b.x + Angles.trnsx(angle, rr),
                        b.y + Angles.trnsy(angle, rr)
                    );
                }

                Lines.endLine(false);
            }
        }
    }

    protected void drawSpiralingDebris(Bullet b, float radius) {
        float velocity = b.vel.len();
        float dirX = velocity > 0.08f ? b.vel.x / velocity : 0f;
        float dirY = velocity > 0.08f ? b.vel.y / velocity : 0f;
        float motion = Mathf.clamp(velocity * 2f);

        for (int i = 0; i < 18; i++) {
            long seed = b.id * 181L + i * 37L;
            float phase = (Time.time / 60f * (0.13f + Mathf.randomSeed(seed, 0f, 0.055f))
                + Mathf.randomSeed(seed + 1, 0f, 1f)) % 1f;
            float tailPhase = Math.max(0f, phase - Mathf.lerp(0.018f, 0.075f, phase));
            float rpm = (float)Math.pow(1f - phase, 0.78f);
            float tailRpm = (float)Math.pow(1f - tailPhase, 0.78f);
            float base = Mathf.randomSeed(seed + 2, 0f, 360f);
            float back = (1f - phase) * radius * 0.11f * motion;

            float angle = base - phase * 420f - phase * phase * 360f
                - Time.time / 60f * 9f;
            float tailAngle = base - tailPhase * 420f - tailPhase * tailPhase * 360f
                - Time.time / 60f * 9f;
            float alpha = 0.024f + (float)Math.pow(phase, 1.45f) * 0.170f;

            Tmp.c1.set(CFx.tornadoDustOuter).lerp(CFx.tornadoCoreDark, phase * 0.82f);
            Draw.color(Tmp.c1, alpha);
            Lines.stroke(Mathf.lerp(0.58f, 1.05f, phase));
            Lines.beginLine();

            for (int segment = 0; segment <= 5; segment++) {
                float t = segment / 5f;
                float p = Mathf.lerp(tailPhase, phase, t);
                float rp = Mathf.lerp(tailRpm, rpm, t);
                float a = Mathf.lerp(tailAngle, angle, t);
                float px = b.x + Angles.trnsx(a, radius * rp) - dirX * back * (1f - t);
                float py = b.y + Angles.trnsy(a, radius * rp) - dirY * back * (1f - t);
                Lines.linePoint(px, py);
            }

            Lines.endLine(false);
        }

        // A denser, darker grit stream close to the eye.
        for (int i = 0; i < 8; i++) {
            long seed = b.id * 193L + i * 41L;
            float phase = (Time.time / 60f * (0.24f + Mathf.randomSeed(seed, 0f, 0.08f))
                + Mathf.randomSeed(seed + 1, 0f, 1f)) % 1f;
            float rr = radius * (1f - phase) * (0.10f + phase * 0.22f);
            float angle = Mathf.randomSeed(seed + 2, 0f, 360f)
                - phase * 760f - Time.time / 60f * 16f;

            Draw.color(CFx.tornadoDustInner, 0.044f + phase * 0.145f);
            Fill.circle(
                b.x + Angles.trnsx(angle, rr),
                b.y + Angles.trnsy(angle, rr),
                Mathf.lerp(1.4f, 0.55f, phase)
            );
        }
    }

    protected void drawCore(Bullet b, float radius) {
        float jitterX = Mathf.sin(Time.time / 60f * 7.1f + b.id * 0.41f)
            * (0.65f + radius * 0.009f);
        float jitterY = Mathf.cos(Time.time / 60f * 6.4f + b.id * 0.67f)
            * (0.55f + radius * 0.007f);
        float pulse = 1f + Mathf.absin(Time.time / 60f * 1.7f + b.id, 6f, 0.07f);

        Tmp.c1.set(CFx.tornadoCore).a(0.025f);
        Tmp.c2.set(CFx.tornadoCore).a(0f);
        Fill.light(b.x + jitterX, b.y + jitterY, 28,
            radius * 0.20f * pulse, Tmp.c1, Tmp.c2);

        Tmp.c1.set(CFx.tornadoCoreDark).a(0.090f);
        Tmp.c2.set(CFx.tornadoCoreDark).a(0f);
        Fill.light(b.x + jitterX, b.y + jitterY, 24,
            radius * 0.095f * pulse, Tmp.c1, Tmp.c2);

        Draw.color(CFx.tornadoCore, 0.38f);
        Fill.circle(b.x + jitterX, b.y + jitterY, radius * 0.034f * pulse);
        Draw.color(CFx.tornadoCoreDark, 0.78f);
        Fill.circle(b.x + jitterX, b.y + jitterY, radius * 0.021f * pulse);
    }

    @Override
    public void drawLight(Bullet b) {
        // The tornado is intentionally dark and should not add a bright radial light.
    }

    @Override
    public void removed(Bullet b) {
        super.removed(b);
        if (b.data instanceof TornadoData data) {
            data.units.clear();
            data.remove.clear();
        }
        b.data = null;
    }

    protected static class TornadoData {
        public final ObjectMap<Unit, SpiralState> units = new ObjectMap<>();
        public final Seq<Unit> remove = new Seq<>();
        public float spawnX;
        public float spawnY;
        public boolean formationComplete;
    }

    protected static class SpiralState {
        public float radius;
        public float angle;
    }
}
