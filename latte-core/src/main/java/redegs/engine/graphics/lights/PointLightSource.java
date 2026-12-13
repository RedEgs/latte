package redegs.engine.graphics.lights;

import com.google.gson.JsonObject;
import org.joml.Vector3f;
import redegs.engine.engine.gson.Save;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;
import redegs.engine.engine.system.script.LuaExpose;
import redegs.engine.graphics.LightSource;
import redegs.engine.graphics.Transform;

@ComponentMeta(name = "Point Light", category = "Lighting", description = "A positional light source.")
public class PointLightSource extends LightSource {
    public float radius;
    /** Whether this light casts shadows (only the few closest shadow casters get a shadow map). */
    public boolean castShadows = true;


    public PointLightSource(Vector3f position, Vector3f color, float intensity, float radius, int entity) {
        super(position, color, intensity, entity);
        this.name = "PointLightSourceComponent";
        this.radius = radius;
    }

    public PointLightSource(Vector3f position, Vector3f color, float intensity, float radius) {
        super(position, color, intensity);
        this.name = "PointLightSourceComponent";
        this.radius = radius;
    }

    public PointLightSource(int entity) {
        super(new Vector3f(0), new Vector3f(1), 1.0f, entity);
        this.name = "PointLightSourceComponent";
        this.radius = radius;
    }

    static {
        ComponentRegistry.register(
                PointLightSource.class,
                entity -> new PointLightSource(entity)
        );
    }

    /** How far from the light's centre it reaches (the shadow map's far plane). Area lights add their size. */
    public float reach() {
        return radius;
    }

    @LuaExpose
    public float getRadius() {
        return radius;
    }

    @LuaExpose
    public void setRadius(float radius) {
        this.radius = radius;
    }

    @LuaExpose
    public boolean getCastShadows() {
        return castShadows;
    }

    @LuaExpose
    public void setCastShadows(boolean castShadows) {
        this.castShadows = castShadows;
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        o.add("position", Save.Vec3ToJson(position));
        o.add("color", Save.Vec3ToJson(color));
        o.addProperty("intensity", intensity);
        o.addProperty("radius", radius);
        o.addProperty("castShadows", castShadows);
        o.addProperty("static", isStatic);
        o.add("transform", transform.Save());
        return o;
    }

    @Override
    public void Load(JsonObject data) {
        position = Save.JsonToVec3(data.getAsJsonObject("position"));
        color = Save.JsonToVec3(data.getAsJsonObject("color"));
        intensity = data.get("intensity").getAsFloat();
        radius = data.get("radius").getAsFloat();
        castShadows = !data.has("castShadows") || data.get("castShadows").getAsBoolean();
        isStatic = data.has("static") && data.get("static").getAsBoolean();
        transform.Load(data.getAsJsonObject("transform"));
    }


}
