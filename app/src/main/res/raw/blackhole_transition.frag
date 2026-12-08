#ifdef GL_ES
precision highp float;
#endif

// Derived from blackhole_mobile.frag by Vivek G (vivekg006/Blackhole-sim-v1).
// Original MIT-licensed mobile black-hole ray-march shader; see THIRD_PARTY_NOTICES.md.
// Adaptations: reduced mobile iteration count, animated accretion flow, starfield,
// sci-fi power-wrap rings, and deterministic five-second transition envelope.
uniform vec2 resolution;
uniform float time;
uniform float progress;

#define VIEW_HEIGHT 2.0
#define GRAVITY_INTENSITY 1.8
#define DISK_INNER 2.5
#define DISK_OUTER 10.0
#define DISK_HARDNESS 80.0
#define PHOTON_RING_RADIUS 1.25
#define PHOTON_RING_WIDTH 0.0012
#define PHOTON_RING_INTENSITY 0.62

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

float starLayer(vec2 cell, float threshold) {
    float h = hash(cell);
    return step(threshold, h) * smoothstep(threshold, 1.0, h);
}

void main() {
    vec2 uv = (gl_FragCoord.xy - 0.5 * resolution.xy) / resolution.y;
    float p = clamp(progress, 0.0, 1.0);
    float fadeIn = smoothstep(0.015, 0.17, p);
    float effectsOut = 1.0 - smoothstep(0.84, 1.0, p);
    float power = smoothstep(0.06, 0.62, p);
    float pulse = 0.5 + 0.5 * sin(time * 5.6);

    // Deep-space base with a layered, deterministic star field.
    vec2 starCellA = floor(uv * vec2(180.0, 112.0));
    vec2 starCellB = floor(uv * vec2(82.0, 54.0));
    float starsA = starLayer(starCellA, 0.9945);
    float starsB = starLayer(starCellB, 0.9975);
    float twinkle = 0.55 + 0.45 * sin(time * 2.8 + hash(starCellA) * 6.2831);
    vec3 sky = vec3(0.0035, 0.0060, 0.0160);
    sky += vec3(0.20, 0.34, 0.60) * starsA * twinkle * 0.58;
    sky += vec3(0.85, 0.28, 0.48) * starsB * (0.35 + 0.65 * pulse) * 0.74;

    // Mobile gravitational-lensing ray march adapted from the MIT source shader.
    float orbit = sin(time * 0.18) * 0.38;
    vec3 ro = vec3(orbit, VIEW_HEIGHT, -18.0);
    vec3 lookAt = vec3(0.0, 0.0, 0.0);
    vec3 fwd = normalize(lookAt - ro);
    vec3 right = normalize(cross(vec3(45.0, 1.0, 0.0), fwd));
    vec3 up = cross(fwd, right);
    vec3 rd = normalize(fwd + uv.x * right + uv.y * up);
    vec3 rayPos = ro;
    vec3 acc = vec3(0.0);

    for (int i = 0; i < 92; i++) {
        float r = max(length(rayPos), 0.16);

        float ringDist = abs(r - PHOTON_RING_RADIUS);
        if (ringDist < PHOTON_RING_WIDTH) {
            float ringMask = exp(-ringDist * 60.0);
            float grazing = pow(1.0 - abs(dot(rd, normalize(rayPos))), 3.0);
            acc += vec3(1.0, 0.22, 0.12) * ringMask * grazing * PHOTON_RING_INTENSITY;
        }

        vec3 accel = -normalize(rayPos) * (GRAVITY_INTENSITY / (r * r));
        rd = normalize(rd + accel * 0.10);

        if (r < 1.0) break;

        // The accretion disk rotates over time; the disk's relativistic hot side is brighter.
        float diskAngle = time * 0.42;
        float cs = cos(diskAngle);
        float sn = sin(diskAngle);
        vec2 diskPos = vec2(
            rayPos.x * cs - rayPos.z * sn,
            rayPos.x * sn + rayPos.z * cs
        );
        float planeDistance = abs(rayPos.y);
        float diskRadius = length(diskPos);
        if (planeDistance < 0.22 && diskRadius > DISK_INNER && diskRadius < DISK_OUTER) {
            float azimuth = atan(diskPos.y, diskPos.x);
            float ringDetail = sin(diskRadius * 10.0 - time * 3.6 + azimuth * 2.0) * 0.5 + 0.5;
            ringDetail *= sin(diskRadius * 38.0 - time * 5.2) * 0.5 + 0.5;
            float density = exp(-planeDistance * DISK_HARDNESS);
            float gradient = smoothstep(DISK_INNER, DISK_OUTER, diskRadius);
            vec3 hotColor = vec3(2.6, 0.90, 0.28);
            vec3 coolColor = vec3(0.95, 0.16, 0.32);
            vec3 ringColor = mix(hotColor, coolColor, clamp(gradient + 0.16, 0.0, 1.0));
            vec3 diskVel = normalize(vec3(-rayPos.z, 0.0, rayPos.x));
            float beam = 1.0 + dot(rd, diskVel) * 0.72;
            acc += ringColor * density * ringDetail * beam * 0.32;
        }

        rayPos += rd * 0.31;
        if (r > 29.0) break;
    }

    vec3 blackHoleColor = pow(max(acc, vec3(0.0)), vec3(1.18)) * 5.7;

    // Thin photon corona around the event horizon.
    float screenRadius = length(vec2(uv.x * 1.0, uv.y * 1.48));
    float corona = exp(-abs(screenRadius - 0.095) * 42.0);
    blackHoleColor += vec3(0.18, 0.43, 0.78) * corona * 0.22;

    // Expanding red/cyan energy wraps: the outer rings surge with the transition power-up.
    float wrapRadius = mix(0.12, 0.94, smoothstep(0.10, 0.82, p));
    float ringOne = exp(-abs(screenRadius - wrapRadius) * 46.0);
    float ringTwo = exp(-abs(screenRadius - (wrapRadius * 0.70 + 0.12)) * 62.0);
    float ringThree = exp(-abs(screenRadius - (wrapRadius * 0.44 + 0.20)) * 74.0);
    float sweep = 0.5 + 0.5 * sin(atan(uv.y, uv.x) * 7.0 - time * 2.6);
    vec3 redEnergy = vec3(1.0, 0.025, 0.16);
    vec3 cyanEnergy = vec3(0.06, 0.62, 1.0);
    vec3 wrapColor = mix(redEnergy, cyanEnergy, sweep * 0.72);
    vec3 wrapGlow = wrapColor * (ringOne * 0.32 + ringTwo * 0.19 + ringThree * 0.10);
    wrapGlow *= (0.42 + power * 0.90) * (0.76 + pulse * 0.24);

    // A brief, controlled core flare gives the wrap a powered-up arrival beat.
    float flareDelta = (p - 0.72) / 0.11;
    float flare = exp(-(flareDelta * flareDelta));
    float core = exp(-screenRadius * 18.0);
    vec3 coreGlow = mix(redEnergy, vec3(0.34, 0.88, 1.0), pulse) * core * flare * 0.42;

    vec3 color = sky + blackHoleColor + wrapGlow + coreGlow;
    color *= fadeIn * effectsOut;
    color = clamp(color, 0.0, 1.0);
    gl_FragColor = vec4(color, 1.0);
}
