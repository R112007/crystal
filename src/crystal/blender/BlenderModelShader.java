package crystal.blender;

import arc.graphics.gl.*;
import arc.math.geom.*;

/**
 * Shared lit shader for Blender-exported colored meshes.
 *
 * <p>Per-vertex colors carry the hull and emissive window colors. The shader
 * adds directional lighting, rim light, highlights and a subtle animated glow
 * for warm and cyan window pixels.
 */
public final class BlenderModelShader extends Shader{
    public final Mat3D projection = new Mat3D();
    public final Mat3D model = new Mat3D();
    public final Vec3 eye = new Vec3();
    public final Vec3 lightDirection = new Vec3(-0.36f, 0.78f, 0.51f);
    public final Vec3 lightColor = new Vec3(1.14f, 1.08f, 1.0f);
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
                float halfLambert = diffuse * 0.64 + 0.38;
                float rim = pow(1.0 - max(dot(normal, eyeDir), 0.0), 2.25);
                float specular = pow(max(dot(reflect(-light, normal), eyeDir), 0.0), 28.0);

                vec3 base = v_color.rgb;
                float warm = smoothstep(0.72, 0.95, v_color.r) *
                        smoothstep(0.53, 0.84, v_color.g) *
                        (1.0 - smoothstep(0.76, 0.96, v_color.b));
                float cyan = smoothstep(0.72, 0.95, v_color.b) *
                        smoothstep(0.52, 0.82, v_color.g) *
                        (1.0 - smoothstep(0.62, 0.86, v_color.r));
                float hot = smoothstep(0.84, 0.98, min(v_color.r, v_color.g));
                float emissive = clamp(max(max(warm, cyan), hot), 0.0, 1.0);
                float pulse = 0.88 + 0.12 * sin(u_time * 2.6 + dot(v_world, vec3(0.071, 0.037, 0.053)));
                vec3 windowGlow = base * emissive * (2.45 + pulse * 1.15);

                vec3 lit = base * (halfLambert + backLight) * u_lightColor
                        + base * 0.2;
                vec3 accent = vec3(0.075, 0.13, 0.2) * rim * 0.9;
                vec3 highlights = vec3(1.0, 0.94, 0.82) * specular * 0.72;
                gl_FragColor = vec4(lit + accent + highlights + windowGlow, v_color.a);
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
