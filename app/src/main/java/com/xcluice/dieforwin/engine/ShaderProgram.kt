package com.xcluice.dieforwin.engine

import android.opengl.GLES30
import android.util.Log

class LitShader {
    val programId: Int
    val uMvp: Int
    val uModel: Int
    val uCamPos: Int
    val uTint: Int
    val uFlash: Int
    val uFogColor: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            layout(location = 2) in vec3 aCol;

            uniform mat4 uMvp;
            uniform mat4 uModel;

            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec3 vColor;
            out vec3 vObjPos;
            flat out float vMat;

            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vWorldPos = world.xyz;
                vNormal = normalize(mat3(uModel) * aNorm);
                // Material id is packed into the red channel as r + 2 * id.
                vMat = floor(aCol.r * 0.5);
                vColor = vec3(aCol.r - 2.0 * vMat, aCol.g, aCol.b);
                vObjPos = aPos;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vNormal;
            in vec3 vColor;
            in vec3 vObjPos;
            flat in float vMat;

            uniform vec3 uCamPos;
            uniform vec3 uTint;
            uniform float uFlash;
            uniform vec3 uFogColor;

            out vec4 fragColor;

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
                return base;
            }

            void main() {
                vec3 N = normalize(vNormal);
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 sunDir = normalize(vec3(0.58, 0.74, 0.35));
                vec3 fillDir = normalize(vec3(-0.65, 0.35, -0.55));

                vec3 albedo = surface(vColor, vWorldPos, N) * uTint;

                float nDotL = max(dot(N, sunDir), 0.0);
                vec3 keyLight = vec3(1.18, 1.12, 1.02) * nDotL;

                float hemi = N.y * 0.5 + 0.5;
                vec3 skyFill = mix(vec3(0.18, 0.19, 0.20), vec3(0.42, 0.48, 0.56), hemi) * 0.65;
                float backN = max(dot(N, fillDir), 0.0);
                vec3 backLight = vec3(0.28, 0.34, 0.42) * backN * 0.45;

                vec3 H = normalize(sunDir + V);
                float spec = pow(max(dot(N, H), 0.0), 28.0) * (vMat == 4.0 || vMat == 7.0 ? 0.20 : 0.07);
                float rim = pow(1.0 - max(dot(N, V), 0.0), 3.2) * 0.12;

                float contactAo = smoothstep(-2.8, 0.6, vWorldPos.y) * 0.12 + 0.88;

                vec3 lit = albedo * (keyLight + skyFill + backLight) * contactAo
                         + vec3(0.95, 0.90, 0.82) * spec
                         + vec3(0.75, 0.80, 0.88) * rim;

                lit = mix(lit, vec3(1.35, 0.88, 0.52), clamp(uFlash, 0.0, 1.0));

                float dist = length(uCamPos - vWorldPos);
                float fogFactor = clamp((dist - 24.0) / 76.0, 0.0, 0.82);
                vec3 color = mix(lit, uFogColor, fogFactor);

                color = acesToneMap(color);
                fragColor = vec4(color, 1.0);
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uMvp = GLES30.glGetUniformLocation(programId, "uMvp")
        uModel = GLES30.glGetUniformLocation(programId, "uModel")
        uCamPos = GLES30.glGetUniformLocation(programId, "uCamPos")
        uTint = GLES30.glGetUniformLocation(programId, "uTint")
        uFlash = GLES30.glGetUniformLocation(programId, "uFlash")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
    }
}

/** Full-screen sky gradient drawn behind the arena. */
class SkyShader {
    val programId: Int
    val uHorizon: Int
    val uPitch: Int

    init {
        val vs = """
            #version 300 es
            precision highp float;
            out float vY;
            void main() {
                vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
                vY = p.y;
                gl_Position = vec4(p, 0.0, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;
            in float vY;
            uniform vec3 uHorizon;
            uniform float uPitch;
            out vec4 fragColor;
            void main() {
                float h = clamp(vY * 0.55 + uPitch * 0.9, 0.0, 1.0);
                vec3 zenith = uHorizon * vec3(0.58, 0.68, 0.86);
                fragColor = vec4(mix(uHorizon, zenith, h), 1.0);
            }
        """.trimIndent()

        programId = compileProgram(vs, fs)
        uHorizon = GLES30.glGetUniformLocation(programId, "uHorizon")
        uPitch = GLES30.glGetUniformLocation(programId, "uPitch")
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
