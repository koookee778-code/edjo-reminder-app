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
 * primitives (rounded boxes for the shell, the visor and the ears, flattened spheres for the
 * eyes, a chain of small spheres for the smile, a cylinder and a sphere for the antenna) and each part has its own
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
        private lateinit var shell: Mesh
        private lateinit var visor: Mesh
        private lateinit var ear: Mesh
        private lateinit var sphere: Mesh
        private lateinit var cylinder: Mesh

        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val model = FloatArray(16)
        private val mvp = FloatArray(16)
        private val tmp = FloatArray(16)
        private val MOUTH_SPHERES = 29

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
            shell = Mesh.roundedBox(1.1825f, 0.99f, 0.64f, 0.62f, 7)
            visor = Mesh.roundedBox(0.8573f, 0.6307f, 0.40f, 0.3744f, 7)
            ear = Mesh.roundedBox(0.1145f, 0.2613f, 0.09f, 0.088f, 7)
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

            // Numbers are the poster's own proportions, measured off the artwork (see
            // edjo-head-model.json): the poster head is 430 x 360 px, so 1 poster px = 0.0055
            // world units, and the poster head centre is (0,0). Parts that sit close to the
            // camera are magnified by the projection, so the visor and the eyes carry the
            // perspective-corrected numbers: they then project to their poster pixel size.

            // shell: 430 x 360 px, corners rounded 131 px (0.62 here: a rounded box cannot
            // carry a bigger radius than its smallest half extent)
            drawPart(shell, identity(), WHITE, glow = 0f)

            // visor: 348 x 256 px, corners rounded 76 px, front face at z = 0.75
            push(identity(), translateZ(0.35f)) {
                drawPart(visor, it, VISOR, glow = 0f)
            }

            // eyes: 89 px across, flat discs sitting on the visor's face
            val eyeSquash = 0.14f + 0.86f * p.eyeOpen.coerceIn(0f, 1f)
            listOf(-0.3997f, 0.3997f).forEach { x ->
                push(
                    scale(0.2182f, 0.2182f * eyeSquash, 0.035f),
                    translateX(x) then translateY(-0.0074f) then translateZ(0.78f)
                ) {
                    drawPart(sphere, it, WHITE, glow = 0f)
                }
            }

            // mouth: the poster's smile is an arc 18.7 px thick spanning 119 degrees. Drawn as a
            // chain of small spheres so it stays smooth without needing a torus primitive.
            val mouthRy = 0.0458f + 0.06f * p.mouthOpen
            var mi = 0
            while (mi < MOUTH_SPHERES) {
                val a = Math.toRadians(-59.5 + 119.0 * mi / (MOUTH_SPHERES - 1))
                val mx = (0.3783 * Math.sin(a)).toFloat()
                val my = (-0.2586 - 0.3783 * Math.cos(a)).toFloat()
                push(
                    scale(0.0458f, mouthRy, 0.0115f),
                    translateX(mx) then translateY(my) then translateZ(0.78f)
                ) {
                    drawPart(sphere, it, WHITE, glow = 0f)
                }
                mi++
            }

            // ears: 38 x 95 px pads. The poster shows them 14 px clear of the head (a shadow),
            // which in 3D reads as a floating part, so they run into the shell instead.
            listOf(-1.277f, 1.277f).forEach { x ->
                push(identity(), translateX(x) then translateY(-0.025f)) {
                    drawPart(ear, it, VIOLET, glow = 0f)
                }
            }

            // antenna: 34 px stem, 71 px ball
            push(scale(0.0935f, 0.283f, 0.0935f), translateY(1.1015f)) {
                drawPart(cylinder, it, VIOLET, glow = 0f)
            }
            push(scale(0.1955f, 0.1955f, 0.1955f), translateY(1.416f)) {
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

        private fun identity() = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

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

        private fun rotateZ(deg: Float) = FloatArray(16).also {
            Matrix.setIdentityM(it, 0); Matrix.rotateM(it, 0, deg, 0f, 0f, 1f)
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

            /** A box with rounded edges, from one mesh: the shell needs a soft silhouette. */
            fun roundedBox(hx: Float, hy: Float, hz: Float, radius: Float, seg: Int): Mesh {
                val out = ArrayList<Float>()
                val r = radius.coerceAtMost(minOf(hx, hy, hz) * 0.98f)
                val ix = hx - r; val iy = hy - r; val iz = hz - r

                fun emit(a: FloatArray, b: FloatArray, c: FloatArray) {
                    listOf(a, b, c).forEach { v ->
                        val px = v[0]; val py = v[1]; val pz = v[2]
                        val cx = px.coerceIn(-ix, ix)
                        val cy = py.coerceIn(-iy, iy)
                        val cz = pz.coerceIn(-iz, iz)
                        var dx = px - cx; var dy = py - cy; var dz = pz - cz
                        val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                        if (len > 0.00001f) { dx /= len; dy /= len; dz /= len } else { dy = 1f }
                        out.add(cx + dx * r); out.add(cy + dy * r); out.add(cz + dz * r)
                        out.add(dx); out.add(dy); out.add(dz)
                    }
                }

                val axes = listOf(
                    Triple(0, 1, 2), Triple(0, 2, 1),
                    Triple(1, 0, 2), Triple(1, 2, 0),
                    Triple(2, 0, 1), Triple(2, 1, 0)
                )
                axes.forEachIndexed { faceIdx, t ->
                    val a = t.first; val b = t.second; val c = t.third
                    val sign = if (faceIdx % 2 == 0) 1f else -1f
                    val half = floatArrayOf(hx, hy, hz)
                    for (i in 0 until seg) {
                        for (j in 0 until seg) {
                            fun point(u: Float, v: Float): FloatArray {
                                val p = FloatArray(3)
                                p[a] = sign * half[a]
                                p[b] = (-1f + 2f * u) * half[b]
                                p[c] = (-1f + 2f * v) * half[c]
                                return p
                            }
                            val u0 = i.toFloat() / seg; val u1 = (i + 1).toFloat() / seg
                            val v0 = j.toFloat() / seg; val v1 = (j + 1).toFloat() / seg
                            emit(point(u0, v0), point(u1, v0), point(u1, v1))
                            emit(point(u0, v0), point(u1, v1), point(u0, v1))
                        }
                    }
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
                // caps, so the ears and the antenna are not hollow tubes
                var k = 0
                while (k < segments) {
                    val t0 = 2 * Math.PI * k / segments
                    val t1 = 2 * Math.PI * (k + 1) / segments
                    val x0 = (Math.cos(t0) * r).toFloat(); val z0 = (Math.sin(t0) * r).toFloat()
                    val x1 = (Math.cos(t1) * r).toFloat(); val z1 = (Math.sin(t1) * r).toFloat()
                    listOf(
                        floatArrayOf(0f, half, 0f, 0f, 1f, 0f),
                        floatArrayOf(x0, half, z0, 0f, 1f, 0f),
                        floatArrayOf(x1, half, z1, 0f, 1f, 0f),
                        floatArrayOf(0f, -half, 0f, 0f, -1f, 0f),
                        floatArrayOf(x1, -half, z1, 0f, -1f, 0f),
                        floatArrayOf(x0, -half, z0, 0f, -1f, 0f)
                    ).forEach { out.addAll(it.toList()) }
                    k++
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
