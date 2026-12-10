package redegs.engine.graphics;

import org.lwjgl.BufferUtils;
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
    }


    private int findVertexIndex(List<Vertex> vertices, Vertex target) {
        for (int i = 0; i < vertices.size(); i++) {
            Vertex v = vertices.get(i);
            if (v.Position.equals(target.Position) &&
                    v.Normal.equals(target.Normal) &&
                    v.UV.equals(target.UV)) {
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
