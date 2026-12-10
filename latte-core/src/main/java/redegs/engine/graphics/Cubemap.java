package redegs.engine.graphics;

import com.google.gson.JsonObject;
import org.w3c.dom.Text;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.graphics.lights.PointLightSource;
import redegs.engine.util.Debug;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL12C.GL_TEXTURE_WRAP_R;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_CUBE_MAP;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE_CUBE_MAP_POSITIVE_X;
import static org.lwjgl.opengl.GL21C.GL_SRGB_ALPHA;

@ComponentMeta(name = "Cubemap", category = "3D", description = "A Skybox compatible cubemap.")
public class Cubemap extends Component {
    public enum Face {
        RIGHT,
        LEFT,
        TOP,
        BOTTOM,
        BACK,
        FRONT
    }

    private transient int id;
    protected List<Texture> textures;
    protected String location;

    public Cubemap(int entity) {
        super(entity);
        name = "CubemapComponent";

        id = glGenTextures();
        textures = new ArrayList<>();
    }

    public Cubemap() {
        super(EntitySceneManager.getInstance().createEntity());
        name = "CubemapComponent";

        id = glGenTextures();
        textures = new ArrayList<>();
    }



    static {
        ComponentRegistry.register(
                Cubemap.class,
                entity -> new Cubemap(entity)
        );
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        for (int i = 0; i < textures.size(); i++) {
            o.add("texture" + i, textures.get(i).Save());
        }
//        if (this.location != null) {
//            o.addProperty("location", location);
//        }
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);

        textures.clear();
//        setTexture(new Texture(Face.RIGHT, entity), Face.RIGHT);
//        setTexture(new Texture(Face.LEFT, entity), Face.LEFT);
//        setTexture(new Texture(Face.TOP, entity), Face.TOP);
//        setTexture(new Texture(Face.BOTTOM, entity), Face.BOTTOM);
//        setTexture(new Texture(Face.BACK, entity), Face.BACK);
//        setTexture(new Texture(Face.FRONT, entity), Face.FRONT);

        for (int i = 0; i < 6; i++) {
            Face f = Face.values()[i];
            if (!data.has("texture" + i) || !data.get("texture" + i).isJsonObject()) {
                System.err.println("(Cubemap.java) Saved cubemap has no data for face " + f + ", leaving it empty.");
                continue;
            }
            Texture t = new Texture(f, entity);
            t.Load(data.getAsJsonObject("texture" + i));
            setTexture(t, f);
        }
//        if (data.get("location") != null) {
//            fromFile(data.get("location").getAsString());
//        }
    }

    public void bind() {
        glBindTexture(GL_TEXTURE_CUBE_MAP, id);
    }

    public void unbind() {
        glBindTexture(GL_TEXTURE_CUBE_MAP, 0);
    }

    public void setTexture(Texture texture, Face face) {
        while (textures.size() <= face.ordinal())
            textures.add(null);

        textures.set(face.ordinal(), texture);
        upload(texture, face);
    }

    /** Copies a face texture's pixels into this cube map (the face Texture itself is a separate 2D texture). */
    private void upload(Texture texture, Face face) {
        if (texture == null || texture.getImage() == null) return;
        Image image = texture.getImage();

        bind();
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glTexImage2D(GL_TEXTURE_CUBE_MAP_POSITIVE_X + face.ordinal(), 0, GL_SRGB_ALPHA,
                image.getWidth(), image.getHeight(), 0,
                GL_RGBA, GL_UNSIGNED_BYTE, image.getByteBuffer());
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
        unbind();
    }



    // File base names (any of IMAGE_EXTENSIONS) and the face each one is uploaded to.
    // front/back are swapped on purpose to match the engine's view convention.
    private static final String[] FACE_FILES = {"right", "left", "top", "bottom", "front", "back"};
    private static final Face[] FACE_TARGETS = {Face.RIGHT, Face.LEFT, Face.TOP, Face.BOTTOM, Face.BACK, Face.FRONT};
    private static final List<String> IMAGE_EXTENSIONS = List.of("jpg", "jpeg", "png", "bmp");

    /**
     * Loads right/left/top/bottom/front/back images (jpg, jpeg, png or bmp) from a folder.
     * Returns false and leaves the current faces untouched if the folder or any face is missing.
     */
    public boolean fromFile(String path) {
        if (path == null || path.isBlank()) return false;

        File[] files = new File(path).listFiles();
        if (files == null) {
            System.err.println("(Cubemap.java) Cubemap folder not found: " + path);
            return false;
        }

        Map<String, File> byBaseName = new HashMap<>();
        for (File file : files) {
            if (!file.isFile()) continue;
            String name = file.getName().toLowerCase(Locale.ROOT);
            int dot = name.lastIndexOf('.');
            if (dot <= 0 || !IMAGE_EXTENSIONS.contains(name.substring(dot + 1))) continue;
            byBaseName.putIfAbsent(name.substring(0, dot), file);
        }

        List<String> missing = new ArrayList<>();
        for (String face : FACE_FILES) {
            if (!byBaseName.containsKey(face)) missing.add(face);
        }
        if (!missing.isEmpty()) {
            System.err.println("(Cubemap.java) Cubemap folder " + path + " is missing faces " + missing
                    + " (expected " + String.join("/", FACE_FILES) + " as " + IMAGE_EXTENSIONS + ")");
            return false;
        }

        for (int i = 0; i < FACE_FILES.length; i++) {
            File file = byBaseName.get(FACE_FILES[i]);
            setTexture(new Texture(file.getAbsolutePath(), FACE_TARGETS[i], entity), FACE_TARGETS[i]);
        }
        this.location = path;
        return true;
    }

    public static Cubemap fromFile(String path, int entity) {
        Cubemap cubemap = new Cubemap(entity);
        cubemap.fromFile(path);
        return cubemap;
    }


    public List<Texture> getTextures() {
        return textures;
    }

    public String getLocation() {
        return location;
    }

    public int getId() {
        return id;
    }
}
