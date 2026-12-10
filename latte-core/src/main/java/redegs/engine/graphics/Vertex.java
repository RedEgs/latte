package redegs.engine.graphics;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;
import java.util.List;

public class Vertex {
    /** Floats per vertex in the interleaved GPU layout: position 3 + normal 3 + uv 2 + tangent 3 + bitangent 3. */
    public static final int FLOATS = 14;
    public static final int STRIDE_BYTES = FLOATS * Float.BYTES;
    public transient FloatBuffer Position;
    public transient FloatBuffer Normal;
    public transient FloatBuffer UV;
    public transient FloatBuffer Tangent;
    public transient FloatBuffer biTangent;

    public static Vertex createVertex(float px, float py, float pz,
                                       float nx, float ny, float nz,
                                       float u, float v) {
        Vertex vertex = new Vertex();

        vertex.Position = BufferUtils.createFloatBuffer(3);
        vertex.Position.put(px).put(py).put(pz);
        vertex.Position.rewind();

        vertex.Normal = BufferUtils.createFloatBuffer(3);
        vertex.Normal.put(nx).put(ny).put(nz);
        vertex.Normal.rewind();

        vertex.UV = BufferUtils.createFloatBuffer(2);
        vertex.UV.put(u).put(v);
        vertex.UV.rewind();

        vertex.Tangent = BufferUtils.createFloatBuffer(3);
        vertex.Tangent.put(nx).put(ny).put(nz);
        vertex.Tangent.rewind();

        vertex.biTangent = BufferUtils.createFloatBuffer(3);
        vertex.biTangent.put(nx).put(ny).put(nz);
        vertex.biTangent.rewind();

        return vertex;
    }

    public static Vertex createVertex(Vector3f pos, Vector3f normal, Vector2f uv, Vector3f tangent, Vector3f bitangent) {
        Vertex vertex = new Vertex();

        vertex.Position = BufferUtils.createFloatBuffer(3);
        vertex.Position.put(pos.x).put(pos.y).put(pos.z);
        vertex.Position.rewind();

        vertex.Normal = BufferUtils.createFloatBuffer(3);
        vertex.Normal.put(normal.x).put(normal.y).put(normal.z);
        vertex.Normal.rewind();

        vertex.UV = BufferUtils.createFloatBuffer(2);
        vertex.UV.put(uv.x).put(uv.y);  // correct
        vertex.UV.rewind();

        vertex.Tangent = BufferUtils.createFloatBuffer(3);
        vertex.Tangent.put(tangent.x).put(tangent.y).put(tangent.z);
        vertex.Tangent.rewind();

        vertex.biTangent = BufferUtils.createFloatBuffer(3);
        vertex.biTangent.put(bitangent.x).put(bitangent.y).put(bitangent.z);
        vertex.biTangent.rewind();

        return vertex;
    }

    public FloatBuffer toFloatBufferInterleaved() {
        FloatBuffer interleaved = FloatBuffer.allocate(FLOATS);

        // Copy position (3 floats)
        interleaved.put(Position.duplicate());
        // Copy normal (3 floats)
        interleaved.put(Normal.duplicate());
        // Copy UV (2 floats)
        interleaved.put(UV.duplicate());

        interleaved.put(Tangent.duplicate());

        interleaved.put(biTangent.duplicate());
        interleaved.rewind(); // Reset position for reading
        return interleaved;
    }

    public static FloatBuffer toFloatBufferInterleaved(List<Vertex> vertices) {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(vertices.size() * FLOATS);

        for (int i = 0; i < vertices.size(); i++) {
            Vertex v = vertices.get(i);

            // Debug: print what we're about to put

            // Get position data
            v.Position.rewind();
            float px = v.Position.get();
            float py = v.Position.get();
            float pz = v.Position.get();

            // Get normal data
            v.Normal.rewind();
            float nx = v.Normal.get();
            float ny = v.Normal.get();
            float nz = v.Normal.get();

            // Get UV data
            v.UV.rewind();
            float u = v.UV.get();
            float vc = v.UV.get();  // rename to vc to avoid conflict with parameter

            v.Tangent.rewind();
            float tx = v.Tangent.get();
            float ty = v.Tangent.get();
            float tz = v.Tangent.get();

            v.biTangent.rewind();
            float btx = v.biTangent.get();
            float bty = v.biTangent.get();
            float btz = v.biTangent.get();

            // Reset and put all data
            v.Position.rewind();
            v.Normal.rewind();
            v.UV.rewind();
            v.Tangent.rewind();
            v.biTangent.rewind();

            buffer.put(v.Position);
            buffer.put(v.Normal);
            buffer.put(v.UV);
            buffer.put(v.Tangent);
            buffer.put(v.biTangent);
        }

        buffer.rewind();

        // Print final buffer

        buffer.rewind();
        return buffer;
    }
}
