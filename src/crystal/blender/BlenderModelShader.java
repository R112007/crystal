package crystal.blender;

import arc.graphics.gl.*;
import arc.math.geom.*;

/**
 * Shared lit shader for Blender-exported colored meshes.
 *
 * <p>Per-vertex colors carry the hull and emissive lamp-band colors. The shader
 * adds directional lighting, rim light, highlights and a subtle animated glow
 * for white and blue circumferential light bands.
 */
public final class BlenderModelShader extends Shader{
    public final Mat3D projection = new Mat3D();
    public final Mat3D model = new Mat3D();
    public final Vec3 eye = new Vec3();
    public final Vec3 lightDirection = new Vec3(-0.36f, 0.78f, 0.51f);
    public final Vec3 lightColor = new Vec3(1.08f, 1.08f, 1.08f);
    public float time;

    public BlenderModelShader(){
        super(
            """
            attribute vec3 a_position;
            attribute vec3 a_normal;
            attribute vec4 a_color;

            uniform mat4 u_proj;
            uniform mat4 u_model;

            varying vec3 v_world;
            varying vec3 v_normal;
            varying vec4 v_color;

            void main(){
                vec4 world = u_model * vec4(a_position, 1.0);
                mat3 normalMat = mat3(u_model[0].xyz, u_model[1].xyz, u_model[2].xyz);
                v_world = world.xyz;
                v_normal = normalize(normalMat * a_normal);
                v_color = a_color;
                gl_Position = u_proj * world;
            }
            """,
            """
            varying vec3 v_world;
            varying vec3 v_normal;
            varying vec4 v_color;

            uniform vec3 u_eye;
            uniform vec3 u_lightDir;
            uniform vec3 u_lightColor;
            uniform float u_time;

            void main(){
                vec3 normal = normalize(v_normal);
                vec3 light = normalize(u_lightDir);
                vec3 eyeDir = normalize(u_eye - v_world);
                float diffuse = max(dot(normal, light), 0.0);
                float backLight = max(-dot(normal, light), 0.0) * 0.12;
                // Keep the recesses and stepped decks readable instead of
                // lifting every surface to the same bright value.
                float halfLambert = diffuse * 0.62 + 0.27;
                float rim = pow(1.0 - max(dot(normal, eyeDir), 0.0), 2.25);
                float specular = pow(max(dot(reflect(-light, normal), eyeDir), 0.0), 40.0);

                vec3 base = v_color.rgb;
                vec3 lit = base * (halfLambert + backLight) * u_lightColor
                        + base * 0.13;
                vec3 accent = vec3(0.065, 0.115, 0.18) * rim * 0.72;
                vec3 highlights = vec3(1.0) * specular * 0.20;
                vec3 color = lit + accent + highlights;

                // Keep lit armor and panel highlights below the planet
                // renderer's 0.8 Bloom threshold. Emissive bands are restored
                // afterwards at HDR values, so only intentional lights bloom.
                float hullPeak = max(max(color.r, color.g), max(color.b, 0.0001));
                if(hullPeak > 0.76) color *= 0.76 / hullPeak;

                // S3DF alpha values 0.22 and 0.42 are authored material tags
                // for white and blue lamp bands. They are not opacity: the
                // final fragment remains fully opaque. The RGB fallback keeps
                // older exported models compatible without changing them.
                float bandWhiteTag = 1.0 - smoothstep(
                        0.018, 0.032, abs(v_color.a - 0.22));
                float bandBlueTag = 1.0 - smoothstep(
                        0.018, 0.032, abs(v_color.a - 0.42));
                float legacyColorMask = step(0.995, v_color.a);
                float legacyRingWhite =
                        smoothstep(0.90, 0.915, v_color.r) *
                        (1.0 - smoothstep(0.950, 0.968, v_color.r)) *
                        smoothstep(0.955, 0.968, v_color.g) *
                        smoothstep(0.982, 0.995, v_color.b);
                float legacyCyan =
                        smoothstep(0.93, 0.98, v_color.b) *
                        smoothstep(0.62, 0.76, v_color.g) *
                        (1.0 - smoothstep(0.52, 0.72, v_color.r));
                float ringWhite = max(
                        bandWhiteTag, legacyRingWhite * legacyColorMask);
                float ringBlue = max(
                        bandBlueTag, legacyCyan * legacyColorMask);
                float coolWindow =
                        smoothstep(0.94, 0.97, min(v_color.r, min(v_color.g, v_color.b))) *
                        (1.0 - ringWhite);
                float pulse = 0.92 + 0.08 *
                        sin(u_time * 2.6 + dot(v_world, vec3(0.071, 0.037, 0.053)));

                // Panel windows stay readable below Bloom. The narrow lamp
                // bands exceed the threshold and bloom locally, preserving the
                // dark recesses and stacked circumferential color layers.
                color = mix(color, vec3(0.72, 0.74, 0.78), coolWindow * 0.90);
                color = mix(color, vec3(1.42, 1.50, 1.62) * pulse,
                        ringWhite * 0.96);
                color = mix(color, vec3(0.42, 1.34, 1.86) * pulse,
                        ringBlue * 0.96);
                // Blender 顶点色中的 alpha 不参与舰体混合，避免舰体呈半透明。
                gl_FragColor = vec4(color, 1.0);
            }
            """
        );
    }

    @Override
    public void apply(){
        setUniformMatrix4("u_proj", projection.val);
        setUniformMatrix4("u_model", model.val);
        setUniformf("u_eye", eye.x, eye.y, eye.z);
        setUniformf("u_lightDir", lightDirection.x, lightDirection.y, lightDirection.z);
        setUniformf("u_lightColor", lightColor.x, lightColor.y, lightColor.z);
        setUniformf("u_time", time);
    }
}
