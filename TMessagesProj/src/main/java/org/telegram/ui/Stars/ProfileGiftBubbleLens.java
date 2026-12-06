package org.telegram.ui.Stars;

import android.graphics.Canvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

import androidx.annotation.RequiresApi;

@RequiresApi(33)
final class ProfileGiftBubbleLens {
    private static final String SHADER = """
            uniform shader backdrop;
            uniform float2 center;
            uniform float radius;
            uniform float2 pull;
            uniform float flow;

            half4 main(float2 pixel) {
                float2 delta = (pixel - center) / radius;
                float stretch = length(pull);
                float2 direction = pull / max(stretch, 0.001);
                float2 local = delta - pull * 0.4;
                float forward = dot(local, direction);
                float2 across = local - direction * forward;
                float2 shape = direction * (forward / (1.0 + 0.65 * stretch))
                        + across * (1.0 + 0.25 * stretch);
                float rho = min(length(shape), 1.0);
                float r2 = rho * rho;
                // The center magnifies. Further out, bend the scene into a narrow rim.
                float bend = -0.46 * (1.0 - r2) + 1.05 * r2 * r2;
                float2 sway = float2(sin(shape.y * 2.6 + flow), cos(shape.x * 2.3 - flow)) * 0.017;
                return backdrop.eval(pixel + (local * bend + sway) * radius);
            }
            """;

    private final RuntimeShader shader = new RuntimeShader(SHADER);

    void draw(Canvas canvas, RenderNode surface, RenderNode backdrop, float x, float y,
              float radius, float pullX, float pullY, float flow, float alpha) {
        final int left = (int) Math.floor(x - 3.2f * radius);
        final int top = (int) Math.floor(y - 3.2f * radius);
        final int right = (int) Math.ceil(x + 3.2f * radius);
        final int bottom = (int) Math.ceil(y + 3.2f * radius);
        surface.setPosition(left, top, right, bottom);
        final Canvas recording = surface.beginRecording(right - left, bottom - top);
        try {
            recording.translate(-left, -top);
            recording.drawRenderNode(backdrop);
        } finally {
            surface.endRecording();
        }
        shader.setFloatUniform("center", x - left, y - top);
        shader.setFloatUniform("radius", radius);
        shader.setFloatUniform("pull", pullX, pullY);
        shader.setFloatUniform("flow", flow);
        surface.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "backdrop"));
        surface.setAlpha(alpha);
        canvas.drawRenderNode(surface);
    }
}
