package redegs.engine.graphics;

import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import redegs.engine.engine.components.BoundingBox;
import redegs.engine.graphics.buffers.ElementBuffer;
import redegs.engine.graphics.buffers.VertexBuffer;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11C.*;

public class Mesh {
    /**
     * Vertex positions only, x y z per vertex, kept for bounds, picking and physics. (The full vertex data
     * lives on the GPU. Meshes used to keep a {@link Vertex} object per vertex: hundreds of thousands of
     * small objects the garbage collector kept walking, plus normals/UVs nothing on the CPU reads.)
     */
    protected float[] positions;
    protected transient IntBuffer indices;
    protected transient ArrayList<Material> materials;

    protected transient VertexArray vao;
    protected transient VertexBuffer vbo;
    protected transient ElementBuffer ebo;
    /** Number of indices drawn. */
    protected transient int indexCount;
    /**
     * Goes up every time the vertex or index data is replaced, so things that cache work per mesh
     * (static shadow maps, colliders) can tell the shape changed.
     */
    protected transient int version;

    /** Local-space bounds of the vertices (for frustum culling). */
    protected final Vector3f boundsMin = new Vector3f();
    protected final Vector3f boundsMax = new Vector3f();

    /** The live material list (editing it changes what this mesh renders with). */
    public List<Material> getMaterials() {
        return materials;
    }

    public Mesh(List<Vertex> vertices, IntBuffer indices, ArrayList<Material> materials) {
        this.positions = Vertex.positionsOf(vertices);
        this.indices = indices;
        this.materials = materials;
        java.nio.FloatBuffer packed = Vertex.toFloatBufferInterleaved(vertices);
        try {
            createMesh(packed);
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(packed);
        }
    }

    /**
     * With the vertices already interleaved (by a loader thread, {@link Vertex#FLOATS} floats each):
     * uploads {@code packed} and frees it. {@code positions} is x y z per vertex.
     */
    public Mesh(float[] positions, IntBuffer indices, ArrayList<Material> materials, java.nio.FloatBuffer packed) {
        this.positions = positions;
        this.indices = indices;
        this.materials = materials;
        try {
            createMesh(packed);
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(packed);
        }
    }

    private void createMesh(java.nio.FloatBuffer packed) {
        vao = new VertexArray();
        vao.bind();

        vbo = new VertexBuffer();
        vbo.bind();
        vbo.setBufferData(packed);

        ebo = new ElementBuffer();
        ebo.bind();
        if (!indices.isDirect()) {
            IntBuffer directIndices = BufferUtils.createIntBuffer(indices.capacity());
            directIndices.put(indices);
            directIndices.rewind();
            indices = directIndices;
        }
        ebo.setBufferData(indices);
        indexCount = indices.limit();

        // Interleaved: position, normal, uv, tangent, bitangent, colour (see Vertex.FLOATS).
        int stride = Vertex.STRIDE_BYTES;
        vbo.setLayout(0, 3, GL_FLOAT, false, stride, 0);   // position
        vbo.setLayout(1, 3, GL_FLOAT, false, stride, 12);  // normal
        vbo.setLayout(2, 2, GL_FLOAT, false, stride, 24);  // uv
        vbo.setLayout(3, 3, GL_FLOAT, false, stride, 32);  // tangent
        vbo.setLayout(4, 3, GL_FLOAT, false, stride, 44);  // bitangent
        vbo.setLayout(5, 4, GL_FLOAT, false, stride, 56);  // colour
        vao.unbind();

        computeBounds();
    }

    /**
     * Recomputes the local-space bounds from the vertices. (Not via BoundingBox: its two-argument
     * constructor creates a scene entity, which would add one per mesh.)
     */
    protected void computeBounds() {
        boundsMin.set(Float.MAX_VALUE);
        boundsMax.set(-Float.MAX_VALUE);
        float[] p = positions;
        for (int i = 0; i + 2 < p.length; i += 3) {
            boundsMin.set(Math.min(boundsMin.x, p[i]), Math.min(boundsMin.y, p[i + 1]), Math.min(boundsMin.z, p[i + 2]));
            boundsMax.set(Math.max(boundsMax.x, p[i]), Math.max(boundsMax.y, p[i + 1]), Math.max(boundsMax.z, p[i + 2]));
        }
        if (p.length == 0) { boundsMin.set(0); boundsMax.set(0); }
    }

    public Vector3f getBoundsMin() {
        return boundsMin;
    }

    public Vector3f getBoundsMax() {
        return boundsMax;
    }


    public void Draw(Shader shader) {
        for (Material material : materials) {
            material.apply(shader);
        }

        vao.bind();
        glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0);
        vao.unbind();
    }


    public void DrawNoMaterials(Shader shader) {
        vao.bind();
        glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0);
        vao.unbind();
    }

    /**
     * Replaces the vertex data in the existing GPU buffer (same layout, same index buffer), so meshes
     * whose shape changes every frame (debug wireframes) don't create new GL objects.
     */
    public void updateVertices(List<Vertex> vertices) {
        this.positions = Vertex.positionsOf(vertices);
        vbo.setBufferData(vertices);
        vbo.unbind();
        computeBounds();
        version++;
    }

    /**
     * Replaces the whole shape (any vertex and index count) in the existing GL objects. {@code packed} is
     * interleaved ({@link Vertex#FLOATS} floats per vertex) and is freed here; {@code positions} is x y z
     * per vertex. GL thread only.
     */
    public void update(float[] positions, IntBuffer indices, java.nio.FloatBuffer packed) {
        try {
            this.positions = positions;
            if (!indices.isDirect()) {
                IntBuffer direct = BufferUtils.createIntBuffer(indices.remaining());
                direct.put(indices).flip();
                indices = direct;
            }
            this.indices = indices;
            vao.bind();
            vbo.setBufferData(packed);
            ebo.bind();
            ebo.setBufferData(indices);
            vao.unbind();
            vbo.unbind();
            indexCount = indices.limit();
            computeBounds();
            version++;
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(packed);
        }
    }

    /** See {@link #version}. */
    public int getVersion() {
        return version;
    }

    public int getIndexCount() {
        return indexCount;
    }

    /** Frees the mesh's GL objects (VAO, vertex and index buffers). The mesh must not be drawn afterwards. */
    public void destroy() {
        if (vao != null) vao.destroy();
        if (vbo != null) vbo.destroy();
        if (ebo != null) ebo.destroy();
        vao = null;
        vbo = null;
        ebo = null;
    }

    public void DrawLines(Shader shader) {
        vao.bind();
        glDrawElements(GL_LINES, indexCount, GL_UNSIGNED_INT, 0);
        vao.unbind();
    }

    /** Vertex positions, x y z per vertex (local space). Shared, not a copy: don't modify it. */
    public float[] getPositions() {
        return positions;
    }

    public int getVertexCount() {
        return positions.length / 3;
    }

    /** Position of vertex {@code i}, written into {@code dest}. */
    public Vector3f getPosition(int i, Vector3f dest) {
        return dest.set(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2]);
    }

    public IntBuffer getIndices() {
        return indices.asReadOnlyBuffer();
    }

    public void AddMaterial(Material material, int pos) {
        materials.add(pos, material);
    }

    public void AddMaterial(Material material) {
        materials.add(material);
    }
}
