package com.xcluice.dieforwin.engine

import android.opengl.GLES30
import android.util.Log

class ShadowShader {
    val programId: Int
    val uLightMvp: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            uniform mat4 uLightMvp;
            void main() {
                gl_Position = uLightMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;
            void main() {
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uLightMvp = GLES30.glGetUniformLocation(programId, "uLightMvp")
    }
}

class SkyShader {
    val programId: Int
    val uInvVp: Int
    val uSunDir: Int
    val uSunColor: Int
    val uZenithColor: Int
    val uHorizonColor: Int
    val uGroundColor: Int
    val uTime: Int
    val uToneMapDirect: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            const vec2 POS[3] = vec2[3](
                vec2(-1.0, -1.0),
                vec2( 3.0, -1.0),
                vec2(-1.0,  3.0)
            );
            out vec2 vNdc;
            void main() {
                vNdc = POS[gl_VertexID];
                gl_Position = vec4(vNdc, 0.9999, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;
            in vec2 vNdc;

            uniform mat4 uInvVp;
            uniform vec3 uSunDir;
            uniform vec3 uSunColor;
            uniform vec3 uZenithColor;
            uniform vec3 uHorizonColor;
            uniform vec3 uGroundColor;
            uniform float uTime;
            uniform float uToneMapDirect;

            out vec4 fragColor;

            float hash21(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            float vnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash21(i);
                float b = hash21(i + vec2(1.0, 0.0));
                float c = hash21(i + vec2(0.0, 1.0));
                float d = hash21(i + vec2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            float fbm(vec2 p) {
                float v = 0.0;
                float a = 0.5;
                mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
                for (int i = 0; i < 4; i++) {
                    v += a * vnoise(p);
                    p = rot * p * 2.05;
                    a *= 0.5;
                }
                return v;
            }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            void main() {
                vec4 nearP = uInvVp * vec4(vNdc, -1.0, 1.0);
                vec4 farP  = uInvVp * vec4(vNdc,  1.0, 1.0);
                vec3 rd = normalize(farP.xyz / farP.w - nearP.xyz / nearP.w);
                vec3 sun = normalize(uSunDir);

                float up = clamp(rd.y, 0.0, 1.0);
                float horizonCurve = pow(1.0 - up, 3.2);
                vec3 sky = mix(uZenithColor, uHorizonColor, horizonCurve);

                if (rd.y < 0.0) {
                    float down = clamp(-rd.y * 4.0, 0.0, 1.0);
                    sky = mix(uHorizonColor, uGroundColor, down);
                }

                float sunCos = max(dot(rd, sun), 0.0);
                float mieWide = pow(sunCos, 5.0) * 0.48;
                float mieTight = pow(sunCos, 42.0) * 0.85;
                float sunDisc = smoothstep(0.9988, 0.9996, sunCos) * 5.0;
                sky += uSunColor * (mieWide + mieTight + sunDisc);

                if (rd.y > 0.03) {
                    vec2 cloudUv = rd.xz / (rd.y + 0.14) * 0.85 + vec2(uTime * 0.006, uTime * 0.0025);
                    float c1 = fbm(cloudUv * 1.4);
                    float c2 = fbm(cloudUv * 3.1 - vec2(uTime * 0.004, 0.0));
                    float cloudMask = smoothstep(0.46, 0.78, c1 * 0.72 + c2 * 0.28);
                    float horizonFade = smoothstep(0.03, 0.24, rd.y);
                    cloudMask *= horizonFade * 0.62;

                    vec3 cloudBase = mix(uZenithColor * 0.9 + vec3(0.18), uHorizonColor * 1.15, 0.55);
                    vec3 cloudSun = uSunColor * (0.65 + pow(sunCos, 6.0) * 1.35);
                    vec3 cloudCol = mix(cloudBase, cloudSun, clamp(0.35 + pow(sunCos, 3.0) * 0.65, 0.0, 1.0));
                    sky = mix(sky, cloudCol, cloudMask);
                }

                if (uToneMapDirect > 0.5) {
                    sky = acesToneMap(sky * 1.12);
                    sky = pow(sky, vec3(1.0 / 2.2));
                }

                fragColor = vec4(sky, 1.0);
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uInvVp = GLES30.glGetUniformLocation(programId, "uInvVp")
        uSunDir = GLES30.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES30.glGetUniformLocation(programId, "uSunColor")
        uZenithColor = GLES30.glGetUniformLocation(programId, "uZenithColor")
        uHorizonColor = GLES30.glGetUniformLocation(programId, "uHorizonColor")
        uGroundColor = GLES30.glGetUniformLocation(programId, "uGroundColor")
        uTime = GLES30.glGetUniformLocation(programId, "uTime")
        uToneMapDirect = GLES30.glGetUniformLocation(programId, "uToneMapDirect")
    }
}

class LitShader {
    val programId: Int
    val uMvp: Int
    val uModel: Int
    val uLightSpace: Int
    val uCamPos: Int
    val uTint: Int
    val uFlash: Int
    val uMaterial: Int
    val uSunDir: Int
    val uEnvUp: Int
    val uSunColor: Int
    val uZenithColor: Int
    val uHorizonColor: Int
    val uGroundColor: Int
    val uFogDensity: Int
    val uShadowMap: Int
    val uPointLightPos: Int
    val uPointLightCol: Int
    val uToneMapDirect: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            layout(location = 2) in vec3 aCol;

            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mat4 uLightSpace;

            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec3 vColor;
            out vec4 vLightSpacePos;
            out vec3 vObjPos;
            flat out float vMat;

            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vWorldPos = world.xyz;
                vNormal = normalize(transpose(inverse(mat3(uModel))) * aNorm);
                // Material id is packed into the red channel as r + 2 * id.
                vMat = floor(aCol.r * 0.5);
                vColor = vec3(aCol.r - 2.0 * vMat, aCol.g, aCol.b);
                vObjPos = aPos;
                vLightSpacePos = uLightSpace * world;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vNormal;
            in vec3 vColor;
            in vec4 vLightSpacePos;
            in vec3 vObjPos;
            flat in float vMat;

            uniform vec3 uCamPos;
            uniform vec3 uTint;
            uniform float uFlash;
            uniform vec4 uMaterial;

            uniform vec3 uSunDir;
            uniform vec3 uEnvUp;
            uniform vec3 uSunColor;
            uniform vec3 uZenithColor;
            uniform vec3 uHorizonColor;
            uniform vec3 uGroundColor;
            uniform float uFogDensity;

            uniform sampler2D uShadowMap;
            uniform vec4 uPointLightPos[4];
            uniform vec4 uPointLightCol[4];
            uniform float uToneMapDirect;

            out vec4 fragColor;

            const float PI = 3.14159265;

            float hash31(vec3 p) {
                p = fract(p * 0.1031);
                p += dot(p, p.yzx + 33.33);
                return fract((p.x + p.y) * p.z);
            }

            float valueNoise3(vec3 p) {
                vec3 i = floor(p);
                vec3 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float n000 = hash31(i + vec3(0.0, 0.0, 0.0));
                float n100 = hash31(i + vec3(1.0, 0.0, 0.0));
                float n010 = hash31(i + vec3(0.0, 1.0, 0.0));
                float n110 = hash31(i + vec3(1.0, 1.0, 0.0));
                float n001 = hash31(i + vec3(0.0, 0.0, 1.0));
                float n101 = hash31(i + vec3(1.0, 0.0, 1.0));
                float n011 = hash31(i + vec3(0.0, 1.0, 1.0));
                float n111 = hash31(i + vec3(1.0, 1.0, 1.0));
                float nx00 = mix(n000, n100, f.x);
                float nx10 = mix(n010, n110, f.x);
                float nx01 = mix(n001, n101, f.x);
                float nx11 = mix(n011, n111, f.x);
                float nxy0 = mix(nx00, nx10, f.y);
                float nxy1 = mix(nx01, nx11, f.y);
                return mix(nxy0, nxy1, f.z);
            }

            float distributionGGX(vec3 N, vec3 H, float rough) {
                float a = rough * rough;
                float a2 = a * a;
                float nDotH = max(dot(N, H), 0.0);
                float denom = (nDotH * nDotH * (a2 - 1.0) + 1.0);
                return a2 / max(PI * denom * denom, 0.0001);
            }

            float geometrySchlickGGX(float nDotV, float rough) {
                float r = rough + 1.0;
                float k = (r * r) / 8.0;
                return nDotV / max(nDotV * (1.0 - k) + k, 0.0001);
            }

            float geometrySmith(vec3 N, vec3 V, vec3 L, float rough) {
                return geometrySchlickGGX(max(dot(N, V), 0.0), rough)
                     * geometrySchlickGGX(max(dot(N, L), 0.0), rough);
            }

            vec3 fresnelSchlick(float cosTheta, vec3 F0) {
                return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
            }

            vec3 fresnelSchlickRoughness(float cosTheta, vec3 F0, float rough) {
                return F0 + (max(vec3(1.0 - rough), F0) - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
            }

            vec3 evalEnvReflection(vec3 R, vec3 sunDir, vec3 envUp, float rough) {
                float rUp = dot(R, envUp);
                float up = clamp(rUp, 0.0, 1.0);
                vec3 sky = mix(uHorizonColor, uZenithColor, pow(up, 0.65));
                if (rUp < 0.0) {
                    sky = mix(uHorizonColor * 0.72, uGroundColor, clamp(-rUp * 2.5, 0.0, 1.0));
                }
                float sunAlign = max(dot(R, sunDir), 0.0);
                float specExp = mix(72.0, 4.0, rough * rough);
                float sunGlint = pow(sunAlign, specExp) * mix(1.8, 0.25, rough);
                return sky * 0.85 + uSunColor * sunGlint;
            }

            float computeShadow(vec4 lightPos, float nDotL) {
                vec3 proj = lightPos.xyz / lightPos.w;
                proj = proj * 0.5 + 0.5;
                if (proj.z > 1.0 || proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99) {
                    return 1.0;
                }
                float bias = max(0.0030 * (1.0 - nDotL), 0.0009);
                vec2 texelSize = vec2(1.0 / 1024.0);
                float litSum = 0.0;
                for (int x = -1; x <= 1; x++) {
                    for (int y = -1; y <= 1; y++) {
                        float closest = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * texelSize).r;
                        litSum += (proj.z - bias <= closest) ? 1.0 : 0.0;
                    }
                }
                float shadow = litSum / 9.0;
                float edge = max(abs(proj.x - 0.5), abs(proj.y - 0.5));
                float edgeFade = smoothstep(0.43, 0.495, edge);
                return mix(shadow, 1.0, edgeFade);
            }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            float hash(vec2 p) {
                p = fract(p * vec2(0.3183099, 0.3678794));
                p += dot(p, p.yx + 19.19);
                return fract((p.x + p.y) * p.x * 43.7);
            }

            float noise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
                           mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
            }

            // 1.0 on the line between tiles of the given size, 0.0 inside a tile.
            float seam(vec2 p, vec2 size, float width) {
                vec2 d = abs(fract(p / size) - 0.5) * size;
                vec2 e = smoothstep(size * 0.5 - width * 2.0, size * 0.5 - width * 0.5, d);
                return max(e.x, e.y);
            }

            // Procedural surface detail, so the arenas need no texture files.
            vec3 surface(vec3 base, vec3 p, vec3 n) {
                int m = int(vMat + 0.5);
                if (m == 0) return base;
                vec3 an = abs(n);
                // Planar mapping along the dominant axis.
                vec2 uv = an.y > 0.6 ? p.xz : (an.x > an.z ? p.zy : p.xy);
                if (m == 1) {          // poured concrete slabs
                    float tone = 0.92 + 0.16 * hash(floor(uv / 2.4));
                    float grain = noise(uv * 11.0) * 0.14 + noise(uv * 1.3) * 0.18;
                    return base * (tone + grain - 0.16) * (1.0 - 0.38 * seam(uv, vec2(2.4), 0.02));
                }
                if (m == 2) {          // packed dirt and gravel
                    float big = noise(uv * 0.45);
                    float fine = noise(uv * 7.0);
                    vec3 dirt = mix(base * vec3(1.14, 1.02, 0.86), base * vec3(0.86, 0.90, 0.82), smoothstep(0.35, 0.65, big));
                    float pebble = step(0.80, noise(uv * 16.0));
                    return dirt * (0.82 + 0.30 * fine) + pebble * 0.07;
                }
                if (m == 3) {          // weathered concrete wall panels
                    float grain = noise(uv * 9.0) * 0.16 + noise(uv * 0.9) * 0.22;
                    float streak = noise(vec2(uv.x * 5.0, uv.y * 0.35)) * 0.16;
                    float grime = smoothstep(0.0, 1.1, p.y + 0.1) * 0.22 + 0.78;
                    return base * (0.84 + grain - streak * 0.6) * (an.y > 0.6 ? 1.0 : grime)
                           * (1.0 - 0.34 * seam(uv, vec2(2.0, 1.1), 0.016));
                }
                if (m == 4) {          // corrugated shipping container steel with rust
                    float along = an.y > 0.6 ? p.x : uv.x;
                    float rib = sin(along * 21.0);
                    float shade = 1.0 + 0.20 * smoothstep(-0.4, 0.4, rib) - 0.12;
                    float rust = smoothstep(0.62, 0.82, noise(uv * 1.7) * 0.7 + noise(uv * 6.0) * 0.3);
                    return mix(base * shade, vec3(0.30, 0.15, 0.08) * shade, rust * 0.75);
                }
                if (m == 5) {          // wooden planks
                    float plank = floor(uv.y / 0.17);
                    float grain = noise(vec2(uv.x * 2.2 + plank * 7.0, uv.y * 38.0));
                    float tone = 0.86 + 0.24 * hash(vec2(plank, 3.0));
                    float gap = smoothstep(0.455, 0.49, abs(fract(uv.y / 0.17) - 0.5));
                    return base * tone * (0.82 + 0.34 * grain) * (1.0 - 0.45 * gap);
                }
                if (m == 6) {          // stone blocks
                    vec2 size = an.y > 0.6 ? vec2(1.2, 1.2) : vec2(1.0, 0.5);
                    vec2 q = uv;
                    q.x += mod(floor(q.y / size.y), 2.0) * size.x * 0.5;
                    float tone = 0.78 + 0.40 * hash(floor(q / size));
                    float grain = noise(uv * 8.0) * 0.26;
                    float moss = smoothstep(0.60, 0.80, noise(uv * 0.8)) * 0.35;
                    vec3 stone = mix(base * (tone + grain - 0.12), vec3(0.17, 0.21, 0.12), moss);
                    return stone * (1.0 - 0.50 * seam(q, size, 0.028));
                }
                if (m == 7) {          // steel deck plate
                    vec2 g = fract(uv * 3.2) - 0.5;
                    float stud = 1.0 - smoothstep(0.16, 0.22, abs(g.x) + abs(g.y));
                    float wear = noise(uv * 2.5) * 0.24;
                    return base * (0.86 + wear + stud * 0.16) * (1.0 - 0.30 * seam(uv, vec2(1.25), 0.014));
                }
                if (m == 8) {          // fabric camouflage, locked to the model so it does not swim
                    vec2 c = vObjPos.xy * 11.0 + vObjPos.z * 7.0;
                    float a = noise(c);
                    float b = noise(c * 1.9 + 13.0);
                    float k = a > 0.62 ? 0.62 : (b > 0.60 ? 1.22 : 1.0);
                    return base * k * (0.93 + 0.14 * noise(c * 8.0));
                }
                if (m == 9) {          // sandbag hessian
                    float weave = noise(uv * 38.0) * 0.22 + noise(uv * 3.0) * 0.24;
                    return base * (0.78 + weave);
                }
                if (m == 10) {         // sun-dried Nevada lawn: straw patches and bald dirt, no mowing stripes
                    float broad = noise(uv * 0.33);
                    float mid = noise(uv * 1.7);
                    float blades = noise(uv * 21.0) * 0.20 + noise(uv * 55.0) * 0.10;
                    vec3 green = base * vec3(0.95, 0.98, 0.82);
                    vec3 straw = base * vec3(1.22, 1.12, 0.88);
                    vec3 col = mix(green, straw, smoothstep(0.38, 0.72, broad));
                    float bald = smoothstep(0.60, 0.76, noise(uv * 0.5 + 7.3) * 0.7 + mid * 0.3);
                    col = mix(col, vec3(0.40, 0.33, 0.24) * (0.85 + mid * 0.3), bald * 0.85);
                    return col * (0.80 + blades + (mid - 0.5) * 0.12);
                }
                if (m == 11) {         // weathered Nevada cul-de-sac asphalt
                    float agg = noise(uv * 28.0) * 0.14 + noise(uv * 7.5) * 0.10;
                    float wear = noise(uv * 0.55) * 0.14;
                    float crack = smoothstep(0.94, 0.99, noise(vec2(uv.x * 1.8 + noise(uv * 2.5), uv.y * 1.8)));
                    return base * (0.86 + agg + wear) * (1.0 - crack * 0.35);
                }
                if (m == 12) {         // 1950s horizontal clapboard house siding
                    float boardH = 0.22;
                    float f = fract(p.y / boardH);
                    float lapShade = smoothstep(0.0, 0.14, f) * 0.28 + 0.72;
                    float bevel = mix(0.92, 1.05, f);
                    float paintGrain = noise(vec2(uv.x * 4.0, p.y * 22.0)) * 0.06;
                    float boardVar = (hash(vec2(floor(p.y / boardH), 7.0)) - 0.5) * 0.05;
                    return base * (lapShade * bevel + paintGrain + boardVar);
                }
                if (m == 13) {         // running-bond masonry brick
                    vec2 bSize = vec2(0.28, 0.11);
                    vec2 q = uv;
                    q.x += mod(floor(q.y / bSize.y), 2.0) * bSize.x * 0.5;
                    float bTone = 0.80 + 0.36 * hash(floor(q / bSize));
                    float mortar = seam(q, bSize, 0.012);
                    vec3 brickCol = base * (bTone + noise(uv * 16.0) * 0.10 - 0.05);
                    return mix(brickCol, vec3(0.66, 0.63, 0.58), mortar * 0.85);
                }
                if (m == 14) {         // overlapping asphalt roof shingles
                    vec2 sSize = vec2(0.42, 0.22);
                    vec2 q = p.xz;
                    q.x += mod(floor(q.y / sSize.y), 2.0) * sSize.x * 0.5;
                    float tone = 0.84 + 0.26 * hash(floor(q / sSize));
                    float gran = noise(p.xz * 24.0) * 0.12;
                    float line = seam(q, sSize, 0.018);
                    return base * (tone + gran - 0.06) * (1.0 - 0.38 * line);
                }
                if (m == 15) {         // glossy 1950s automotive enamel paint
                    float subtle = noise(uv * 2.0) * 0.04;
                    return base * (0.98 + subtle);
                }
                if (m == 16) {         // tinted reflective vehicle/house glass
                    float streak = noise(uv * 3.5) * 0.08;
                    return base * (0.92 + streak);
                }
                if (m == 18) {         // leaf mass: dark mottled canopy and shrubs
                    float big = noise(p.xy * 2.3 + p.z * 1.7);
                    float leaf = noise(p.xy * 11.0 + p.z * 7.0) * 0.55 + noise(p.zy * 27.0 + p.x * 9.0) * 0.30;
                    return base * (0.52 + big * 0.40 + leaf * 0.55);
                }
                if (m == 17) {         // 1950s checkered kitchen linoleum tile
                    vec2 c = floor(p.xz / 0.45);
                    float chk = mod(c.x + c.y, 2.0);
                    vec3 light = base * 1.18;
                    vec3 dark = base * 0.28;
                    return mix(dark, light, chk) * (0.96 + noise(p.xz * 12.0) * 0.06);
                }
                return base;
            }

            void main() {
                vec3 N = normalize(vNormal);
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 sunDir = normalize(uSunDir);
                vec3 envUp = normalize(uEnvUp);

                vec3 rawAlbedo = clamp(surface(vColor, vWorldPos, N) * uTint, 0.0, 1.0);
                float metallic = uMaterial.x;
                float roughness = uMaterial.y;
                float mode = uMaterial.z;

                if (vMat > 0.5) {
                    // Procedural surfaces carry their own detail.
                    if (vMat == 4.0 || vMat == 7.0) { metallic = 0.25; roughness = 0.55; }
                    else if (vMat == 10.0) { metallic = 0.0; roughness = 0.93; }
                    else if (vMat == 11.0) { metallic = 0.02; roughness = 0.86; }
                    else if (vMat == 12.0) { metallic = 0.04; roughness = 0.60; }
                    else if (vMat == 13.0 || vMat == 14.0) { metallic = 0.02; roughness = 0.86; }
                    else if (vMat == 15.0) { metallic = 0.34; roughness = 0.24; }
                    else if (vMat == 16.0) { metallic = 0.18; roughness = 0.08; }
                    else if (vMat == 17.0) { metallic = 0.08; roughness = 0.34; }
                } else if (mode < 0.5) {
                    float g1 = valueNoise3(vWorldPos * 2.6);
                    float g2 = valueNoise3(vWorldPos * 9.5);
                    float grain = (g1 * 0.65 + g2 * 0.35) - 0.5;
                    rawAlbedo = clamp(rawAlbedo * (1.0 + grain * 0.18), 0.02, 0.98);
                    roughness = clamp(roughness + grain * 0.16, 0.30, 0.96);

                    vec3 seam = abs(fract(vWorldPos * 0.25 + 0.5) - 0.5);
                    float seamMask = smoothstep(0.475, 0.498, max(seam.x, seam.z));
                    rawAlbedo *= mix(1.0, 0.86, seamMask * abs(N.y));
                } else if (mode < 1.5) {
                    float cMax = max(rawAlbedo.r, max(rawAlbedo.g, rawAlbedo.b));
                    float cMin = min(rawAlbedo.r, min(rawAlbedo.g, rawAlbedo.b));
                    float sat = (cMax > 0.001) ? ((cMax - cMin) / cMax) : 0.0;
                    float isSteel = 1.0 - smoothstep(0.14, 0.34, sat);
                    metallic = mix(0.06, 0.86, isSteel);
                    roughness = mix(0.54, 0.26, isSteel);
                    rawAlbedo = mix(rawAlbedo, max(rawAlbedo, vec3(0.11, 0.12, 0.135)), isSteel * 0.65);
                }

                vec3 albedo = pow(rawAlbedo, vec3(2.2));
                vec3 F0 = mix(vec3(0.04), albedo, metallic);

                float nDotL = max(dot(N, sunDir), 0.0);
                float nDotV = max(dot(N, V), 0.001);
                float shadow = (uMaterial.w > 0.5) ? computeShadow(vLightSpacePos, nDotL) : 1.0;

                vec3 H = normalize(sunDir + V);
                float NDF = distributionGGX(N, H, roughness);
                float G = geometrySmith(N, V, sunDir, roughness);
                vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);

                vec3 specSun = (NDF * G * F) / max(4.0 * nDotV * nDotL, 0.001);
                vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
                vec3 directLight = (kD * albedo / PI + specSun) * uSunColor * nDotL * shadow;

                vec3 pointAccum = vec3(0.0);
                for (int i = 0; i < 4; i++) {
                    float intensity = uPointLightCol[i].w;
                    if (intensity <= 0.001) continue;
                    vec3 toL = uPointLightPos[i].xyz - vWorldPos;
                    float dist = length(toL);
                    float rad = uPointLightPos[i].w;
                    if (dist < rad) {
                        vec3 L = toL / max(dist, 0.001);
                        float att = clamp(1.0 - (dist / rad), 0.0, 1.0);
                        att = att * att * intensity;
                        float pNdL = max(dot(N, L), 0.0);
                        vec3 pH = normalize(L + V);
                        float pNDF = distributionGGX(N, pH, roughness);
                        float pG = geometrySmith(N, V, L, roughness);
                        vec3 pF = fresnelSchlick(max(dot(pH, V), 0.0), F0);
                        vec3 pSpec = (pNDF * pG * pF) / max(4.0 * nDotV * pNdL, 0.001);
                        vec3 pKd = (vec3(1.0) - pF) * (1.0 - metallic);
                        pointAccum += (pKd * albedo / PI + pSpec) * uPointLightCol[i].rgb * pNdL * att;
                    }
                }

                float hemi = dot(N, envUp) * 0.5 + 0.5;
                vec3 skyDiff = mix(uGroundColor * 1.15, mix(uHorizonColor * 0.65, uZenithColor * 1.25, 0.45), hemi);
                float bounceSide = max(dot(N, -sunDir), 0.0) * 0.25 + 0.75;
                vec3 kS_ibl = fresnelSchlickRoughness(nDotV, F0, roughness);
                vec3 kD_ibl = (vec3(1.0) - kS_ibl) * (1.0 - metallic);
                vec3 R = reflect(-V, N);
                vec3 envSpec = evalEnvReflection(R, sunDir, envUp, roughness) * kS_ibl * mix(1.0, 0.42, roughness);

                float contactAo = (mode < 0.5)
                    ? (smoothstep(-2.4, 0.8, vWorldPos.y) * 0.18 + 0.82)
                    : (0.78 + 0.22 * hemi);

                vec3 ambient = (kD_ibl * albedo * skyDiff * bounceSide * 0.68 + envSpec * 0.58) * contactAo;

                vec3 lit = directLight + pointAccum + ambient;

                if (uFlash > 0.001) {
                    lit = mix(lit, vec3(2.4, 1.35, 0.55), clamp(uFlash, 0.0, 1.0));
                }

                if (uFogDensity > 0.0001) {
                    vec3 camToFrag = vWorldPos - uCamPos;
                    float dist = length(camToFrag);
                    vec3 viewDir = camToFrag / max(dist, 0.001);
                    float heightAtten = exp(-max(vWorldPos.y + 1.0, 0.0) * 0.09);
                    float fogDist = max(dist - 14.0, 0.0);
                    float fogAmt = 1.0 - exp(-fogDist * uFogDensity * (0.55 + 0.45 * heightAtten));
                    fogAmt = clamp(fogAmt, 0.0, 0.38);
                    float sunScatter = pow(max(dot(viewDir, sunDir), 0.0), 5.0);
                    vec3 fogCol = mix(uHorizonColor * 0.78, uSunColor * 0.88, sunScatter * 0.55);
                    lit = mix(lit, fogCol, fogAmt);
                }

                if (uToneMapDirect > 0.5) {
                    lit = acesToneMap(lit * 1.12);
                    float luma = dot(lit, vec3(0.2126, 0.7152, 0.0722));
                    lit *= mix(vec3(0.95, 0.98, 1.05), vec3(1.04, 1.01, 0.96), smoothstep(0.15, 0.85, luma));
                    lit = clamp(mix(vec3(luma), lit, 1.12), 0.0, 1.0);
                    lit = pow(lit, vec3(1.0 / 2.2));
                }

                fragColor = vec4(lit, 1.0);
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uLightSpace = GLES30.glGetUniformLocation(programId, "uLightSpace")
        uCamPos = GLES30.glGetUniformLocation(programId, "uCamPos")
        uTint = GLES30.glGetUniformLocation(programId, "uTint")
        uFlash = GLES30.glGetUniformLocation(programId, "uFlash")
        uMaterial = GLES30.glGetUniformLocation(programId, "uMaterial")
        uSunDir = GLES30.glGetUniformLocation(programId, "uSunDir")
        uEnvUp = GLES30.glGetUniformLocation(programId, "uEnvUp")
        uSunColor = GLES30.glGetUniformLocation(programId, "uSunColor")
        uZenithColor = GLES30.glGetUniformLocation(programId, "uZenithColor")
        uHorizonColor = GLES30.glGetUniformLocation(programId, "uHorizonColor")
        uGroundColor = GLES30.glGetUniformLocation(programId, "uGroundColor")
        uFogDensity = GLES30.glGetUniformLocation(programId, "uFogDensity")
        uShadowMap = GLES30.glGetUniformLocation(programId, "uShadowMap")
        uPointLightPos = GLES30.glGetUniformLocation(programId, "uPointLightPos")
        uPointLightCol = GLES30.glGetUniformLocation(programId, "uPointLightCol")
        uToneMapDirect = GLES30.glGetUniformLocation(programId, "uToneMapDirect")
    }
}

class FxShader {
    val programId: Int
    val uMvp: Int
    val uColor: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            uniform mat4 uMvp;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() {
                fragColor = uColor;
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uColor = GLES30.glGetUniformLocation(programId, "uColor")
    }
}

class BloomExtractShader {
    val programId: Int
    val uSceneTex: Int

    init {
        val vs = FULLSCREEN_VS
        val fs = """
            #version 300 es
            precision highp float;
            in vec2 vUv;
            uniform sampler2D uSceneTex;
            out vec4 fragColor;
            void main() {
                vec3 c = texture(uSceneTex, vUv).rgb;
                float lum = dot(c, vec3(0.2126, 0.7152, 0.0722));
                float threshold = 0.88;
                float soft = clamp((lum - threshold + 0.35) / 0.70, 0.0, 1.0);
                float contrib = max(lum - threshold, 0.0) + soft * soft * 0.22;
                vec3 outCol = c * (contrib / max(lum, 0.001));
                fragColor = vec4(min(outCol, vec3(4.0)), 1.0);
            }
        """.trimIndent()
        programId = compileProgram(vs, fs)
        uSceneTex = GLES30.glGetUniformLocation(programId, "uSceneTex")
    }
}

class BlurShader {
    val programId: Int
    val uTex: Int
    val uTexelDir: Int

    init {
        val vs = FULLSCREEN_VS
        val fs = """
            #version 300 es
            precision highp float;
            in vec2 vUv;
            uniform sampler2D uTex;
            uniform vec2 uTexelDir;
            out vec4 fragColor;
            void main() {
                vec3 sum = texture(uTex, vUv).rgb * 0.227027;
                sum += texture(uTex, vUv + uTexelDir * 1.384615).rgb * 0.316216;
                sum += texture(uTex, vUv - uTexelDir * 1.384615).rgb * 0.316216;
                sum += texture(uTex, vUv + uTexelDir * 3.230769).rgb * 0.070270;
                sum += texture(uTex, vUv - uTexelDir * 3.230769).rgb * 0.070270;
                fragColor = vec4(sum, 1.0);
            }
        """.trimIndent()
        programId = compileProgram(vs, fs)
        uTex = GLES30.glGetUniformLocation(programId, "uTex")
        uTexelDir = GLES30.glGetUniformLocation(programId, "uTexelDir")
    }
}

class CompositeShader {
    val programId: Int
    val uSceneTex: Int
    val uBloomTex: Int
    val uBloomStrength: Int
    val uExposure: Int

    init {
        val vs = FULLSCREEN_VS
        val fs = """
            #version 300 es
            precision highp float;
            in vec2 vUv;
            uniform sampler2D uSceneTex;
            uniform sampler2D uBloomTex;
            uniform float uBloomStrength;
            uniform float uExposure;
            out vec4 fragColor;

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            void main() {
                vec3 hdr = texture(uSceneTex, vUv).rgb;
                vec3 bloom = texture(uBloomTex, vUv).rgb;
                vec3 col = (hdr + bloom * uBloomStrength) * uExposure;

                col = acesToneMap(col);

                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                vec3 shadowTint = vec3(0.95, 0.98, 1.05);
                vec3 highTint   = vec3(1.04, 1.01, 0.96);
                col *= mix(shadowTint, highTint, smoothstep(0.15, 0.85, luma));

                col = clamp(mix(vec3(luma), col, 1.12), 0.0, 1.0);

                vec2 vig = vUv * (1.0 - vUv.yx);
                float vMask = pow(clamp(vig.x * vig.y * 16.0, 0.0, 1.0), 0.14);
                col *= mix(0.84, 1.0, vMask);

                col = pow(col, vec3(1.0 / 2.2));
                fragColor = vec4(col, 1.0);
            }
        """.trimIndent()
        programId = compileProgram(vs, fs)
        uSceneTex = GLES30.glGetUniformLocation(programId, "uSceneTex")
        uBloomTex = GLES30.glGetUniformLocation(programId, "uBloomTex")
        uBloomStrength = GLES30.glGetUniformLocation(programId, "uBloomStrength")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
    }
}

private val FULLSCREEN_VS = """
    #version 300 es
    precision highp float;
    const vec2 POS[3] = vec2[3](
        vec2(-1.0, -1.0),
        vec2( 3.0, -1.0),
        vec2(-1.0,  3.0)
    );
    out vec2 vUv;
    void main() {
        vec2 p = POS[gl_VertexID];
        vUv = p * 0.5 + 0.5;
        gl_Position = vec4(p, 0.0, 1.0);
    }
""".trimIndent()

fun compileProgram(vsSrc: String, fsSrc: String): Int {
    fun compile(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e("DieforwinShader", GLES30.glGetShaderInfoLog(id))
            GLES30.glDeleteShader(id)
            return 0
        }
        return id
    }
    val vs = compile(GLES30.GL_VERTEX_SHADER, vsSrc)
    val fs = compile(GLES30.GL_FRAGMENT_SHADER, fsSrc)
    val prog = GLES30.glCreateProgram()
    GLES30.glAttachShader(prog, vs)
    GLES30.glAttachShader(prog, fs)
    GLES30.glLinkProgram(prog)
    GLES30.glDeleteShader(vs)
    GLES30.glDeleteShader(fs)
    return prog
}
