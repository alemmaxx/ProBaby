package com.probaby.app;

import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import java.nio.FloatBuffer;
import org.webrtc.GlShader;
import org.webrtc.GlUtil;
import org.webrtc.RendererCommon;

/* Draws the video with two extras, both done by the graphics chip: a dark room is made brighter, and pinch to zoom */
public final class NightDrawer implements RendererCommon.GlDrawer {
    /** 0 = as it is, 1 = as bright as possible */
    public volatile float lift = 0;
    /** light from behind: 0 = as it is, 1 = shadows are opened up, the window stays as it is */
    public volatile float back = 0;
    /** zoom, and the middle of what is shown (0..1, from the top left) */
    public volatile float zoom = 1, cx = 0.5f, cy = 0.5f;

    private static final String VERTEX = "varying vec2 tc;\nattribute vec4 in_pos;\nattribute vec4 in_tc;\nuniform mat4 tex_mat;\nuniform vec3 view;\n"
        + "void main() { gl_Position = in_pos; tc = (tex_mat * vec4((in_tc.xy - 0.5) / view.z + view.xy, 0.0, 1.0)).xy; }\n";
    private static final String BODY = "uniform float lift;\nuniform float back;\nvoid main() {\n  vec3 c = pick(tc);\n"
        + "  float y = max(dot(c, vec3(0.299, 0.587, 0.114)), 0.004);\n"
        + "  float k = min(pow(y, 1.0 - 0.5 * lift) / y, 1.0 + 3.5 * lift);\n"          // dark parts get the most, bright parts stay
        + "  k *= 1.0 + 1.1 * back * (1.0 - smoothstep(0.05, 0.55, y));\n"
        + "  vec3 b = clamp(c * k, 0.0, 1.0);\n  float g = dot(b, vec3(0.299, 0.587, 0.114));\n"
        + "  gl_FragColor = vec4(mix(b, vec3(g), 0.35 * lift * (1.0 - smoothstep(0.0, 0.25, y))), 1.0);\n}\n";   // coloured grain in the dark is toned down
    private static final String YUV = "uniform sampler2D y_tex;\nuniform sampler2D u_tex;\nuniform sampler2D v_tex;\nvec3 pick(vec2 p) {\n"
        + "  float y = texture2D(y_tex, p).r * 1.16438;\n  float u = texture2D(u_tex, p).r;\n  float v = texture2D(v_tex, p).r;\n"
        + "  return clamp(vec3(y + 1.59603 * v - 0.874202, y - 0.391762 * u - 0.812968 * v + 0.531668, y + 2.01723 * u - 1.08563), 0.0, 1.0);\n}\n";
    private static final FloatBuffer POS = GlUtil.createFloatBuffer(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}), TC = GlUtil.createFloatBuffer(new float[]{0, 0, 1, 0, 0, 1, 1, 1});
    private int kind = -1; private GlShader sh;

    static String fragment(int kind) {
        String head = "precision mediump float;\nvarying vec2 tc;\n";
        if (kind == 2) return head + YUV + BODY;
        return (kind == 0 ? "#extension GL_OES_EGL_image_external : require\n" : "") + head + "uniform " + (kind == 0 ? "samplerExternalOES" : "sampler2D") + " tex;\nvec3 pick(vec2 p) { return texture2D(tex, p).rgb; }\n" + BODY;
    }
    private void draw(int k, float[] m, int x, int y, int w, int h) {
        if (k != kind) {
            if (sh != null) sh.release();
            sh = new GlShader(VERTEX, fragment(k)); kind = k; sh.useProgram();
            if (k == 2) { GLES20.glUniform1i(sh.getUniformLocation("y_tex"), 0); GLES20.glUniform1i(sh.getUniformLocation("u_tex"), 1); GLES20.glUniform1i(sh.getUniformLocation("v_tex"), 2); }
            else GLES20.glUniform1i(sh.getUniformLocation("tex"), 0);
        }
        sh.useProgram(); sh.setVertexAttribArray("in_pos", 2, POS); sh.setVertexAttribArray("in_tc", 2, TC);
        GLES20.glUniformMatrix4fv(sh.getUniformLocation("tex_mat"), 1, false, m, 0);
        GLES20.glUniform3f(sh.getUniformLocation("view"), cx, 1 - cy, Math.max(1, zoom)); GLES20.glUniform1f(sh.getUniformLocation("lift"), lift); GLES20.glUniform1f(sh.getUniformLocation("back"), back);
        GLES20.glViewport(x, y, w, h); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }
    @Override public void drawOes(int t, float[] m, int fw, int fh, int x, int y, int w, int h) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t); draw(0, m, x, y, w, h); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0); }
    @Override public void drawRgb(int t, float[] m, int fw, int fh, int x, int y, int w, int h) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t); draw(1, m, x, y, w, h); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0); }
    @Override public void drawYuv(int[] t, float[] m, int fw, int fh, int x, int y, int w, int h) {
        for (int i = 0; i < 3; i++) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[i]); }
        draw(2, m, x, y, w, h);
        for (int i = 0; i < 3; i++) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0); } }
    @Override public void release() { if (sh != null) sh.release(); sh = null; kind = -1; }
}
