package redegs.engine.graphics.system.render;

import java.util.List;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.lights.PointLightSource;

import static org.lwjgl.opengl.GL11.*;

public class RenderPass {
    protected String name;
    protected Boolean enabled = true;

    public RenderPass(RenderContext render_context) {}
    public void Execute(RenderContext render_context) {
        if (!enabled) return;
    }

    protected void DrawGeometry(RenderContext render_context, Shader shader) {
        for (Model model : render_context.models) {
            model.Draw(shader);
        }
    }
    /** Size of the lights[] array in the lighting shader. */
    public static final int MAX_LIGHTS = 16;
    private static final String[] LIGHT_NAMES = new String[MAX_LIGHTS];
    static {
        for (int i = 0; i < MAX_LIGHTS; i++) LIGHT_NAMES[i] = "lights[" + i + "]";
    }
    private final org.joml.Vector3f[] axes = {new org.joml.Vector3f(), new org.joml.Vector3f(), new org.joml.Vector3f()};

    protected void UploadLights(RenderContext render_context, Shader shader) {
        List<PointLightSource> lights = render_context.lights;
        if (lights.size() > MAX_LIGHTS && render_context.camera != null) {
            // More lights than the shader holds: keep the ones nearest the camera (by the edge of their reach).
            org.joml.Vector3f eye = render_context.camera.getPosition();
            lights = new java.util.ArrayList<>(lights);
            lights.sort(java.util.Comparator.comparingDouble(l -> l.position.distance(eye) - l.reach()));
        }
        int count = Math.min(lights.size(), MAX_LIGHTS);
        shader.setUniform1i("light_count", count);
        for (int i = 0; i < count; i++) {
            PointLightSource light = lights.get(i);
            String name = LIGHT_NAMES[i];

            shader.setUniform3f(name + ".position" , light.position);
            shader.setUniform3f(name + ".color", light.color);
            shader.setUniform1f(name + ".radius", light.radius);
            shader.setUniform1f(name + ".intensity", light.intensity);
            shader.setUniform1i(name + ".shadowIndex", render_context.pointShadowLights.indexOf(light));
            shader.setUniform1f(name + ".reach", light.reach());
            if (light instanceof redegs.engine.graphics.lights.AreaLightSource area) {
                area.worldAxes(axes);
                shader.setUniform1i(name + ".shape", area.shaderShape());
                shader.setUniform3f(name + ".axisX", axes[0]);
                shader.setUniform3f(name + ".axisY", axes[1]);
                shader.setUniform3f(name + ".axisZ", axes[2]);
                shader.setUniform3f(name + ".halfSize", area.shaderHalfSize());
                shader.setUniform1f(name + ".sizeRadius", area.equivalentRadius());
                shader.setUniform1f(name + ".shadowSoftRadius", area.shadowSoftRadius());
                shader.setUniform1i(name + ".twoSided", area.twoSided ? 1 : 0);
            } else {
                shader.setUniform1i(name + ".shape", 0);
                shader.setUniform1f(name + ".shadowSoftRadius", 0f);
            }
        }
        UploadDirectionalLight(render_context, shader);
    }

    protected void UploadDirectionalLight(RenderContext render_context, Shader shader) {
        if (render_context.dir_light != null) {
            shader.setUniform3f("dir_light.direction", render_context.dir_light.direction);
            shader.setUniform3f("dir_light.ambient", render_context.dir_light.ambient);
            shader.setUniform3f("dir_light.diffuse", render_context.dir_light.diffuse);
            shader.setUniform3f("dir_light.specular", render_context.dir_light.specular);
        } else {
            // No sun: GL keeps a program's last uniform values, so zero them explicitly.
            org.joml.Vector3f zero = new org.joml.Vector3f();
            shader.setUniform3f("dir_light.direction", new org.joml.Vector3f(0f, -1f, 0f));
            shader.setUniform3f("dir_light.ambient", zero);
            shader.setUniform3f("dir_light.diffuse", zero);
            shader.setUniform3f("dir_light.specular", zero);
        }
    }

    protected void Clear() {
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT); // clear the framebuffer
        glClearColor(0.1f, 0.1f, 0.1f, 0.0f);

    }

    protected void setEnabled(Boolean val) {
        this.enabled = val;
    }
}
