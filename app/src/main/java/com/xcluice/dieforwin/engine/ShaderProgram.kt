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

            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vWorldPos = world.xyz;
                vNormal = normalize(mat3(uModel) * aNorm);
                vColor = aCol;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            #version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vNormal;
            in vec3 vColor;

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

            void main() {
                vec3 N = normalize(vNormal);
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 sunDir = normalize(vec3(0.58, 0.74, 0.35));
                vec3 fillDir = normalize(vec3(-0.65, 0.35, -0.55));

                vec3 albedo = vColor * uTint;

                float nDotL = max(dot(N, sunDir), 0.0);
                vec3 keyLight = vec3(1.18, 1.12, 1.02) * nDotL;

                float hemi = N.y * 0.5 + 0.5;
                vec3 skyFill = mix(vec3(0.18, 0.19, 0.20), vec3(0.42, 0.48, 0.56), hemi) * 0.65;
                float backN = max(dot(N, fillDir), 0.0);
                vec3 backLight = vec3(0.28, 0.34, 0.42) * backN * 0.45;

                vec3 H = normalize(sunDir + V);
                float spec = pow(max(dot(N, H), 0.0), 28.0) * 0.24;
                float rim = pow(1.0 - max(dot(N, V), 0.0), 3.2) * 0.22;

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
