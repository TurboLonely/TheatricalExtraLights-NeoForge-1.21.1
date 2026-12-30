#version 150

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

uniform mat4 InvProjMat;
uniform vec3 BeamOrigin;
uniform vec3 BeamDir;
uniform vec3 AxisU;
uniform vec3 AxisV;

uniform vec3 BeamOriginW;
uniform vec3 BeamDirW;
uniform vec3 AxisUW;
uniform vec3 AxisVW;

uniform sampler2D Sampler2;
uniform float WheelTransition;

uniform vec3 BeamColor;
uniform float TanHalfAngle;
uniform float BeamLength;
uniform float BaseRadius;
uniform float WidthScale;
uniform float HeightScale;
uniform float Intensity;
uniform float Density;
uniform float MaxAlpha;
uniform float Brightness;
uniform float Anisotropy;
uniform float FadeLength;
uniform float DustAmount;
uniform float GoboRotation;
uniform float Time;
uniform float Ambient;
uniform vec2 ScreenSize;
uniform int StepCount;

// Module de couteaux (framing shutters) : 4 lames haut / droite / bas / gauche.
uniform float ShutterEnabled;
uniform vec4 BladeA;         // insertion du coin A de chaque lame, 0 (sorti) .. 1 (rentre a fond)
uniform vec4 BladeB;         // insertion du coin B de chaque lame
uniform float FrameRotation; // rotation du module complet, radians

// ── Animation wheel ──────────────────────────────────────────────────────────
uniform sampler2D Sampler3;
uniform float AnimEnabled;
uniform float AnimAngle;   // orientation, radians
uniform float AnimOffset;  // defilement, en tuiles

float animationMask(float u, float v, float radius) {
    if (AnimEnabled < 0.5) return 1.0;
    float ca = cos(AnimAngle);
    float sa = sin(AnimAngle);
    vec2 p = vec2(u, v) / max(radius, 0.0001);
    vec2 r = vec2(p.x * ca - p.y * sa, p.x * sa + p.y * ca);
    vec2 uv = fract(vec2(r.x * 0.5 + AnimOffset, r.y * 0.5));
    float a = dot(texture(Sampler3, uv).rgb, vec3(0.299, 0.587, 0.114));
    return clamp(a, 0.0, 1.0);
}

// ── Light-space 2D block-depth shadow map + entity AABBs ─────────────────────
// Sampler4: RES x RES texture encoding 16-bit normalized axial block-hit depth in RG.
// VoxelCell holds ShadowMaxDist; VoxelSize holds RES.
uniform sampler2D Sampler4;
uniform float ShadowEnabled;
uniform vec3 VoxelOrigin;
uniform float VoxelCell;    // ShadowMaxDist (blocks)
uniform float VoxelSize;    // Shadow map resolution (texels per axis)
uniform float OccCount;
uniform vec3 OccMin0;
uniform vec3 OccMax0;
uniform vec3 OccMin1;
uniform vec3 OccMax1;
uniform vec3 OccMin2;
uniform vec3 OccMax2;
uniform vec3 OccMin3;
uniform vec3 OccMax3;
uniform vec3 OccMin4;
uniform vec3 OccMax4;
uniform vec3 OccMin5;
uniform vec3 OccMax5;
uniform vec3 OccMin6;
uniform vec3 OccMax6;
uniform vec3 OccMin7;
uniform vec3 OccMax7;

float sampleShadowDepth(vec2 texel) {
    vec2 clamped = clamp(texel, vec2(0.0), vec2(VoxelSize - 1.0));
    vec2 uv = (clamped + 0.5) / VoxelSize;
    vec2 rg = texture(Sampler4, uv).rg;
    return (rg.r * 65280.0 + rg.g * 255.0) / 65535.0 * VoxelCell;
}

float blockShadowPCF(float u, float v, float zDist) {
    if (zDist <= 0.45) return 1.0;
    float shadowRadius = max(BaseRadius + zDist * max(TanHalfAngle, 1.0e-4), 1.0e-4);
    vec2 nxy = vec2(u, v) / shadowRadius;
    if (dot(nxy, nxy) > 1.08) return 1.0;
    vec2 fTex = (nxy * 0.5 + 0.5) * VoxelSize - 0.5;
    vec2 base = floor(fTex);
    vec2 frac = clamp(fTex - base, 0.0, 1.0);
    float bias = 0.25 + zDist * 0.008;
    float unoccludedThreshold = VoxelCell - 0.05;
    float d00 = sampleShadowDepth(base);
    float d10 = sampleShadowDepth(base + vec2(1.0, 0.0));
    float d01 = sampleShadowDepth(base + vec2(0.0, 1.0));
    float d11 = sampleShadowDepth(base + vec2(1.0, 1.0));
    float s00 = (d00 >= unoccludedThreshold || zDist <= d00 + bias) ? 1.0 : 0.0;
    float s10 = (d10 >= unoccludedThreshold || zDist <= d10 + bias) ? 1.0 : 0.0;
    float s01 = (d01 >= unoccludedThreshold || zDist <= d01 + bias) ? 1.0 : 0.0;
    float s11 = (d11 >= unoccludedThreshold || zDist <= d11 + bias) ? 1.0 : 0.0;
    return mix(mix(s00, s10, frac.x), mix(s01, s11, frac.x), frac.y);
}

// Segment wp -> lightW intersects entity AABB strictly in front of wp (no self-shadowing).
bool boxOccludes(vec3 a, vec3 b, vec3 bmin, vec3 bmax) {
    vec3 d = b - a;
    vec3 dd = vec3(
        abs(d.x) < 1.0e-6 ? 1.0e-6 : d.x,
        abs(d.y) < 1.0e-6 ? 1.0e-6 : d.y,
        abs(d.z) < 1.0e-6 ? 1.0e-6 : d.z);
    vec3 t0 = (bmin - a) / dd;
    vec3 t1 = (bmax - a) / dd;
    vec3 tmin = min(t0, t1);
    vec3 tmax = max(t0, t1);
    float tn = max(max(tmin.x, tmin.y), tmin.z);
    float tf = min(min(tmax.x, tmax.y), tmax.z);
    return tf >= tn && tn > 1.0e-4 && tn <= 1.0;
}

float shadowFactor(vec3 wp, vec3 lightW, float u, float v, float zDist) {
    if (ShadowEnabled < 0.5) return 1.0;
    float blockVis = blockShadowPCF(u, v, zDist);
    if (blockVis <= 0.001) return 0.0;
    if (OccCount < 0.5) return blockVis;
    vec3 toL = lightW - wp;
    if (dot(toL, toL) < 0.5625) return blockVis;
    if (OccCount > 0.5 && boxOccludes(wp, lightW, OccMin0, OccMax0)) return 0.0;
    if (OccCount > 1.5 && boxOccludes(wp, lightW, OccMin1, OccMax1)) return 0.0;
    if (OccCount > 2.5 && boxOccludes(wp, lightW, OccMin2, OccMax2)) return 0.0;
    if (OccCount > 3.5 && boxOccludes(wp, lightW, OccMin3, OccMax3)) return 0.0;
    if (OccCount > 4.5 && boxOccludes(wp, lightW, OccMin4, OccMax4)) return 0.0;
    if (OccCount > 5.5 && boxOccludes(wp, lightW, OccMin5, OccMax5)) return 0.0;
    if (OccCount > 6.5 && boxOccludes(wp, lightW, OccMin6, OccMax6)) return 0.0;
    if (OccCount > 7.5 && boxOccludes(wp, lightW, OccMin7, OccMax7)) return 0.0;
    return blockVis;
}

in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

const float PI = 3.14159265;

float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 33.33);
    return fract((p.x + p.y) * p.z);
}

// Smooth trilinear value noise.
float vnoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);

    float n000 = hash13(i);
    float n100 = hash13(i + vec3(1.0, 0.0, 0.0));
    float n010 = hash13(i + vec3(0.0, 1.0, 0.0));
    float n110 = hash13(i + vec3(1.0, 1.0, 0.0));
    float n001 = hash13(i + vec3(0.0, 0.0, 1.0));
    float n101 = hash13(i + vec3(1.0, 0.0, 1.0));
    float n011 = hash13(i + vec3(0.0, 1.0, 1.0));
    float n111 = hash13(i + vec3(1.0, 1.0, 1.0));

    return mix(
        mix(mix(n000, n100, f.x), mix(n010, n110, f.x), f.y),
        mix(mix(n001, n101, f.x), mix(n011, n111, f.x), f.y),
        f.z
    );
}

// Interleaved gradient noise: stable per-pixel dither without temporal flicker.
float ign(vec2 px) {
    return fract(
        52.9829189 * fract(
            0.06711056 * px.x + 0.00583715 * px.y
        )
    );
}

// 2-octave normalized fractal noise: smooth everywhere with no LOD switching seam.
float fbm2(vec3 p) {
    float n0 = vnoise(p);
    float n1 = vnoise(p * 2.17 + vec3(11.3, 7.1, 5.9));
    return n0 * 0.67 + n1 * 0.33;
}

float henyeyGreenstein(float cosTheta, float g) {
    float g2 = g * g;
    float denom = max(
        1.0e-4,
        1.0 + g2 - 2.0 * g * cosTheta
    );

    return (1.0 - g2) / (4.0 * PI * pow(denom, 1.5));
}

vec3 reconstructViewPos(vec2 uv, float depth) {
    vec4 clip = vec4(
        uv * 2.0 - 1.0,
        depth * 2.0 - 1.0,
        1.0
    );

    vec4 view = InvProjMat * clip;
    return view.xyz / max(view.w, 1.0e-6);
}

// Numerically stable ray/frustum-cone intersection (handles wide cones where a <= 0 cleanly).
bool intersectBounds(
    vec3 ro,
    vec3 rd,
    out float tEnter,
    out float tExit
) {
    vec3 axis = normalize(BeamDir);
    vec3 uA = normalize(AxisU);
    vec3 vA = normalize(AxisV);

    float k = max(TanHalfAngle, 1.0e-4) * 1.12;
    float wS = max(WidthScale, 0.05);
    float hS = max(HeightScale, 0.05);

    float z0 = max(BaseRadius, 1.0e-3) / k;
    vec3 apex = BeamOrigin - axis * z0;
    float zMin = z0;
    float zMax = z0 + BeamLength;

    vec3 o = ro - apex;

    float ou = dot(o, uA) / wS;
    float ov = dot(o, vA) / hS;
    float ozc = dot(o, axis);

    float du = dot(rd, uA) / wS;
    float dv = dot(rd, vA) / hS;
    float dzc = dot(rd, axis);

    // Intersect ray with axial slab z in [zMin, zMax] (strictly positive nappe of cone).
    float ts0;
    float ts1;
    if (abs(dzc) < 1.0e-6) {
        if (ozc < zMin || ozc > zMax) {
            return false;
        }
        ts0 = 0.0;
        ts1 = 1.0e5;
    } else {
        float invD = 1.0 / dzc;
        float tA = (zMin - ozc) * invD;
        float tB = (zMax - ozc) * invD;
        ts0 = min(tA, tB);
        ts1 = max(tA, tB);
    }

    ts0 = max(ts0, 0.0);
    if (ts1 <= ts0) {
        return false;
    }

    float a = du * du + dv * dv - k * k * dzc * dzc;
    float b = 2.0 * (ou * du + ov * dv - k * k * ozc * dzc);
    float c = ou * ou + ov * ov - k * k * ozc * ozc;

    float q0 = ts0;
    float q1 = ts1;

    // Treat near-zero a as linear when |a| is tiny relative to |b| to avoid float32 cancellation spikes.
    if (abs(a) > max(1.0e-6, abs(b) * 1.0e-5)) {
        float disc = b * b - 4.0 * a * c;
        if (disc < 0.0) {
            if (a > 0.0) {
                return false;
            }
            // a < 0 and disc < 0 -> quadratic is strictly negative everywhere -> entire slab is inside cone.
        } else {
            float s = sqrt(disc);
            // Citardauq stable quadratic roots
            float q = -0.5 * (b + (b >= 0.0 ? s : -s));
            float r0;
            float r1;
            if (abs(q) > 1.0e-7) {
                r0 = q / a;
                r1 = c / q;
            } else {
                r0 = (-b - s) / (2.0 * a);
                r1 = (-b + s) / (2.0 * a);
            }
            if (r0 > r1) {
                float tmp = r0;
                r0 = r1;
                r1 = tmp;
            }

            if (a > 0.0) {
                q0 = max(ts0, r0);
                q1 = min(ts1, r1);
            } else {
                // a < 0: inside cone for t <= r0 OR t >= r1.
                // Because z >= zMin > 0 is strictly convex, at most one interval holds real cone volume.
                float l1 = min(ts1, r0);
                float u0 = max(ts0, r1);
                float lenLower = max(0.0, l1 - ts0);
                float lenUpper = max(0.0, ts1 - u0);
                if (lenLower <= 0.0 && lenUpper <= 0.0) {
                    return false;
                }
                if (lenLower >= lenUpper) {
                    q0 = ts0;
                    q1 = l1;
                } else {
                    q0 = u0;
                    q1 = ts1;
                }
            }
        }
    } else if (abs(b) > 1.0e-6) {
        float r = -c / b;
        if (b > 0.0) {
            q1 = min(ts1, r);
        } else {
            q0 = max(ts0, r);
        }
    } else if (c > 0.0) {
        return false;
    }

    if (q1 <= q0) {
        return false;
    }

    tEnter = q0;
    tExit = q1;
    return true;
}

float bladeMask(vec2 p, vec2 n, float insA, float insB, float soft) {
    if (insA <= 0.0005 && insB <= 0.0005) {
        return 1.0;
    }
    vec2 t = vec2(n.y, -n.x);
    const float R = 1.15;
    vec2 cornerA = n * (R - 2.0 * R * insA) - t * R;
    vec2 cornerB = n * (R - 2.0 * R * insB) + t * R;
    vec2 edge = cornerB - cornerA;
    vec2 m = normalize(vec2(edge.y, -edge.x));
    if (dot(m, n) < 0.0) {
        m = -m;
    }
    float sd = dot(p - cornerA, m);
    return 1.0 - smoothstep(-soft, soft, sd);
}

float shutterMask(float u, float v, float radius, float soft) {
    if (ShutterEnabled < 0.5) {
        return 1.0;
    }
    vec2 p = vec2(u, v) / max(radius, 1.0e-4);
    float cr = cos(-FrameRotation);
    float sr = sin(-FrameRotation);
    vec2 q = vec2(p.x * cr - p.y * sr, p.x * sr + p.y * cr);

    float m = 1.0;
    m *= bladeMask(q, vec2(0.0, 1.0),  BladeA.x, BladeB.x, soft);
    m *= bladeMask(q, vec2(1.0, 0.0),  BladeA.y, BladeB.y, soft);
    m *= bladeMask(q, vec2(0.0, -1.0), BladeA.z, BladeB.z, soft);
    m *= bladeMask(q, vec2(-1.0, 0.0), BladeA.w, BladeB.w, soft);
    return m;
}

float sampleGobo(float u, float v, float projectionRadius) {
    float angle = radians(GoboRotation);
    float ca = cos(angle);
    float sa = sin(angle);

    float slotDistance = projectionRadius * 2.0;

    float localU_A = u + WheelTransition * slotDistance;
    float ruA = localU_A * ca - v * sa;
    float rvA = localU_A * sa + v * ca;
    vec2 uvA = vec2(ruA / projectionRadius * 0.5 + 0.5, 1.0 - (rvA / projectionRadius * 0.5 + 0.5));

    float localU_B = u - (1.0 - WheelTransition) * slotDistance;
    float ruB = localU_B * ca - v * sa;
    float rvB = localU_B * sa + v * ca;
    vec2 uvB = vec2(ruB / projectionRadius * 0.5 + 0.5, 1.0 - (rvB / projectionRadius * 0.5 + 0.5));

    float valA = 0.0;
    if (uvA.x >= 0.0 && uvA.x <= 1.0 && uvA.y >= 0.0 && uvA.y <= 1.0) {
        vec3 texA = texture(Sampler0, uvA).rgb;
        valA = clamp(dot(texA, vec3(0.299, 0.587, 0.114)), 0.0, 1.0);
    }

    float valB = 0.0;
    if (uvB.x >= 0.0 && uvB.x <= 1.0 && uvB.y >= 0.0 && uvB.y <= 1.0) {
        vec3 texB = texture(Sampler2, uvB).rgb;
        valB = clamp(dot(texB, vec3(0.299, 0.587, 0.114)), 0.0, 1.0);
    }

    return clamp(valA + valB, 0.0, 1.0) * animationMask(u, v, projectionRadius);
}

void main() {
    vec2 screenUV = gl_FragCoord.xy / ScreenSize;

    float sceneDepthSample = texture(Sampler1, screenUV).r;
    vec3 sceneViewPos = reconstructViewPos(screenUV, sceneDepthSample);
    float sceneT = length(sceneViewPos);

    vec3 rayOrigin = vec3(0.0);
    vec3 rayDir = normalize(reconstructViewPos(screenUV, 1.0));

    float tEnter;
    float tExit;
    if (!intersectBounds(rayOrigin, rayDir, tEnter, tExit)) {
        discard;
    }

    tExit = min(tExit, sceneT - 0.02);
    if (tExit <= tEnter) {
        discard;
    }

    float marchLen = tExit - tEnter;

    // Gentle per-pixel LOD without double-slashing close-up sample counts.
    int baseSteps = clamp(StepCount, 6, 48);
    float closeLod = mix(0.75, 1.0, smoothstep(0.5, 10.0, tEnter));
    float longLod = mix(1.0, 0.80, smoothstep(10.0, 40.0, marchLen));
    int steps = max(8, int(float(baseSteps) * min(closeLod, longLod) + 0.5));

    float dt = marchLen / float(steps);
    float t = tEnter + dt * ign(gl_FragCoord.xy);

    vec3 axis = normalize(BeamDir);
    vec3 uAxis = normalize(AxisU);
    vec3 vAxis = normalize(AxisV);

    float g = clamp(Anisotropy, -0.9, 0.9);
    float wScale = max(WidthScale, 0.05);
    float hScale = max(HeightScale, 0.05);
    float k = max(TanHalfAngle, 1.0e-5);

    vec3 wind = vec3(Time * 0.016, Time * 0.009, Time * 0.013);
    vec3 tint = BeamColor * vertexColor.rgb;
    float dRef = max(BeamLength * 0.35, 1.0);

    float sigmaS = Density * 2.5;
    float sigmaT = sigmaS * 0.5;

    vec3 scattered = vec3(0.0);
    float T = 1.0;

    for (int i = 0; i < 48; i++) {
        if (i >= steps || t > tExit || T < 0.01) {
            break;
        }

        vec3 pos = rayOrigin + rayDir * t;
        vec3 toPos = pos - BeamOrigin;

        float zDist = dot(toPos, axis);
        if (zDist < 0.0 || zDist > BeamLength) {
            t += dt;
            continue;
        }

        float radius = max(BaseRadius + zDist * k, 1.0e-4);
        float u = dot(toPos, uAxis) / wScale;
        float v = dot(toPos, vAxis) / hScale;

        float radial01 = length(vec2(u, v)) / radius;
        if (radial01 > 1.0) {
            t += dt;
            continue;
        }

        float profile = exp(-radial01 * radial01 * 2.5) * (1.0 - smoothstep(0.75, 1.0, radial01));

        float dn = zDist / dRef;
        float falloff = 1.0 / (1.0 + dn * dn);

        float endFade = 1.0;
        if (FadeLength > 0.0) {
            endFade = 1.0 - smoothstep(BeamLength - FadeLength, BeamLength, zDist);
        }

        float depthFade = clamp((sceneT - t) * 2.0, 0.0, 1.0);
        float camFade = smoothstep(0.0, 1.5, t);

        float gobo = sampleGobo(u, v, radius);
        gobo *= shutterMask(u, v, radius, 0.035);
        if (gobo < 0.01) {
            t += dt;
            continue;
        }

        vec3 wpos = BeamOriginW
            + zDist * BeamDirW
            + (u * wScale) * AxisUW
            + (v * hScale) * AxisVW;

        float shadow = shadowFactor(wpos, BeamOriginW, u, v, zDist);
        if (shadow < 0.005) {
            t += dt;
            continue;
        }

        float haze = 1.0;
        if (DustAmount > 0.0) {
            vec3 hp = wpos * 0.8 + wind;
            float warp = vnoise(hp * 1.9 - wind * 1.6);
            hp += (warp - 0.5) * 0.9;
            float billow = fbm2(hp);
            float h = billow * billow * 1.8;
            haze = mix(1.0, 0.25 + h, clamp(DustAmount, 0.0, 1.0));
        }

        vec3 dl = BeamOrigin - pos;
        vec3 toLight = dl / max(length(dl), 1.0e-4);
        float cosTheta = dot(-rayDir, toLight);
        float phase = 0.3 + henyeyGreenstein(cosTheta, g);

        float density = sigmaS * profile * haze;

        vec3 radiance = tint * (Intensity * falloff * gobo * endFade * shadow);

        scattered += T * density * phase * radiance * (depthFade * camFade * dt);
        T *= exp(-sigmaT * profile * haze * dt);

        t += dt;
    }

    vec3 accum = scattered * (Brightness * MaxAlpha * 80.0);
    accum *= mix(1.0, 0.55, clamp(Ambient, 0.0, 1.0));

    float lum = max(accum.r, max(accum.g, accum.b));
    if (lum < 0.002) {
        discard;
    }

    vec3 mapped = accum * ((1.0 - exp(-lum * 1.4)) / lum);
    fragColor = vec4(max(mapped, 0.0), 1.0);
}
