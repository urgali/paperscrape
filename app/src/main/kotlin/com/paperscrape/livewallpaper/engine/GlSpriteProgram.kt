package com.paperscrape.livewallpaper.engine

import android.opengl.GLES20

/**
 * The shader program the GPU backend draws with, in two variants: plain, and with the paper grain.
 *
 * One program covers both textured sprites and flat geometry, because a flat fill is a textured
 * quad sampling a 1x1 opaque white texture. That collapses what would otherwise be two programs and
 * two vertex streams into one, which means a batch is flushed only when the *texture* changes or
 * the vertex buffer fills — never because a solid shape happened to sit between two sprites.
 *
 * ## Colour semantics
 *
 * The per-vertex colour carries the runtime tint in `rgb` and the blit alpha in `a`, and the
 * fragment shader combines them as
 *
 * ```
 * gl_FragColor = vec4(tex.rgb * v_Color.rgb, tex.a * step(0.0, v_Color.a)) * abs(v_Color.a)
 * ```
 *
 * and, for a positive vertex alpha (a negative one is an additive layer, see the shader), that is
 * exactly what `PorterDuffColorFilter(tint, MULTIPLY)` followed by `paint.alpha` produces on the
 * `Canvas` backend: the tint multiplies the sprite's own colour, the sprite's own alpha is
 * kept, and the blit alpha scales the result. Baked-in shading therefore survives the tint here for
 * the same reason it does there, and white remains the identity tint.
 *
 * ## Premultiplied alpha
 *
 * `BitmapFactory` decodes into premultiplied `ARGB_8888` and `GLUtils.texImage2D` uploads those
 * bytes unchanged, so `tex` arrives premultiplied. Multiplying it by an unpremultiplied tint and
 * then by the blit alpha keeps the result premultiplied, which is why the blend function is
 * `GL_ONE, GL_ONE_MINUS_SRC_ALPHA` rather than the more familiar `GL_SRC_ALPHA` pair. Mixing the two
 * conventions is the classic cause of dark fringes around every soft sprite edge, so both halves of
 * this pairing have to move together.
 *
 * ## The paper
 *
 * Built [withPaper], the same program lays the crumpled paper ([PaperGrain]) over what it writes: a second texture,
 * the tile, on unit 1, read at the pixel's place on the street. [GlSceneTarget] holds one program of each kind and
 * draws with the one the user's switch asks for, so with the paper off the graphics chip does no sum for it.
 */
internal class GlSpriteProgram(private val withPaper: Boolean = false) {

    private var programHandle = 0

    private var mvpHandle = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private var colorHandle = 0
    private var textureHandle = 0
    private var paperTextureHandle = -1
    private var paperPlaceHandle = -1
    private var paperMapHandle = -1
    private var paperStrengthHandle = -1

    /** True once [compile] has produced a usable program in the current context. */
    val isReady: Boolean get() = programHandle != 0

    fun compile(): Boolean {
        release()
        val vertex = loadShader(GLES20.GL_VERTEX_SHADER, if (withPaper) PAPER_VERTEX_SOURCE else VERTEX_SOURCE)
        if (vertex == 0) return false
        val fragment = loadShader(GLES20.GL_FRAGMENT_SHADER, if (withPaper) PAPER_FRAGMENT_SOURCE else FRAGMENT_SOURCE)
        if (fragment == 0) {
            GLES20.glDeleteShader(vertex)
            return false
        }
        val program = GLES20.glCreateProgram()
        if (program == 0) {
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            return false
        }
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        // The shaders are attached, so deleting them now only drops this reference; the linked
        // program keeps its own until it is itself deleted.
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        if (status[0] == 0) {
            GLES20.glDeleteProgram(program)
            return false
        }
        programHandle = program
        mvpHandle = GLES20.glGetUniformLocation(program, "u_MvpMatrix")
        textureHandle = GLES20.glGetUniformLocation(program, "u_Texture")
        positionHandle = GLES20.glGetAttribLocation(program, "a_Position")
        texCoordHandle = GLES20.glGetAttribLocation(program, "a_TexCoord")
        colorHandle = GLES20.glGetAttribLocation(program, "a_Color")
        if (withPaper) {
            paperTextureHandle = GLES20.glGetUniformLocation(program, "u_PaperTex")
            paperPlaceHandle = GLES20.glGetUniformLocation(program, "u_PaperPlace")
            paperMapHandle = GLES20.glGetUniformLocation(program, "u_PaperMap")
            paperStrengthHandle = GLES20.glGetUniformLocation(program, "u_PaperStrength")
        }
        return true
    }

    fun use() {
        GLES20.glUseProgram(programHandle)
        GLES20.glUniform1i(textureHandle, 0)
        if (withPaper) {
            GLES20.glUniform1i(paperTextureHandle, 1)
            val m = PaperGrain.glMap
            GLES20.glUniform4f(paperMapHandle, m[0], m[1], m[2], m[3])
            GLES20.glUniform1f(paperStrengthHandle, PaperGrain.STRENGTH)
        }
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glEnableVertexAttribArray(texCoordHandle)
        GLES20.glEnableVertexAttribArray(colorHandle)
    }

    fun setMvpMatrix(matrix: FloatArray) {
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, matrix, 0)
    }

    /** Built [withPaper]: the street's shift this frame (px), so the paper's tile moves with the houses. */
    fun setPaperShift(shift: Float) {
        if (paperPlaceHandle >= 0) GLES20.glUniform2f(paperPlaceHandle, shift, 1f / PaperGrain.TILE_PIXELS)
    }

    /**
     * Points the three attributes at the interleaved client-side vertex buffer.
     *
     * Client-side arrays rather than a VBO: every batch is copied twice, from [GlSceneTarget]'s `FloatArray`
     * into this direct buffer and then by the driver at the draw call, and a VBO, rewritten every frame
     * through `glBufferSubData` from the same direct buffer, would copy it twice too. ES 2.0 accepts a
     * `Buffer` here directly.
     */
    fun bindVertexData(buffer: java.nio.FloatBuffer) {
        val stride = FLOATS_PER_VERTEX * BYTES_PER_FLOAT
        buffer.position(0)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(2)
        GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(4)
        GLES20.glVertexAttribPointer(colorHandle, 4, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(0)
    }

    fun release() {
        if (programHandle != 0) {
            GLES20.glDeleteProgram(programHandle)
            programHandle = 0
        }
    }

    /** Forgets the handle without a GL call, for use after the context is already gone. */
    fun invalidate() {
        programHandle = 0
    }

    private fun loadShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        /** x, y, u, v, r, g, b, a. */
        const val FLOATS_PER_VERTEX = 8
        const val BYTES_PER_FLOAT = 4

        private const val VERTEX_SOURCE = """
            uniform mat4 u_MvpMatrix;
            attribute vec2 a_Position;
            attribute vec2 a_TexCoord;
            attribute vec4 a_Color;
            varying vec2 v_TexCoord;
            varying vec4 v_Color;
            void main() {
                v_TexCoord = a_TexCoord;
                v_Color = a_Color;
                gl_Position = u_MvpMatrix * vec4(a_Position, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SOURCE = """
            precision mediump float;
            uniform sampler2D u_Texture;
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            varying highp vec2 v_TexCoord; // GlTextureAtlas.TALL_HEIGHT says why
            #else
            varying vec2 v_TexCoord;
            #endif
            varying vec4 v_Color;
            void main() {
                vec4 tex = texture2D(u_Texture, v_TexCoord);
                // **A negative vertex alpha means "add me".** `abs` puts the scale back and `step`
                // zeroes the outgoing alpha, and under `GL_ONE, GL_ONE_MINUS_SRC_ALPHA` an output
                // with zero alpha is summed into the frame instead of laid over it -- which is what
                // a person's region masks need (see `SceneCanvas.drawSprite`).
                //
                // Carried in the sign rather than in a ninth float so that **the vertex format, the
                // batch and the count of draw calls stay exactly what they are**: one layer more
                // costs a quad -- four vertices, six indices -- in the same batch and no draw call
                // at all. A new attribute would give the same call count but widen every vertex in
                // the scene by 12.5%, and a second blend state would end the batch at every layer.
                // The price is that this sign has to be read together with
                // `GlSceneTarget.drawSprite`, which is why both ends say so.
                float cover = step(0.0, v_Color.a);
                gl_FragColor = vec4(tex.rgb * v_Color.rgb, tex.a * cover) * abs(v_Color.a);
            }
        """

        /** [VERTEX_SOURCE] plus each corner's place on the paper's tile: (x − the street's shift, y) / 240 px. */
        private const val PAPER_VERTEX_SOURCE = """
            uniform mat4 u_MvpMatrix;
            uniform vec2 u_PaperPlace;
            attribute vec2 a_Position;
            attribute vec2 a_TexCoord;
            attribute vec4 a_Color;
            varying vec2 v_TexCoord;
            varying vec4 v_Color;
            varying highp vec2 v_PaperTile;
            void main() {
                v_TexCoord = a_TexCoord;
                v_Color = a_Color;
                v_PaperTile = vec2(a_Position.x - u_PaperPlace.x, a_Position.y) * u_PaperPlace.y;
                gl_Position = u_MvpMatrix * vec4(a_Position, 0.0, 1.0);
            }
        """

        /**
         * [FRAGMENT_SOURCE] with the paper laid as an overlay on what it writes ([PaperGrain]): the colour taken out of
         * the texture's premultiplied alpha, moved by the tile's value at this pixel, multiplied back. Not on an "add
         * me" layer (its alpha negative: `cover` is 0 there), which only adds light to what is under it.
         */
        private const val PAPER_FRAGMENT_SOURCE = """
            precision mediump float;
            uniform sampler2D u_Texture;
            uniform sampler2D u_PaperTex;
            uniform vec4 u_PaperMap;
            uniform float u_PaperStrength;
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            varying highp vec2 v_TexCoord; // GlTextureAtlas.TALL_HEIGHT says why
            #else
            varying vec2 v_TexCoord;
            #endif
            varying vec4 v_Color;
            varying highp vec2 v_PaperTile;
            void main() {
                vec4 tex = texture2D(u_Texture, v_TexCoord);
                float cover = step(0.0, v_Color.a);
                float a = max(tex.a, 0.0001);
                vec3 col = tex.rgb * v_Color.rgb / a;
                float n = (texture2D(u_PaperTex, fract(v_PaperTile) * u_PaperMap.x + u_PaperMap.y).r * u_PaperMap.z
                    + u_PaperMap.w) * u_PaperStrength * cover;
                vec3 lo = col * (1.0 + 2.0 * n);
                vec3 hi = col + 2.0 * n * (1.0 - col);
                col = mix(lo, hi, step(0.5, col));
                gl_FragColor = vec4(col * tex.a, tex.a * cover) * abs(v_Color.a);
            }
        """
    }
}
