package redegs.engine.graphics.passes;

import redegs.engine.graphics.system.render.Culling;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import redegs.Engine;
import redegs.engine.graphics.Material;
import redegs.engine.graphics.Mesh;
import redegs.engine.graphics.Model;
import redegs.engine.graphics.Texture;
import redegs.engine.graphics.Shader;
import redegs.engine.graphics.ShaderGlobals;
import redegs.engine.graphics.SurfaceShader;
import redegs.engine.graphics.buffers.UniformBuffer;
import redegs.engine.graphics.system.render.RenderContext;
import redegs.engine.graphics.system.render.RenderPass;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.lwjgl.opengl.GL11C.*;

public class GeometryPass extends RenderPass {
    Shader shader = new Shader(Shader.FragmentShader_geometry, Shader.VertexShader_geometry);

    UniformBuffer ubo;

    public GeometryPass(RenderContext render_context) {
        super(render_context);

        name = "GeometryPass";
        ubo = new UniformBuffer("CameraInfo", shader, 128, 0);
        updateCameraUniformBuffer(render_context);

    }

    @Override
    public void Execute(RenderContext render_context) {
        super.Execute(render_context);

        render_context.gbuffer.bind();
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
        glEnable(GL_STENCIL_TEST);

        updateCameraUniformBuffer(render_context);
        SurfaceShader.checkReloads();
        ShaderGlobals.beginFrame(render_context.elapsed_time, render_context.delta_time,
                render_context.camera.getPosition(), render_context.normalMapsEnabled);

        DrawGeometry(render_context, shader);
        if (render_context.selected_model == null && render_context.outlined_models.isEmpty()) {
            glClear(GL_STENCIL_BUFFER_BIT);
        }

        render_context.gbuffer.unbind();


    }

    /**
     * One mesh of one model, with the material it is drawn with, that material's shader program and a sort
     * key built from its textures.
     */
    private record DrawItem(Model model, int modelIndex, Mesh mesh, Material material, SurfaceShader surface,
                            Shader program, long key) {}

    private final List<DrawItem> drawList = new ArrayList<>();
    private final Culling culling = new Culling();
    private final Matrix4f cullViewProj = new Matrix4f();
    private Matrix3f[] normalMatrices = new Matrix3f[0];
    /** Texture id on each unit (-1 = unknown), so unchanged textures aren't rebound. */
    private final int[] bound = new int[32];

    /**
     * Draws every mesh with its material's surface shader, sorted by shader program and then by material
     * (textures first), so programs and textures are switched as rarely as possible. Per-model state (model
     * and normal matrices, the selection stencil) is only set when the model or program changes.
     */
    @Override
    protected void DrawGeometry(RenderContext render_context, Shader unused) {
        List<Model> models = render_context.models;
        if (normalMatrices.length < models.size()) {
            normalMatrices = new Matrix3f[models.size()];
            for (int i = 0; i < normalMatrices.length; i++) normalMatrices[i] = new Matrix3f();
        }

        drawList.clear();
        // Cull against the camera (or, while "freeze culling" is on, the camera as it was when frozen).
        if (!render_context.freezeCulling) {
            cullViewProj.set(render_context.camera.getProjection()).mul(render_context.camera.getView());
        }
        culling.set(cullViewProj);
        int total = 0;
        for (int i = 0; i < models.size(); i++) {
            Model model = models.get(i);
            model.updateModelMatrix();
            Matrix4f modelMatrix = model.getModelMatrix();
            modelMatrix.get3x3(normalMatrices[i]).invert().transpose();
            for (Mesh mesh : model.getMeshes()) {
                total++;
                if (render_context.frustumCulling && !culling.visible(mesh, modelMatrix)) continue;

                List<Material> materials = mesh.getMaterials();
                // Mesh.Draw applied every material in turn, so the last one is what it was drawn with.
                Material material = materials.isEmpty() ? null : materials.get(materials.size() - 1);
                SurfaceShader surface = material != null ? material.getShader() : SurfaceShader.standard();
                drawList.add(new DrawItem(model, i, mesh, material, surface, surface.geometryProgram(), sortKey(material, surface)));
            }
        }
        drawList.sort(Comparator.comparingInt((DrawItem d) -> d.program.getId())
                .thenComparingLong(DrawItem::key).thenComparingInt(DrawItem::modelIndex));
        render_context.geometryTotal = total;
        render_context.geometryDrawn = drawList.size();

        java.util.Arrays.fill(bound, -1);
        Shader program = null;
        Model currentModel = null;
        Material currentMaterial = null;
        boolean first = true;

        for (DrawItem item : drawList) {
            if (item.program != program) {
                program = item.program;
                program.use();
                ShaderGlobals.apply(program);
                currentModel = null;
                first = true;
            }
            if (item.model != currentModel) {
                currentModel = item.model;
                program.setUniformMat4("model", currentModel.getModelMatrix());
                program.setUniformMat3("normalMatrix", normalMatrices[item.modelIndex]);

                // The selected model writes 1 into the stencil buffer (for its outline).
                if (render_context.isOutlined(currentModel)) {
                    glStencilFunc(GL_ALWAYS, 1, 0xFF);
                    glStencilMask(0xFF);
                } else {
                    glStencilMask(0x00);
                }
            }

            if (first || item.material != currentMaterial) {
                first = false;
                currentMaterial = item.material;
                item.surface.apply(program, currentMaterial, bound);
            }

            item.mesh.DrawNoMaterials(program);
        }
    }

    /**
     * Standard materials group by diffuse, then specular, then normal map texture (GL ids are small, 21 bits
     * each is plenty); other shaders by material.
     */
    private static long sortKey(Material m, SurfaceShader surface) {
        if (m != null && !surface.isStandard()) return System.identityHashCode(m);
        long d = diffuseOf(m).getId() & 0x1FFFFF, s = specularOf(m).getId() & 0x1FFFFF, n = normalOf(m).getId() & 0x1FFFFF;
        return (d << 42) | (s << 21) | n;
    }

    private static Texture diffuseOf(Material m)  { return m != null && m.diffuse  != null ? m.diffuse  : Texture.defaultTexture(); }
    private static Texture specularOf(Material m) { return m != null && m.specular != null ? m.specular : Texture.flatSpecular(); }
    private static Texture normalOf(Material m)   { return m != null && m.normal   != null ? m.normal   : Texture.flatNormal(); }

    private void updateCameraUniformBuffer(RenderContext render_context) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            // Use FloatBuffer for matrix data, not ByteBuffer
            FloatBuffer projBuffer = stack.mallocFloat(16);
            FloatBuffer viewBuffer = stack.mallocFloat(16);
            FloatBuffer combinedBuffer = stack.mallocFloat(32); // 16 + 16 floats

            render_context.camera.getProjection().get(projBuffer);
            render_context.camera.getView().get(viewBuffer);

            // Combine both matrices
            combinedBuffer.put(projBuffer);
            combinedBuffer.put(viewBuffer);
            combinedBuffer.flip(); // IMPORTANT: flip before sending to OpenGL

            // Now convert to ByteBuffer for the update method
            // This assumes your update() method expects ByteBuffer
            ByteBuffer byteBuffer = stack.malloc(128);
            for (int i = 0; i < 32; i++) {
                byteBuffer.putFloat(combinedBuffer.get(i));
            }
            byteBuffer.flip();

            ubo.update(byteBuffer);
        }
    }

}
