#ifdef GL_ES
precision mediump float;
#endif

uniform vec2 resolution;
uniform float time;
uniform float progress;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void main() {
    vec2 uv = (gl_FragCoord.xy - 0.5 * resolution.xy) / resolution.y;
    float p = clamp(progress, 0.0, 1.0);
    float fadeIn = smoothstep(0.015, 0.12, p);
    float fadeOut = 1.0 - smoothstep(0.84, 1.0, p);
    float approach = smoothstep(0.02, 0.92, p);

    // Camera starts on the outer accretion ring and is pulled toward the event horizon.
    float zoom = 1.0 + approach * 2.25;
    vec2 warped = uv * zoom;
    float radius = length(warped);
    float angle = atan(warped.y, warped.x);
    float swirl = (1.0 - approach) * (0.30 / (radius + 0.13));
    angle += time * 0.72 + swirl * 2.8;

    float horizon = exp(-radius * 24.0);
    float ringRadius = 0.22 + 0.018 * sin(angle * 3.0 + time * 1.4);
    float disk = exp(-abs(radius - ringRadius) * 38.0);
    float outerDisk = exp(-abs(radius - (ringRadius * 1.72)) * 25.0);
    float thinRing = exp(-abs(radius - 0.31) * 110.0);
    float innerGlow = exp(-abs(radius - 0.12) * 60.0);

    float streakA = pow(max(0.0, sin(angle * 5.0 - time * 2.2)), 9.0);
    float streakB = pow(max(0.0, sin(angle * 8.0 + time * 1.25)), 13.0);
    float diskPulse = 0.78 + 0.22 * sin(time * 2.1 + angle * 2.0);
    vec3 hot = vec3(1.0, 0.24, 0.075);
    vec3 rose = vec3(1.0, 0.045, 0.29);
    vec3 cyan = vec3(0.12, 0.72, 1.0);
    vec3 diskColor = mix(hot, rose, 0.5 + 0.5 * sin(angle + time));
    vec3 coronaColor = mix(rose, cyan, 0.5 + 0.5 * sin(angle * 2.0 - time));

    // Sparse stars stretch inward with the approach; no texture or ray-march loop.
    vec2 starCell = floor(uv * vec2(92.0, 52.0));
    float star = step(0.992, hash(starCell));
    float starTwinkle = 0.45 + 0.55 * sin(time * 2.7 + hash(starCell) * 6.2831);
    float radialStreak = smoothstep(0.18, 0.98, approach) *
        exp(-abs(fract(angle * 0.17 / 6.2831) - 0.5) * 19.0) * 0.20;

    float energy = disk * (0.58 + streakA * 0.32 + streakB * 0.16) * diskPulse;
    energy += outerDisk * 0.18 + thinRing * 0.18 + innerGlow * 0.16;
    energy += radialStreak;
    vec3 color = vec3(0.0025, 0.004, 0.012);
    color += diskColor * energy;
    color += coronaColor * (thinRing * 0.48 + outerDisk * 0.18);
    color += vec3(0.06, 0.26, 0.62) * star * starTwinkle * (0.35 + approach * 0.8);
    color *= (1.0 - horizon * 0.96);
    color *= fadeIn * fadeOut;

    // Event-horizon pull closes to black before the destination page fades in.
    float pull = smoothstep(0.74, 1.0, p);
    color *= 1.0 - pull * smoothstep(0.12, 0.8, length(uv)) * 0.82;
    gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
