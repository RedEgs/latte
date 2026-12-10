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

    public Material(String name, Vector3f ambient, Texture diffuse, Texture specular, Texture normal, float shininess) {
        this.ambient = ambient;
        this.diffuse = diffuse;
        this.specular = specular;
        this.normal = normal;
        this.shininess = shininess;

        this.name = name;
        AssetManager.register(name, this);
    }

    public JsonObject Save() {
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
    }

    public static Material fromJson(JsonObject data, int entity, String fallbackName) {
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

        return new Material(materialName, ambient, diffuse, specular, normal, shininess);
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
