package com.edjo.reminder

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Edjo's head as a real 3D model, drawn with plain OpenGL ES 2.0 — no engine, no native
 * libraries, so the APK stays small and a 1 GB phone can still run it. The head is built from
 * primitives (a rounded box for the shell, a box for the visor, spheres for the eyes, a
 * capsule for the mouth, cylinders for the ears and the antenna) and each part has its own
 * transform, so the same rig values that drive the 2D robot drive this one too.
 *
 * If the phone cannot create a GL context, the caller keeps the 2D robot: this view never
 * leaves an empty hole.
 */
class EdjoHeadView(context: Context) : GLSurfaceView(context) {

    /** Called on the GL thread when the context could not be created. */
    var onGlUnavailable: (() -> Unit)? = null
    private val renderer = HeadRenderer { onGlUnavailable?.invoke() }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /** Pushes a pose and asks for one frame. Cheap enough to call every animation tick. */
    fun update(pose: RobotPose) {
        renderer.pose = pose
        requestRender()
    }

    private class HeadRenderer(private val onFail: () -> Unit) : Renderer {
        @Volatile var pose: RobotPose = RobotPose()

        private var program = 0
        private var aPos = 0
        private var aNormal = 0
        private var uMvp = 0
        private var uModel = 0
        private var uColor = 0
        private var uLight = 0
        private var uGlow = 0

        private lateinit var box: Mesh
        private lateinit var sphere: Mesh
        private lateinit var cylinder: Mesh

        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val model = FloatArray(16)
        private val mvp = FloatArray(16)
        private val tmp = FloatArray(16)

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (program == 0) {
                onFail()
                return
            }
            aPos = GLES20.glGetAttribLocation(program, "aPos")
            aNormal = GLES20.glGetAttribLocation(program, "aNormal")
            uMvp = GLES20.glGetUniformLocation(program, "uMvp")
            uModel = GLES20.glGetUniformLocation(program, "uModel")
            uColor = GLES20.glGetUniformLocation(program, "uColor")
            uLight = GLES20.glGetUniformLocation(program, "uLight")
            uGlow = GLES20.glGetUniformLocation(program, "uGlow")

            box = Mesh.box(1f, 1f, 1f)
            sphere = Mesh.sphere(1f, 20, 14)
            cylinder = Mesh.cylinder(1f, 1f, 18)

            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            val ratio = if (height == 0) 1f else width.toFloat() / height.toFloat()
            Matrix.perspectiveM(proj, 0, 32f, ratio, 0.5f, 60f)
            Matrix.setLookAtM(view, 0, 0f, 0f, 7.2f, 0f, 0f, 0f, 0f, 1f, 0f)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            if (program == 0) return
            GLES20.glUseProgram(program)
            GLES20.glUniform3f(uLight, 0.35f, 0.75f, 0.6f)

            val p = pose
            // the whole head leans with the rig tilt, and looks slightly with the eyes
            Matrix.setIdentityM(model, 0)
            Matrix.rotateM(model, 0, p.headTilt * 1.6f, 0f, 1f, 0f)
            Matrix.rotateM(model, 0, p.lookY * -4f, 1f, 0f, 0f)

            // shell: a rounded box built from a box plus a bevel sphere would be heavy, so the
            // box is scaled and the corners are hidden by the visor and ears
            drawPart(box, scale(2.35f, 2.0f, 1.15f), WHITE, glow = 0f)

            // visor
            push(scale(1.65f, 1.35f, 0.42f), translateZ(0.62f)) {
                drawPart(box, it, VISOR, glow = 0f)
            }

            // eyes: two spheres, flattened vertically when blinking
            val eyeSquash = 0.14f + 0.86f * p.eyeOpen.coerceIn(0f, 1f)
            listOf(-0.44f, 0.44f).forEach { x ->
                push(scale(0.30f, 0.30f * eyeSquash, 0.16f), translateX(x) then translateZ(0.86f)) {
                    drawPart(sphere, it, WHITE, glow = 0f)
                }
            }

            // mouth: a capsule that opens and closes
            val mouthH = 0.08f + 0.26f * p.mouthOpen
            push(scale(0.42f, mouthH, 0.14f), translateY(-0.46f) then translateZ(0.86f)) {
                drawPart(sphere, it, WHITE, glow = 0f)
            }

            // ears
            listOf(-1.28f, 1.28f).forEach { x ->
                push(scale(0.22f, 0.55f, 0.5f), translateX(x)) {
                    drawPart(cylinder, it, VIOLET, glow = 0f)
                }
            }

            // antenna: stem + gold tip that glows when Edjo is excited
            push(scale(0.07f, 0.55f, 0.07f), translateY(1.28f)) {
                drawPart(cylinder, it, VIOLET, glow = 0f)
            }
            push(scale(0.19f, 0.19f, 0.19f), translateY(1.72f)) {
                drawPart(sphere, it, GOLD, glow = 0.25f + 0.75f * p.antennaGlow)
            }
        }

        private fun push(scaleM: FloatArray, translateM: FloatArray, block: (FloatArray) -> Unit) {
            val saved = model.copyOf()
            Matrix.multiplyMM(tmp, 0, model, 0, translateM, 0)
            Matrix.multiplyMM(model, 0, tmp, 0, scaleM, 0)
            block(model.copyOf())
            System.arraycopy(saved, 0, model, 0, 16)
        }

        private fun drawPart(mesh: Mesh, transform: FloatArray, color: FloatArray, glow: Float) {
            Matrix.multiplyMM(tmp, 0, view, 0, transform, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, transform, 0)
            GLES20.glUniform3f(uColor, color[0], color[1], color[2])
            GLES20.glUniform1f(uGlow, glow)
            mesh.draw(aPos, aNormal)
        }

        private fun scale(x: Float, y: Float, z: Float) = FloatArray(16).also {
            Matrix.setIdentityM(it, 0); Matrix.scaleM(it, 0, x, y, z)
        }

        private fun translateX(x: Float) = FloatArray(16).also {
            Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, x, 0f, 0f)
        }

        private fun translateY(y: Float) = FloatArray(16).also {
            Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, y, 0f)
        }

        private fun translateZ(z: Float) = FloatArray(16).also {
            Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, 0f, z)
        }

        private infix fun FloatArray.then(other: FloatArray): FloatArray {
            val out = FloatArray(16)
            Matrix.multiplyMM(out, 0, this, 0, other, 0)
            return out
        }

        private fun buildProgram(vs: String, fs: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs) ?: return 0
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs) ?: return 0
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            return if (ok[0] == 1) p else 0
        }

        private fun compile(type: Int, src: String): Int? {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
            return if (ok[0] == 1) sh else null
        }
    }

    /** A tiny mesh: interleaved position + normal, drawn as triangles. */
    private class Mesh(private val data: FloatBuffer, private val count: Int) {
        fun draw(aPos: Int, aNormal: Int) {
            data.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, data)
            data.position(3)
            GLES20.glEnableVertexAttribArray(aNormal)
            GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, 24, data)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aNormal)
        }

        companion object {
            private fun buffer(values: FloatArray): FloatBuffer =
                ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                    put(values); position(0)
                }

            fun box(w: Float, h: Float, d: Float): Mesh {
                val x = w / 2f; val y = h / 2f; val z = d / 2f
                val faces = listOf(
                    floatArrayOf(0f, 0f, 1f) to arrayOf(floatArrayOf(-x, -y, z), floatArrayOf(x, -y, z), floatArrayOf(x, y, z), floatArrayOf(-x, -y, z), floatArrayOf(x, y, z), floatArrayOf(-x, y, z)),
                    floatArrayOf(0f, 0f, -1f) to arrayOf(floatArrayOf(x, -y, -z), floatArrayOf(-x, -y, -z), floatArrayOf(-x, y, -z), floatArrayOf(x, -y, -z), floatArrayOf(-x, y, -z), floatArrayOf(x, y, -z)),
                    floatArrayOf(0f, 1f, 0f) to arrayOf(floatArrayOf(-x, y, z), floatArrayOf(x, y, z), floatArrayOf(x, y, -z), floatArrayOf(-x, y, z), floatArrayOf(x, y, -z), floatArrayOf(-x, y, -z)),
                    floatArrayOf(0f, -1f, 0f) to arrayOf(floatArrayOf(-x, -y, -z), floatArrayOf(x, -y, -z), floatArrayOf(x, -y, z), floatArrayOf(-x, -y, -z), floatArrayOf(x, -y, z), floatArrayOf(-x, -y, z)),
                    floatArrayOf(1f, 0f, 0f) to arrayOf(floatArrayOf(x, -y, z), floatArrayOf(x, -y, -z), floatArrayOf(x, y, -z), floatArrayOf(x, -y, z), floatArrayOf(x, y, -z), floatArrayOf(x, y, z)),
                    floatArrayOf(-1f, 0f, 0f) to arrayOf(floatArrayOf(-x, -y, -z), floatArrayOf(-x, -y, z), floatArrayOf(-x, y, z), floatArrayOf(-x, -y, -z), floatArrayOf(-x, y, z), floatArrayOf(-x, y, -z))
                )
                val out = ArrayList<Float>()
                faces.forEach { (n, verts) ->
                    verts.forEach { v -> out.add(v[0]); out.add(v[1]); out.add(v[2]); out.add(n[0]); out.add(n[1]); out.add(n[2]) }
                }
                val arr = out.toFloatArray()
                return Mesh(buffer(arr), arr.size / 6)
            }

            fun sphere(r: Float, rings: Int, segments: Int): Mesh {
                val out = ArrayList<Float>()
                var i = 0
                while (i < rings) {
                    val phi0 = Math.PI * i / rings
                    val phi1 = Math.PI * (i + 1) / rings
                    var j = 0
                    while (j < segments) {
                        val th0 = 2 * Math.PI * j / segments
                        val th1 = 2 * Math.PI * (j + 1) / segments
                        fun p(phi: Double, th: Double): FloatArray {
                            val nx = (Math.sin(phi) * Math.cos(th)).toFloat()
                            val ny = Math.cos(phi).toFloat()
                            val nz = (Math.sin(phi) * Math.sin(th)).toFloat()
                            return floatArrayOf(nx * r, ny * r, nz * r, nx, ny, nz)
                        }
                        val a = p(phi0, th0); val b = p(phi1, th0); val c = p(phi1, th1)
                        val d = p(phi0, th0); val e = p(phi1, th1); val f = p(phi0, th1)
                        listOf(a, b, c, d, e, f).forEach { out.addAll(it.toList()) }
                        j++
                    }
                    i++
                }
                val arr = out.toFloatArray()
                return Mesh(buffer(arr), arr.size / 6)
            }

            fun cylinder(r: Float, h: Float, segments: Int): Mesh {
                val out = ArrayList<Float>()
                val half = h / 2f
                var j = 0
                while (j < segments) {
                    val t0 = 2 * Math.PI * j / segments
                    val t1 = 2 * Math.PI * (j + 1) / segments
                    val x0 = (Math.cos(t0) * r).toFloat(); val z0 = (Math.sin(t0) * r).toFloat()
                    val x1 = (Math.cos(t1) * r).toFloat(); val z1 = (Math.sin(t1) * r).toFloat()
                    val n0 = floatArrayOf(Math.cos(t0).toFloat(), 0f, Math.sin(t0).toFloat())
                    val n1 = floatArrayOf(Math.cos(t1).toFloat(), 0f, Math.sin(t1).toFloat())
                    listOf(
                        floatArrayOf(x0, -half, z0) + n0,
                        floatArrayOf(x1, -half, z1) + n1,
                        floatArrayOf(x1, half, z1) + n1,
                        floatArrayOf(x0, -half, z0) + n0,
                        floatArrayOf(x1, half, z1) + n1,
                        floatArrayOf(x0, half, z0) + n0
                    ).forEach { out.addAll(it.toList()) }
                    j++
                }
                val arr = out.toFloatArray()
                return Mesh(buffer(arr), arr.size / 6)
            }
        }
    }

    companion object {
        private val WHITE = floatArrayOf(0.949f, 0.957f, 1f)
        private val VISOR = floatArrayOf(0.06f, 0.06f, 0.12f)
        private val VIOLET = floatArrayOf(0.43f, 0.29f, 1f)
        private val GOLD = floatArrayOf(0.94f, 0.78f, 0.43f)

        private const val VERTEX_SHADER = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            varying vec3 vNormal;
            varying vec3 vWorld;
            void main() {
                vNormal = normalize(mat3(uModel) * aNormal);
                vWorld = vec3(uModel * vec4(aPos, 1.0));
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec3 uColor;
            uniform vec3 uLight;
            uniform float uGlow;
            varying vec3 vNormal;
            varying vec3 vWorld;
            void main() {
                vec3 n = normalize(vNormal);
                float diff = max(dot(n, normalize(uLight)), 0.0);
                float rim = pow(1.0 - max(dot(n, vec3(0.0, 0.0, 1.0)), 0.0), 2.0);
                vec3 color = uColor * (0.35 + 0.75 * diff) + uGlow * vec3(1.0, 0.85, 0.45) * rim * 0.9;
                gl_FragColor = vec4(color, 1.0);
            }
        """
    }
}
