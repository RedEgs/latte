package redegs.engine.graphics;

import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import redegs.engine.engine.components.BoundingBox;
import redegs.engine.graphics.buffers.ElementBuffer;
import redegs.engine.graphics.buffers.VertexBuffer;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11C.*;

public class Mesh {
    protected List<Vertex> vertices;
    protected transient IntBuffer indices;
    protected transient ArrayList<Material> materials;

    protected transient VertexArray vao;
    protected transient VertexBuffer vbo;
    protected transient ElementBuffer ebo;

    /** Local-space bounds of the vertices (for frustum culling). */
    protected final Vector3f boundsMin = new Vector3f();
    protected final Vector3f boundsMax = new Vector3f();

    /** The live material list (editing it changes what this mesh renders with). */
    public List<Material> getMaterials() {
        return materials;
    }

    public Mesh(List<Vertex> vertices, IntBuffer indices, ArrayList<Material> materials) {
        this.vertices = vertices;
        this.indices = indices;
        this.materials = materials;

        createMesh();
    }


    protected void createMesh() {
        vao = new VertexArray();
        vao.bind();

        vbo = new VertexBuffer();
        vbo.bind();
        vbo.setBufferData(vertices);

        ebo = new ElementBuffer();
        ebo.bind();
        if (!indices.isDirect()) {
            IntBuffer directIndices = BufferUtils.createIntBuffer(indices.capacity());
            directIndices.put(indices);
            directIndices.rewind();
            indices = directIndices;
        }
        ebo.setBufferData(indices);

        // Interleaved: position, normal, uv, tangent, bitangent (see Vertex.FLOATS).
        int stride = Vertex.STRIDE_BYTES;
        vbo.setLayout(0, 3, GL_FLOAT, false, stride, 0);   // position
        vbo.setLayout(1, 3, GL_FLOAT, false, stride, 12);  // normal
        vbo.setLayout(2, 2, GL_FLOAT, false, stride, 24);  // uv
        vbo.setLayout(3, 3, GL_FLOAT, false, stride, 32);  // tangent
        vbo.setLayout(4, 3, GL_FLOAT, false, stride, 44);  // bitangent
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
        for (Vertex v : vertices) {
            float x = v.x(), y = v.y(), z = v.z();
            boundsMin.set(Math.min(boundsMin.x, x), Math.min(boundsMin.y, y), Math.min(boundsMin.z, z));
            boundsMax.set(Math.max(boundsMax.x, x), Math.max(boundsMax.y, y), Math.max(boundsMax.z, z));
        }
        if (vertices.isEmpty()) { boundsMin.set(0); boundsMax.set(0); }
    }

    public Vector3f getBoundsMin() {
        return boundsMin;
    }

    public Vector3f getBoundsMax() {
        return boundsMax;
    }


    private int findVertexIndex(List<Vertex> vertices, Vertex target) {
        for (int i = 0; i < vertices.size(); i++) {
            Vertex v = vertices.get(i);
            if (java.util.Arrays.equals(v.data, 0, 8, target.data, 0, 8)) {   // position, normal, uv
                return i;
            }
        }
        return -1;
    }


    public void Draw(Shader shader) {
        for (Material material : materials) {
            material.apply(shader);
        }

        vao.bind();
        glDrawElements(GL_TRIANGLES, indices.capacity(), GL_UNSIGNED_INT, 0);
        vao.unbind();
    }


    public void DrawNoMaterials(Shader shader) {
        vao.bind();
        glDrawElements(GL_TRIANGLES, indices.capacity(), GL_UNSIGNED_INT, 0);
        vao.unbind();
    }

    /**
     * Replaces the vertex data in the existing GPU buffer (same layout, same index buffer), so meshes
     * whose shape changes every frame (debug wireframes) don't create new GL objects.
     */
    public void updateVertices(List<Vertex> vertices) {
        this.vertices = vertices;
        vbo.setBufferData(vertices);
        vbo.unbind();
        computeBounds();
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
        glDrawElements(GL_LINES, indices.capacity(), GL_UNSIGNED_INT, 0);
        vao.unbind();
    }

    public List<Vertex> getVertices() {
        return vertices.stream().collect(Collectors.toList());
    }

    public IntBuffer getIndices() {
        return indices.asReadOnlyBuffer();
    }

    public void AddVertex(Vertex vertex, int pos) {
        vertices.add(pos, vertex);
    }

    public void AddMaterial(Material material, int pos) {
        materials.add(pos, material);
    }

    public void AddIndice(int indice, int pos) {
        indices.put(indice, pos);
    }

    public void AddVertex(Vertex vertex) {
        vertices.add(vertex);
    }

    public void AddMaterial(Material material) {
        materials.add(material);
    }

    public void AddIndice(int indice) {
        indices.put(indice);
    }

}
