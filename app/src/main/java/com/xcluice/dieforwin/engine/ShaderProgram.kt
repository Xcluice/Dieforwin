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
                float horizonCurve = pow(1.0 - up, 2.8);
                vec3 sky = mix(uZenithColor, uHorizonColor, horizonCurve);

                float dustBand = exp(-abs(rd.y) * 9.0) * 0.24;
                sky = mix(sky, uHorizonColor * 1.06, dustBand);

                if (rd.y < 0.0) {
                    float down = clamp(-rd.y * 4.5, 0.0, 1.0);
                    sky = mix(uHorizonColor, uGroundColor, down);
                }

                float sunCos = max(dot(rd, sun), 0.0);
                float mieWide = pow(sunCos, 4.5) * 0.36;
                float mieTight = pow(sunCos, 48.0) * 0.72;
                float sunDisc = smoothstep(0.9989, 0.9996, sunCos) * 4.2;
                sky += uSunColor * (mieWide + mieTight + sunDisc);

                if (rd.y > 0.025) {
                    vec2 cloudUv = rd.xz / (rd.y + 0.16) * 0.90 + vec2(uTime * 0.0045, uTime * 0.0018);
                    float c1 = fbm(cloudUv * 1.35);
                    float c2 = fbm(cloudUv * 3.1 - vec2(uTime * 0.003, 0.0));
                    float cloudMask = smoothstep(0.48, 0.80, c1 * 0.70 + c2 * 0.30);
                    float horizonFade = smoothstep(0.025, 0.22, rd.y);
                    cloudMask *= horizonFade * 0.56;

                    vec3 cloudBase = mix(uZenithColor * 0.82 + vec3(0.14), uHorizonColor * 1.02, 0.55);
                    vec3 cloudSun = uSunColor * (0.55 + pow(sunCos, 5.0) * 1.05);
                    vec3 cloudCol = mix(cloudBase, cloudSun, clamp(0.30 + pow(sunCos, 3.0) * 0.62, 0.0, 1.0));
                    sky = mix(sky, cloudCol, cloudMask);
                }

                if (uToneMapDirect > 0.5) {
                    sky = acesToneMap(sky * 1.14);
                    float luma = dot(sky, vec3(0.2126, 0.7152, 0.0722));
                    sky = clamp(mix(vec3(luma), sky, 0.88), 0.0, 1.0);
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

/** Ultra-lightweight sky shader for Battery / Oreo mode: gradient + sun glow, zero procedural FBM clouds. */
class FastSkyShader {
    val programId: Int
    val uInvVp: Int
    val uSunDir: Int
    val uSunColor: Int
    val uZenithColor: Int
    val uHorizonColor: Int
    val uGroundColor: Int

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
            precision mediump float;
            in highp vec2 vNdc;

            uniform highp mat4 uInvVp;
            uniform vec3 uSunDir;
            uniform vec3 uSunColor;
            uniform vec3 uZenithColor;
            uniform vec3 uHorizonColor;
            uniform vec3 uGroundColor;

            out vec4 fragColor;

            void main() {
                highp vec4 nearP = uInvVp * vec4(vNdc, -1.0, 1.0);
                highp vec4 farP  = uInvVp * vec4(vNdc,  1.0, 1.0);
                vec3 rd = normalize(farP.xyz / farP.w - nearP.xyz / nearP.w);
                vec3 sun = normalize(uSunDir);

                float up = clamp(rd.y, 0.0, 1.0);
                float inv = 1.0 - up;
                vec3 sky = mix(uZenithColor, uHorizonColor, inv * inv);
                if (rd.y < 0.0) {
                    sky = mix(uHorizonColor, uGroundColor, clamp(-rd.y * 4.0, 0.0, 1.0));
                }
                float sunCos = max(dot(rd, sun), 0.0);
                float s2 = sunCos * sunCos;
                float s4 = s2 * s2;
                sky += uSunColor * (s4 * 0.30 + smoothstep(0.997, 0.9995, sunCos) * 1.4);
                fragColor = vec4(clamp(sky, 0.0, 1.0), 1.0);
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uInvVp = GLES30.glGetUniformLocation(programId, "uInvVp")
        uSunDir = GLES30.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES30.glGetUniformLocation(programId, "uSunColor")
        uZenithColor = GLES30.glGetUniformLocation(programId, "uZenithColor")
        uHorizonColor = GLES30.glGetUniformLocation(programId, "uHorizonColor")
        uGroundColor = GLES30.glGetUniformLocation(programId, "uGroundColor")
    }
}

/**
 * Ultra-lightweight mediump lit shader for Battery / Android 8.0 Oreo GPUs:
 * per-vertex Lambert + hemisphere lighting, linear distance fog, and a single albedo lookup
 * (zero normal/RMA maps, zero procedural noise, zero GGX PBR BRDF, zero inverse(mat3), zero pow/exp).
 */
class FastLitShader {
    val programId: Int
    val uMvp: Int
    val uModel: Int
    val uCamPos: Int
    val uTint: Int
    val uFlash: Int
    val uSunDir: Int
    val uSunColor: Int
    val uZenithColor: Int
    val uHorizonColor: Int
    val uGroundColor: Int
    val uFogDensity: Int
    val uAlbedoTex: Int
    val uHasPbr: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            layout(location = 2) in vec3 aCol;

            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform vec3 uCamPos;
            uniform vec3 uSunDir;
            uniform vec3 uSunColor;
            uniform vec3 uZenithColor;
            uniform vec3 uHorizonColor;
            uniform vec3 uGroundColor;
            uniform float uFogDensity;

            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec3 vColor;
            out vec3 vLight;
            out float vFog;
            flat out float vMat;

            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vWorldPos = world.xyz;
                vec3 N = normalize(mat3(uModel) * aNorm);
                vNormal = N;
                vMat = floor(aCol.r * 0.5);
                vColor = vec3(aCol.r - 2.0 * vMat, aCol.g, aCol.b);

                vec3 sunDir = normalize(uSunDir);
                float nDotL = max(dot(N, sunDir), 0.0);
                float hemi = N.y * 0.5 + 0.5;
                vec3 amb = mix(uGroundColor * 0.85, mix(uHorizonColor * 0.72, uZenithColor * 1.08, 0.5), hemi);
                vLight = amb * 0.62 + uSunColor * (nDotL * 0.86);

                float dist = length(world.xyz - uCamPos);
                vFog = (uFogDensity > 0.0001) ? clamp((dist - 14.0) * uFogDensity * 0.65, 0.0, 0.38) : 0.0;

                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision mediump float;

            in highp vec3 vWorldPos;
            in vec3 vNormal;
            in vec3 vColor;
            in vec3 vLight;
            in float vFog;
            flat in float vMat;

            uniform vec3 uTint;
            uniform float uFlash;
            uniform vec3 uHorizonColor;
            uniform sampler2D uAlbedoTex;
            uniform float uHasPbr;

            out vec4 fragColor;

            vec2 fastTileInfo(int m) {
                if (m == 1)  return vec2(0.0,  3.2);
                if (m == 2)  return vec2(1.0,  4.4);
                if (m == 3)  return vec2(2.0,  3.2);
                if (m == 4)  return vec2(3.0,  2.5);
                if (m == 5)  return vec2(4.0,  1.6);
                if (m == 6)  return vec2(5.0,  2.4);
                if (m == 7)  return vec2(6.0,  1.8);
                if (m == 9)  return vec2(7.0,  1.1);
                if (m == 10) return vec2(8.0,  3.6);
                if (m == 11) return vec2(9.0,  3.8);
                if (m == 12) return vec2(10.0, 2.0);
                if (m == 13) return vec2(11.0, 1.8);
                if (m == 14) return vec2(12.0, 2.2);
                if (m == 15) return vec2(13.0, 2.0);
                if (m == 16) return vec2(14.0, 2.0);
                if (m == 18) return vec2(15.0, 1.8);
                return vec2(-1.0, 1.0);
            }

            void main() {
                vec3 col = clamp(vColor * uTint, 0.0, 1.0);
                int m = int(vMat + 0.5);
                if (uHasPbr > 0.5) {
                    vec2 info = fastTileInfo(m);
                    if (info.x >= 0.0) {
                        vec3 an = abs(vNormal);
                        highp vec2 uv;
                        if (an.y > 0.6) {
                            uv = vWorldPos.xz / info.y;
                        } else if (an.x > an.z) {
                            uv = vec2(vWorldPos.z, -vWorldPos.y) / info.y;
                        } else {
                            uv = vec2(vWorldPos.x, -vWorldPos.y) / info.y;
                        }
                        float colIdx = mod(info.x, 4.0);
                        float rowIdx = floor(info.x * 0.25);
                        vec2 tileUv = (vec2(colIdx, rowIdx) + clamp(fract(uv), 0.004, 0.996)) * 0.25;
                        col = clamp(col * texture(uAlbedoTex, tileUv).rgb * 1.18, 0.02, 0.98);
                    } else if (m == 17) {
                        vec2 c = floor(vWorldPos.xz / 0.45);
                        float chk = mod(c.x + c.y, 2.0);
                        col = mix(col * 0.30, col * 1.06, chk);
                    }
                }

                vec3 lit = col * vLight;
                if (uFlash > 0.001) {
                    lit = mix(lit, vec3(1.0, 0.72, 0.32), clamp(uFlash, 0.0, 1.0));
                }
                if (vFog > 0.001) {
                    lit = mix(lit, uHorizonColor * 0.80, vFog);
                }
                fragColor = vec4(clamp(lit, 0.0, 1.0), 1.0);
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uCamPos = GLES30.glGetUniformLocation(programId, "uCamPos")
        uTint = GLES30.glGetUniformLocation(programId, "uTint")
        uFlash = GLES30.glGetUniformLocation(programId, "uFlash")
        uSunDir = GLES30.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES30.glGetUniformLocation(programId, "uSunColor")
        uZenithColor = GLES30.glGetUniformLocation(programId, "uZenithColor")
        uHorizonColor = GLES30.glGetUniformLocation(programId, "uHorizonColor")
        uGroundColor = GLES30.glGetUniformLocation(programId, "uGroundColor")
        uFogDensity = GLES30.glGetUniformLocation(programId, "uFogDensity")
        uAlbedoTex = GLES30.glGetUniformLocation(programId, "uAlbedoTex")
        uHasPbr = GLES30.glGetUniformLocation(programId, "uHasPbr")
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
    val uShadowTexel: Int
    val uAlbedoTex: Int
    val uNormalTex: Int
    val uRmaTex: Int
    val uHasPbr: Int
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
            uniform float uShadowTexel;
            uniform sampler2D uAlbedoTex;
            uniform sampler2D uNormalTex;
            uniform sampler2D uRmaTex;
            uniform float uHasPbr;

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
                    sky = mix(uHorizonColor * 0.68, uGroundColor, clamp(-rUp * 2.5, 0.0, 1.0));
                }
                float sunAlign = max(dot(R, sunDir), 0.0);
                float specExp = mix(84.0, 4.0, rough * rough);
                float sunGlint = pow(sunAlign, specExp) * mix(1.9, 0.22, rough);
                return sky * 0.78 + uSunColor * sunGlint;
            }

            float computeShadow(vec4 lightPos, float nDotL) {
                vec3 proj = lightPos.xyz / lightPos.w;
                proj = proj * 0.5 + 0.5;
                if (proj.z > 1.0 || proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99) {
                    return 1.0;
                }
                float bias = max(0.0026 * (1.0 - nDotL), 0.0008);
                vec2 texelSize = vec2(uShadowTexel);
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

            vec3 pbrLayerInfo(int m) {
                if (m == 1)  return vec3(0.0,  3.2, 1.15);
                if (m == 2)  return vec3(1.0,  4.4, 1.30);
                if (m == 3)  return vec3(2.0,  3.2, 1.25);
                if (m == 4)  return vec3(3.0,  2.5, 1.40);
                if (m == 5)  return vec3(4.0,  1.6, 1.20);
                if (m == 6)  return vec3(5.0,  2.4, 1.35);
                if (m == 7)  return vec3(6.0,  1.8, 1.25);
                if (m == 9)  return vec3(7.0,  1.1, 1.15);
                if (m == 10) return vec3(8.0,  3.6, 1.15);
                if (m == 11) return vec3(9.0,  3.8, 1.35);
                if (m == 12) return vec3(10.0, 2.0, 1.35);
                if (m == 13) return vec3(11.0, 1.8, 1.45);
                if (m == 14) return vec3(12.0, 2.2, 1.30);
                if (m == 15) return vec3(13.0, 2.0, 0.55);
                if (m == 16) return vec3(14.0, 2.0, 0.35);
                if (m == 18) return vec3(15.0, 1.8, 1.25);
                return vec3(-1.0, 1.0, 0.0);
            }

            void main() {
                vec3 geomN = normalize(vNormal);
                vec3 N = geomN;
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 sunDir = normalize(uSunDir);
                vec3 envUp = normalize(uEnvUp);

                vec3 rawAlbedo = clamp(vColor * uTint, 0.0, 1.0);
                float metallic = uMaterial.x;
                float roughness = uMaterial.y;
                float mode = uMaterial.z;
                float cavityAo = 1.0;

                int m = int(vMat + 0.5);
                vec3 info = pbrLayerInfo(m);

                if (info.x >= 0.0 && uHasPbr > 0.5) {
                    vec3 an = abs(geomN);
                    vec2 uv;
                    vec3 T;
                    if (an.y > 0.6) {
                        uv = vWorldPos.xz / info.y;
                        T = vec3(1.0, 0.0, 0.0);
                    } else if (an.x > an.z) {
                        uv = vec2(vWorldPos.z, -vWorldPos.y) / info.y;
                        T = vec3(0.0, 0.0, 1.0);
                    } else {
                        uv = vec2(vWorldPos.x, -vWorldPos.y) / info.y;
                        T = vec3(1.0, 0.0, 0.0);
                    }
                    T = normalize(T - geomN * dot(geomN, T));
                    vec3 B = normalize(cross(geomN, T));

                    float col = mod(info.x, 4.0);
                    float row = floor(info.x * 0.25);
                    vec2 tileUv = (vec2(col, row) + clamp(fract(uv), 0.004, 0.996)) * 0.25;

                    vec3 texAlb = texture(uAlbedoTex, tileUv).rgb;
                    vec3 texNrm = texture(uNormalTex, tileUv).rgb * 2.0 - 1.0;
                    vec3 texRma = texture(uRmaTex, tileUv).rgb;

                    float macroA = noise(vWorldPos.xz * 0.14 + vWorldPos.y * 0.22);
                    float macroB = noise(vWorldPos.xz * 0.45 - vWorldPos.y * 0.35 + 11.7);
                    float macroVar = 0.85 + macroA * 0.22 + (macroB - 0.5) * 0.12;

                    if (m == 13) {
                        float mortarMask = 1.0 - smoothstep(0.45, 0.66, texRma.g);
                        vec3 brickCol = rawAlbedo * texAlb * 1.18 * macroVar;
                        vec3 mortarCol = vec3(0.47, 0.45, 0.41) * (0.88 + macroA * 0.24);
                        rawAlbedo = mix(brickCol, mortarCol, mortarMask * 0.88);
                    } else if (m == 4) {
                        float rustHint = clamp((texAlb.r - texAlb.b) * 3.2, 0.0, 1.0);
                        vec3 painted = rawAlbedo * texAlb * 1.18 * macroVar;
                        vec3 rusted = texAlb * vec3(0.75, 0.62, 0.50) * macroVar;
                        rawAlbedo = mix(painted, rusted, rustHint * 0.85);
                    } else {
                        rawAlbedo = rawAlbedo * texAlb * 1.18 * macroVar;
                    }

                    if (an.y < 0.6 && mode < 0.5) {
                        float baseGrime = mix(0.68, 1.0, smoothstep(-0.04, 0.85, vWorldPos.y));
                        rawAlbedo *= mix(0.78, 1.0, baseGrime);
                        cavityAo *= baseGrime;
                    }

                    rawAlbedo = clamp(rawAlbedo, 0.015, 0.96);
                    roughness = clamp(texRma.r + (macroA - 0.5) * 0.14, 0.07, 0.98);
                    cavityAo *= clamp(texRma.g, 0.28, 1.0);
                    metallic = max(metallic * 0.5, texRma.b);

                    N = normalize(T * (texNrm.x * info.z) + B * (texNrm.y * info.z) + geomN * texNrm.z);
                } else if (m == 8) {
                    vec2 c = vObjPos.xy * 11.0 + vObjPos.z * 7.0;
                    float a = noise(c);
                    float b = noise(c * 1.9 + 13.0);
                    float k = a > 0.62 ? 0.60 : (b > 0.60 ? 1.18 : 0.96);
                    rawAlbedo = clamp(rawAlbedo * k * (0.92 + 0.16 * noise(c * 8.0)), 0.02, 0.95);
                    roughness = 0.84;
                } else if (m == 17) {
                    vec2 c = floor(vWorldPos.xz / 0.45);
                    float chk = mod(c.x + c.y, 2.0);
                    rawAlbedo = mix(rawAlbedo * 0.26, rawAlbedo * 1.08, chk) * (0.94 + noise(vWorldPos.xz * 10.0) * 0.08);
                    roughness = 0.36;
                    metallic = 0.06;
                } else if (mode < 0.5) {
                    float g1 = valueNoise3(vWorldPos * 2.6);
                    float g2 = valueNoise3(vWorldPos * 9.5);
                    float grain = (g1 * 0.65 + g2 * 0.35) - 0.5;
                    rawAlbedo = clamp(rawAlbedo * (1.0 + grain * 0.20), 0.02, 0.96);
                    roughness = clamp(roughness + grain * 0.16, 0.30, 0.96);
                } else if (mode < 1.5) {
                    float cMax = max(rawAlbedo.r, max(rawAlbedo.g, rawAlbedo.b));
                    float cMin = min(rawAlbedo.r, min(rawAlbedo.g, rawAlbedo.b));
                    float sat = (cMax > 0.001) ? ((cMax - cMin) / cMax) : 0.0;
                    float isSteel = 1.0 - smoothstep(0.14, 0.34, sat);
                    metallic = mix(0.08, 0.88, isSteel);
                    roughness = mix(0.54, 0.24, isSteel);
                    rawAlbedo = mix(rawAlbedo, max(rawAlbedo, vec3(0.11, 0.12, 0.135)), isSteel * 0.65);
                }

                vec3 albedo = pow(rawAlbedo, vec3(2.2));
                vec3 F0 = mix(vec3(0.04), albedo, metallic);

                float nDotL = max(dot(N, sunDir), 0.0);
                float geomNdL = max(dot(geomN, sunDir), 0.0);
                float nDotV = max(dot(N, V), 0.001);
                float shadow = (uMaterial.w > 0.5) ? computeShadow(vLightSpacePos, geomNdL) : 1.0;

                vec3 H = normalize(sunDir + V);
                float NDF = distributionGGX(N, H, roughness);
                float G = geometrySmith(N, V, sunDir, roughness);
                vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);

                vec3 specSun = (NDF * G * F) / max(4.0 * nDotV * nDotL, 0.001);
                vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
                vec3 directLight = (kD * albedo / PI + specSun * cavityAo) * uSunColor * nDotL * shadow;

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
                vec3 skyDiff = mix(uGroundColor * 0.95, mix(uHorizonColor * 0.62, uZenithColor * 1.15, 0.52), hemi);
                float bounceSide = max(dot(N, -sunDir), 0.0) * 0.22 + 0.78;
                vec3 kS_ibl = fresnelSchlickRoughness(nDotV, F0, roughness);
                vec3 kD_ibl = (vec3(1.0) - kS_ibl) * (1.0 - metallic);
                vec3 R = reflect(-V, N);
                vec3 envSpec = evalEnvReflection(R, sunDir, envUp, roughness) * kS_ibl * mix(1.0, 0.36, roughness);

                float contactAo = (mode < 0.5)
                    ? (smoothstep(-2.4, 0.7, vWorldPos.y) * 0.22 + 0.78)
                    : (0.76 + 0.24 * hemi);

                vec3 ambient = (kD_ibl * albedo * skyDiff * bounceSide * 0.48 + envSpec * 0.46) * contactAo * cavityAo;

                vec3 lit = directLight + pointAccum + ambient;

                if (uFlash > 0.001) {
                    lit = mix(lit, vec3(2.4, 1.35, 0.55), clamp(uFlash, 0.0, 1.0));
                }

                if (uFogDensity > 0.0001) {
                    vec3 camToFrag = vWorldPos - uCamPos;
                    float dist = length(camToFrag);
                    vec3 viewDir = camToFrag / max(dist, 0.001);
                    float heightAtten = exp(-max(vWorldPos.y + 0.8, 0.0) * 0.10);
                    float fogDist = max(dist - 12.0, 0.0);
                    float fogAmt = 1.0 - exp(-fogDist * uFogDensity * (0.55 + 0.45 * heightAtten));
                    fogAmt = clamp(fogAmt, 0.0, 0.44);
                    float sunScatter = pow(max(dot(viewDir, sunDir), 0.0), 4.5);
                    vec3 fogCol = mix(uHorizonColor * 0.76, uSunColor * 0.72, sunScatter * 0.50);
                    lit = mix(lit, fogCol, fogAmt);
                }

                if (uToneMapDirect > 0.5) {
                    lit = acesToneMap(lit * 1.16);
                    float luma = dot(lit, vec3(0.2126, 0.7152, 0.0722));
                    lit *= mix(vec3(0.89, 0.94, 1.03), vec3(1.06, 1.01, 0.92), smoothstep(0.14, 0.82, luma));
                    lit = clamp(mix(vec3(luma), lit, 0.86), 0.0, 1.0);
                    lit = mix(lit, lit * lit * (3.0 - 2.0 * lit), 0.16);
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
        uShadowTexel = GLES30.glGetUniformLocation(programId, "uShadowTexel")
        uAlbedoTex = GLES30.glGetUniformLocation(programId, "uAlbedoTex")
        uNormalTex = GLES30.glGetUniformLocation(programId, "uNormalTex")
        uRmaTex = GLES30.glGetUniformLocation(programId, "uRmaTex")
        uHasPbr = GLES30.glGetUniformLocation(programId, "uHasPbr")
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
                float threshold = 0.96;
                float soft = clamp((lum - threshold + 0.30) / 0.65, 0.0, 1.0);
                float contrib = max(lum - threshold, 0.0) + soft * soft * 0.18;
                vec3 outCol = c * (contrib / max(lum, 0.001));
                fragColor = vec4(min(outCol, vec3(3.5)), 1.0);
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
                vec3 shadowTint = vec3(0.89, 0.94, 1.03);
                vec3 highTint   = vec3(1.06, 1.01, 0.92);
                col *= mix(shadowTint, highTint, smoothstep(0.14, 0.82, luma));

                col = clamp(mix(vec3(luma), col, 0.86), 0.0, 1.0);
                col = mix(col, col * col * (3.0 - 2.0 * col), 0.16);

                vec2 vig = vUv * (1.0 - vUv.yx);
                float vMask = pow(clamp(vig.x * vig.y * 16.0, 0.0, 1.0), 0.16);
                col *= mix(0.76, 1.0, vMask);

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
    if (vs == 0 || fs == 0) {
        if (vs != 0) GLES30.glDeleteShader(vs)
        if (fs != 0) GLES30.glDeleteShader(fs)
        return 0
    }
    val prog = GLES30.glCreateProgram()
    GLES30.glAttachShader(prog, vs)
    GLES30.glAttachShader(prog, fs)
    GLES30.glLinkProgram(prog)
    GLES30.glDeleteShader(vs)
    GLES30.glDeleteShader(fs)
    val linkStatus = IntArray(1)
    GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linkStatus, 0)
    if (linkStatus[0] == 0) {
        Log.e("DieforwinShader", GLES30.glGetProgramInfoLog(prog))
        GLES30.glDeleteProgram(prog)
        return 0
    }
    return prog
}
