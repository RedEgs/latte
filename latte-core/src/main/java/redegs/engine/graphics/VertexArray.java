package redegs.engine.graphics;

import static org.lwjgl.opengl.ARBVertexArrayObject.glBindVertexArray;
import static org.lwjgl.opengl.ARBVertexArrayObject.glDeleteVertexArrays;
import static org.lwjgl.opengl.ARBVertexArrayObject.glGenVertexArrays;

public class VertexArray {
    private transient int id;

    public VertexArray() {
        this.id = glGenVertexArrays();
    }

    public void bind() {
        glBindVertexArray(id);
    }

    public void unbind() {
        glBindVertexArray(0);
    }

    /** Frees the GL object. The array must not be used afterwards. */
    public void destroy() {
        if (id != 0) glDeleteVertexArrays(id);
        id = 0;
    }
}
