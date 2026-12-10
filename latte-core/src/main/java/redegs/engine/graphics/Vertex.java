package redegs.engine.graphics;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.List;

/**
 * One vertex, stored as plain floats in the GPU's interleaved layout. (It used to hold five direct
 * FloatBuffers per vertex: a large model made millions of them, and each one has a cleanup record
 * the garbage collector must scan, which caused long GC pauses.)
 */
public class Vertex {
    /** Floats per vertex in the interleaved GPU layout: position 3 + normal 3 + uv 2 + tangent 3 + bitangent 3. */
    public static final int FLOATS = 14;
    public static final int STRIDE_BYTES = FLOATS * Float.BYTES;
    private static final int POSITION = 0, NORMAL = 3, UV = 6, TANGENT = 8, BITANGENT = 11;

    /** position, normal, uv, tangent, bitangent */
    public final float[] data = new float[FLOATS];

    public static Vertex createVertex(float px, float py, float pz,
                                      float nx, float ny, float nz,
                                      float u, float v) {
        Vertex vertex = new Vertex();
        float[] d = vertex.data;
        d[POSITION] = px; d[POSITION + 1] = py; d[POSITION + 2] = pz;
        d[NORMAL] = nx; d[NORMAL + 1] = ny; d[NORMAL + 2] = nz;
        d[UV] = u; d[UV + 1] = v;
        // (as before: without real tangents, tangent and bitangent repeat the normal)
        d[TANGENT] = nx; d[TANGENT + 1] = ny; d[TANGENT + 2] = nz;
        d[BITANGENT] = nx; d[BITANGENT + 1] = ny; d[BITANGENT + 2] = nz;
        return vertex;
    }

    public static Vertex createVertex(Vector3f pos, Vector3f normal, Vector2f uv, Vector3f tangent, Vector3f bitangent) {
        Vertex vertex = new Vertex();
        float[] d = vertex.data;
        d[POSITION] = pos.x; d[POSITION + 1] = pos.y; d[POSITION + 2] = pos.z;
        d[NORMAL] = normal.x; d[NORMAL + 1] = normal.y; d[NORMAL + 2] = normal.z;
        d[UV] = uv.x; d[UV + 1] = uv.y;
        d[TANGENT] = tangent.x; d[TANGENT + 1] = tangent.y; d[TANGENT + 2] = tangent.z;
        d[BITANGENT] = bitangent.x; d[BITANGENT + 1] = bitangent.y; d[BITANGENT + 2] = bitangent.z;
        return vertex;
    }

    public float x() { return data[POSITION]; }
    public float y() { return data[POSITION + 1]; }
    public float z() { return data[POSITION + 2]; }

    public Vector3f getPosition(Vector3f dest) { return dest.set(data[POSITION], data[POSITION + 1], data[POSITION + 2]); }
    public Vector3f getNormal(Vector3f dest) { return dest.set(data[NORMAL], data[NORMAL + 1], data[NORMAL + 2]); }
    public Vector2f getUV(Vector2f dest) { return dest.set(data[UV], data[UV + 1]); }

    /** This vertex's 14 floats (heap buffer). */
    public FloatBuffer toFloatBufferInterleaved() {
        return FloatBuffer.wrap(data.clone());
    }

    /**
     * All vertices interleaved in one native buffer, ready for glBufferData. The caller must free it
     * with MemoryUtil.memFree once uploaded (it isn't tracked by the garbage collector).
     */
    public static FloatBuffer toFloatBufferInterleaved(List<Vertex> vertices) {
        FloatBuffer buffer = MemoryUtil.memAllocFloat(Math.max(vertices.size() * FLOATS, 1));
        for (Vertex v : vertices) buffer.put(v.data);
        buffer.flip();
        return buffer;
    }
}
