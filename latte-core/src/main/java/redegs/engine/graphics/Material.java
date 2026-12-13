package redegs.engine.graphics;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import org.w3c.dom.Text;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.asset.AssetManager;

import java.nio.file.Path;
import java.util.ArrayList;

import static org.lwjgl.opengl.GL11C.GL_TEXTURE_2D;
import static org.lwjgl.opengl.GL11C.glBindTexture;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13C.glActiveTexture;

public class Material {
    public Vector3f ambient;
    public Texture diffuse;
    public Texture specular;
    public Texture normal;
    public float shininess;
    protected String name;

    /** The surface shader; null = the standard one (diffuse/specular/normal maps). */
    private SurfaceShader shader;
    /**
     * Values for the shader's parameters: Float/Integer, float[] (vectors and colours) or Texture. The standard
     * parameters (diffuse, specular, normal, shininess, ambient) live in the fields above instead.
     */
    private final java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();

    public Material(String name, Vector3f ambient, Texture diffuse, Texture specular, Texture normal, float shininess) {
        this.ambient = ambient;
        this.diffuse = diffuse;
        this.specular = specular;
        this.normal = normal;
        this.shininess = shininess;

        this.name = name;
        AssetManager.register(name, this);
    }

    /** The .mat file this material lives in (absolute path), or null if it is stored in the scene. */
    private transient String file;

    public String getFile() {
        return file;
    }

    public void setFile(String file) {
        this.file = file;
    }

    /**
     * For a scene: a material from a file is only a reference to the file (and its name, for when the file
     * is missing); any other material is written out in full.
     */
    public JsonObject Save() {
        if (file != null) {
            JsonObject o = new JsonObject();
            o.addProperty("file", redegs.engine.engine.system.project.Project.toStored(file));
            o.addProperty("name", name);
            return o;
        }
        return saveData();
    }

    // ------------------------------------------------------------------
    // Shader and parameters
    // ------------------------------------------------------------------

    /** Entity this material was copied for (entity:getMaterial in Lua), or -1 for a shared one. */
    private transient int instanceOwner = -1;

    public int getInstanceOwner() {
        return instanceOwner;
    }

    public void setInstanceOwner(int entity) {
        instanceOwner = entity;
    }

    /** The surface shader this material draws with (never null). */
    public SurfaceShader getShader() {
        return shader != null ? shader : SurfaceShader.standard();
    }

    /** Draws with this shader from now on (null = standard). Parameter values are kept, matched by name. */
    public void setShader(SurfaceShader shader) {
        this.shader = shader == null || shader.isStandard() ? null : shader;
    }

    /** The value set for a parameter (see {@link #params}), or null if it uses the shader's default. */
    public Object getParam(String name) {
        Object v = params.get(name);
        if (v != null) return v;
        return switch (name) {
            case "diffuse" -> diffuse;
            case "specular" -> specular;
            case "normal" -> normal;
            case "shininess" -> shininess;
            case "ambient" -> ambient == null ? null : new float[]{ambient.x, ambient.y, ambient.z};
            default -> null;
        };
    }

    /** Sets a parameter (null = back to the shader's default). */
    public void setParam(String name, Object value) {
        switch (name) {
            case "diffuse" -> { if (value == null || value instanceof Texture) { diffuse = (Texture) value; params.remove(name); return; } }
            case "specular" -> { if (value == null || value instanceof Texture) { specular = (Texture) value; params.remove(name); return; } }
            case "normal" -> { if (value == null || value instanceof Texture) { normal = (Texture) value; params.remove(name); return; } }
            case "shininess" -> { if (value instanceof Number n) { shininess = n.floatValue(); params.remove(name); return; } }
            case "ambient" -> {
                if (value instanceof float[] f && f.length >= 3) {
                    if (ambient == null) ambient = new Vector3f();
                    ambient.set(f[0], f[1], f[2]);
                    params.remove(name);
                    return;
                }
            }
            default -> { }
        }
        if (value == null) params.remove(name);
        else params.put(name, value);
    }

    /** Parameter values other than the standard fields (live map). */
    public java.util.Map<String, Object> getParams() {
        return params;
    }

    /**
     * A separate copy (same shader and values, shared textures), for changing one object without changing
     * everything else that uses this material.
     */
    public Material copy(String newName) {
        Material m = new Material(newName, ambient == null ? null : new Vector3f(ambient), diffuse, specular, normal, shininess);
        m.shader = shader;
        for (java.util.Map.Entry<String, Object> e : params.entrySet()) {
            Object v = e.getValue();
            m.params.put(e.getKey(), v instanceof float[] f ? f.clone() : v);
        }
        return m;
    }

    private void saveShader(JsonObject o) {
        if (shader != null) {
            o.addProperty("shader", shader.isBuiltin() ? shader.getPath() : redegs.engine.engine.system.project.Project.toStored(shader.getPath()));
        }
        if (params.isEmpty()) return;
        JsonObject p = new JsonObject();
        for (java.util.Map.Entry<String, Object> e : params.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Number n) p.addProperty(e.getKey(), n);
            else if (v instanceof float[] f) {
                com.google.gson.JsonArray a = new com.google.gson.JsonArray();
                for (float x : f) a.add(x);
                p.add(e.getKey(), a);
            } else if (v instanceof Texture t) {
                JsonObject tex = new JsonObject();
                tex.add("texture", t.Save());
                p.add(e.getKey(), tex);
            }
        }
        o.add("params", p);
    }

    private void loadShader(JsonObject data, int entity) {
        shader = null;
        params.clear();
        if (data.has("shader") && data.get("shader").isJsonPrimitive()) {
            String stored = data.get("shader").getAsString();
            String path = stored.startsWith(SurfaceShader.BUILTIN) ? stored : redegs.engine.engine.system.project.Project.resolve(stored);
            setShader(SurfaceShader.get(path));
        }
        if (data.has("params") && data.get("params").isJsonObject()) {
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : data.getAsJsonObject("params").entrySet()) {
                com.google.gson.JsonElement v = e.getValue();
                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
                    params.put(e.getKey(), v.getAsFloat());
                } else if (v.isJsonArray()) {
                    com.google.gson.JsonArray a = v.getAsJsonArray();
                    float[] f = new float[a.size()];
                    for (int i = 0; i < f.length; i++) f[i] = a.get(i).getAsFloat();
                    params.put(e.getKey(), f);
                } else if (v.isJsonObject() && v.getAsJsonObject().has("texture")) {
                    try {
                        params.put(e.getKey(), Texture.fromJson(v.getAsJsonObject().getAsJsonObject("texture"), entity));
                    } catch (RuntimeException ex) {
                        System.err.println("(Material) " + name + ": texture for " + e.getKey() + " missing: " + ex.getMessage());
                    }
                }
            }
        }
    }

    /** Image files this saved material's shader parameters need (for loading them ahead on other threads). */
    public static void collectParamImages(JsonObject data, java.util.Collection<String> images, java.util.Collection<String> heightMaps) {
        if (!data.has("params") || !data.get("params").isJsonObject()) return;
        for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : data.getAsJsonObject("params").entrySet()) {
            if (e.getValue().isJsonObject() && e.getValue().getAsJsonObject().has("texture")) {
                Texture.collectImagePaths(e.getValue().getAsJsonObject().getAsJsonObject("texture"), images, heightMaps);
            }
        }
    }

    /** The material's own properties, in full (what a .mat file holds). */
    public JsonObject saveData() {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.add("ambient", Save.Vec3ToJson(ambient));
        if (diffuse != null) {
            o.add("diffuse", diffuse.Save());
        }
        if (specular != null) {
            o.add("specular", specular.Save());
        }
        if (normal != null) {
            o.add("normal", normal.Save());
        } else {
            // Explicit marker, so a cleared normal map isn't replaced by the model file's one on load.
            o.addProperty("normal", "none");
        }
        o.addProperty("shininess", shininess);
        saveShader(o);
        return o;
    }

    public void Load(JsonObject data) {
        if (data.has("name") && !data.get("name").isJsonNull()) {
            name = data.get("name").getAsString();
        }
        if (data.has("ambient") && !data.get("ambient").isJsonNull()) {
            ambient = Save.JsonToVec3(data.getAsJsonObject("ambient"));
        }
        diffuse = data.has("diffuse") && !data.get("diffuse").isJsonNull()
                ? Texture.fromJson(data.getAsJsonObject("diffuse"), 0)
                : null;
        specular = data.has("specular") && !data.get("specular").isJsonNull()
                ? Texture.fromJson(data.getAsJsonObject("specular"), 0)
                : null;
        normal = data.has("normal") && data.get("normal").isJsonObject()
                ? normalFromJson(data.getAsJsonObject("normal"), 0)
                : null;
        if (data.has("shininess") && !data.get("shininess").isJsonNull()) {
            shininess = data.get("shininess").getAsFloat();
        }
        loadShader(data, 0);
    }

    public static Material fromJson(JsonObject data, int entity, String fallbackName) {
        if (data.has("file") && data.get("file").isJsonPrimitive()) {
            Material shared = MaterialFiles.load(redegs.engine.engine.system.project.Project.resolve(data.get("file").getAsString()));
            if (shared != null) return shared;
            System.err.println("(Material) Using a default material for " + data.get("file").getAsString());
        }
        String materialName = fallbackName;
        if (data.has("name") && !data.get("name").isJsonNull()) {
            materialName = data.get("name").getAsString();
        }

        Vector3f ambient = data.has("ambient") && !data.get("ambient").isJsonNull()
                ? Save.JsonToVec3(data.getAsJsonObject("ambient"))
                : new Vector3f(1, 1, 1);

        Texture diffuse = data.has("diffuse") && !data.get("diffuse").isJsonNull()
                ? Texture.fromJson(data.getAsJsonObject("diffuse"), entity)
                : null;
        Texture specular = data.has("specular") && !data.get("specular").isJsonNull()
                ? Texture.fromJson(data.getAsJsonObject("specular"), entity)
                : null;
        Texture normal = data.has("normal") && data.get("normal").isJsonObject()
                ? normalFromJson(data.getAsJsonObject("normal"), entity)
                : null;


        float shininess = data.has("shininess") && !data.get("shininess").isJsonNull()
                ? data.get("shininess").getAsFloat()
                : 32.0f;

        Material m = new Material(materialName, ambient, diffuse, specular, normal, shininess);
        m.loadShader(data, entity);
        return m;
    }

    public void apply(Shader shader) {
        shader.setUniform3f("material.ambient", ambient);
        if (diffuse != null) {
            diffuse.use(0, shader, "material.diffuse");
        } else {
            Texture.defaultTexture().use(0, shader, "material.diffuse");
        }
        if (specular != null) {
            specular.use(1, shader, "material.specular");
        } else {
            Texture.flatSpecular().use(1, shader, "material.specular");
        }
        if (normal != null) {
            normal.use(2, shader, "material.normal");
        } else {
            Texture.flatNormal().use(2, shader, "material.normal");
        }
        shader.setUniform1f("material.shininess", shininess);


    }



    /** Normal maps are always loaded linear, including ones saved before textures had that flag. */
    private static Texture normalFromJson(JsonObject data, int entity) {
        JsonObject copy = data.deepCopy();
        copy.addProperty("linear", true);
        return Texture.fromJson(copy, entity);
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getName() {
        return this.name;
    }




    public static Material fromTexture(Texture texture) {
        String filename = texture.getDisplayName();
        Material m = new Material(filename, new Vector3f(1, 1, 1), texture, null, null,0);
        return m;
    }

    public static Material fromTexture(Texture texture, Texture texture2) {
        String filename = texture.getDisplayName();
        Material m = new Material(filename, new Vector3f(1, 1, 1), texture, texture2, null, 0);
        return m;
    }

}
