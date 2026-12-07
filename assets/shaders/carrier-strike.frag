#define HIGHP

uniform sampler2D u_texture;
uniform vec2 u_resolution;
uniform vec2 u_center;
uniform float u_time;
uniform float u_flash;
uniform float u_white;
uniform float u_progress;

varying vec2 v_texCoord;

float hash21(vec2 p){
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise21(vec2 p){
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float luma(vec3 color){
    return dot(color, vec3(0.2126, 0.7152, 0.0722));
}

void main(){
    vec2 uv = v_texCoord;
    vec2 texel = 1.0 / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    float flash = clamp(u_flash, 0.0, 1.0);
    float white = clamp(u_white, 0.0, 1.0);
    float progress = clamp(u_progress, 0.0, 1.0);

    // The copied back buffer uses OpenGL's bottom-left texture origin.
    vec3 source = texture2D(u_texture, vec2(uv.x, 1.0 - uv.y)).rgb;

    // Wide, low-gain bloom. The sector image remains the main source so the
    // terrain, units and already-drawn smoke never disappear under the effect.
    vec3 bloom = source * 0.16;
    vec2 flipped = vec2(uv.x, 1.0 - uv.y);
    bloom += texture2D(u_texture, flipped + texel * vec2( 4.0,  0.0)).rgb * 0.080;
    bloom += texture2D(u_texture, flipped + texel * vec2(-4.0,  0.0)).rgb * 0.080;
    bloom += texture2D(u_texture, flipped + texel * vec2( 0.0,  4.0)).rgb * 0.080;
    bloom += texture2D(u_texture, flipped + texel * vec2( 0.0, -4.0)).rgb * 0.080;
    bloom += texture2D(u_texture, flipped + texel * vec2( 8.0,  6.0)).rgb * 0.070;
    bloom += texture2D(u_texture, flipped + texel * vec2(-8.0,  6.0)).rgb * 0.070;
    bloom += texture2D(u_texture, flipped + texel * vec2( 8.0, -6.0)).rgb * 0.070;
    bloom += texture2D(u_texture, flipped + texel * vec2(-8.0, -6.0)).rgb * 0.070;
    bloom += texture2D(u_texture, flipped + texel * vec2(14.0,  0.0)).rgb * 0.055;
    bloom += texture2D(u_texture, flipped + texel * vec2(-14.0, 0.0)).rgb * 0.055;
    bloom += texture2D(u_texture, flipped + texel * vec2( 0.0, 14.0)).rgb * 0.055;
    bloom += texture2D(u_texture, flipped + texel * vec2( 0.0,-14.0)).rgb * 0.055;

    vec2 p = uv - u_center;
    p.x *= aspect;
    float radius = length(p);
    float angle = atan(p.y, p.x);
    float core = exp(-radius * radius * 92.0);
    float hot = exp(-radius * radius * 28.0);
    float inner = exp(-radius * radius * 7.5);
    float halo = 1.0 / (1.0 + radius * radius * 22.0);

    // The shock is a travelling front, not a static radial starburst. At first
    // it hugs the impact point, then rolls across the frame while losing energy.
    float ringProgress = max(progress - 0.06, 0.0) / 0.94;
    float ringRadius = 0.035 + ringProgress * 1.04;
    float ringWidth = 0.012 + ringProgress * 0.058;
    float angleBreakup = 0.76 + 0.24 * noise21(vec2(angle * 5.0, u_time * 0.55));
    float shockRing = exp(-pow((radius - ringRadius) / ringWidth, 2.0)) * angleBreakup;
    float innerFront = exp(-pow((radius - ringRadius * 0.47) / (0.018 + ringProgress * 0.032), 2.0))
        * (1.0 - ringProgress) * 0.55;

    // A shallow directional sheet of light follows the front. It brightens the
    // world behind the blast instead of painting a uniform blue rectangle.
    float sheet = exp(-max(radius - 0.10, 0.0) * (2.4 - ringProgress * 0.7));
    float floorWash = smoothstep(-0.80, 0.36, p.y) * (1.0 - smoothstep(0.18, 1.22, radius));
    float grain = hash21(floor(uv * u_resolution * 0.62) + floor(u_time * 60.0)) - 0.5;
    float breakup = noise21(uv * u_resolution * 0.038 + vec2(u_time * 2.4, -u_time * 1.9));
    float smokeVeil = smoothstep(0.30, 0.78, breakup) * halo * (1.0 - ringProgress * 0.35);

    float blueField = inner * 0.20 + halo * 0.13
        + shockRing * 0.115 + innerFront * 0.065 + sheet * 0.055 + floorWash * 0.035;
    blueField *= flash;
    float whiteField = (core * 1.18 + hot * 0.34 + shockRing * 0.16) * white;

    vec3 coldBlue = vec3(0.010, 0.105, 0.78);
    vec3 electric = vec3(0.075, 0.52, 1.0);
    vec3 pale = vec3(0.70, 0.93, 1.0);

    // Screen blending keeps texture and edge contrast; even the strongest
    // moment retains the original image underneath.
    vec3 lit = source * (1.0 + flash * (0.13 + inner * 0.10));
    lit += bloom * (0.26 + flash * 0.25);
    lit += coldBlue * blueField * 0.42;
    lit += electric * (inner * 0.085 + shockRing * 0.036 + smokeVeil * 0.030) * flash;
    vec3 screened = vec3(1.0) - (1.0 - clamp(lit, 0.0, 1.0)) * (1.0 - clamp(source, 0.0, 1.0) * 0.52);

    // White is deliberately confined to the impact core. It reads as the last
    // flash of the beam rather than a full-screen white loading card.
    screened = mix(screened, pale, clamp(whiteField * 0.56, 0.0, 0.52));
    screened += pale * whiteField * 0.23;
    screened += vec3(grain * 0.010 * flash);

    vec3 exposed = vec3(1.0) - exp(-max(screened, vec3(0.0)) * 1.10);
    float sourceLum = luma(source);
    vec3 detail = source * (0.72 + sourceLum * 0.28);
    exposed = mix(exposed, detail, 0.32 + 0.30 * (1.0 - inner * flash));
    exposed = mix(vec3(luma(exposed)), exposed, 1.02 + flash * 0.08);

    vec2 vignetteP = (uv - 0.5) * vec2(aspect, 1.0);
    float vignette = smoothstep(0.62, 1.06, length(vignetteP));
    exposed *= 1.0 - vignette * 0.028 * flash;
    exposed = mix(exposed, exposed * vec3(0.93, 0.985, 1.055), flash * 0.16);
    exposed = mix(exposed, source, (1.0 - smoothstep(0.04, 0.22, flash)) * 0.82);

    gl_FragColor = vec4(clamp(exposed, 0.0, 1.0), 1.0);
}
